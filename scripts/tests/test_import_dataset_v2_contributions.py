import contextlib
import importlib.util
import io
import json
import os
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path
from unittest import mock


ROOT = Path(__file__).resolve().parents[2]
SCRIPT = ROOT / "scripts" / "import_dataset_v2_contributions.py"
SPEC = importlib.util.spec_from_file_location("dataset_v2_contribution_importer", SCRIPT)
TOOL = importlib.util.module_from_spec(SPEC)
sys.modules[SPEC.name] = TOOL
SPEC.loader.exec_module(TOOL)
ACCOUNT_TOOL = TOOL._load_account_tool(ROOT)


def fixture_documents():
    accounts = []
    contributions = []
    categories = (
        "INTERVIEW_EXPERIENCE", "PREPARATION_STRATEGY",
        "PROJECT_EXPERIENCE", "CAREER_JOURNEY",
    )
    for index in range(1, 51):
        identity = f"SYN_ALUMNI_{index:03d}"
        email = f"alumni{index:03d}@example.com"
        accounts.append({
            "synthetic_id": identity,
            "name": f"Synthetic Person {index}",
            "email": email,
            "role": "ALUMNI",
            "is_synthetic": True,
            "signup_request": {
                "name": f"Synthetic Person {index}",
                "email": email,
                "role": "ALUMNI",
                "company": "Example Co",
                "jobRole": "Engineer",
                "bio": "Synthetic fixture",
                "password": f"NEVER-PRINT-SOURCE-PASSWORD-{index}",
            },
        })
        for contribution_index, category in enumerate(categories):
            contributions.append({
                "synthetic_contribution_id": f"SYN_CONTRIB_{index:03d}_{contribution_index}",
                "synthetic_alumni_id": identity,
                "is_synthetic": True,
                "intended_lifecycle": ["create unpublished draft only; never publish during import"],
                "student_visibility_consent": False,
                "ai_retrieval_consent": False,
                "dataset_note": "Synthetic testing data; not a verified biography.",
                "request": {
                    "category": category,
                    "title": f"Synthetic contribution {index}/{contribution_index}",
                    "narrative": f"Synthetic narrative {index}/{contribution_index}; not a verified event.",
                    "companyName": "Example Product Co",
                    "jobRole": "Software Engineer",
                    "experienceYear": 2024,
                    "entries": [{"type": "TECHNOLOGY", "position": 0, "value": "Java"}],
                },
            })
    account_document = {"accounts": accounts}
    contribution_document = {
        "dataset_version": TOOL.EXPECTED_DATASET_VERSION,
        "schema_source": "synthetic-test-fixture",
        "synthetic": True,
        "contributions": contributions,
    }
    return contribution_document, account_document


def validated_fixture():
    contribution_document, account_document = fixture_documents()
    account_fingerprint = ACCOUNT_TOOL.dataset_fingerprint(account_document["accounts"])
    dataset = TOOL.validate_documents(
        contribution_document,
        account_document["accounts"],
        expected_contribution_fingerprint=TOOL.contribution_fingerprint(contribution_document),
        expected_account_fingerprint=account_fingerprint,
        account_tool=ACCOUNT_TOOL,
    )
    return contribution_document, account_document, dataset


def api_contribution(record, contribution_id):
    normalized = TOOL._service_normalized_request(record.request)
    return {
        "id": contribution_id,
        "version": 1,
        "publishedVersion": None,
        "category": normalized["category"],
        "title": normalized["title"],
        "narrative": normalized["narrative"],
        "companyName": normalized["companyName"],
        "jobRole": normalized["jobRole"],
        "experienceYear": normalized["experienceYear"],
        "status": "DRAFT",
        "studentVisibilityConsent": False,
        "aiRetrievalConsent": False,
        "publishedAt": None,
        "entries": normalized["entries"],
    }


class DatasetValidationTests(unittest.TestCase):
    def test_all_200_records_validate_offline_without_network(self):
        contribution_document, account_document, dataset = validated_fixture()
        with mock.patch.object(TOOL, "http_request") as request:
            self.assertEqual(len(dataset.records), 200)
            self.assertEqual(len({r.source_id for r in dataset.records}), 200)
            self.assertEqual(len({r.alumni_id for r in dataset.records}), 50)
            self.assertEqual(sum(len(r.request["entries"]) for r in dataset.records), 200)
            self.assertEqual(request.call_count, 0)

    def test_source_fingerprint_mismatch_is_rejected(self):
        contribution_document, account_document = fixture_documents()
        with self.assertRaisesRegex(TOOL.ImporterError, "fingerprint"):
            TOOL.validate_documents(contribution_document, account_document["accounts"],
                                    expected_contribution_fingerprint="0" * 64,
                                    expected_account_fingerprint=ACCOUNT_TOOL.dataset_fingerprint(account_document["accounts"]),
                                    account_tool=ACCOUNT_TOOL)

    def test_missing_alumni_mapping_is_rejected(self):
        contribution_document, account_document = fixture_documents()
        contribution_document["contributions"][0]["synthetic_alumni_id"] = "UNKNOWN"
        expected = TOOL.contribution_fingerprint(contribution_document)
        with self.assertRaisesRegex(TOOL.ImporterError, "does not map"):
            TOOL.validate_documents(contribution_document, account_document["accounts"],
                                    expected_contribution_fingerprint=expected,
                                    expected_account_fingerprint=ACCOUNT_TOOL.dataset_fingerprint(account_document["accounts"]),
                                    account_tool=ACCOUNT_TOOL)

    def test_duplicate_source_ids_are_rejected(self):
        contribution_document, account_document = fixture_documents()
        contribution_document["contributions"][1]["synthetic_contribution_id"] = \
            contribution_document["contributions"][0]["synthetic_contribution_id"]
        with self.assertRaisesRegex(TOOL.ImporterError, "duplicate source IDs"):
            TOOL.validate_documents(contribution_document, account_document["accounts"],
                                    expected_contribution_fingerprint=TOOL.contribution_fingerprint(contribution_document),
                                    expected_account_fingerprint=ACCOUNT_TOOL.dataset_fingerprint(account_document["accounts"]),
                                    account_tool=ACCOUNT_TOOL)

    def test_duplicate_alumni_mappings_are_rejected(self):
        contribution_document, account_document = fixture_documents()
        contribution_document["contributions"][4]["synthetic_alumni_id"] = \
            contribution_document["contributions"][0]["synthetic_alumni_id"]
        with self.assertRaisesRegex(TOOL.ImporterError, "more than four"):
            TOOL.validate_documents(contribution_document, account_document["accounts"],
                                    expected_contribution_fingerprint=TOOL.contribution_fingerprint(contribution_document),
                                    expected_account_fingerprint=ACCOUNT_TOOL.dataset_fingerprint(account_document["accounts"]),
                                    account_tool=ACCOUNT_TOOL)

    def test_duplicate_account_identity_source_is_rejected(self):
        contribution_document, account_document = fixture_documents()
        account_document["accounts"][1]["synthetic_id"] = account_document["accounts"][0]["synthetic_id"]
        account_document["accounts"][1]["signup_request"]["email"] = \
            account_document["accounts"][0]["signup_request"]["email"]
        account_document["accounts"][1]["email"] = account_document["accounts"][0]["email"]
        with self.assertRaisesRegex(TOOL.ImporterError, "duplicate alumni mappings"):
            TOOL.validate_documents(contribution_document, account_document["accounts"],
                                    expected_contribution_fingerprint=TOOL.contribution_fingerprint(contribution_document),
                                    expected_account_fingerprint=ACCOUNT_TOOL.dataset_fingerprint(account_document["accounts"]),
                                    account_tool=ACCOUNT_TOOL)

    def test_unknown_consent_field_is_rejected(self):
        contribution_document, account_document = fixture_documents()
        contribution_document["contributions"][0]["request"]["studentVisibilityConsent"] = True
        with self.assertRaisesRegex(TOOL.ImporterError, "unsupported fields"):
            TOOL.validate_documents(contribution_document, account_document["accounts"],
                                    expected_contribution_fingerprint=TOOL.contribution_fingerprint(contribution_document),
                                    expected_account_fingerprint=ACCOUNT_TOOL.dataset_fingerprint(account_document["accounts"]),
                                    account_tool=ACCOUNT_TOOL)

    def test_dataset_rejects_non_draft_consent_and_inconsistent_owner_persona(self):
        contribution_document, account_document = fixture_documents()
        contribution_document["contributions"][0]["student_visibility_consent"] = True
        with self.assertRaisesRegex(TOOL.ImporterError, "draft-only"):
            TOOL.validate_documents(
                contribution_document, account_document["accounts"],
                expected_contribution_fingerprint=TOOL.contribution_fingerprint(contribution_document),
                expected_account_fingerprint=ACCOUNT_TOOL.dataset_fingerprint(account_document["accounts"]),
                account_tool=ACCOUNT_TOOL,
            )
        contribution_document, account_document = fixture_documents()
        contribution_document["contributions"][1]["request"]["companyName"] = "Other Product Co"
        with self.assertRaisesRegex(TOOL.ImporterError, "changes its owner's"):
            TOOL.validate_documents(
                contribution_document, account_document["accounts"],
                expected_contribution_fingerprint=TOOL.contribution_fingerprint(contribution_document),
                expected_account_fingerprint=ACCOUNT_TOOL.dataset_fingerprint(account_document["accounts"]),
                account_tool=ACCOUNT_TOOL,
            )

    def test_create_payload_is_exact_request_without_metadata_or_lifecycle_fields(self):
        _, _, dataset = validated_fixture()
        record = dataset.records[0]
        payload = json.loads(TOOL.canonical_json(record.request))
        self.assertEqual(payload, record.request)
        self.assertEqual(set(payload), TOOL.REQUEST_FIELDS.intersection(record.request))
        self.assertNotIn("synthetic_contribution_id", payload)
        self.assertNotIn("synthetic_alumni_id", payload)
        self.assertNotIn("status", payload)
        self.assertNotIn("studentVisibilityConsent", payload)
        self.assertNotIn("aiRetrievalConsent", payload)

    def test_invalid_payload_is_rejected(self):
        contribution_document, account_document = fixture_documents()
        contribution_document["contributions"][0]["request"]["category"] = "NOT_A_CATEGORY"
        with self.assertRaisesRegex(TOOL.ImporterError, "unsupported contribution category"):
            TOOL.validate_documents(contribution_document, account_document["accounts"],
                                    expected_contribution_fingerprint=TOOL.contribution_fingerprint(contribution_document),
                                    expected_account_fingerprint=ACCOUNT_TOOL.dataset_fingerprint(account_document["accounts"]),
                                    account_tool=ACCOUNT_TOOL)

    def test_unhashable_enum_value_is_rejected_without_traceback(self):
        contribution_document, account_document = fixture_documents()
        contribution_document["contributions"][0]["request"]["category"] = ["INTERVIEW_EXPERIENCE"]
        with self.assertRaisesRegex(TOOL.ImporterError, "unsupported contribution category"):
            TOOL.validate_documents(contribution_document, account_document["accounts"],
                                    expected_contribution_fingerprint=TOOL.contribution_fingerprint(contribution_document),
                                    expected_account_fingerprint=ACCOUNT_TOOL.dataset_fingerprint(account_document["accounts"]),
                                    account_tool=ACCOUNT_TOOL)

    def test_dataset_source_passwords_are_not_reported_or_used_for_auth(self):
        contribution_document, account_document, dataset = validated_fixture()
        output = json.dumps({"records": [(r.source_id, r.alumni_id) for r in dataset.records]})
        self.assertNotIn("NEVER-PRINT-SOURCE-PASSWORD", output)
        self.assertNotIn("password", output.casefold())

    def test_actual_cli_dry_run_has_zero_http_and_never_prints_source_passwords(self):
        _, _, dataset = validated_fixture()
        empty = TOOL.empty_state(dataset)
        output = io.StringIO()
        with mock.patch.object(TOOL, "_load_source_files", return_value=(dataset, ACCOUNT_TOOL)), \
                mock.patch.object(TOOL, "load_state", return_value=(empty, False)), \
                mock.patch.object(TOOL, "http_request") as request, \
                mock.patch.object(TOOL, "import_execution_lock") as lock, \
                mock.patch.object(TOOL, "prepare_import_execution_lock_file") as prepare_lock, \
                mock.patch.object(TOOL, "save_state") as save_state, \
                mock.patch.object(TOOL, "execute_import") as execute:
            with contextlib.redirect_stdout(output):
                result = TOOL.run(["--dry-run"])
        self.assertEqual(result, 0)
        self.assertIn("Contribution records validated: 200/200", output.getvalue())
        self.assertIn("HTTP requests=0; database writes=0", output.getvalue())
        self.assertNotIn("NEVER-PRINT-SOURCE-PASSWORD", output.getvalue())
        self.assertEqual(request.call_count, 0)
        lock.assert_not_called()
        prepare_lock.assert_not_called()
        save_state.assert_not_called()
        execute.assert_not_called()


class TargetAndFlagsTests(unittest.TestCase):
    def test_only_exact_loopback_target_is_allowed(self):
        self.assertTrue(TOOL.is_exact_local_target("http://127.0.0.1:18080"))
        for target in (
            "http://localhost:18080", "http://127.0.0.1:3309", "https://127.0.0.1:18080",
            "http://127.0.0.1:18080/", "http://127.0.0.1:18080?x=1",
            "https://production.example/api", "http://10.0.0.2:18080",
        ):
            with self.subTest(target=target):
                self.assertFalse(TOOL.is_exact_local_target(target))

    def test_execute_requires_both_confirmation_flags(self):
        output = io.StringIO()
        with contextlib.redirect_stderr(output):
            self.assertEqual(TOOL.run(["--execute"]), 2)
            self.assertEqual(TOOL.run(["--confirm-local-test-contribution-import"]), 2)
        self.assertIn("both", output.getvalue())

    def test_wrong_target_stops_before_loading_sources_or_network(self):
        with mock.patch.object(TOOL, "_load_source_files") as load, \
                mock.patch.object(TOOL, "http_request") as request:
            with contextlib.redirect_stderr(io.StringIO()):
                self.assertEqual(TOOL.run(["--api-url", "https://production.example", "--execute",
                                           "--confirm-local-test-contribution-import"]), 2)
            load.assert_not_called()
            request.assert_not_called()

    def test_execution_acquires_lock_before_loading_import_state(self):
        _, _, dataset = validated_fixture()
        events = []

        @contextlib.contextmanager
        def locked(_root):
            events.append("lock")
            yield

        def load_state(_state_path, _root, _dataset):
            events.append("load_state")
            return TOOL.empty_state(dataset), False

        def execute(*args, **kwargs):
            events.append("execute")
            self.assertTrue(kwargs["lock_already_acquired"])
            return {"created": 0, "skipped": 50, "reconciled": 0, "unresolved": 0}

        with mock.patch.object(TOOL, "_load_source_files", return_value=(dataset, ACCOUNT_TOOL)), \
                mock.patch.object(TOOL, "import_execution_lock", side_effect=locked), \
                mock.patch.object(TOOL, "load_state", side_effect=load_state), \
                mock.patch.object(TOOL, "execute_import", side_effect=execute), \
                mock.patch.object(TOOL, "http_request") as request:
            with contextlib.redirect_stdout(io.StringIO()):
                result = TOOL.run([
                    "--execute",
                    "--confirm-local-test-contribution-import",
                ])

        self.assertEqual(result, 0)
        self.assertEqual(events, ["lock", "load_state", "execute"])
        request.assert_not_called()

    def test_execution_validation_failure_stops_before_post_requests(self):
        _, _, dataset = validated_fixture()
        with mock.patch.object(TOOL, "_load_source_files", return_value=(dataset, ACCOUNT_TOOL)), \
                mock.patch.object(TOOL, "import_execution_lock",
                                  side_effect=lambda *_: contextlib.nullcontext()), \
                mock.patch.object(TOOL, "load_state",
                                  side_effect=TOOL.ImporterError("invalid state")) as load_state, \
                mock.patch.object(TOOL, "execute_import") as execute, \
                mock.patch.object(TOOL, "http_request") as request:
            with contextlib.redirect_stdout(io.StringIO()), contextlib.redirect_stderr(io.StringIO()):
                result = TOOL.run([
                    "--execute",
                    "--confirm-local-test-contribution-import",
                ])

        self.assertEqual(result, 2)
        load_state.assert_called_once()
        execute.assert_not_called()
        request.assert_not_called()


class ImportExecutionLockTests(unittest.TestCase):
    def setUp(self):
        self.temporary = tempfile.TemporaryDirectory()
        self.addCleanup(self.temporary.cleanup)
        self.lock_path = Path(self.temporary.name) / TOOL.IMPORT_LOCK_FILENAME
        self.lock_path.write_bytes(b"\0")

    def test_lock_acquisition_and_normal_release(self):
        with TOOL.ImportExecutionLock(self.lock_path) as lock:
            self.assertTrue(lock._locked)
        self.assertFalse(lock._locked)
        with TOOL.ImportExecutionLock(self.lock_path):
            pass

    def test_second_process_is_rejected_while_first_holds_lock(self):
        script_dir = str(Path(TOOL.__file__).resolve().parent)
        child_code = (
            "import sys; sys.dont_write_bytecode=True; from pathlib import Path; "
            "sys.path.insert(0, sys.argv[2]); import import_dataset_v2_contributions as t; "
            "lock=t.ImportExecutionLock(Path(sys.argv[1])); "
            "\ntry: lock.acquire()\n"
            "except t.ImportLockBusy: print('BUSY')\n"
            "else: lock.release(); print('ACQUIRED'); sys.exit(3)\n"
        )
        with TOOL.ImportExecutionLock(self.lock_path):
            result = subprocess.run(
                [sys.executable, "-c", child_code, str(self.lock_path), script_dir],
                capture_output=True, text=True, check=False, timeout=15,
            )
            self.assertEqual(result.returncode, 0, result.stderr)
            self.assertEqual(result.stdout.strip(), "BUSY")

    def test_lock_releases_after_exception(self):
        with self.assertRaisesRegex(RuntimeError, "test failure"):
            with TOOL.ImportExecutionLock(self.lock_path):
                raise RuntimeError("test failure")
        with TOOL.ImportExecutionLock(self.lock_path):
            pass

    def test_lock_releases_after_keyboard_interrupt(self):
        with self.assertRaises(KeyboardInterrupt):
            with TOOL.ImportExecutionLock(self.lock_path):
                raise KeyboardInterrupt()
        with TOOL.ImportExecutionLock(self.lock_path):
            pass

    def test_process_exit_releases_kernel_lock_without_deleting_lock_file(self):
        script_dir = str(Path(TOOL.__file__).resolve().parent)
        child_code = (
            "import os, sys; sys.dont_write_bytecode=True; from pathlib import Path; "
            "sys.path.insert(0, sys.argv[2]); import import_dataset_v2_contributions as t; "
            "t.ImportExecutionLock(Path(sys.argv[1])).acquire(); os._exit(17)"
        )
        result = subprocess.run(
            [sys.executable, "-c", child_code, str(self.lock_path), script_dir],
            capture_output=True, text=True, check=False, timeout=15,
        )
        self.assertEqual(result.returncode, 17)
        self.assertTrue(self.lock_path.exists())
        self.assertEqual(self.lock_path.read_bytes(), b"\0")
        with TOOL.ImportExecutionLock(self.lock_path):
            pass

    def test_lock_file_preparation_is_private_and_does_not_create_import_state(self):
        root = Path(self.temporary.name)
        private = root / "local_test_data" / TOOL.PRIVATE_DIRECTORY
        private.mkdir(parents=True)
        with mock.patch.object(TOOL, "_load_account_tool", return_value=ACCOUNT_TOOL), \
                mock.patch.object(ACCOUNT_TOOL, "verify_import_private_directory", return_value=private), \
                mock.patch.object(ACCOUNT_TOOL, "_validate_import_private_path", return_value=private), \
                mock.patch.object(ACCOUNT_TOOL, "restrict_import_private_acl") as restrict, \
                mock.patch.object(ACCOUNT_TOOL, "verify_private_import_file") as verify:
            result = TOOL.prepare_import_execution_lock_file(root)
        self.assertEqual(result, private / TOOL.IMPORT_LOCK_FILENAME)
        self.assertEqual(result.read_bytes(), b"\0")
        restrict.assert_called_once_with(result, root, directory=False)
        verify.assert_called_once_with(result, root)
        self.assertFalse((private / TOOL.STATE_FILENAME).exists())

    def test_lock_failure_stops_before_api_or_import_state_work(self):
        root = Path(self.temporary.name)
        private = root / "local_test_data" / TOOL.PRIVATE_DIRECTORY
        state_path = private / TOOL.STATE_FILENAME
        credentials_path = private / TOOL.CREDENTIALS_FILENAME
        with mock.patch.object(TOOL, "_load_account_tool", return_value=ACCOUNT_TOOL), \
                mock.patch.object(ACCOUNT_TOOL, "_validate_import_private_path"), \
                mock.patch.object(TOOL, "import_execution_lock", side_effect=TOOL.ImportLockBusy("busy")), \
                mock.patch.object(TOOL, "prepare_state_storage") as prepare, \
                mock.patch.object(TOOL, "save_state") as save, \
                mock.patch.object(TOOL, "verify_import_secrets") as verify_secrets, \
                mock.patch.object(TOOL, "_preflight_accounts") as preflight, \
                mock.patch.object(TOOL, "http_request") as request:
            with self.assertRaises(TOOL.ImportLockBusy):
                TOOL.execute_import(
                    validated_fixture()[2], api_url=TOOL.EXPECTED_API_URL,
                    repository_root=root, state_path=state_path,
                    credentials_path=credentials_path, preflight_fn=TOOL._preflight_accounts,
                )
        prepare.assert_not_called()
        save.assert_not_called()
        verify_secrets.assert_not_called()
        preflight.assert_not_called()
        request.assert_not_called()
        self.assertFalse(state_path.exists())


class WindowsAclPolicyTests(unittest.TestCase):
    CURRENT = "S-1-5-21-100-200-300-1001"
    SYSTEM = "S-1-5-18"
    FULL = ACCOUNT_TOOL._WINDOWS_FULL_CONTROL_MASK

    def snapshot(self, *, directory=False):
        inheritance = 3 if directory else 0
        return {
            "ownerSid": self.CURRENT,
            "currentSid": self.CURRENT,
            "protected": True,
            "canonical": True,
            "rules": [
                {"sid": self.CURRENT, "type": "Allow", "rights": self.FULL,
                 "inherited": False, "inheritance": inheritance},
                {"sid": self.SYSTEM, "type": "Allow", "rights": self.FULL,
                 "inherited": False, "inheritance": inheritance},
            ],
        }

    def test_exact_current_user_and_system_acl_is_private(self):
        self.assertTrue(ACCOUNT_TOOL.evaluate_windows_acl(self.snapshot()))
        self.assertTrue(ACCOUNT_TOOL.evaluate_windows_acl(self.snapshot(directory=True), directory=True))

    def test_unexpected_ace_is_rejected(self):
        snapshot = self.snapshot()
        snapshot["rules"].append({
            "sid": "S-1-5-32-545", "type": "Allow", "rights": self.FULL,
            "inherited": False, "inheritance": 0,
        })
        self.assertFalse(ACCOUNT_TOOL.evaluate_windows_acl(snapshot))

    def test_deny_ace_is_rejected(self):
        snapshot = self.snapshot()
        snapshot["rules"][0]["type"] = "Deny"
        self.assertFalse(ACCOUNT_TOOL.evaluate_windows_acl(snapshot))

    def test_inheritance_enabled_or_inherited_ace_is_rejected(self):
        snapshot = self.snapshot()
        snapshot["protected"] = False
        self.assertFalse(ACCOUNT_TOOL.evaluate_windows_acl(snapshot))
        snapshot = self.snapshot()
        snapshot["rules"][0]["inherited"] = True
        self.assertFalse(ACCOUNT_TOOL.evaluate_windows_acl(snapshot))

    def test_noncanonical_acl_is_rejected(self):
        snapshot = self.snapshot()
        snapshot["canonical"] = False
        self.assertFalse(ACCOUNT_TOOL.evaluate_windows_acl(snapshot))

    def test_empty_acl_is_rejected(self):
        snapshot = self.snapshot()
        snapshot["rules"] = []
        self.assertFalse(ACCOUNT_TOOL.evaluate_windows_acl(snapshot))

    def test_owner_mismatch_is_rejected(self):
        snapshot = self.snapshot()
        snapshot["ownerSid"] = "S-1-5-21-999-999-999-1005"
        self.assertFalse(ACCOUNT_TOOL.evaluate_windows_acl(snapshot))

    def test_acl_inspection_access_denied_is_not_reported_as_private(self):
        with mock.patch.object(ACCOUNT_TOOL.shutil, "which", return_value="powershell.exe"), \
                mock.patch.object(ACCOUNT_TOOL.subprocess, "run", side_effect=PermissionError):
            with self.assertRaises(ACCOUNT_TOOL.AclInspectionError):
                ACCOUNT_TOOL.windows_acl_is_private(Path("C:/isolated/local_test_data/item"))

    def test_exact_acl_repair_uses_process_sid_and_removes_existing_entries(self):
        snapshot = self.snapshot(directory=True)
        results = [
            mock.Mock(returncode=0, stdout="ACL_REPAIRED"),
            mock.Mock(returncode=0, stdout=json.dumps(snapshot)),
        ]
        with tempfile.TemporaryDirectory() as temporary:
            directory = Path(temporary) / "local_test_data"
            directory.mkdir(parents=True)
            with mock.patch.object(ACCOUNT_TOOL.shutil, "which", return_value="powershell.exe"), \
                    mock.patch.object(ACCOUNT_TOOL.subprocess, "run", side_effect=results) as run:
                ACCOUNT_TOOL._restrict_windows_acl(directory, directory=True)
        command = run.call_args_list[0].args[0][-1]
        self.assertIn("WindowsIdentity]::GetCurrent().User", command)
        self.assertIn("RemoveAccessRuleAll", command)
        self.assertIn("SetOwner($sid)", command)
        self.assertNotIn("$env:USERNAME", command)

    def test_import_private_policy_requires_noninheriting_exact_acl_and_current_owner(self):
        snapshot = self.snapshot()
        self.assertTrue(ACCOUNT_TOOL.evaluate_import_private_windows_acl(snapshot, directory=True))
        for alteration in (
            lambda value: value["rules"].append({
                "sid": "S-1-5-32-545", "type": "Allow", "rights": self.FULL,
                "inherited": False, "inheritance": 0,
            }),
            lambda value: value["rules"][0].update(type="Deny"),
            lambda value: value.update(canonical=False),
            lambda value: value["rules"][0].update(rights=self.FULL | (1 << 30)),
        ):
            candidate = self.snapshot()
            alteration(candidate)
            self.assertFalse(ACCOUNT_TOOL.evaluate_import_private_windows_acl(candidate, directory=True))
        snapshot["rules"][0]["inheritance"] = 3
        self.assertFalse(ACCOUNT_TOOL.evaluate_import_private_windows_acl(snapshot, directory=True))
        snapshot = self.snapshot()
        snapshot["ownerSid"] = "S-1-5-18"
        self.assertFalse(ACCOUNT_TOOL.evaluate_import_private_windows_acl(snapshot, directory=True))

    def test_import_acl_script_changes_only_the_dacl_and_preserves_verified_owner(self):
        path = Path("C:/repo/local_test_data/dataset_v2_import_private")
        command = ACCOUNT_TOOL._import_private_acl_repair_script(path, directory=True)
        self.assertIn("Get-Acl -LiteralPath $p", command)
        self.assertIn("DirectorySecurity", command)
        self.assertIn("[System.IO.Directory]::SetAccessControl($p,$a)", command)
        self.assertIn("InheritanceFlags]::None", command)
        self.assertIn("owner.Value -ne $sid.Value", command)
        self.assertNotIn("Set-Acl", command)
        self.assertNotIn("SetOwner", command)
        self.assertNotIn("-Audit", command)
        self.assertNotIn("AuditRule", command)
        self.assertNotIn("Sacl", command)
        self.assertNotIn("SeSecurityPrivilege", command)
        self.assertNotIn("RemoveAccessRuleAll", command)
        self.assertNotIn("SetSecurityDescriptor", command)
        self.assertNotIn("-Recurse", command)
        self.assertNotIn("Get-ChildItem", command)
        self.assertNotIn("$env:USERNAME", command)

    def test_file_acl_script_uses_file_access_control_and_keeps_owner_policy(self):
        path = Path("C:/repo/local_test_data/dataset_v2_import_private/secret.tmp")
        command = ACCOUNT_TOOL._import_private_acl_repair_script(path, directory=False)
        self.assertIn("FileSecurity", command)
        self.assertIn("[System.IO.File]::SetAccessControl($p,$a)", command)
        self.assertIn("$owner.Value -ne 'S-1-5-18'", command)
        self.assertNotIn("SetOwner", command)
        self.assertNotIn("Set-Acl", command)

    def test_dacl_repair_success_uses_no_sacl_api(self):
        result = mock.Mock(returncode=0, stdout="ACL_REPAIRED", stderr="")
        with mock.patch.object(ACCOUNT_TOOL.subprocess, "run", return_value=result) as run:
            ACCOUNT_TOOL._run_import_private_acl_repair(
                Path("C:/isolated/private"), directory=True, powershell="powershell.exe",
            )
        self.assertEqual(run.call_args.kwargs["stderr"], ACCOUNT_TOOL.subprocess.PIPE)
        self.assertFalse(run.call_args.kwargs["shell"])
        script = run.call_args.args[0][-1]
        self.assertIn("[System.IO.Directory]::SetAccessControl", script)
        self.assertNotIn("Set-Acl", script)

    def test_dacl_repair_failure_reports_only_safe_exception_class(self):
        result = mock.Mock(
            returncode=5, stdout="",
            stderr="ACL_REPAIR_FAILED:PrivilegeNotHeldException",
        )
        with mock.patch.object(ACCOUNT_TOOL.subprocess, "run", return_value=result):
            with self.assertRaises(ACCOUNT_TOOL.AclVerificationError) as failure:
                ACCOUNT_TOOL._run_import_private_acl_repair(
                    Path("C:/isolated/private"), directory=True, powershell="powershell.exe",
                )
        self.assertIn("PrivilegeNotHeldException", str(failure.exception))
        self.assertNotIn("secret-path-must-not-escape", str(failure.exception))


class ImportPrivatePathScopeTests(unittest.TestCase):
    def test_acl_repair_rejects_shared_directory_and_unrelated_files(self):
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary)
            shared = root / "local_test_data"
            shared.mkdir()
            env_file = shared / "mentorax-backend.env"
            env_file.write_text("synthetic-fixture", encoding="utf-8")
            with self.assertRaises(ACCOUNT_TOOL.AclVerificationError):
                ACCOUNT_TOOL.restrict_import_private_acl(shared, root, directory=True)
            with self.assertRaises(ACCOUNT_TOOL.AclVerificationError):
                ACCOUNT_TOOL.restrict_import_private_acl(env_file, root)
            self.assertEqual(env_file.read_text(encoding="utf-8"), "synthetic-fixture")

    def test_private_directory_setup_targets_only_isolated_directory(self):
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary)
            shared = root / "local_test_data"
            shared.mkdir()
            unrelated = shared / "mentorax-mysql.env"
            unrelated.write_text("synthetic-fixture", encoding="utf-8")
            private = shared / TOOL.PRIVATE_DIRECTORY
            calls = []
            with mock.patch.object(ACCOUNT_TOOL, "_is_git_ignored", return_value=True), \
                    mock.patch.object(ACCOUNT_TOOL, "restrict_import_private_acl",
                                      side_effect=lambda path, repo, directory=False: calls.append((path, repo, directory))), \
                    mock.patch.object(ACCOUNT_TOOL, "windows_import_private_acl_is_private", return_value=True):
                result = ACCOUNT_TOOL.prepare_import_private_storage(root)
            self.assertEqual(result, private)
            if ACCOUNT_TOOL.os.name == "nt":
                self.assertEqual(calls, [(private, root, True)])
            else:
                self.assertEqual(calls, [])
            self.assertEqual(unrelated.read_text(encoding="utf-8"), "synthetic-fixture")
            self.assertTrue(shared.is_dir())

    def test_importer_state_acl_repair_targets_private_directory_only(self):
        _, _, dataset = validated_fixture()
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary)
            private = root / "local_test_data" / TOOL.PRIVATE_DIRECTORY
            private.mkdir(parents=True)
            state_path = private / TOOL.STATE_FILENAME
            calls = []
            with mock.patch.object(TOOL, "_git_ignored", return_value=True), \
                    mock.patch.object(TOOL, "_load_account_tool", return_value=ACCOUNT_TOOL), \
                    mock.patch.object(ACCOUNT_TOOL, "restrict_import_private_acl",
                                      side_effect=lambda path, repo, directory=False: calls.append((path, repo, directory))), \
                    mock.patch.object(ACCOUNT_TOOL, "verify_import_private_directory", return_value=private), \
                    mock.patch.object(ACCOUNT_TOOL, "_restrict_windows_acl") as shared_repair:
                TOOL._restrict_state_storage(state_path, root)
            self.assertEqual(calls, [(private, root, True)])
            shared_repair.assert_not_called()

    def test_import_private_file_allowlist_and_probe_names_are_exact(self):
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary)
            shared = root / "local_test_data"
            private = shared / TOOL.PRIVATE_DIRECTORY
            private.mkdir(parents=True)
            self.assertTrue(ACCOUNT_TOOL._validate_import_private_path(
                private / TOOL.STATE_FILENAME, root, directory=False,
            ))
            probe = private / f".{TOOL.STATE_FILENAME}.probe-0123456789abcdef0123456789abcdef"
            self.assertTrue(ACCOUNT_TOOL._validate_import_private_path(probe, root, directory=False))
            self.assertTrue(ACCOUNT_TOOL._validate_import_private_path(
                private / TOOL.IMPORT_LOCK_FILENAME, root, directory=False,
            ))
            with self.assertRaises(ACCOUNT_TOOL.AclVerificationError):
                ACCOUNT_TOOL._validate_import_private_path(private / "mentorax-backend.env", root, directory=False)

    def test_importer_secret_verification_checks_both_files_without_reading(self):
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary)
            private = root / "local_test_data" / TOOL.PRIVATE_DIRECTORY
            private.mkdir(parents=True)
            calls = []
            with mock.patch.object(TOOL, "_load_account_tool", return_value=ACCOUNT_TOOL), \
                    mock.patch.object(ACCOUNT_TOOL, "verify_private_import_file",
                                      side_effect=lambda path, repo: calls.append((path, repo))), \
                    mock.patch.object(Path, "read_text", side_effect=AssertionError("secret read too early")) as read:
                TOOL.verify_import_secrets(root)
            self.assertEqual(calls, [
                (private / TOOL.CREDENTIALS_FILENAME, root),
                (private / TOOL.PREFLIGHT_TOKEN_FILENAME, root),
            ])
            read.assert_not_called()

    def test_execute_import_rejects_legacy_shared_credential_path(self):
        _, _, dataset = validated_fixture()
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary)
            shared = root / "local_test_data"
            private = shared / TOOL.PRIVATE_DIRECTORY
            private.mkdir(parents=True)
            state_path = private / TOOL.STATE_FILENAME
            legacy_credentials = shared / TOOL.CREDENTIALS_FILENAME
            with mock.patch.object(TOOL, "_load_account_tool", return_value=ACCOUNT_TOOL), \
                    mock.patch.object(TOOL, "prepare_state_storage") as prepare:
                with self.assertRaisesRegex(TOOL.ImporterError, "outside the fixed private storage"):
                    TOOL.execute_import(
                        dataset, api_url=TOOL.EXPECTED_API_URL, repository_root=root,
                        state_path=state_path, credentials_path=legacy_credentials,
                        preflight_fn=TOOL._preflight_accounts,
                    )
            prepare.assert_not_called()

    def test_private_directory_rejects_unexpected_child_before_acl_repair(self):
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary)
            private = root / "local_test_data" / TOOL.PRIVATE_DIRECTORY
            private.mkdir(parents=True)
            (private / "unrelated.txt").write_text("synthetic", encoding="utf-8")
            with self.assertRaises(ACCOUNT_TOOL.AclVerificationError):
                ACCOUNT_TOOL.prepare_import_private_storage(root)

    def test_legacy_shared_paths_are_not_accepted_as_import_storage(self):
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary)
            shared = root / "local_test_data"
            shared.mkdir()
            legacy_state = shared / TOOL.STATE_FILENAME
            with mock.patch.object(TOOL, "_git_ignored", return_value=True):
                self.assertFalse(TOOL.verify_local_storage(legacy_state, root, must_exist=False))

    def test_private_file_verifier_rejects_hard_links(self):
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary)
            private = root / "local_test_data" / TOOL.PRIVATE_DIRECTORY
            private.mkdir(parents=True)
            credential = private / TOOL.CREDENTIALS_FILENAME
            state = private / TOOL.STATE_FILENAME
            credential.write_text("synthetic", encoding="utf-8")
            try:
                os.link(credential, state)
            except OSError as failure:
                self.skipTest(f"filesystem does not support synthetic hard links: {type(failure).__name__}")
            with mock.patch.object(ACCOUNT_TOOL, "verify_import_private_directory", return_value=private), \
                    mock.patch.object(ACCOUNT_TOOL, "_is_git_ignored", return_value=True):
                with self.assertRaisesRegex(ACCOUNT_TOOL.AclVerificationError, "single-link"):
                    ACCOUNT_TOOL.verify_private_import_file(state, root)

    def test_private_file_verifier_rejects_symlinks(self):
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary)
            private = root / "local_test_data" / TOOL.PRIVATE_DIRECTORY
            private.mkdir(parents=True)
            target = private / "target.txt"
            link = private / TOOL.CREDENTIALS_FILENAME
            target.write_text("synthetic", encoding="utf-8")
            try:
                link.symlink_to(target)
            except OSError as failure:
                self.skipTest(f"filesystem does not support synthetic symlinks: {type(failure).__name__}")
            with mock.patch.object(ACCOUNT_TOOL, "verify_import_private_directory", return_value=private), \
                    mock.patch.object(ACCOUNT_TOOL, "_is_git_ignored", return_value=True):
                with self.assertRaisesRegex(ACCOUNT_TOOL.AclVerificationError, "missing or unsafe"):
                    ACCOUNT_TOOL.verify_private_import_file(link, root)

    def test_private_directory_setup_rejects_reparse_or_symlink(self):
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary)
            shared = root / "local_test_data"
            shared.mkdir()
            outside = root / "outside"
            outside.mkdir()
            private = shared / TOOL.PRIVATE_DIRECTORY
            try:
                private.symlink_to(outside, target_is_directory=True)
            except OSError as failure:
                self.skipTest(f"filesystem does not support synthetic directory symlinks: {type(failure).__name__}")
            with self.assertRaises(ACCOUNT_TOOL.AclVerificationError):
                ACCOUNT_TOOL.prepare_import_private_storage(root)


class PreflightTokenSecurityTests(unittest.TestCase):
    def test_preflight_token_is_read_only_after_security_verification(self):
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary)
            directory = root / "local_test_data"
            directory.mkdir(parents=True)
            synthetic_token = "S" * 48
            (directory / "mentorax-preflight-token.txt").write_text(synthetic_token, encoding="utf-8")
            with mock.patch.object(ACCOUNT_TOOL, "_is_git_ignored", return_value=True), \
                    mock.patch.object(ACCOUNT_TOOL, "verify_private_local_file") as verify:
                value = ACCOUNT_TOOL.read_verification_token(root)
            verify.assert_called_once_with(directory / "mentorax-preflight-token.txt")
            self.assertEqual(value, synthetic_token)

    def test_preflight_token_acl_failure_stops_before_reading_contents(self):
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary)
            directory = root / "local_test_data"
            directory.mkdir(parents=True)
            token_path = directory / "mentorax-preflight-token.txt"
            with mock.patch.object(ACCOUNT_TOOL, "_is_git_ignored", return_value=True), \
                    mock.patch.object(
                        ACCOUNT_TOOL, "verify_private_local_file",
                        side_effect=ACCOUNT_TOOL.AclVerificationError("synthetic ACL failure"),
                    ), \
                    mock.patch.object(Path, "read_text", side_effect=AssertionError("token must not be read")) as read:
                with self.assertRaisesRegex(ACCOUNT_TOOL.DatasetError, "not protected") as error:
                    ACCOUNT_TOOL.read_verification_token(root)
            read.assert_not_called()
            self.assertNotIn("TOKEN", str(error.exception))
            self.assertEqual(token_path.name, "mentorax-preflight-token.txt")

    def test_token_acl_failure_blocks_preflight_http_request(self):
        with mock.patch.object(
                ACCOUNT_TOOL, "read_verification_token",
                side_effect=ACCOUNT_TOOL.DatasetError("local token ACL failed")), \
                mock.patch.object(ACCOUNT_TOOL.http.client, "HTTPConnection") as connection:
            result, error = ACCOUNT_TOOL.request_database_preflight(
                "http://127.0.0.1:18080", [], Path("C:/isolated-repo"),
            )
        self.assertIsNone(result)
        self.assertIn("ACL failed", error)
        connection.assert_not_called()

    def test_import_preflight_token_is_verified_before_read_and_uses_private_path(self):
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary)
            private = root / "local_test_data" / TOOL.PRIVATE_DIRECTORY
            private.mkdir(parents=True)
            token_path = private / ACCOUNT_TOOL.IMPORT_PREFLIGHT_TOKEN_FILE
            token_path.write_text("I" * 48, encoding="utf-8")
            events = []

            def verify(path, repo):
                events.append(("verify", path, repo))

            def read_text(path, *args, **kwargs):
                events.append(("read", path))
                return "I" * 48

            with mock.patch.object(ACCOUNT_TOOL, "_is_git_ignored", return_value=True), \
                    mock.patch.object(ACCOUNT_TOOL, "verify_private_import_file", side_effect=verify), \
                    mock.patch.object(Path, "read_text", read_text):
                token = ACCOUNT_TOOL.read_import_preflight_token(root)
            self.assertEqual(token, "I" * 48)
            self.assertEqual(events, [("verify", token_path, root), ("read", token_path)])

    def test_import_token_does_not_fall_back_to_shared_legacy_token(self):
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary)
            shared = root / "local_test_data"
            shared.mkdir()
            (shared / "mentorax-preflight-token.txt").write_text("L" * 48, encoding="utf-8")
            with mock.patch.object(ACCOUNT_TOOL, "_is_git_ignored", return_value=True), \
                    mock.patch.object(
                        ACCOUNT_TOOL, "verify_private_import_file",
                        side_effect=ACCOUNT_TOOL.AclVerificationError("synthetic missing private token"),
                    ), \
                    mock.patch.object(Path, "read_text", side_effect=AssertionError("no token read")) as read:
                with self.assertRaisesRegex(ACCOUNT_TOOL.DatasetError, "not protected"):
                    ACCOUNT_TOOL.read_import_preflight_token(root)
            read.assert_not_called()

    def test_private_token_acl_failure_blocks_http(self):
        with mock.patch.object(
                ACCOUNT_TOOL, "read_import_preflight_token",
                side_effect=ACCOUNT_TOOL.DatasetError("private token ACL failed")), \
                mock.patch.object(ACCOUNT_TOOL.http.client, "HTTPConnection") as connection:
            result, error = ACCOUNT_TOOL.request_database_preflight(
                "http://127.0.0.1:18080", [], Path("C:/isolated-repo"),
                private_import_storage=True,
            )
        self.assertIsNone(result)
        self.assertIn("private token ACL failed", error)
        connection.assert_not_called()


class StateProtectionTests(unittest.TestCase):
    def test_missing_credentials_are_rejected(self):
        _, _, dataset = validated_fixture()
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary)
            data_dir = root / "local_test_data" / TOOL.PRIVATE_DIRECTORY
            data_dir.mkdir(parents=True)
            if TOOL.os.name != "nt":
                data_dir.chmod(0o700)
            path = data_dir / TOOL.CREDENTIALS_FILENAME
            with mock.patch.object(TOOL, "_git_ignored", return_value=True), \
                    mock.patch.object(TOOL, "_file_is_private", return_value=True):
                with self.assertRaisesRegex(TOOL.ImporterError, "missing or unsafe"):
                    TOOL.load_credentials(path, root, dataset)

    def test_import_state_must_be_ignored_and_protected(self):
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary)
            directory = root / "local_test_data" / TOOL.PRIVATE_DIRECTORY
            directory.mkdir(parents=True)
            file = directory / TOOL.STATE_FILENAME
            file.write_text("{}", encoding="utf-8")
            if TOOL.os.name != "nt":
                directory.chmod(0o700)
                file.chmod(0o600)
            with mock.patch.object(TOOL, "_file_is_private", return_value=True):
                with mock.patch.object(TOOL, "_git_ignored", return_value=True):
                    self.assertTrue(TOOL.verify_local_storage(file, root, must_exist=True))
                with mock.patch.object(TOOL, "_git_ignored", return_value=False):
                    self.assertFalse(TOOL.verify_local_storage(file, root, must_exist=True))

    def test_missing_state_is_validated_without_creating_a_file(self):
        _, _, dataset = validated_fixture()
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary)
            directory = root / "local_test_data" / TOOL.PRIVATE_DIRECTORY
            directory.mkdir(parents=True)
            path = directory / TOOL.STATE_FILENAME
            with mock.patch.object(TOOL, "_git_ignored", return_value=True), \
                    mock.patch.object(TOOL, "_load_account_tool", return_value=ACCOUNT_TOOL), \
                    mock.patch.object(ACCOUNT_TOOL, "verify_import_private_directory", return_value=directory), \
                    mock.patch.object(TOOL, "_file_is_private", return_value=True):
                state, exists = TOOL.load_state(path, root, dataset, require_private_directory=True)
            self.assertFalse(exists)
            self.assertEqual(state, TOOL.empty_state(dataset))
            self.assertFalse(path.exists())

    def test_invalid_existing_state_is_rejected_before_any_import_request(self):
        _, _, dataset = validated_fixture()
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary)
            directory = root / "local_test_data" / TOOL.PRIVATE_DIRECTORY
            directory.mkdir(parents=True)
            path = directory / TOOL.STATE_FILENAME
            path.write_text("{}", encoding="utf-8")
            with mock.patch.object(TOOL, "_git_ignored", return_value=True), \
                    mock.patch.object(TOOL, "_load_account_tool", return_value=ACCOUNT_TOOL), \
                    mock.patch.object(ACCOUNT_TOOL, "verify_import_private_directory", return_value=directory), \
                    mock.patch.object(TOOL, "_file_is_private", return_value=True):
                with self.assertRaisesRegex(TOOL.ImporterError, "malformed"):
                    TOOL.load_state(path, root, dataset, require_private_directory=True)

    def test_atomic_state_probe_failure_aborts_safely(self):
        _, _, dataset = validated_fixture()
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary)
            directory = root / "local_test_data" / TOOL.PRIVATE_DIRECTORY
            directory.mkdir(parents=True)
            path = directory / TOOL.STATE_FILENAME
            with mock.patch.object(TOOL, "_atomic_write_json", side_effect=OSError("disk full")):
                with self.assertRaisesRegex(TOOL.ImporterError, "no API request was made"):
                    TOOL._preflight_atomic_state_storage(path, root, dataset, TOOL.empty_state(dataset))
            self.assertEqual(list(directory.iterdir()), [])

    def test_state_storage_preflight_probes_atomic_write_and_cleans_up(self):
        _, _, dataset = validated_fixture()
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary)
            directory = root / "local_test_data" / TOOL.PRIVATE_DIRECTORY
            directory.mkdir(parents=True)
            state_path = directory / TOOL.STATE_FILENAME
            with mock.patch.object(TOOL, "_git_ignored", return_value=True), \
                    mock.patch.object(TOOL, "_restrict_state_storage") as restrict, \
                    mock.patch.object(TOOL, "_file_is_private", return_value=True), \
                    mock.patch.object(TOOL, "_load_account_tool", return_value=ACCOUNT_TOOL), \
                    mock.patch.object(ACCOUNT_TOOL, "prepare_import_private_storage", return_value=directory) as prepare, \
                    mock.patch.object(ACCOUNT_TOOL, "verify_import_private_directory", return_value=directory), \
                    mock.patch.object(ACCOUNT_TOOL, "restrict_import_private_acl") as acl_repair, \
                    mock.patch.object(ACCOUNT_TOOL, "_restrict_windows_acl") as shared_acl_repair:
                state, exists = TOOL.prepare_state_storage(state_path, root, dataset)
            restrict.assert_called_once_with(state_path, root)
            prepare.assert_called_once_with(root)
            self.assertFalse(exists)
            self.assertEqual(state, TOOL.empty_state(dataset))
            self.assertFalse(state_path.exists())
            self.assertEqual(list(directory.iterdir()), [])
            if TOOL.os.name == "nt":
                acl_repair.assert_called_once()
            shared_acl_repair.assert_not_called()

    def test_credential_acl_failure_stops_before_reading_file(self):
        _, _, dataset = validated_fixture()
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary)
            directory = root / "local_test_data" / TOOL.PRIVATE_DIRECTORY
            directory.mkdir(parents=True)
            path = directory / TOOL.CREDENTIALS_FILENAME
            path.write_text("SYNTHETIC_NOT_A_REAL_CREDENTIAL", encoding="utf-8")
            with mock.patch.object(TOOL, "_git_ignored", return_value=True), \
                    mock.patch.object(TOOL, "_load_account_tool", return_value=ACCOUNT_TOOL), \
                    mock.patch.object(ACCOUNT_TOOL, "verify_import_private_directory", return_value=directory), \
                    mock.patch.object(TOOL, "_file_is_private", side_effect=TOOL.AclInspectionError()), \
                    mock.patch.object(Path, "read_text", side_effect=AssertionError("credentials must not be read")) as read:
                with self.assertRaises(TOOL.AclInspectionError):
                    TOOL.load_credentials(path, root, dataset)
            read.assert_not_called()

    def test_state_is_written_atomically_with_private_mode_and_no_secrets(self):
        _, _, dataset = validated_fixture()
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary)
            directory = root / "local_test_data" / TOOL.PRIVATE_DIRECTORY
            directory.mkdir(parents=True)
            if TOOL.os.name != "nt":
                directory.chmod(0o700)
            path = directory / TOOL.STATE_FILENAME
            state = TOOL.empty_state(dataset)
            state["records"].append(TOOL.state_entry(dataset.records[0], 900, "CONFIRMED"))
            with mock.patch.object(TOOL, "_git_ignored", return_value=True):
                if TOOL.os.name == "nt":
                    patches = (
                        mock.patch.object(TOOL, "_restrict_state_storage"),
                        mock.patch.object(TOOL, "_file_is_private", return_value=True),
                        mock.patch.object(TOOL, "_load_account_tool", return_value=ACCOUNT_TOOL),
                        mock.patch.object(ACCOUNT_TOOL, "restrict_import_private_acl"),
                    )
                else:
                    patches = (contextlib.nullcontext(), contextlib.nullcontext(),
                               contextlib.nullcontext(), contextlib.nullcontext())
                with patches[0], patches[1], patches[2], patches[3]:
                    TOOL.save_state(path, root, dataset, state)
            saved = json.loads(path.read_text(encoding="utf-8"))
            self.assertEqual(saved["records"][0]["generatedContributionId"], 900)
            self.assertNotIn("password", json.dumps(saved).casefold())
            self.assertNotIn("token", json.dumps(saved).casefold())
            self.assertFalse(path.with_name(path.name + ".tmp").exists())
            if TOOL.os.name != "nt":
                self.assertEqual(path.stat().st_mode & 0o777, 0o600)

    def test_state_rejects_duplicate_and_stale_mapping(self):
        _, _, dataset = validated_fixture()
        state = TOOL.empty_state(dataset)
        record = dataset.records[0]
        state["records"] = [TOOL.state_entry(record, 100, "CONFIRMED")]
        state["records"].append(dict(state["records"][0]))
        with self.assertRaisesRegex(TOOL.ImporterError, "duplicate source"):
            TOOL.validate_state_document(state, dataset)
        state = TOOL.empty_state(dataset)
        state["datasetFingerprint"] = "0" * 64
        with self.assertRaisesRegex(TOOL.ImporterError, "stale"):
            TOOL.validate_state_document(state, dataset)

    def test_state_rejects_reused_generated_id(self):
        _, _, dataset = validated_fixture()
        state = TOOL.empty_state(dataset)
        state["records"] = [
            TOOL.state_entry(dataset.records[0], 600, "CONFIRMED"),
            TOOL.state_entry(dataset.records[1], 600, "CONFIRMED"),
        ]
        with self.assertRaisesRegex(TOOL.ImporterError, "duplicate generated ID"):
            TOOL.validate_state_document(state, dataset)

    def test_unresolved_state_is_reportable_but_not_a_verified_mapping(self):
        _, _, dataset = validated_fixture()
        state = TOOL.empty_state(dataset)
        state["records"] = [TOOL.unresolved_state_entry(dataset.records[0])]
        TOOL.validate_state_document(state, dataset)
        self.assertEqual(TOOL.state_summary(state), (0, 0, 1))

    def test_state_cannot_contain_passwords_or_tokens(self):
        _, _, dataset = validated_fixture()
        state = TOOL.empty_state(dataset)
        state["apiToken"] = "DO_NOT_PERSIST_TOKEN"
        with self.assertRaisesRegex(TOOL.ImporterError, "unsupported fields"):
            TOOL.validate_state_document(state, dataset)


class ReconciliationTests(unittest.TestCase):
    def test_already_imported_record_skips_only_after_exact_verified_reconciliation(self):
        _, _, dataset = validated_fixture()
        record = dataset.records[0]
        response = api_contribution(record, 501)
        mapping = TOOL.state_entry(record, 501, "CONFIRMED")
        action, row = TOOL.reconcile_record(record, [response], mapping)
        self.assertEqual(action, "SKIP_CONFIRMED")
        self.assertIsNone(row)
        with self.assertRaisesRegex(TOOL.ImporterError, "did not reconcile"):
            TOOL.reconcile_record(record, [], mapping)

    def test_exact_existing_draft_without_state_is_reconciled_not_reposted(self):
        _, _, dataset = validated_fixture()
        record = dataset.records[0]
        action, row = TOOL.reconcile_record(record, [api_contribution(record, 502)], None)
        self.assertEqual(action, "RECONCILE_EXISTING")
        self.assertEqual(row["id"], 502)

    def test_published_or_consented_existing_payload_is_never_reconciled(self):
        _, _, dataset = validated_fixture()
        record = dataset.records[0]
        response = api_contribution(record, 503)
        response["status"] = "PUBLISHED"
        with self.assertRaisesRegex(TOOL.ImporterError, "not an unambiguous draft"):
            TOOL.reconcile_record(record, [response], None)

    def test_partial_state_is_resumable_only_for_verified_records(self):
        _, _, dataset = validated_fixture()
        state = TOOL.empty_state(dataset)
        record = dataset.records[0]
        state["records"].append(TOOL.state_entry(record, 504, "CONFIRMED"))
        TOOL.validate_state_document(state, dataset)
        self.assertEqual(TOOL.reconcile_record(record, [api_contribution(record, 504)],
                                               TOOL.state_index(state)[record.source_id])[0], "SKIP_CONFIRMED")
        self.assertEqual(TOOL.reconcile_record(dataset.records[1], [], None)[0], "CREATE")

    def test_owner_reconciliation_matches_four_records_and_partial_state_safely(self):
        _, _, dataset = validated_fixture()
        records = list(dataset.records[:4])
        first = api_contribution(records[0], 801)
        third = api_contribution(records[2], 803)
        state = {records[0].source_id: TOOL.state_entry(records[0], 801, "CONFIRMED")}
        plans = TOOL.reconcile_owner(records, [first, third], state)
        self.assertEqual(plans[records[0].source_id], ("SKIP_CONFIRMED", None))
        self.assertEqual(plans[records[1].source_id], ("CREATE", None))
        self.assertEqual(plans[records[2].source_id][0], "RECONCILE_EXISTING")
        self.assertEqual(plans[records[3].source_id], ("CREATE", None))
        with self.assertRaisesRegex(TOOL.ImporterError, "Duplicate matching"):
            TOOL.reconcile_owner(records, [first, dict(first)], state)
        unsafe = api_contribution(records[1], 802)
        unsafe["studentVisibilityConsent"] = True
        with self.assertRaisesRegex(TOOL.ImporterError, "not an unambiguous draft"):
            TOOL.reconcile_owner(records, [first, unsafe], state)

    def test_owner_snapshots_authenticate_once_per_identity(self):
        _, _, dataset = validated_fixture()
        credentials = {record.email.casefold(): "P" * 43 for record in dataset.records}
        with mock.patch.object(TOOL, "login_owner", return_value="header.payload.signature") as login, \
                mock.patch.object(TOOL, "list_owner_contributions", return_value=[]) as listing:
            tokens, snapshots = TOOL._load_all_owner_snapshots(dataset, credentials, lambda *_: None)
        self.assertEqual(len(tokens), 50)
        self.assertEqual(len(snapshots), 50)
        self.assertEqual(login.call_count, 50)
        self.assertEqual(listing.call_count, 50)

    def test_resume_reconciles_all_owner_records_before_any_post(self):
        _, _, dataset = validated_fixture()
        state = TOOL.empty_state(dataset)
        snapshots = {}
        tokens = {}
        records_by_owner = {}
        for record in dataset.records:
            records_by_owner.setdefault(record.alumni_id, []).append(record)
        next_id = 1000
        for owner_id, records in records_by_owner.items():
            snapshots[owner_id] = []
            tokens[owner_id] = f"header.payload.signature-{len(tokens) + 1}"
            for record in records:
                next_id += 1
                state["records"].append(TOOL.state_entry(record, next_id, "CONFIRMED"))
                snapshots[owner_id].append(api_contribution(record, next_id))
        TOOL.validate_state_document(state, dataset)
        credentials = {record.email.casefold(): "P" * 43 for record in dataset.records}
        with mock.patch.object(TOOL, "_load_account_tool", return_value=ACCOUNT_TOOL), \
                mock.patch.object(ACCOUNT_TOOL, "_validate_import_private_path"), \
                mock.patch.object(TOOL, "prepare_state_storage", return_value=(state, True)), \
                mock.patch.object(TOOL, "verify_import_secrets"), \
                mock.patch.object(TOOL, "load_credentials", return_value=credentials), \
                mock.patch.object(TOOL, "_preflight_accounts"), \
                mock.patch.object(TOOL, "_load_all_owner_snapshots", return_value=(tokens, snapshots)), \
                mock.patch.object(TOOL, "import_execution_lock", side_effect=lambda *_: contextlib.nullcontext()), \
                mock.patch.object(TOOL, "http_request") as request:
            result = TOOL.execute_import(
                dataset, api_url=TOOL.EXPECTED_API_URL, repository_root=Path("C:/repo"),
                state_path=Path("C:/repo/local_test_data/dataset_v2_import_private/dataset_v2_contribution_import_state.json"),
                credentials_path=Path("C:/repo/local_test_data/dataset_v2_import_private/dataset_v2_test_credentials.json"),
                preflight_fn=TOOL._preflight_accounts,
            )
        self.assertEqual(result["skipped"], 200)
        self.assertEqual(result["created"], 0)
        request.assert_not_called()


class FailureHandlingTests(unittest.TestCase):
    def setUp(self):
        _, _, self.dataset = validated_fixture()
        self.root = Path("C:/repo")
        self.state_path = self.root / "local_test_data" / TOOL.PRIVATE_DIRECTORY / TOOL.STATE_FILENAME
        self.credentials_path = self.root / "local_test_data" / TOOL.PRIVATE_DIRECTORY / TOOL.CREDENTIALS_FILENAME

    def run_with_ambiguous_post(self, *, post_response=None, detail_response=None):
        record = self.dataset.records[0]
        state = TOOL.empty_state(self.dataset)
        posts = []
        with mock.patch.object(TOOL, "_load_account_tool", return_value=ACCOUNT_TOOL), \
                mock.patch.object(ACCOUNT_TOOL, "_validate_import_private_path"), \
                mock.patch.object(TOOL, "prepare_state_storage", return_value=(state, False)), \
                mock.patch.object(TOOL, "verify_import_secrets"), \
                mock.patch.object(TOOL, "load_credentials", return_value={r.email.casefold(): "P" * 43 for r in self.dataset.records}), \
                mock.patch.object(TOOL, "_load_all_owner_snapshots", return_value=(
                    {r.alumni_id: "header.payload.signature" for r in self.dataset.records},
                    {r.alumni_id: [] for r in self.dataset.records})), \
                mock.patch.object(TOOL, "_preflight_accounts"), \
                mock.patch.object(TOOL, "list_owner_contributions", side_effect=[[], []]), \
                mock.patch.object(TOOL, "import_execution_lock", side_effect=lambda *_: contextlib.nullcontext()), \
                mock.patch.object(TOOL, "save_state"):
            def transport(method, path, *, body=None, bearer_token=None):
                if method == "POST":
                    posts.append((method, path, body))
                    if isinstance(post_response, Exception):
                        raise post_response
                    return post_response or TOOL.ApiResponse(201, json.dumps(api_contribution(record, 701)).encode())
                if path.endswith("/701"):
                    if isinstance(detail_response, Exception):
                        raise detail_response
                    return detail_response or TOOL.ApiResponse(200, json.dumps(api_contribution(record, 701)).encode())
                raise AssertionError("unexpected network call")
            with self.assertRaises(TOOL.ImporterError):
                TOOL.execute_import(self.dataset, api_url=TOOL.EXPECTED_API_URL,
                                    repository_root=self.root, state_path=self.state_path,
                                    credentials_path=self.credentials_path, preflight_fn=TOOL._preflight_accounts,
                                    transport=transport)
        return posts

    def test_state_preflight_failure_stops_before_any_api_request(self):
        events = []
        with mock.patch.object(TOOL, "_load_account_tool", return_value=ACCOUNT_TOOL), \
                mock.patch.object(ACCOUNT_TOOL, "_validate_import_private_path"), \
                mock.patch.object(TOOL, "prepare_state_storage",
                                  side_effect=TOOL.ImporterError("state storage unavailable")) as prepare, \
                mock.patch.object(TOOL, "import_execution_lock", side_effect=lambda *_: contextlib.nullcontext()), \
                mock.patch.object(TOOL, "_preflight_accounts") as preflight:
            with self.assertRaisesRegex(TOOL.ImporterError, "state storage unavailable"):
                TOOL.execute_import(
                    self.dataset, api_url=TOOL.EXPECTED_API_URL, repository_root=self.root,
                    state_path=self.state_path, credentials_path=self.credentials_path,
                    preflight_fn=lambda *args: events.append("preflight"),
                    transport=lambda *args, **kwargs: events.append("request"),
                )
        prepare.assert_called_once()
        preflight.assert_not_called()
        self.assertEqual(events, [])

    def test_state_preparation_precedes_credentials_and_preflight(self):
        events = []

        def preflight(*args):
            events.append("preflight")
            raise TOOL.ImporterError("stop after order check")

        with mock.patch.object(TOOL, "_load_account_tool", return_value=ACCOUNT_TOOL), \
                mock.patch.object(ACCOUNT_TOOL, "_validate_import_private_path"), \
                mock.patch.object(TOOL, "prepare_state_storage",
                                  side_effect=lambda *args: (events.append("state"),
                                                            TOOL.empty_state(self.dataset), False)[1:]), \
                mock.patch.object(TOOL, "load_credentials",
                                  side_effect=lambda *args: (events.append("credentials"), {})[1]), \
                mock.patch.object(TOOL, "verify_import_secrets",
                                  side_effect=lambda *args: events.append("secret ACLs")), \
                mock.patch.object(TOOL, "import_execution_lock", side_effect=lambda *_: contextlib.nullcontext()):
            with self.assertRaisesRegex(TOOL.ImporterError, "order check"):
                TOOL.execute_import(
                    self.dataset, api_url=TOOL.EXPECTED_API_URL, repository_root=self.root,
                    state_path=self.state_path, credentials_path=self.credentials_path,
                    preflight_fn=preflight, transport=lambda *args, **kwargs: events.append("request"),
                )
        self.assertEqual(events, ["state", "secret ACLs", "credentials", "preflight"])

    def test_verified_state_write_failure_identifies_mapping_without_secrets(self):
        record = self.dataset.records[0]
        state = TOOL.empty_state(self.dataset)
        verified = api_contribution(record, 987)
        with mock.patch.object(TOOL, "save_state", side_effect=TOOL.ImporterError("private detail")):
            with self.assertRaises(TOOL.ImporterError) as failure:
                TOOL._persist_state_entry(
                    state, record, verified, "CONFIRMED", self.state_path,
                    self.root, self.dataset,
                )
        message = str(failure.exception)
        self.assertIn(record.source_id, message)
        self.assertIn(record.alumni_id, message)
        self.assertIn("987", message)
        self.assertIn("read-only owner reconciliation", message)
        self.assertNotIn("private detail", message)
        self.assertNotIn("password", message.casefold())
        self.assertNotIn("token", message.casefold())

    def test_ambiguous_post_stops_and_never_retries(self):
        posts = self.run_with_ambiguous_post(post_response=OSError("secret-looking simulated transport detail"))
        self.assertEqual(len(posts), 1)
        self.assertEqual(posts[0][1], "/api/alumni/knowledge")

    def test_post_create_verification_failure_stops_before_next_record(self):
        posts = self.run_with_ambiguous_post(detail_response=TOOL.ApiResponse(200, b"{}"))
        self.assertEqual(len(posts), 1)

    def test_failure_messages_do_not_echo_passwords_or_tokens(self):
        _, _, dataset = validated_fixture()
        secret_password = "PASSWORD_MUST_NOT_APPEAR"
        secret_token = "TOKEN_MUST_NOT_APPEAR"
        response = TOOL.ApiResponse(401, b"credential details not safe to print")
        with self.assertRaises(TOOL.ImporterError) as failure:
            TOOL.login_owner(dataset.records[0], secret_password,
                             lambda *args, **kwargs: response)
        self.assertNotIn(secret_password, str(failure.exception))
        self.assertNotIn(secret_token, str(failure.exception))

    def test_login_reuses_current_raw_jwt_and_owner_identity_contract(self):
        record = self.dataset.records[0]
        token = "header.payload.signature"
        seen = []

        def transport(method, path, *, body=None, bearer_token=None):
            seen.append((method, path, body, bearer_token))
            if method == "POST":
                request = json.loads(body)
                self.assertEqual(request, {"email": record.email, "password": "P" * 43, "role": "ALUMNI"})
                return TOOL.ApiResponse(200, token.encode())
            return TOOL.ApiResponse(200, json.dumps({
                "email": record.email, "role": "ALUMNI", "status": "APPROVED",
            }).encode())

        self.assertEqual(TOOL.login_owner(record, "P" * 43, transport), token)
        self.assertEqual(seen[1][3], token)
        self.assertNotIn(token, str(seen[0][2]))


if __name__ == "__main__":
    unittest.main()
