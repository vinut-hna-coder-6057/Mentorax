#!/usr/bin/env python3
"""Safely copy the two legacy Dataset V2 importer secrets into private storage.

Default mode is a metadata-only dry run. Actual copying requires --migrate and
an interactive confirmation. Source files are never changed or deleted.
"""

from __future__ import annotations

import argparse
import hashlib
import hmac
import importlib.util
import os
import stat
import sys
from dataclasses import dataclass
from pathlib import Path
from typing import Callable


PRIVATE_DIRECTORY = "dataset_v2_import_private"
CONFIRMATION_TEXT = "MIGRATE DATASET V2 IMPORT SECRETS"
CHUNK_SIZE = 64 * 1024


@dataclass(frozen=True)
class SecretSpec:
    key: str
    filename: str
    maximum_size: int


SECRET_SPECS = {
    "credentials": SecretSpec("credentials", "dataset_v2_test_credentials.json", 1024 * 1024),
    "preflight-token": SecretSpec("preflight-token", "mentorax-preflight-token.txt", 64 * 1024),
}


@dataclass(frozen=True)
class MigrationItem:
    spec: SecretSpec
    source: Path
    destination: Path
    temporary: Path
    source_signature: tuple[int, int, int, int, int]
    destination_exists: bool = False


class MigrationError(Exception):
    """Safe migration failure that contains no secret material or OS details."""

    def __init__(self, message: str, *, completed: tuple[str, ...] = (),
                 failed: str | None = None, published: bool = False,
                 cleanup_incomplete: bool = False):
        super().__init__(message)
        self.completed = completed
        self.failed = failed
        self.published = published
        self.cleanup_incomplete = cleanup_incomplete


def _load_account_tool(repository_root: Path):
    script = Path(__file__).resolve().with_name("register_dataset_v2_alumni.py")
    spec = importlib.util.spec_from_file_location("mentorax_dataset_v2_import_migration_acl", script)
    if spec is None or spec.loader is None:
        raise MigrationError("The restricted importer-storage ACL helper is unavailable.")
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


def _repo_path(repository_root: Path, *parts: str) -> Path:
    return Path(os.path.abspath(os.fspath(repository_root))).joinpath(*parts)


def _is_reparse(path: Path, metadata) -> bool:
    return path.is_symlink() or bool(
        getattr(metadata, "st_file_attributes", 0) & 0x400
    )


def _metadata_signature(metadata) -> tuple[int, int, int, int, int]:
    # Windows exposes creation-time-like st_ctime values with inconsistent
    # precision across path and descriptor metadata; identity, size, mtime,
    # and link count are stable checks on both supported platforms.
    return (int(metadata.st_dev), int(metadata.st_ino), int(metadata.st_size),
            int(metadata.st_mtime_ns), int(metadata.st_nlink))


def _signature(path: Path, *, maximum_size: int) -> tuple[int, int, int, int, int]:
    try:
        metadata = path.lstat()
    except OSError:
        raise MigrationError("A required source file could not be inspected.") from None
    if _is_reparse(path, metadata) or not stat.S_ISREG(metadata.st_mode) or metadata.st_nlink != 1:
        raise MigrationError("A source path is linked, not a regular file, or has multiple hard links.")
    if metadata.st_size < 1 or metadata.st_size > maximum_size:
        raise MigrationError("A source file is empty or exceeds its allowed size.")
    return _metadata_signature(metadata)


def _validate_shared_directory(repository_root: Path) -> Path:
    shared = _repo_path(repository_root, "local_test_data")
    try:
        metadata = shared.lstat()
    except OSError:
        raise MigrationError("The shared local test-data directory is unavailable.") from None
    if _is_reparse(shared, metadata) or not stat.S_ISDIR(metadata.st_mode):
        raise MigrationError("The shared local test-data path is not a regular directory.")
    return shared


def _selected_specs(only: str | None) -> tuple[SecretSpec, ...]:
    if only is None:
        return tuple(SECRET_SPECS.values())
    try:
        return (SECRET_SPECS[only],)
    except KeyError:
        raise MigrationError("The selected secret name is not supported.") from None


def build_plan(repository_root: Path, *, only: str | None = None,
               account_tool=None, permit_existing_destinations: bool = False
               ) -> tuple[MigrationItem, ...]:
    """Validate exact source/destination metadata without opening file contents."""
    root = Path(os.path.abspath(os.fspath(repository_root)))
    shared = _validate_shared_directory(root)
    helper = account_tool or _load_account_tool(root)
    private = _repo_path(root, "local_test_data", PRIVATE_DIRECTORY)
    try:
        helper._validate_import_private_path(private, root, directory=True)
    except helper.DatasetError:
        raise MigrationError("The importer-private destination path is unsafe.") from None

    if private.exists():
        try:
            metadata = private.lstat()
        except OSError:
            raise MigrationError("The importer-private destination directory could not be inspected.") from None
        if _is_reparse(private, metadata) or not stat.S_ISDIR(metadata.st_mode):
            raise MigrationError("The importer-private destination is not a regular directory.")
        try:
            helper._validate_import_private_children(private)
        except helper.DatasetError:
            raise MigrationError("The importer-private directory contains unsafe or unexpected entries.") from None

    plan: list[MigrationItem] = []
    for secret in _selected_specs(only):
        source = shared / secret.filename
        destination = private / secret.filename
        temporary = destination.with_name(destination.name + ".tmp")
        try:
            helper._validate_import_private_path(destination, root, directory=False)
            helper._validate_import_private_path(temporary, root, directory=False)
        except helper.DatasetError:
            raise MigrationError("A migration destination is outside the exact private-file allowlist.") from None
        source_signature = _signature(source, maximum_size=secret.maximum_size)
        destination_exists = destination.exists() or destination.is_symlink()
        temporary_exists = temporary.exists() or temporary.is_symlink()
        if temporary_exists:
            raise MigrationError("A migration temporary already exists; it requires manual review.")
        if destination_exists and not permit_existing_destinations:
            raise MigrationError("A destination already exists; it will not be overwritten.")
        plan.append(MigrationItem(secret, source, destination, temporary,
                                  source_signature, destination_exists))
    return tuple(plan)


def _stable_source_open(item: MigrationItem):
    flags = os.O_RDONLY | getattr(os, "O_BINARY", 0) | getattr(os, "O_NOFOLLOW", 0)
    try:
        descriptor = os.open(item.source, flags)
        metadata = os.fstat(descriptor)
    except OSError:
        raise MigrationError("A source file could not be opened safely.") from None
    signature = _metadata_signature(metadata)
    try:
        current_path_metadata = item.source.lstat()
    except OSError:
        os.close(descriptor)
        raise MigrationError("A source path changed while being opened.") from None
    if (_is_reparse(item.source, current_path_metadata)
            or not stat.S_ISREG(current_path_metadata.st_mode)
            or not stat.S_ISREG(metadata.st_mode) or metadata.st_nlink != 1
            or signature != item.source_signature):
        os.close(descriptor)
        raise MigrationError("A source file changed or failed metadata checks.")
    return descriptor, signature


def _verify_source_acl(item: MigrationItem, repository_root: Path, account_tool) -> None:
    """Require private source-file permissions without changing shared-directory ACLs."""
    if os.name == "nt":
        try:
            compliant = account_tool.windows_acl_is_private(item.source, directory=False)
        except Exception:
            raise MigrationError("A source-file ACL could not be safely verified.") from None
        if not compliant:
            raise MigrationError("A source file ACL is not private for the current user and SYSTEM.")
        return
    try:
        metadata = item.source.lstat()
    except OSError:
        raise MigrationError("A source-file permission check failed.") from None
    mode = stat.S_IMODE(metadata.st_mode)
    if metadata.st_uid not in {os.geteuid(), 0} or mode & 0o077 or mode & 0o600 != 0o600:
        raise MigrationError("A source file is not owner-only readable and writable.")


def _hash_file(path: Path) -> bytes:
    digest = hashlib.sha256()
    try:
        with path.open("rb") as stream:
            while True:
                block = stream.read(CHUNK_SIZE)
                if not block:
                    break
                digest.update(block)
    except OSError:
        raise MigrationError("A protected migration file could not be verified.") from None
    return digest.digest()


def _token_format_is_valid(path: Path) -> bool:
    # This is an in-memory validation only. The token is never returned or printed.
    try:
        raw = path.read_bytes()
        value = raw.decode("utf-8").strip()
    except (OSError, UnicodeError):
        return False
    return len(value) >= 43 and "\n" not in value and "\r" not in value


def _copy_one(item: MigrationItem, repository_root: Path, account_tool) -> bool:
    """Copy to an ACL-protected temp file, compare digests, and publish no-clobber."""
    if item.destination.exists() or item.destination.is_symlink() \
            or item.temporary.exists() or item.temporary.is_symlink():
        raise MigrationError("A destination appeared during migration; nothing was overwritten.")

    descriptor = None
    temporary_created = False
    temporary_published = False
    published = False
    cleanup_incomplete = False
    try:
        flags = os.O_CREAT | os.O_EXCL | os.O_WRONLY | getattr(os, "O_BINARY", 0)
        try:
            descriptor = os.open(item.temporary, flags, 0o600)
        except OSError:
            raise MigrationError("A protected temporary destination could not be created.") from None
        temporary_created = True
        os.close(descriptor)
        descriptor = None

        # The empty staging file is protected before opening the secret source.
        account_tool.restrict_import_private_acl(item.temporary, repository_root, directory=False)
        account_tool.verify_private_import_file(item.temporary, repository_root)

        source_fd, opened_signature = _stable_source_open(item)
        source_digest = hashlib.sha256()
        total = 0
        try:
            write_flags = os.O_WRONLY | getattr(os, "O_BINARY", 0) | getattr(os, "O_NOFOLLOW", 0)
            target_fd = os.open(item.temporary, write_flags)
            with os.fdopen(source_fd, "rb") as source, os.fdopen(target_fd, "wb") as target:
                source_fd = -1
                while True:
                    block = source.read(CHUNK_SIZE)
                    if not block:
                        break
                    total += len(block)
                    if total > item.spec.maximum_size:
                        raise MigrationError("A source file exceeded its allowed size while copying.")
                    source_digest.update(block)
                    target.write(block)
                target.flush()
                os.fsync(target.fileno())
                after = os.fstat(source.fileno())
                after_signature = _metadata_signature(after)
                if after_signature != opened_signature or total != item.source_signature[2]:
                    raise MigrationError("A source file changed during migration.")
        finally:
            if source_fd >= 0:
                os.close(source_fd)

        account_tool.verify_private_import_file(item.temporary, repository_root)
        if not hmac.compare_digest(source_digest.digest(), _hash_file(item.temporary)):
            raise MigrationError("A copied file did not pass integrity verification.")
        if item.spec.key == "preflight-token" and not _token_format_is_valid(item.temporary):
            raise MigrationError("The copied preflight token failed format validation.")

        # Windows rename does not overwrite an existing target; on POSIX use
        # an atomic no-clobber hard link and immediately remove the temp name.
        if os.name == "nt":
            try:
                os.rename(item.temporary, item.destination)
            except OSError:
                raise MigrationError("A destination could not be published without overwrite.") from None
            published = True
        else:
            try:
                os.link(item.temporary, item.destination, follow_symlinks=False)
            except OSError:
                raise MigrationError("A destination could not be published without overwrite.") from None
            published = True
            try:
                item.temporary.unlink()
                temporary_created = False
            except OSError:
                temporary_published = True
                raise MigrationError("The protected temporary link could not be removed.") from None

        account_tool.verify_private_import_file(item.destination, repository_root)
        if not hmac.compare_digest(source_digest.digest(), _hash_file(item.destination)):
            raise MigrationError("The published file did not pass integrity verification.")
        return True
    except MigrationError as failure:
        if temporary_created and not published and not temporary_published:
            try:
                item.temporary.unlink(missing_ok=True)
                temporary_created = False
            except OSError:
                cleanup_incomplete = True
        raise MigrationError(str(failure), published=published,
                             cleanup_incomplete=cleanup_incomplete or temporary_published) from None
    except Exception:
        if temporary_created and not published and not temporary_published:
            try:
                item.temporary.unlink(missing_ok=True)
                temporary_created = False
            except OSError:
                cleanup_incomplete = True
        raise MigrationError("A secret migration step failed; inspect status without displaying file contents.",
                             published=published,
                             cleanup_incomplete=cleanup_incomplete or temporary_published) from None
    finally:
        if descriptor is not None:
            try:
                os.close(descriptor)
            except OSError:
                pass


def migrate(repository_root: Path, *, only: str | None,
            confirmed: bool, account_tool=None,
            output: Callable[[str], None] = print) -> tuple[str, ...]:
    if confirmed is not True:
        raise MigrationError("Interactive migration confirmation was not accepted.")
    helper = account_tool or _load_account_tool(repository_root)
    plan = build_plan(repository_root, only=only, account_tool=helper)
    try:
        for item in plan:
            _verify_source_acl(item, repository_root, helper)
        helper.prepare_import_private_storage(repository_root)
        # Validate existing private files after directory ACL setup. The helper
        # never repairs these files; it only verifies their exact ACLs.
        private = _repo_path(repository_root, "local_test_data", PRIVATE_DIRECTORY)
        for name in (helper.CREDENTIALS_FILE, helper.IMPORT_PREFLIGHT_TOKEN_FILE,
                     "dataset_v2_contribution_import_state.json"):
            path = private / name
            if path.exists():
                helper.verify_private_import_file(path, repository_root)
        for item in plan:
            if item.destination.exists() or item.temporary.exists():
                raise MigrationError("A destination exists after private storage setup; no overwrite was attempted.")
    except MigrationError:
        raise
    except Exception:
        raise MigrationError("Importer-private storage could not be prepared and verified.") from None

    completed: list[str] = []
    for item in plan:
        try:
            _copy_one(item, repository_root, helper)
            completed.append(item.spec.filename)
            output(f"Migrated and digest-verified: {item.spec.filename}")
        except Exception as failure:
            published = isinstance(failure, MigrationError) and failure.published
            cleanup_incomplete = isinstance(failure, MigrationError) and failure.cleanup_incomplete
            raise MigrationError(
                "Migration stopped; source files were retained and no destination was overwritten.",
                completed=tuple(completed), failed=item.spec.filename,
                published=published, cleanup_incomplete=cleanup_incomplete,
            ) from None
    return tuple(completed)


def _print_plan(plan: tuple[MigrationItem, ...], output: Callable[[str], None]) -> None:
    output("Dataset V2 importer secret migration dry run (metadata only)")
    for item in plan:
        state = "already exists; never overwritten" if item.destination_exists else "would be copied"
        output(f"{item.spec.filename}: {state}")
        output(f"Destination: local_test_data\\{PRIVATE_DIRECTORY}\\{item.spec.filename}")


def run(argv: list[str] | None = None, *, input_fn: Callable[[str], str] = input,
        output: Callable[[str], None] = print, stdin_isatty: bool | None = None,
        repository_root: Path | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument("--dry-run", action="store_true", help="validate paths/metadata only (default)")
    mode.add_argument("--migrate", action="store_true", help="copy secrets after interactive confirmation")
    parser.add_argument("--only", choices=tuple(SECRET_SPECS), help="migrate one item for safe partial recovery")
    parser.add_argument("--confirm-migration", action="store_true",
                        help="required explicit opt-in in addition to interactive confirmation")
    args = parser.parse_args(argv)
    root = (Path(repository_root).resolve() if repository_root is not None
            else Path(__file__).resolve().parents[1])
    try:
        plan = build_plan(root, only=args.only,
                          permit_existing_destinations=not args.migrate)
        if not args.migrate:
            _print_plan(plan, output)
            output("No secret contents were read; no directories, files, or ACLs were changed.")
            return 0
        if not args.confirm_migration:
            output("Refusing migration: --confirm-migration is required.")
            return 2
        interactive = sys.stdin.isatty() if stdin_isatty is None else stdin_isatty
        if not interactive:
            output("Refusing migration: an interactive console confirmation is required.")
            return 2
        output("Sources remain in place. This command never deletes or overwrites them.")
        phrase = input_fn(f"Type exactly '{CONFIRMATION_TEXT}' to continue: ")
        if phrase != CONFIRMATION_TEXT:
            output("Migration cancelled; no private storage was initialized.")
            return 2
        completed = migrate(root, only=args.only, confirmed=True, output=output)
        output(f"Migration complete: {len(completed)} file(s) copied and digest-verified; sources retained.")
        return 0
    except MigrationError as failure:
        if failure.completed:
            output("Completed before failure: " + ", ".join(failure.completed))
        if failure.failed:
            output(f"Stopped at: {failure.failed}")
        if failure.published:
            output("The destination may exist and was not removed; verify it before any retry.")
        if failure.cleanup_incomplete:
            output("A protected temporary file may remain; inspect its metadata before retrying.")
        output(f"Migration stopped: {failure}")
        output("Sources were not deleted. For a clean partial retry, use --only with the remaining item.")
        return 3
    except Exception:
        output("Migration stopped safely due to an unexpected error; no secret details are available.")
        return 3


if __name__ == "__main__":
    raise SystemExit(run())
