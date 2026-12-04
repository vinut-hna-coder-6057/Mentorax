import contextlib
import importlib.util
import os
import sys
import tempfile
import unittest
from pathlib import Path
from unittest import mock


SCRIPT = Path(__file__).resolve().parents[1] / "migrate_dataset_v2_import_secrets.py"
SPEC = importlib.util.spec_from_file_location("dataset_v2_secret_migration", SCRIPT)
migration = importlib.util.module_from_spec(SPEC)
sys.modules[SPEC.name] = migration
SPEC.loader.exec_module(migration)


class SyntheticAclTool:
    class DatasetError(Exception):
        pass

    CREDENTIALS_FILE = "dataset_v2_test_credentials.json"
    IMPORT_PREFLIGHT_TOKEN_FILE = "mentorax-preflight-token.txt"

    def __init__(self):
        self.events = []

    def _validate_import_private_path(self, path, root, *, directory):
        private = Path(root) / "local_test_data" / migration.PRIVATE_DIRECTORY
        allowed = {
            self.CREDENTIALS_FILE, self.IMPORT_PREFLIGHT_TOKEN_FILE,
            "dataset_v2_contribution_import_state.json",
            self.CREDENTIALS_FILE + ".tmp", self.IMPORT_PREFLIGHT_TOKEN_FILE + ".tmp",
        }
        if directory and Path(path) != private:
            raise self.DatasetError()
        if not directory and (Path(path).parent != private or Path(path).name not in allowed):
            raise self.DatasetError()
        return Path(path)

    def _validate_import_private_children(self, private):
        allowed = {
            self.CREDENTIALS_FILE, self.IMPORT_PREFLIGHT_TOKEN_FILE,
            "dataset_v2_contribution_import_state.json",
        }
        if any(child.name not in allowed for child in Path(private).iterdir()):
            raise self.DatasetError()

    def windows_acl_is_private(self, path, *, directory=False):
        self.events.append(("source-acl", Path(path).name))
        return True

    def prepare_import_private_storage(self, root):
        self.events.append(("prepare",))
        private = Path(root) / "local_test_data" / migration.PRIVATE_DIRECTORY
        private.mkdir(parents=True, exist_ok=True)
        if os.name != "nt":
            private.chmod(0o700)
        return private

    def restrict_import_private_acl(self, path, root, *, directory=False):
        self.events.append(("restrict-temp", Path(path).name))
        if os.name != "nt":
            Path(path).chmod(0o600)

    def verify_private_import_file(self, path, root):
        self.events.append(("verify-file", Path(path).name))
        if not Path(path).is_file():
            raise self.DatasetError()


class MigrationTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.root = Path(self.temp.name)
        self.shared = self.root / "local_test_data"
        self.shared.mkdir()
        self.credentials = b'{"synthetic":true}\n'
        self.token = b"T" * 48 + b"\n"
        (self.shared / migration.SECRET_SPECS["credentials"].filename).write_bytes(self.credentials)
        (self.shared / migration.SECRET_SPECS["preflight-token"].filename).write_bytes(self.token)
        for source in self.shared.iterdir():
            if os.name != "nt":
                source.chmod(0o600)
        self.acl = SyntheticAclTool()
        self.output = []

    def tearDown(self):
        self.temp.cleanup()

    def test_dry_run_is_metadata_only_and_creates_no_private_state(self):
        private = self.shared / migration.PRIVATE_DIRECTORY
        with contextlib.ExitStack() as stack:
            for name in ("read_bytes", "read_text", "open"):
                stack.enter_context(mock.patch.object(migration.Path, name,
                                                      side_effect=AssertionError("content read")))
            stack.enter_context(mock.patch.object(migration.os, "open",
                                                  side_effect=AssertionError("file opened")))
            code = migration.run(["--dry-run"], input_fn=lambda _: self.fail("prompted"),
                                 output=self.output.append, stdin_isatty=False,
                                 repository_root=self.root)
        self.assertEqual(code, 0)
        self.assertFalse(private.exists())
        self.assertIn("dataset_v2_test_credentials.json: would be copied", self.output)
        self.assertIn("mentorax-preflight-token.txt: would be copied", self.output)
        self.assertFalse(any("T" * 10 in line for line in self.output))

    def test_success_copies_and_verifies_both_without_outputting_secret_or_digest(self):
        names = migration.migrate(self.root, only=None, confirmed=True,
                                  account_tool=self.acl, output=self.output.append)
        private = self.shared / migration.PRIVATE_DIRECTORY
        self.assertEqual(names, tuple(spec.filename for spec in migration.SECRET_SPECS.values()))
        self.assertEqual((private / migration.SECRET_SPECS["credentials"].filename).read_bytes(), self.credentials)
        self.assertEqual((private / migration.SECRET_SPECS["preflight-token"].filename).read_bytes(), self.token)
        self.assertEqual((self.shared / migration.SECRET_SPECS["credentials"].filename).read_bytes(), self.credentials)
        self.assertEqual((self.shared / migration.SECRET_SPECS["preflight-token"].filename).read_bytes(), self.token)
        rendered = "\n".join(self.output)
        self.assertNotIn(self.token.decode().strip(), rendered)
        self.assertNotIn(migration.hashlib.sha256(self.token).hexdigest(), rendered)
        self.assertLess(self.acl.events.index(("prepare",)),
                        self.acl.events.index(("restrict-temp", "dataset_v2_test_credentials.json.tmp")))

    def test_existing_destination_is_never_overwritten_and_can_be_selected_out(self):
        private = self.shared / migration.PRIVATE_DIRECTORY
        private.mkdir()
        if os.name != "nt":
            private.chmod(0o700)
        existing = private / migration.SECRET_SPECS["credentials"].filename
        existing.write_bytes(b"already migrated")
        if os.name != "nt":
            existing.chmod(0o600)
        with self.assertRaises(migration.MigrationError):
            migration.migrate(self.root, only=None, confirmed=True,
                              account_tool=self.acl, output=self.output.append)
        self.assertEqual(existing.read_bytes(), b"already migrated")

    def test_refuses_symlink_source(self):
        source = self.shared / migration.SECRET_SPECS["credentials"].filename
        replacement = self.shared / "other"
        replacement.write_bytes(self.credentials)
        source.unlink()
        try:
            source.symlink_to(replacement)
        except (OSError, NotImplementedError):
            self.skipTest("This filesystem does not permit creating symlinks.")
        with self.assertRaises(migration.MigrationError):
            migration.build_plan(self.root, account_tool=self.acl)

    def test_refuses_hard_link_source(self):
        source = self.shared / migration.SECRET_SPECS["credentials"].filename
        alias = self.shared / "alias"
        try:
            os.link(source, alias)
        except OSError:
            self.skipTest("This filesystem does not support hard links.")
        with self.assertRaises(migration.MigrationError):
            migration.build_plan(self.root, account_tool=self.acl)

    def test_failure_reports_completed_item_and_preserves_sources_for_selected_retry(self):
        original_hash = migration._hash_file

        def fail_token_hash(path):
            if path.name == migration.SECRET_SPECS["preflight-token"].filename + ".tmp":
                raise migration.MigrationError("synthetic failure")
            return original_hash(path)

        with mock.patch.object(migration, "_hash_file", side_effect=fail_token_hash):
            with self.assertRaises(migration.MigrationError) as caught:
                migration.migrate(self.root, only=None, confirmed=True,
                                  account_tool=self.acl, output=self.output.append)
        error = caught.exception
        self.assertEqual(error.completed, (migration.SECRET_SPECS["credentials"].filename,))
        private = self.shared / migration.PRIVATE_DIRECTORY
        self.assertTrue((private / migration.SECRET_SPECS["credentials"].filename).is_file())
        self.assertFalse((private / (migration.SECRET_SPECS["preflight-token"].filename + ".tmp")).exists())
        self.assertTrue((self.shared / migration.SECRET_SPECS["preflight-token"].filename).is_file())
        result = migration.migrate(self.root, only="preflight-token", confirmed=True,
                                   account_tool=self.acl, output=self.output.append)
        self.assertEqual(result, (migration.SECRET_SPECS["preflight-token"].filename,))

    def test_actual_mode_requires_opt_in_and_interactive_exact_confirmation(self):
        self.assertEqual(migration.run(["--migrate"], output=self.output.append,
                                       stdin_isatty=True, repository_root=self.root), 2)
        self.assertEqual(migration.run(["--migrate", "--confirm-migration"],
                                       input_fn=lambda _: "no", output=self.output.append,
                                       stdin_isatty=True, repository_root=self.root), 2)
        self.assertFalse((self.shared / migration.PRIVATE_DIRECTORY).exists())

    def test_invalid_token_format_does_not_publish_destination(self):
        token_path = self.shared / migration.SECRET_SPECS["preflight-token"].filename
        token_path.write_bytes(b"short\n")
        if os.name != "nt":
            token_path.chmod(0o600)
        with self.assertRaises(migration.MigrationError):
            migration.migrate(self.root, only="preflight-token", confirmed=True,
                              account_tool=self.acl, output=self.output.append)
        private = self.shared / migration.PRIVATE_DIRECTORY
        self.assertFalse((private / migration.SECRET_SPECS["preflight-token"].filename).exists())
        self.assertTrue(token_path.exists())


if __name__ == "__main__":
    unittest.main()
