#!/usr/bin/env python3
"""Dry-run or guarded local-only import of Dataset V2 alumni contributions.

Dry-run is the default and is fully offline. Execution targets one fixed loopback
API and requires both --execute and --confirm-local-test-contribution-import.
Passwords and bearer tokens are held only in memory and are never reported or
written to the import state file.
"""

from __future__ import annotations

import argparse
import contextlib
import errno
import hashlib
import http.client
import importlib.util
import ipaddress
import json
import os
import re
import shutil
import socket
import stat
import subprocess
import sys
import uuid
from collections import Counter
from dataclasses import dataclass
from datetime import datetime, timezone
from pathlib import Path
from typing import Callable
from urllib.parse import quote, urlsplit


EXPECTED_ACCOUNT_COUNT = 50
EXPECTED_COUNT = EXPECTED_ACCOUNT_COUNT
EXPECTED_CONTRIBUTION_COUNT = 200
CONTRIBUTIONS_PER_OWNER = 4
EXPECTED_DATASET_VERSION = "2.0.0"
EXPECTED_CONTRIBUTION_FINGERPRINT = "059e09a301edf5fcf564cfff676c7cdee5974dc3502f62e448afc54961b9a06d"
EXPECTED_ACCOUNT_FINGERPRINT = "cbf96aa9649c823c7c11db2c5512f47420ec50199cf5dbb97a5bf0d62832afdd"
EXPECTED_API_URL = "http://127.0.0.1:18080"
EXPECTED_API_HOST = "127.0.0.1"
EXPECTED_API_PORT = 18080
EXPECTED_DB_HOST = "127.0.0.1"
EXPECTED_DB_PORT = 3309
EXPECTED_DB_SCHEMA = "mentorax_test"
EXPECTED_FLYWAY_VERSION = "27"
EXPECTED_SYNTHETIC_DOMAIN = "example.com"
STATE_FILENAME = "dataset_v2_contribution_import_state.json"
CREDENTIALS_FILENAME = "dataset_v2_test_credentials.json"
PRIVATE_DIRECTORY = "dataset_v2_import_private"
PREFLIGHT_TOKEN_FILENAME = "mentorax-preflight-token.txt"
IMPORT_LOCK_FILENAME = ".dataset_v2_contribution_import.lock"
MAX_HTTP_BODY = 2 * 1024 * 1024
MAX_ENTRIES_PER_REQUEST = 300
REQUEST_FIELDS = {
    "category", "title", "narrative", "companyName", "jobRole", "experienceYear", "entries",
}
REQUIRED_REQUEST_FIELDS = {
    "category", "title", "narrative", "companyName", "jobRole", "experienceYear", "entries",
}
ENTRY_FIELDS = {
    "type", "position", "parentPosition", "value", "detail", "url", "fromRole", "toRole", "year",
}
CATEGORIES = {
    "INTERVIEW_EXPERIENCE", "PREPARATION_STRATEGY", "PROJECT_EXPERIENCE",
    "CAREER_JOURNEY", "PROFESSIONAL_ADVICE", "MENTORSHIP_GUIDANCE",
}
ENTRY_LIMITS = {
    "TECHNOLOGY": 20,
    "INTERVIEW_ROUND": 8,
    "INTERVIEW_TOPIC": 40,
    "INTERVIEW_QUESTION": 40,
    "RESOURCE": 10,
    "CHALLENGE": 10,
    "LESSON": 10,
    "ROLE_TRANSITION": 10,
}
GENERATED_PASSWORD = re.compile(r"^[A-Za-z0-9_-]{43}$")
HEX_SHA256 = re.compile(r"^[0-9a-f]{64}$")
STATE_FIELDS = {
    "sourceContributionId", "syntheticAlumniId", "payloadSha256", "generatedContributionId",
    "importedAt", "outcome", "apiVerificationStatus",
}


class ImporterError(Exception):
    """Safe-to-display, credential-free importer error."""


class AclInspectionError(ImporterError):
    """Protected-storage ACL metadata could not be inspected."""


class ImportLockBusy(ImporterError):
    """Another contribution importer currently owns the execution lock."""


class ImportLockError(ImporterError):
    """The protected cross-process import lock could not be used safely."""


class ImportExecutionLock:
    """Kernel-managed, nonblocking byte-range lock; the lock file is never stale-deleted."""

    def __init__(self, path: Path):
        self.path = path
        self._file = None
        self._locked = False

    def acquire(self):
        flags = os.O_RDWR | getattr(os, "O_BINARY", 0) | getattr(os, "O_NOFOLLOW", 0)
        lock_attempted = False
        try:
            descriptor = os.open(self.path, flags)
            self._file = os.fdopen(descriptor, "r+b", buffering=0)
            metadata = os.fstat(self._file.fileno())
            if (not stat.S_ISREG(metadata.st_mode) or metadata.st_nlink != 1
                    or metadata.st_size != 1
                    or getattr(metadata, "st_file_attributes", 0) & 0x400):
                self._close_after_failed_acquire()
                raise ImportLockError("The protected contribution-import lock file is unsafe.")
            self._file.seek(0)
            lock_attempted = True
            if os.name == "nt":
                import msvcrt
                msvcrt.locking(self._file.fileno(), msvcrt.LK_NBLCK, 1)
            else:
                import fcntl
                fcntl.flock(self._file.fileno(), fcntl.LOCK_EX | fcntl.LOCK_NB)
            self._locked = True
            return self
        except OSError as failure:
            self._close_after_failed_acquire()
            if lock_attempted and (
                    isinstance(failure, BlockingIOError)
                    or failure.errno in {errno.EACCES, errno.EAGAIN, errno.EDEADLK}
                    or getattr(failure, "winerror", None) == 33):
                raise ImportLockBusy(
                    "Another Dataset V2 contribution importer is active; no request or state write was made."
                ) from None
            raise ImportLockError("The protected contribution-import lock could not be acquired safely.") from None
        except BaseException:
            self._close_after_failed_acquire()
            raise

    def _close_after_failed_acquire(self) -> None:
        if self._file is not None:
            try:
                self._file.close()
            finally:
                self._file = None

    def release(self) -> None:
        handle = self._file
        if handle is None:
            return
        try:
            if self._locked:
                handle.seek(0)
                if os.name == "nt":
                    import msvcrt
                    msvcrt.locking(handle.fileno(), msvcrt.LK_UNLCK, 1)
                else:
                    import fcntl
                    fcntl.flock(handle.fileno(), fcntl.LOCK_UN)
        except OSError:
            # Closing the OS handle still releases its kernel lock.
            pass
        finally:
            self._locked = False
            self._file = None
            handle.close()

    def __enter__(self):
        return self.acquire()

    def __exit__(self, exception_type, exception, traceback):
        self.release()
        return False


@dataclass(frozen=True)
class ContributionRecord:
    index: int
    source_id: str
    alumni_id: str
    email: str
    request: dict
    payload_sha256: str


@dataclass(frozen=True)
class ValidatedDataset:
    dataset_version: str
    fingerprint: str
    account_fingerprint: str
    records: tuple[ContributionRecord, ...]
    account_records: tuple[dict, ...]


@dataclass(frozen=True)
class ApiResponse:
    status: int
    body: bytes


def _load_account_tool(repository_root: Path):
    # This helper module ships beside the importer; the data root may be a temp
    # fixture in tests and must not be treated as code-discovery authority.
    script = Path(__file__).resolve().with_name("register_dataset_v2_alumni.py")
    spec = importlib.util.spec_from_file_location("mentorax_dataset_v2_account_tool", script)
    if spec is None or spec.loader is None:
        raise ImporterError("Existing Dataset V2 account validator is unavailable.")
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


def private_storage_directory(repository_root: Path) -> Path:
    return repository_root / "local_test_data" / PRIVATE_DIRECTORY


def canonical_json(value: object) -> bytes:
    return json.dumps(value, ensure_ascii=False, sort_keys=True, separators=(",", ":")).encode("utf-8")


def sha256_json(value: object) -> str:
    return hashlib.sha256(canonical_json(value)).hexdigest()


def contribution_fingerprint(document: dict) -> str:
    return sha256_json(document)


def is_exact_local_target(api_url: str) -> bool:
    try:
        parsed = urlsplit(api_url)
        return (
            api_url == EXPECTED_API_URL
            and parsed.scheme == "http"
            and parsed.hostname == EXPECTED_API_HOST
            and parsed.port == EXPECTED_API_PORT
            and parsed.username is None
            and parsed.password is None
            and parsed.path == ""
            and not parsed.query
            and not parsed.fragment
        )
    except ValueError:
        return False


def _require_string(value: object, *, nonblank: bool = False) -> bool:
    return isinstance(value, str) and (not nonblank or bool(value.strip()))


def validate_documents(
    contribution_document: object,
    account_records: object,
    *,
    expected_contribution_fingerprint: str = EXPECTED_CONTRIBUTION_FINGERPRINT,
    expected_account_fingerprint: str = EXPECTED_ACCOUNT_FINGERPRINT,
    account_tool=None,
) -> ValidatedDataset:
    """Validate identity pins, payload allowlists and the DTO/service constraints."""
    if not isinstance(contribution_document, dict):
        raise ImporterError("Contribution dataset must be a JSON object.")
    if set(contribution_document) != {"dataset_version", "schema_source", "synthetic", "contributions"}:
        raise ImporterError("Contribution dataset has missing or unsupported top-level fields.")
    if contribution_document.get("dataset_version") != EXPECTED_DATASET_VERSION:
        raise ImporterError("Contribution dataset version is not the audited Dataset V2 version.")
    if contribution_document.get("synthetic") is not True:
        raise ImporterError("Contribution dataset is not marked synthetic.")
    if contribution_fingerprint(contribution_document) != expected_contribution_fingerprint:
        raise ImporterError("Contribution source fingerprint does not match the audited source.")
    if not isinstance(account_records, list) or len(account_records) != EXPECTED_ACCOUNT_COUNT:
        raise ImporterError("Account source must contain exactly 50 validated alumni identities.")
    if account_tool is None:
        raise ImporterError("Account source validator is unavailable.")
    try:
        account_fingerprint = account_tool.dataset_fingerprint(account_records)
    except (KeyError, TypeError, ValueError, account_tool.DatasetError):
        raise ImporterError("Account identity source is incomplete or invalid.") from None
    if account_fingerprint != expected_account_fingerprint:
        raise ImporterError("Account identity fingerprint does not match the audited source.")

    by_synthetic_id: dict[str, dict] = {}
    account_emails: set[str] = set()
    for account in account_records:
        if not isinstance(account, dict):
            raise ImporterError("Account identity source contains an invalid record.")
        synthetic_id = account.get("synthetic_id")
        email = account.get("email")
        if not _require_string(synthetic_id, nonblank=True) or not _require_string(email, nonblank=True):
            raise ImporterError("Account identity source is missing a synthetic ID or email.")
        signup = account.get("signup_request")
        signup_email = signup.get("email") if isinstance(signup, dict) else None
        if (account.get("is_synthetic") is not True or account.get("role") != "ALUMNI"
                or not isinstance(signup, dict) or signup.get("role") != "ALUMNI"
                or not _require_string(signup_email)
                or signup_email.strip().casefold() != email.strip().casefold()):
            raise ImporterError("Account source contains a non-synthetic or inconsistent alumni identity.")
        normalized_email = email.strip().casefold()
        if synthetic_id in by_synthetic_id or normalized_email in account_emails:
            raise ImporterError("Account source contains duplicate alumni mappings.")
        by_synthetic_id[synthetic_id] = account
        account_emails.add(normalized_email)
    if len(by_synthetic_id) != EXPECTED_ACCOUNT_COUNT or len(account_emails) != EXPECTED_ACCOUNT_COUNT:
        raise ImporterError("Account source must contain 50 unique synthetic alumni mappings.")

    rows = contribution_document.get("contributions")
    if not isinstance(rows, list) or len(rows) != EXPECTED_CONTRIBUTION_COUNT:
        raise ImporterError("Contribution dataset must contain exactly 200 records.")
    source_ids: set[str] = set()
    mapped_alumni: set[str] = set()
    mapped_emails: set[str] = set()
    owner_email_by_id: dict[str, str] = {}
    email_owner_by_key: dict[str, str] = {}
    owner_counts: Counter[str] = Counter()
    owner_profiles: dict[str, tuple[str, str, int]] = {}
    records: list[ContributionRecord] = []
    for index, row in enumerate(rows, 1):
        label = f"Contribution record {index:02d}"
        if not isinstance(row, dict) or set(row) != {
                "synthetic_contribution_id", "synthetic_alumni_id", "is_synthetic",
                "intended_lifecycle", "student_visibility_consent", "ai_retrieval_consent",
                "dataset_note", "request"}:
            raise ImporterError(f"{label} has missing or unsupported metadata fields.")
        source_id = row.get("synthetic_contribution_id")
        alumni_id = row.get("synthetic_alumni_id")
        if not _require_string(source_id, nonblank=True) or not _require_string(alumni_id, nonblank=True):
            raise ImporterError(f"{label} is missing its source identity.")
        if source_id in source_ids:
            raise ImporterError("Contribution dataset contains duplicate source IDs.")
        source_ids.add(source_id)
        mapped_alumni.add(alumni_id)
        owner_counts[alumni_id] += 1
        if owner_counts[alumni_id] > CONTRIBUTIONS_PER_OWNER:
            raise ImporterError("An alumni identity has more than four contribution records.")
        account = by_synthetic_id.get(alumni_id)
        if account is None:
            raise ImporterError(f"{label} does not map to the audited account identity source.")
        email = account["email"].strip()
        email_key = email.casefold()
        if (alumni_id in owner_email_by_id and owner_email_by_id[alumni_id] != email_key
                or email_key in email_owner_by_key and email_owner_by_key[email_key] != alumni_id):
            raise ImporterError("Contribution dataset contains inconsistent owner/email mappings.")
        owner_email_by_id[alumni_id] = email_key
        email_owner_by_key[email_key] = alumni_id
        mapped_emails.add(email_key)
        if row.get("is_synthetic") is not True:
            raise ImporterError(f"{label} is not marked synthetic.")
        if (row.get("intended_lifecycle")
                != ["create unpublished draft only; never publish during import"]
                or row.get("student_visibility_consent") is not False
                or row.get("ai_retrieval_consent") is not False):
            raise ImporterError(f"{label} does not preserve draft-only, no-consent metadata.")
        note = row.get("dataset_note")
        if (not _require_string(note, nonblank=True)
                or "synthetic testing data" not in note.casefold()
                or "not a verified" not in note.casefold()):
            raise ImporterError(f"{label} is missing the synthetic-data disclaimer.")

        request = row.get("request")
        if not isinstance(request, dict):
            raise ImporterError(f"{label} request must be an object.")
        if set(request) - REQUEST_FIELDS:
            raise ImporterError(f"{label} request contains unsupported fields.")
        if REQUIRED_REQUEST_FIELDS - set(request):
            raise ImporterError(f"{label} request is missing required fields.")
        if not isinstance(request.get("category"), str) or request["category"] not in CATEGORIES:
            raise ImporterError(f"{label} uses an unsupported contribution category.")
        if not _require_string(request.get("title"), nonblank=True) or len(request["title"]) > 160:
            raise ImporterError(f"{label} title is blank or exceeds the API limit.")
        if not _require_string(request.get("narrative"), nonblank=True) or len(request["narrative"]) > 6000:
            raise ImporterError(f"{label} narrative is blank or exceeds the API limit.")
        for field, maximum in (("companyName", 150), ("jobRole", 150)):
            value = request.get(field)
            if not _require_string(value, nonblank=True) or len(value) > maximum:
                raise ImporterError(f"{label} {field} is invalid or exceeds the API limit.")
        experience_year = request.get("experienceYear")
        if type(experience_year) is not int or not 1950 <= experience_year <= 2100:
            raise ImporterError(f"{label} experienceYear is outside the API range.")
        profile = (request["companyName"].strip(), request["jobRole"].strip(), experience_year)
        if alumni_id in owner_profiles and owner_profiles[alumni_id] != profile:
            raise ImporterError(f"{label} changes its owner's synthetic company or role profile.")
        owner_profiles[alumni_id] = profile

        entries = request.get("entries")
        if not isinstance(entries, list) or len(entries) > MAX_ENTRIES_PER_REQUEST:
            raise ImporterError(f"{label} entries must be an array within the API limit.")
        counts: Counter[str] = Counter()
        positions: set[tuple[str, int]] = set()
        entry_positions: set[int] = set()
        for entry_index, entry in enumerate(entries, 1):
            if not isinstance(entry, dict) or set(entry) - ENTRY_FIELDS:
                raise ImporterError(f"{label} entry {entry_index} has unsupported fields.")
            entry_type = entry.get("type")
            position = entry.get("position")
            if (not isinstance(entry_type, str) or entry_type not in ENTRY_LIMITS
                    or type(position) is not int or not 0 <= position <= 100):
                raise ImporterError(f"{label} entry {entry_index} has an unsupported type or position.")
            counts[entry_type] += 1
            if (entry_type, position) in positions:
                raise ImporterError(f"{label} has duplicate entry type/position pairs.")
            positions.add((entry_type, position))
            entry_positions.add(position)
            parent = entry.get("parentPosition")
            if parent is not None and (type(parent) is not int or not 0 <= parent <= 100):
                raise ImporterError(f"{label} entry {entry_index} parent position is outside the API range.")
            if parent is not None and parent not in entry_positions | {
                    e.get("position") for e in entries if isinstance(e, dict)}:
                raise ImporterError(f"{label} entry {entry_index} references an absent parent position.")
            for field, maximum in (("value", 1000), ("detail", 2000), ("url", 500),
                                   ("fromRole", 150), ("toRole", 150)):
                value = entry.get(field)
                if value is not None and (not isinstance(value, str) or len(value) > maximum):
                    raise ImporterError(f"{label} entry {entry_index} {field} exceeds the API limit.")
            year = entry.get("year")
            if year is not None and (type(year) is not int or not 1950 <= year <= 2100):
                raise ImporterError(f"{label} entry {entry_index} year is outside the API range.")
            url = entry.get("url")
            if isinstance(url, str) and url.strip() and not re.fullmatch(r"https://[^\s]+", url, re.IGNORECASE):
                raise ImporterError(f"{label} entry {entry_index} URL must use HTTPS.")
            if entry.get("value") is None and entry.get("fromRole") is None and entry.get("toRole") is None:
                raise ImporterError(f"{label} entry {entry_index} has no value or role transition.")
        if any(count > ENTRY_LIMITS[entry_type] for entry_type, count in counts.items()):
            raise ImporterError(f"{label} exceeds a per-type entry limit.")
        records.append(ContributionRecord(
            index=index,
            source_id=source_id,
            alumni_id=alumni_id,
            email=email,
            request=request,
            payload_sha256=sha256_json(request),
        ))

    if (len(source_ids) != EXPECTED_CONTRIBUTION_COUNT
            or len(mapped_alumni) != EXPECTED_ACCOUNT_COUNT
            or len(mapped_emails) != EXPECTED_ACCOUNT_COUNT
            or set(owner_counts) != set(by_synthetic_id)
            or any(owner_counts[owner_id] != CONTRIBUTIONS_PER_OWNER for owner_id in by_synthetic_id)):
        raise ImporterError("Contribution source must map four records to each of the 50 account identities.")
    if mapped_alumni != set(by_synthetic_id):
        raise ImporterError("Contribution records do not cover all audited account identities.")
    return ValidatedDataset(
        dataset_version=contribution_document["dataset_version"],
        fingerprint=contribution_fingerprint(contribution_document),
        account_fingerprint=account_fingerprint,
        records=tuple(records),
        account_records=tuple(account_records),
    )


def load_dataset_files(contribution_path: Path, account_path: Path, repository_root: Path) -> ValidatedDataset:
    try:
        contribution_document = json.loads(contribution_path.read_text(encoding="utf-8"))
        account_tool = _load_account_tool(repository_root)
        account_records, problems, unsupported, duplicates = account_tool.load_and_validate(account_path)
        if problems or unsupported or duplicates:
            raise ImporterError("Account identity source failed its existing validator.")
        account_fingerprint = account_tool.dataset_fingerprint(account_records)
        if account_fingerprint != EXPECTED_ACCOUNT_FINGERPRINT:
            raise ImporterError("Account identity fingerprint does not match the audited source.")
        return validate_documents(
            contribution_document,
            account_records,
            expected_contribution_fingerprint=EXPECTED_CONTRIBUTION_FINGERPRINT,
            expected_account_fingerprint=EXPECTED_ACCOUNT_FINGERPRINT,
            account_tool=account_tool,
        )
    except ImporterError:
        raise
    except (OSError, UnicodeError, json.JSONDecodeError):
        raise ImporterError("Dataset files could not be safely read and validated.") from None


def _git_ignored(path: Path, repository_root: Path) -> bool:
    try:
        relative = path.resolve().relative_to(repository_root.resolve()).as_posix()
    except (OSError, ValueError):
        return False
    try:
        result = subprocess.run(
            ["git", "check-ignore", "--quiet", "--", relative],
            cwd=repository_root,
            stdout=subprocess.DEVNULL,
            stderr=subprocess.DEVNULL,
            check=False,
            shell=False,
        )
    except OSError:
        return False
    return result.returncode == 0


def _file_is_private(path: Path, repository_root: Path, *, directory: bool = False) -> bool:
    if not path.exists() or path.is_symlink():
        return False
    try:
        metadata = path.lstat()
    except OSError:
        raise AclInspectionError("Protected-storage metadata inspection failed.") from None
    if getattr(metadata, "st_file_attributes", 0) & 0x400:
        return False
    if os.name == "nt":
        account_tool = _load_account_tool(repository_root)
        try:
            return account_tool.windows_import_private_acl_is_private(
                path, repository_root, directory=directory,
            )
        except account_tool.AclInspectionError:
            raise AclInspectionError("Importer-private ACL inspection failed.") from None
    try:
        mode = stat.S_IMODE(metadata.st_mode)
        owned = metadata.st_uid in {os.geteuid(), 0}
    except OSError:
        raise AclInspectionError("Protected-storage metadata inspection failed.") from None
    allowed = 0o700 if directory else 0o600
    return owned and mode & 0o077 == 0 and mode & allowed == allowed


def verify_local_storage(path: Path, repository_root: Path, *, must_exist: bool,
                         check_directory: bool = False) -> bool:
    directory = path.parent
    account_tool = _load_account_tool(repository_root)
    try:
        account_tool._validate_import_private_path(path, repository_root, directory=False)
    except account_tool.DatasetError:
        return False
    if not directory.exists():
        return not must_exist and not check_directory
    if directory.is_symlink() or not directory.is_dir():
        return False
    if not _git_ignored(path, repository_root):
        return False
    if path.is_symlink():
        return False
    if check_directory:
        try:
            account_tool.verify_import_private_directory(repository_root)
        except account_tool.AclInspectionError:
            raise AclInspectionError("Importer-private directory ACL inspection failed.") from None
        except account_tool.DatasetError:
            return False
    if not path.exists():
        return not must_exist
    try:
        file_metadata = path.lstat()
        regular_file = (
            path.is_file() and file_metadata.st_nlink == 1
            and not (getattr(file_metadata, "st_file_attributes", 0) & 0x400)
        )
    except OSError:
        raise AclInspectionError("Protected-storage metadata inspection failed.") from None
    return regular_file and _file_is_private(path, repository_root)


def empty_state(dataset: ValidatedDataset) -> dict:
    return {
        "schemaVersion": 1,
        "datasetVersion": dataset.dataset_version,
        "datasetFingerprint": dataset.fingerprint,
        "accountFingerprint": dataset.account_fingerprint,
        "records": [],
    }


def validate_state_document(state: object, dataset: ValidatedDataset) -> dict:
    if not isinstance(state, dict) or set(state) != {
            "schemaVersion", "datasetVersion", "datasetFingerprint", "accountFingerprint", "records"}:
        raise ImporterError("Import state is malformed or contains unsupported fields.")
    if (state.get("schemaVersion") != 1 or state.get("datasetVersion") != dataset.dataset_version
            or state.get("datasetFingerprint") != dataset.fingerprint
            or state.get("accountFingerprint") != dataset.account_fingerprint):
        raise ImporterError("Import state is stale or belongs to a different dataset.")
    rows = state.get("records")
    if not isinstance(rows, list):
        raise ImporterError("Import state records are malformed.")
    known = {record.source_id: record for record in dataset.records}
    source_ids: set[str] = set()
    alumni_ids: set[str] = set()
    owner_source_counts: Counter[str] = Counter()
    generated_ids: set[int] = set()
    for row in rows:
        if not isinstance(row, dict) or set(row) != STATE_FIELDS:
            raise ImporterError("Import state contains a malformed mapping.")
        source_id = row.get("sourceContributionId")
        if not isinstance(source_id, str):
            raise ImporterError("Import state contains an invalid source identity.")
        record = known.get(source_id)
        generated_id = row.get("generatedContributionId")
        if record is None or source_id in source_ids:
            raise ImporterError("Import state contains an unknown or duplicate source identity.")
        if (row.get("syntheticAlumniId") != record.alumni_id
                or row.get("payloadSha256") != record.payload_sha256
                or not HEX_SHA256.fullmatch(str(row.get("payloadSha256", "")))):
            raise ImporterError("Import state does not match the current source payload.")
        unresolved = row.get("outcome") == "UNRESOLVED"
        if (unresolved and generated_id is not None and (type(generated_id) is not int or generated_id < 1)) \
                or (not unresolved and (type(generated_id) is not int or generated_id < 1)) \
                or (generated_id is not None and generated_id in generated_ids):
            raise ImporterError("Import state contains an invalid or duplicate generated ID.")
        if not isinstance(row.get("outcome"), str) or row["outcome"] not in {
                "CONFIRMED", "RECONCILED_EXISTING", "UNRESOLVED"}:
            raise ImporterError("Import state contains an unsupported outcome.")
        if not isinstance(row.get("apiVerificationStatus"), str) or row["apiVerificationStatus"] not in {
                "VERIFIED", "UNRESOLVED"}:
            raise ImporterError("Import state contains an unsupported API verification status.")
        if (row["outcome"] == "UNRESOLVED") != (row["apiVerificationStatus"] == "UNRESOLVED"):
            raise ImporterError("Import state contains inconsistent verification status.")
        try:
            datetime.fromisoformat(row["importedAt"].replace("Z", "+00:00"))
        except (AttributeError, TypeError, ValueError):
            raise ImporterError("Import state contains an invalid timestamp.") from None
        source_ids.add(source_id)
        alumni_ids.add(record.alumni_id)
        owner_source_counts[record.alumni_id] += 1
        if owner_source_counts[record.alumni_id] > CONTRIBUTIONS_PER_OWNER:
            raise ImporterError("Import state contains more than four records for one alumni identity.")
        if generated_id is not None:
            generated_ids.add(generated_id)
    return state


def load_state(state_path: Path, repository_root: Path, dataset: ValidatedDataset, *,
               require_private_directory: bool = False) -> tuple[dict, bool]:
    try:
        safe = verify_local_storage(
            state_path, repository_root, must_exist=False,
            check_directory=require_private_directory,
        )
    except AclInspectionError:
        raise
    if not safe:
        raise ImporterError("Import state path or ACL failed protected-storage verification.")
    if not state_path.exists():
        return empty_state(dataset), False
    try:
        if state_path.stat().st_size > 1024 * 1024:
            raise ImporterError("Import state exceeds its safe size limit.")
        value = json.loads(state_path.read_text(encoding="utf-8"))
    except ImporterError:
        raise
    except (OSError, UnicodeError, json.JSONDecodeError):
        raise ImporterError("Import state could not be safely read.") from None
    return validate_state_document(value, dataset), True


def state_index(state: dict) -> dict[str, dict]:
    return {row["sourceContributionId"]: row for row in state["records"]}


def state_entry(record: ContributionRecord, contribution_id: int, outcome: str) -> dict:
    return {
        "sourceContributionId": record.source_id,
        "syntheticAlumniId": record.alumni_id,
        "payloadSha256": record.payload_sha256,
        "generatedContributionId": contribution_id,
        "importedAt": datetime.now(timezone.utc).isoformat().replace("+00:00", "Z"),
        "outcome": outcome,
        "apiVerificationStatus": "VERIFIED",
    }


def unresolved_state_entry(record: ContributionRecord, generated_id: int | None = None) -> dict:
    return {
        "sourceContributionId": record.source_id,
        "syntheticAlumniId": record.alumni_id,
        "payloadSha256": record.payload_sha256,
        "generatedContributionId": generated_id,
        "importedAt": datetime.now(timezone.utc).isoformat().replace("+00:00", "Z"),
        "outcome": "UNRESOLVED",
        "apiVerificationStatus": "UNRESOLVED",
    }


def _restrict_state_storage(path: Path, repository_root: Path) -> None:
    if path.name != STATE_FILENAME or path.parent.name != PRIVATE_DIRECTORY:
        raise ImporterError("Import state path is outside isolated importer storage.")
    if not _git_ignored(path, repository_root):
        raise ImporterError("Import state path is not Git-ignored.")
    account_tool = _load_account_tool(repository_root)
    try:
        account_tool.restrict_import_private_acl(path.parent, repository_root, directory=True)
        account_tool.verify_import_private_directory(repository_root)
    except account_tool.AclInspectionError:
        raise AclInspectionError("Importer-private directory ACL inspection or repair failed.") from None
    except account_tool.DatasetError:
        raise ImporterError("Importer-private directory ACL policy could not be established.") from None


def _atomic_write_json(path: Path, repository_root: Path, payload: bytes, *,
                       allow_existing: bool = False) -> None:
    temporary = path.with_name(path.name + ".tmp")
    if ((not allow_existing and (path.exists() or path.is_symlink()))
            or temporary.exists() or temporary.is_symlink()):
        raise ImporterError("State-write target already exists unexpectedly; manual review is required.")
    installed = False
    try:
        flags = os.O_CREAT | os.O_EXCL | os.O_WRONLY
        descriptor = os.open(temporary, flags, 0o600)
        os.close(descriptor)
        if os.name == "nt":
            account_tool = _load_account_tool(repository_root)
            try:
                account_tool.restrict_import_private_acl(temporary, repository_root, directory=False)
            except account_tool.AclInspectionError:
                raise AclInspectionError("Temporary state-file ACL inspection or repair failed.") from None
            except account_tool.DatasetError:
                raise ImporterError("Temporary state-file ACL policy could not be established.") from None
        else:
            os.chmod(temporary, 0o600)
        if not _file_is_private(temporary, repository_root):
            raise ImporterError("Temporary state-file ACL failed protected-storage verification.")
        with temporary.open("wb") as target:
            target.write(payload)
            target.flush()
            os.fsync(target.fileno())
        os.replace(temporary, path)
        installed = True
        if not verify_local_storage(path, repository_root, must_exist=True):
            raise ImporterError("Atomic state file failed protected-storage verification.")
        if path.read_bytes() != payload:
            raise ImporterError("Atomic state file content verification failed.")
    except ImporterError:
        cleanup_failed = False
        try:
            temporary.unlink(missing_ok=True)
        except OSError:
            cleanup_failed = True
        if installed and not allow_existing:
            try:
                path.unlink(missing_ok=True)
            except OSError:
                cleanup_failed = True
        if cleanup_failed:
            raise ImporterError("Failed state-write artifacts could not be cleaned safely.") from None
        raise
    except OSError:
        cleanup_failed = False
        try:
            temporary.unlink(missing_ok=True)
        except OSError:
            cleanup_failed = True
        if installed and not allow_existing:
            try:
                path.unlink(missing_ok=True)
            except OSError:
                cleanup_failed = True
        if cleanup_failed:
            raise ImporterError("Failed state-write artifacts could not be cleaned safely.") from None
        raise ImporterError("Import state could not be written securely.") from None
    except Exception:
        cleanup_failed = False
        try:
            temporary.unlink(missing_ok=True)
        except OSError:
            cleanup_failed = True
        if installed and not allow_existing:
            try:
                path.unlink(missing_ok=True)
            except OSError:
                cleanup_failed = True
        if cleanup_failed:
            raise ImporterError("Failed state-write artifacts could not be cleaned safely.") from None
        raise ImporterError("Import state could not be written securely.") from None


def _preflight_atomic_state_storage(path: Path, repository_root: Path,
                                    dataset: ValidatedDataset, state: dict) -> None:
    probe = path.with_name(f".{path.name}.probe-{uuid.uuid4().hex}")
    payload = json.dumps(
        state, ensure_ascii=False, sort_keys=True, separators=(",", ":")
    ).encode("utf-8")
    validate_state_document(state, dataset)
    try:
        _atomic_write_json(probe, repository_root, payload)
    except AclInspectionError:
        raise ImporterError(
            "State ACL inspection failed during persistence preflight; no API request was made."
        ) from None
    except Exception:
        raise ImporterError("Protected atomic state-write preflight failed; no API request was made.") from None
    try:
        if not verify_local_storage(probe, repository_root, must_exist=True, check_directory=True):
            raise ImporterError("State-write preflight did not verify the protected file and directory.")
        written_state = json.loads(probe.read_bytes())
        validate_state_document(written_state, dataset)
        if written_state != state:
            raise ImporterError("State-write preflight did not preserve the validated mapping.")
    finally:
        try:
            probe.unlink()
        except OSError:
            raise ImporterError("State-write preflight cleanup failed; no API request was made.") from None


def prepare_state_storage(state_path: Path, repository_root: Path,
                          dataset: ValidatedDataset) -> tuple[dict, bool]:
    """Prepare only the isolated importer directory before any API interaction."""
    account_tool = _load_account_tool(repository_root)
    try:
        account_tool.prepare_import_private_storage(repository_root)
    except account_tool.AclInspectionError:
        raise AclInspectionError("Importer-private ACL inspection or preparation failed.") from None
    except account_tool.DatasetError:
        raise ImporterError("Importer-private storage could not be prepared safely.") from None
    _restrict_state_storage(state_path, repository_root)
    state, exists = load_state(
        state_path, repository_root, dataset, require_private_directory=True,
    )
    _preflight_atomic_state_storage(state_path, repository_root, dataset, state)
    return state, exists


def save_state(path: Path, repository_root: Path, dataset: ValidatedDataset, state: dict) -> None:
    validate_state_document(state, dataset)
    _restrict_state_storage(path, repository_root)
    if path.exists() and not verify_local_storage(
            path, repository_root, must_exist=True, check_directory=True):
        raise ImporterError("Existing import state file is not protected local storage.")
    payload = json.dumps(state, ensure_ascii=False, sort_keys=True, separators=(",", ":")).encode("utf-8")
    _atomic_write_json(path, repository_root, payload, allow_existing=True)


def load_credentials(path: Path, repository_root: Path, dataset: ValidatedDataset) -> dict[str, str]:
    if not verify_local_storage(path, repository_root, must_exist=True, check_directory=True):
        raise ImporterError("Protected local Dataset V2 credentials are missing or unsafe.")
    try:
        value = json.loads(path.read_text(encoding="utf-8"))
    except (OSError, UnicodeError, json.JSONDecodeError):
        raise ImporterError("Protected local Dataset V2 credentials are unreadable.") from None
    if not isinstance(value, dict) or set(value) != {"sourceFingerprint", "passwords"}:
        raise ImporterError("Protected local credential store has an unsupported format.")
    if value.get("sourceFingerprint") != dataset.account_fingerprint or not isinstance(value.get("passwords"), dict):
        raise ImporterError("Protected local credential store does not match the account source.")
    allowed = {record.email.casefold() for record in dataset.records}
    result: dict[str, str] = {}
    for raw_email, password in value["passwords"].items():
        if not isinstance(raw_email, str) or raw_email.strip().casefold() not in allowed:
            raise ImporterError("Protected local credential store has an unexpected identity.")
        email = raw_email.strip().casefold()
        if email in result or not isinstance(password, str) or not GENERATED_PASSWORD.fullmatch(password):
            raise ImporterError("Protected local credential store contains an invalid entry.")
        result[email] = password
    if set(result) != allowed:
        raise ImporterError("Protected local credential store is incomplete.")
    return result


def verify_import_secrets(repository_root: Path) -> None:
    """Verify both secret ACLs before either secret is read."""
    account_tool = _load_account_tool(repository_root)
    private = repository_root / "local_test_data" / PRIVATE_DIRECTORY
    for filename in (CREDENTIALS_FILENAME, PREFLIGHT_TOKEN_FILENAME):
        try:
            account_tool.verify_private_import_file(private / filename, repository_root)
        except account_tool.AclInspectionError:
            raise AclInspectionError("Importer secret ACL inspection failed.") from None
        except account_tool.DatasetError:
            raise ImporterError("Importer secret is missing or not protected private storage.") from None


def _parse_json_response(body: bytes, *, maximum: int = MAX_HTTP_BODY):
    if len(body) > maximum:
        raise ImporterError("Local API response exceeded its safe size limit.")
    try:
        return json.loads(body.decode("utf-8"))
    except (UnicodeError, json.JSONDecodeError):
        raise ImporterError("Local API returned an invalid response format.") from None


def http_request(method: str, path: str, *, body: bytes | None = None,
                 bearer_token: str | None = None) -> ApiResponse:
    """One direct loopback HTTP call. Never retries; never surfaces response bodies."""
    connection = http.client.HTTPConnection(EXPECTED_API_HOST, EXPECTED_API_PORT, timeout=30)
    headers = {"Accept": "application/json", "Connection": "close"}
    if body is not None:
        headers["Content-Type"] = "application/json"
    if bearer_token is not None:
        headers["Authorization"] = "Bearer " + bearer_token
    try:
        connection.connect()
        peer = ipaddress.ip_address(connection.sock.getpeername()[0].split("%", 1)[0])
        if not peer.is_loopback or str(peer) != EXPECTED_API_HOST:
            raise ImporterError("API socket did not connect to the exact permitted loopback host.")
        connection.request(method, path, body=body, headers=headers)
        response = connection.getresponse()
        payload = response.read(MAX_HTTP_BODY + 1)
        if len(payload) > MAX_HTTP_BODY:
            raise ImporterError("Local API response exceeded its safe size limit.")
        return ApiResponse(response.status, payload)
    except ImporterError:
        raise
    except (OSError, http.client.HTTPException, socket.timeout, ValueError):
        raise ImporterError("Local API request failed; outcome requires read-only reconciliation.") from None
    finally:
        connection.close()


def _api_json(transport: Callable, method: str, path: str, *, body: dict | None = None,
              bearer_token: str | None = None, expected_status: int = 200):
    encoded = canonical_json(body) if body is not None else None
    response = transport(method, path, body=encoded, bearer_token=bearer_token)
    if response.status != expected_status:
        raise ImporterError(f"Local API returned HTTP {response.status}.")
    return _parse_json_response(response.body)


def login_owner(record: ContributionRecord, password: str, transport: Callable) -> str:
    try:
        response = transport(
            "POST", "/login",
            body=canonical_json({"email": record.email, "password": password, "role": "ALUMNI"}),
            bearer_token=None,
        )
    except Exception:
        raise ImporterError(f"Authentication failed for account #{record.index:02d}.") from None
    if response.status != 200:
        raise ImporterError(f"Authentication failed for account #{record.index:02d}.")
    if len(response.body) > 16 * 1024:
        raise ImporterError(f"Authentication response was invalid for account #{record.index:02d}.")
    try:
        raw_token = response.body.decode("utf-8").strip()
        try:
            parsed_token = json.loads(raw_token)
        except json.JSONDecodeError:
            parsed_token = raw_token
        token = parsed_token if isinstance(parsed_token, str) else raw_token
    except UnicodeError:
        raise ImporterError(f"Authentication response was invalid for account #{record.index:02d}.") from None
    if not isinstance(token, str) or token.count(".") != 2 or len(token) > 8192 or any(ch.isspace() for ch in token):
        raise ImporterError(f"Authentication response was invalid for account #{record.index:02d}.")
    path = "/users/email/" + quote(record.email, safe="")
    try:
        profile = _api_json(transport, "GET", path, bearer_token=token)
    except ImporterError:
        raise ImporterError(f"Authenticated owner could not be verified for account #{record.index:02d}.") from None
    profile_email = profile.get("email") if isinstance(profile, dict) else None
    if not isinstance(profile_email, str) or profile_email.strip().casefold() != record.email.casefold() \
            or profile.get("role") != "ALUMNI" or profile.get("status") != "APPROVED":
        raise ImporterError(f"Authenticated owner identity did not match account #{record.index:02d}.")
    return token


def list_owner_contributions(token: str, transport: Callable) -> list[dict]:
    result: list[dict] = []
    page = 0
    while page < 20:
        rows = _api_json(
            transport, "GET", f"/api/alumni/knowledge/mine?page={page}&size=50",
            bearer_token=token,
        )
        if not isinstance(rows, list) or any(not isinstance(row, dict) for row in rows):
            raise ImporterError("Owner contribution listing returned an invalid format.")
        result.extend(rows)
        if len(rows) < 50:
            return result
        page += 1
    raise ImporterError("Owner contribution listing exceeded its safe page limit.")


def _service_normalized_request(request: dict) -> dict:
    def nullable_trim(value):
        if value is None or (isinstance(value, str) and not value.strip()):
            return None
        return value.strip() if isinstance(value, str) else value

    return {
        "category": request["category"],
        "title": request["title"].strip(),
        "narrative": request["narrative"].strip(),
        "companyName": nullable_trim(request.get("companyName")),
        "jobRole": nullable_trim(request.get("jobRole")),
        "experienceYear": request.get("experienceYear"),
        "entries": sorted(({
            "type": entry["type"],
            "position": entry["position"],
            "parentPosition": entry.get("parentPosition"),
            "value": nullable_trim(entry.get("value")),
            "detail": nullable_trim(entry.get("detail")),
            "url": nullable_trim(entry.get("url")),
            "fromRole": nullable_trim(entry.get("fromRole")),
            "toRole": nullable_trim(entry.get("toRole")),
            "year": entry.get("year"),
        } for entry in request["entries"]), key=lambda item: (item["type"], item["position"])),
    }


def response_matches_request(response: dict, request: dict) -> bool:
    try:
        actual = {
            "category": response["category"],
            "title": response["title"],
            "narrative": response["narrative"],
            "companyName": response.get("companyName"),
            "jobRole": response.get("jobRole"),
            "experienceYear": response.get("experienceYear"),
            "entries": sorted(({
                "type": entry["type"], "position": entry["position"],
                "parentPosition": entry.get("parentPosition"), "value": entry.get("value"),
                "detail": entry.get("detail"), "url": entry.get("url"),
                "fromRole": entry.get("fromRole"), "toRole": entry.get("toRole"),
                "year": entry.get("year"),
            } for entry in response["entries"]), key=lambda item: (item["type"], item["position"])),
        }
        return actual == _service_normalized_request(request)
    except (KeyError, TypeError, ValueError):
        return False


def is_safe_draft(response: dict) -> bool:
    return (
        type(response.get("id")) is int and response["id"] > 0
        and response.get("status") == "DRAFT"
        and response.get("version") == 1
        and response.get("publishedVersion") is None
        and response.get("publishedAt") is None
        and response.get("studentVisibilityConsent") is False
        and response.get("aiRetrievalConsent") is False
    )


def reconcile_record(record: ContributionRecord, owner_rows: list[dict], state_row: dict | None) -> tuple[str, dict | None]:
    matching = [row for row in owner_rows if response_matches_request(row, record.request)]
    if state_row is not None:
        if len(owner_rows) != 1 or len(matching) != 1:
            raise ImporterError(f"Stored import mapping did not reconcile for record #{record.index:02d}.")
        row = matching[0]
        if row.get("id") != state_row["generatedContributionId"] or not is_safe_draft(row):
            raise ImporterError(f"Stored import mapping lifecycle mismatch for record #{record.index:02d}.")
        return "SKIP_CONFIRMED", None
    if len(matching) > 1:
        raise ImporterError(f"Duplicate matching contributions found for record #{record.index:02d}.")
    if matching:
        row = matching[0]
        if len(owner_rows) != 1 or not is_safe_draft(row):
            raise ImporterError(f"Existing contribution is not an unambiguous draft for record #{record.index:02d}.")
        return "RECONCILE_EXISTING", row
    if owner_rows:
        raise ImporterError(f"Unexpected owner contribution prevents safe import for record #{record.index:02d}.")
    return "CREATE", None


def reconcile_owner(records: tuple[ContributionRecord, ...] | list[ContributionRecord],
                    owner_rows: list[dict],
                    state_rows: dict[str, dict]) -> dict[str, tuple[str, dict | None]]:
    """Match an owner's complete four-record bundle without deduplicating API rows."""
    if (len(records) != CONTRIBUTIONS_PER_OWNER
            or len({record.alumni_id for record in records}) != 1
            or len({record.email.casefold() for record in records}) != 1):
        raise ImporterError("Owner reconciliation requires exactly four records for one identity.")
    records_by_source = {record.source_id: record for record in records}
    if len(records_by_source) != CONTRIBUTIONS_PER_OWNER or set(state_rows) - set(records_by_source):
        raise ImporterError("Owner reconciliation contains duplicate or unknown source mappings.")

    rows_by_source: dict[str, dict] = {}
    for row in owner_rows:
        matches = [record for record in records if response_matches_request(row, record.request)]
        if len(matches) != 1:
            raise ImporterError("Unexpected or ambiguous owner contribution prevents safe import.")
        record = matches[0]
        if record.source_id in rows_by_source:
            raise ImporterError(f"Duplicate matching contributions found for record #{record.index:02d}.")
        if not is_safe_draft(row):
            raise ImporterError(f"Existing contribution is not an unambiguous draft for record #{record.index:02d}.")
        rows_by_source[record.source_id] = row

    actions: dict[str, tuple[str, dict | None]] = {}
    for record in records:
        row = rows_by_source.get(record.source_id)
        state_row = state_rows.get(record.source_id)
        if state_row is not None:
            if (row is None or row.get("id") != state_row["generatedContributionId"]
                    or not is_safe_draft(row)):
                raise ImporterError(f"Stored import mapping did not reconcile for record #{record.index:02d}.")
            actions[record.source_id] = ("SKIP_CONFIRMED", None)
        elif row is not None:
            actions[record.source_id] = ("RECONCILE_EXISTING", row)
        else:
            actions[record.source_id] = ("CREATE", None)
    return actions


def _preflight_accounts(api_url: str, dataset: ValidatedDataset, repository_root: Path,
                        account_tool) -> dict:
    preflight, error = account_tool.request_database_preflight(
        api_url, list(dataset.account_records), repository_root, private_import_storage=True,
    )
    if preflight is None or error:
        raise ImporterError("Authenticated local-test database preflight failed.")
    expected = {
        "profile": "local-test", "host": EXPECTED_DB_HOST, "port": EXPECTED_DB_PORT,
        "schema": EXPECTED_DB_SCHEMA, "tlsActive": True, "flywayEnabled": True,
        "flywayVersion": EXPECTED_FLYWAY_VERSION, "pendingMigrations": 0,
        "totalDatasetAccounts": EXPECTED_ACCOUNT_COUNT,
    }
    if any(preflight.get(key) != value for key, value in expected.items()):
        raise ImporterError("Database preflight did not confirm the pinned local-test datasource.")
    if (preflight.get("appliedMigrations") != 20
            or preflight.get("totalDatabaseUsers") != EXPECTED_ACCOUNT_COUNT
            or preflight.get("notYetRegisteredEmails") or preflight.get("unexpectedExistingUsers")
            or preflight.get("duplicateDatasetEmails") or preflight.get("identityMismatchEmails")):
        raise ImporterError("Database preflight found missing or unexpected alumni identities.")
    rows = preflight.get("existingMatchingAccounts")
    if not isinstance(rows, list) or len(rows) != EXPECTED_ACCOUNT_COUNT:
        raise ImporterError("Database preflight did not reconcile all 50 alumni accounts.")
    by_email = {row.get("email", "").strip().casefold(): row for row in rows if isinstance(row, dict)}
    if len(by_email) != EXPECTED_ACCOUNT_COUNT:
        raise ImporterError("Database preflight contained duplicate or invalid alumni identities.")
    for record in dataset.records:
        row = by_email.get(record.email.casefold())
        if (row is None or row.get("identityMatches") is not True or row.get("emailVerified") is not True
                or row.get("alumniProfileExists") is not True or row.get("role") != "ALUMNI"
                or row.get("status") != "APPROVED" or row.get("alumniApprovalStatus") != "APPROVED"):
            raise ImporterError(f"Database preflight did not verify account #{record.index:02d}.")
    return preflight


def _load_source_files(contribution_path: Path, account_path: Path, repository_root: Path):
    account_tool = _load_account_tool(repository_root)
    dataset = load_dataset_files(contribution_path, account_path, repository_root)
    return dataset, account_tool


def _load_all_owner_snapshots(dataset: ValidatedDataset, credentials: dict[str, str],
                              transport: Callable) -> tuple[dict[str, str], dict[str, list[dict]]]:
    tokens: dict[str, str] = {}
    snapshots: dict[str, list[dict]] = {}
    records_by_owner: dict[str, list[ContributionRecord]] = {}
    for record in dataset.records:
        records_by_owner.setdefault(record.alumni_id, []).append(record)
    if len(records_by_owner) != EXPECTED_ACCOUNT_COUNT:
        raise ImporterError("Dataset owner grouping did not contain exactly 50 alumni identities.")
    for alumni_id, records in records_by_owner.items():
        record = records[0]
        token = login_owner(record, credentials[record.email.casefold()], transport)
        tokens[alumni_id] = token
        snapshots[alumni_id] = list_owner_contributions(token, transport)
    return tokens, snapshots


def _persist_state_entry(state: dict, record: ContributionRecord, row: dict,
                         outcome: str, state_path: Path, repository_root: Path,
                         dataset: ValidatedDataset) -> None:
    if not is_safe_draft(row) or not response_matches_request(row, record.request):
        raise ImporterError(f"Contribution verification failed for record #{record.index:02d}.")
    existing = state_index(state)
    if record.source_id in existing:
        if existing[record.source_id]["generatedContributionId"] != row["id"]:
            raise ImporterError(f"Import state conflict for record #{record.index:02d}.")
        return
    state["records"].append(state_entry(record, row["id"], outcome))
    state["records"].sort(key=lambda item: item["sourceContributionId"])
    try:
        save_state(state_path, repository_root, dataset, state)
    except ImporterError:
        raise ImporterError(
            "Verified contribution mapping persistence failed for "
            f"{record.alumni_id}/{record.source_id} (generated ID {row['id']}); "
            "stop and perform read-only owner reconciliation before resuming."
        ) from None


def prepare_import_execution_lock_file(repository_root: Path) -> Path:
    """Create once and verify the persistent, private lock file; never age-delete it."""
    account_tool = _load_account_tool(repository_root)
    private = repository_root / "local_test_data" / PRIVATE_DIRECTORY
    lock_path = private / IMPORT_LOCK_FILENAME
    try:
        account_tool.verify_import_private_directory(repository_root)
        account_tool._validate_import_private_path(lock_path, repository_root, directory=False)
    except account_tool.AclInspectionError:
        raise ImportLockError("The protected contribution-import directory could not be verified.") from None
    except account_tool.DatasetError:
        raise ImportLockError("The protected contribution-import directory is not safe for locking.") from None

    created = False
    flags = os.O_CREAT | os.O_EXCL | os.O_RDWR | getattr(os, "O_BINARY", 0)
    try:
        descriptor = os.open(lock_path, flags, 0o600)
    except FileExistsError:
        pass
    except OSError:
        raise ImportLockError("The protected contribution-import lock file could not be created.") from None
    else:
        created = True
        try:
            with os.fdopen(descriptor, "r+b", buffering=0) as lock_file:
                if lock_file.write(b"\0") != 1:
                    raise OSError("lock byte initialization failed")
                lock_file.flush()
                os.fsync(lock_file.fileno())
        except OSError:
            raise ImportLockError("The protected contribution-import lock file could not be initialized.") from None

    if created:
        try:
            account_tool.restrict_import_private_acl(lock_path, repository_root, directory=False)
        except account_tool.AclInspectionError:
            raise ImportLockError("The contribution-import lock ACL could not be established.") from None
        except account_tool.DatasetError:
            raise ImportLockError("The contribution-import lock ACL could not be established.") from None

    try:
        account_tool.verify_private_import_file(lock_path, repository_root)
        metadata = lock_path.lstat()
    except account_tool.AclInspectionError:
        raise ImportLockError("The contribution-import lock ACL could not be verified.") from None
    except account_tool.DatasetError:
        raise ImportLockError("The contribution-import lock file is not protected storage.") from None
    except OSError:
        raise ImportLockError("The contribution-import lock file metadata could not be verified.") from None
    if (not stat.S_ISREG(metadata.st_mode) or metadata.st_nlink != 1 or metadata.st_size != 1
            or getattr(metadata, "st_file_attributes", 0) & 0x400):
        raise ImportLockError("The contribution-import lock file is unsafe.")
    return lock_path


@contextlib.contextmanager
def import_execution_lock(repository_root: Path):
    """Hold the single-instance lock until all reconcile, create, and state work ends."""
    lock_path = prepare_import_execution_lock_file(repository_root)
    with ImportExecutionLock(lock_path):
        yield


def execute_import(dataset: ValidatedDataset, *, api_url: str, repository_root: Path,
                   state_path: Path, credentials_path: Path, preflight_fn: Callable,
                   transport: Callable = http_request,
                   lock_already_acquired: bool = False) -> dict:
    if not is_exact_local_target(api_url):
        raise ImporterError("Execution is restricted to http://127.0.0.1:18080.")
    account_tool = _load_account_tool(repository_root)
    private = repository_root / "local_test_data" / PRIVATE_DIRECTORY
    try:
        account_tool._validate_import_private_path(state_path, repository_root, directory=False)
        account_tool._validate_import_private_path(credentials_path, repository_root, directory=False)
        if state_path != private / STATE_FILENAME or credentials_path != private / CREDENTIALS_FILENAME:
            raise account_tool.AclVerificationError("Importer paths did not match the fixed private layout.")
    except account_tool.DatasetError:
        raise ImporterError("Importer paths are outside the fixed private storage layout.") from None
    if lock_already_acquired:
        return _execute_import_body(
            dataset, api_url=api_url, repository_root=repository_root, state_path=state_path,
            credentials_path=credentials_path, preflight_fn=preflight_fn,
            transport=transport, account_tool=account_tool,
        )
    with import_execution_lock(repository_root):
        return _execute_import_body(
            dataset, api_url=api_url, repository_root=repository_root, state_path=state_path,
            credentials_path=credentials_path, preflight_fn=preflight_fn,
            transport=transport, account_tool=account_tool,
        )


def _execute_import_body(dataset: ValidatedDataset, *, api_url: str, repository_root: Path,
                         state_path: Path, credentials_path: Path, preflight_fn: Callable,
                         transport: Callable, account_tool) -> dict:
    state, _ = prepare_state_storage(state_path, repository_root, dataset)
    if any(row["outcome"] == "UNRESOLVED" for row in state["records"]):
        raise ImporterError("Import state contains an unresolved record; manual review is required.")
    # Validate both secret ACLs before reading either the password file or token.
    verify_import_secrets(repository_root)
    credentials = load_credentials(credentials_path, repository_root, dataset)
    preflight_fn(api_url, dataset, repository_root, account_tool)
    tokens, snapshots = _load_all_owner_snapshots(dataset, credentials, transport)
    records_by_owner: dict[str, list[ContributionRecord]] = {}
    for record in dataset.records:
        records_by_owner.setdefault(record.alumni_id, []).append(record)

    # Reconcile every existing record before the first write. Unknown owner rows
    # or unsafe lifecycle states stop the full batch without creating anything.
    plans: dict[str, tuple[str, dict | None]] = {}
    mapped = state_index(state)
    for alumni_id, owner_records in records_by_owner.items():
        owner_state = {
            owner_record.source_id: mapped[owner_record.source_id]
            for owner_record in owner_records if owner_record.source_id in mapped
        }
        owner_plans = reconcile_owner(owner_records, snapshots[alumni_id], owner_state)
        plans.update(owner_plans)
        for record in owner_records:
            action, row = owner_plans[record.source_id]
            if action == "RECONCILE_EXISTING":
                _persist_state_entry(state, record, row, "RECONCILED_EXISTING", state_path,
                                     repository_root, dataset)

    created = 0
    skipped = 0
    reconciled = sum(1 for action, _ in plans.values() if action == "RECONCILE_EXISTING")
    for record in dataset.records:
        action, _ = plans[record.source_id]
        if action in {"SKIP_CONFIRMED", "RECONCILE_EXISTING"}:
            skipped += 1
            continue

        # Recheck local state and the owner listing immediately before each POST.
        owner_records = records_by_owner[record.alumni_id]
        current_state = state_index(state)
        owner_state = {
            owner_record.source_id: current_state[owner_record.source_id]
            for owner_record in owner_records if owner_record.source_id in current_state
        }
        fresh_rows = list_owner_contributions(tokens[record.alumni_id], transport)
        current_plans = reconcile_owner(owner_records, fresh_rows, owner_state)
        current_action, current_row = current_plans[record.source_id]
        if current_action == "SKIP_CONFIRMED":
            skipped += 1
            continue
        if current_action == "RECONCILE_EXISTING":
            _persist_state_entry(state, record, current_row, "RECONCILED_EXISTING", state_path,
                                 repository_root, dataset)
            reconciled += 1
            skipped += 1
            continue

        response: ApiResponse | None = None
        try:
            response = transport(
                "POST", "/api/alumni/knowledge",
                body=canonical_json(record.request),
                bearer_token=tokens[record.alumni_id],
            )
        except (Exception, KeyboardInterrupt):
            # All transport failures after a write may be ambiguous. Reconcile
            # once using a read-only owner list, persist only verified outcome,
            # then stop. There is deliberately no automatic POST retry.
            _reconcile_ambiguous_and_stop(
                record, owner_records, tokens[record.alumni_id], transport, state, state_path,
                repository_root, dataset, None,
            )
        if response.status != 201:
            _reconcile_ambiguous_and_stop(
                record, owner_records, tokens[record.alumni_id], transport, state, state_path,
                repository_root, dataset, response,
            )
        try:
            created_response = _parse_json_response(response.body)
            generated_id = created_response.get("id") if isinstance(created_response, dict) else None
            if type(generated_id) is not int or generated_id < 1:
                raise ImporterError("Create response did not include a valid generated ID.")
            verified = _api_json(
                transport, "GET", f"/api/alumni/knowledge/{generated_id}",
                bearer_token=tokens[record.alumni_id],
            )
            if (not isinstance(verified, dict) or verified.get("id") != generated_id
                    or not is_safe_draft(verified) or not response_matches_request(verified, record.request)):
                raise ImporterError("Post-create API verification did not match the source record.")
        except (Exception, KeyboardInterrupt):
            _reconcile_ambiguous_and_stop(
                record, owner_records, tokens[record.alumni_id], transport, state, state_path,
                repository_root, dataset, response,
            )
        _persist_state_entry(state, record, verified, "CONFIRMED", state_path,
                             repository_root, dataset)
        created += 1
    return {"created": created, "skipped": skipped, "reconciled": reconciled,
            "unresolved": 0, "records": len(dataset.records)}


def _reconcile_ambiguous_and_stop(record: ContributionRecord,
                                  owner_records: list[ContributionRecord],
                                  token: str, transport: Callable, state: dict,
                                  state_path: Path, repository_root: Path,
                                  dataset: ValidatedDataset, response: ApiResponse | None) -> None:
    possible_id = None
    if response is not None:
        try:
            parsed = _parse_json_response(response.body)
            if isinstance(parsed, dict) and type(parsed.get("id")) is int and parsed["id"] > 0:
                possible_id = parsed["id"]
        except ImporterError:
            pass
    try:
        rows = list_owner_contributions(token, transport)
        stored = state_index(state)
        owner_state = {
            owner_record.source_id: stored[owner_record.source_id]
            for owner_record in owner_records if owner_record.source_id in stored
        }
        plans = reconcile_owner(owner_records, rows, owner_state)
        action, matching = plans[record.source_id]
        if (action == "RECONCILE_EXISTING" and matching is not None
                and (possible_id is None or matching.get("id") == possible_id)):
            _persist_state_entry(state, record, matching, "RECONCILED_EXISTING", state_path,
                                 repository_root, dataset)
            raise ImporterError(
                f"Ambiguous create for record #{record.index:02d} was reconciled; batch stopped without retry."
            )
    except ImporterError as failure:
        if "Ambiguous create" in str(failure):
            raise
    except (Exception, KeyboardInterrupt):
        pass
    unresolved = unresolved_state_entry(record, possible_id)
    prior = state_index(state).get(record.source_id)
    if prior is None:
        state["records"].append(unresolved)
        state["records"].sort(key=lambda item: item["sourceContributionId"])
        try:
            save_state(state_path, repository_root, dataset, state)
        except ImporterError:
            pass
    raise ImporterError(
        f"Create outcome is unresolved for record #{record.index:02d}; batch stopped and no POST retry was made."
    )


def state_summary(state: dict) -> tuple[int, int, int]:
    confirmed = sum(1 for row in state["records"] if row["outcome"] == "CONFIRMED")
    reconciled = sum(1 for row in state["records"] if row["outcome"] == "RECONCILED_EXISTING")
    unresolved = sum(1 for row in state["records"] if row["outcome"] == "UNRESOLVED")
    return confirmed, reconciled, unresolved


def run(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--dataset", type=Path,
                        default=Path.home() / "Downloads" / "contributions_v2_candidate.json")
    parser.add_argument("--accounts-dataset", type=Path,
                        default=Path.home() / "Downloads" / "accounts_test_only.json")
    parser.add_argument("--api-url", default=EXPECTED_API_URL)
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument("--dry-run", action="store_true", help="validate offline only (default)")
    mode.add_argument("--execute", action="store_true", help="import drafts through the local API")
    parser.add_argument("--confirm-local-test-contribution-import", action="store_true",
                        help="required second confirmation for local contribution import")
    args = parser.parse_args(argv)
    if not is_exact_local_target(args.api_url):
        print("Refusing: target must be exactly http://127.0.0.1:18080.", file=sys.stderr)
        return 2
    if args.confirm_local_test_contribution_import and not args.execute:
        print("Refusing: confirmation flag requires --execute.", file=sys.stderr)
        return 2
    if args.execute and not args.confirm_local_test_contribution_import:
        print("Refusing: both --execute and --confirm-local-test-contribution-import are required.",
              file=sys.stderr)
        return 2
    root = Path(__file__).resolve().parents[1]
    try:
        dataset, _ = _load_source_files(args.dataset.resolve(), args.accounts_dataset.resolve(), root)
    except ImporterError as failure:
        print(f"Validation blocked: {failure}", file=sys.stderr)
        return 2
    except Exception:
        print("Validation blocked: a safe source or state check could not be completed.", file=sys.stderr)
        return 2

    state_path = root / "local_test_data" / PRIVATE_DIRECTORY / STATE_FILENAME

    def print_summary(state: dict, state_exists: bool) -> None:
        print("Mentorax Dataset V2 contribution import dry run" if not args.execute
              else "Mentorax Dataset V2 contribution import execution")
        print(f"Source fingerprint: {dataset.fingerprint}")
        print(f"Contribution records validated: {len(dataset.records)}/{EXPECTED_CONTRIBUTION_COUNT}")
        print(f"Unique alumni mappings: {len({record.alumni_id for record in dataset.records})}/{EXPECTED_ACCOUNT_COUNT}")
        print(f"API target: {args.api_url}")
        confirmed, reconciled, unresolved = state_summary(state)
        remaining = len(dataset.records) - confirmed - reconciled
        state_status = (
            "UNRESOLVED" if unresolved else
            "COMPLETE" if remaining == 0 else
            "PARTIAL_RESUMABLE" if state_exists and confirmed + reconciled > 0 else
            "EMPTY" if state_exists else "ABSENT"
        )
        print(f"Import state: {state_status}; confirmed={confirmed}; reconciled={reconciled}; "
              f"unresolved={unresolved}; remaining={remaining}")
        categories = Counter(record.request["category"] for record in dataset.records)
        print("Categories: " + ", ".join(f"{key}={categories[key]}" for key in sorted(categories)))
        total_entries = sum(len(record.request["entries"]) for record in dataset.records)
        print(f"Structured entries: {total_entries}; HTTP requests={0 if not args.execute else 'pending'}; "
              f"database writes={0 if not args.execute else 'not started'}")
        print("Record | Source ID | Alumni dataset ID | Category | Entries | Validation")
        for record in dataset.records:
            print(f"{record.index:02d} | {record.source_id} | {record.alumni_id} | "
                  f"{record.request['category']} | {len(record.request['entries'])} | VALID")
        for row in state["records"]:
            print(f"State | {row['sourceContributionId']} | {row['syntheticAlumniId']} | "
                  f"{row['outcome']} | generated_id={row['generatedContributionId']}")

    if args.execute:
        try:
            with import_execution_lock(root):
                try:
                    state, state_exists = load_state(state_path, root, dataset)
                except ImporterError as failure:
                    print(f"Validation blocked: {failure}", file=sys.stderr)
                    return 2
                except Exception:
                    print("Validation blocked: a safe source or state check could not be completed.",
                          file=sys.stderr)
                    return 2
                print_summary(state, state_exists)
                credentials_path = root / "local_test_data" / PRIVATE_DIRECTORY / CREDENTIALS_FILENAME
                try:
                    result = execute_import(
                        dataset,
                        api_url=args.api_url,
                        repository_root=root,
                        state_path=state_path,
                        credentials_path=credentials_path,
                        preflight_fn=_preflight_accounts,
                        lock_already_acquired=True,
                    )
                except ImporterError as failure:
                    print(f"Import stopped safely: {failure}", file=sys.stderr)
                    return 3
                except Exception:
                    print("Import stopped safely after an unexpected error; reconcile through read-only owner listings before resuming.",
                          file=sys.stderr)
                    return 3
                print(f"Import complete: created={result['created']}, skipped={result['skipped']}, "
                      f"reconciled={result['reconciled']}, unresolved={result['unresolved']}")
                return 0
        except (ImportLockBusy, ImportLockError) as failure:
            print(f"Import stopped safely: {failure}", file=sys.stderr)
            return 3

    try:
        state, state_exists = load_state(state_path, root, dataset)
    except ImporterError as failure:
        print(f"Validation blocked: {failure}", file=sys.stderr)
        return 2
    except Exception:
        print("Validation blocked: a safe source or state check could not be completed.",
              file=sys.stderr)
        return 2
    print_summary(state, state_exists)
    confirmed, reconciled, unresolved = state_summary(state)
    if unresolved:
        return 3
    print("Dry-run complete: no API or database calls were made.")
    return 0


if __name__ == "__main__":
    raise SystemExit(run())
