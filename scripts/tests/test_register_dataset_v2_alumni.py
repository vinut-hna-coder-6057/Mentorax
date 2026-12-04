import contextlib
import importlib.util
import io
import json
import tempfile
import unittest
from pathlib import Path
from unittest import mock


SCRIPT = Path(__file__).resolve().parents[1] / "register_dataset_v2_alumni.py"
SPEC = importlib.util.spec_from_file_location("dataset_registration", SCRIPT)
TOOL = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(TOOL)


def synthetic_accounts():
    return [
        {
            "synthetic_id": f"SYN_ALUMNI_{index:03d}",
            "name": f"Synthetic Person {index}",
            "email": f"alumni{index:03d}@example.com",
            "role": "ALUMNI",
            "is_synthetic": True,
            "signup_request": {
                "name": f"Synthetic Person {index}",
                "email": f"alumni{index:03d}@example.com",
                "role": "ALUMNI",
                "company": "Example",
                "jobRole": "Engineer",
                "bio": "Synthetic fixture",
                "password": "DO_NOT_PRINT_THIS_PASSWORD",
            },
        }
        for index in range(1, 51)
    ]


def verified_preflight():
    return {
        "profile": "local-test",
        "host": "127.0.0.1",
        "port": 3309,
        "schema": "mentorax_test",
        "tlsActive": True,
        "flywayEnabled": True,
        "flywayVersion": "27",
        "appliedMigrations": 20,
        "pendingMigrations": 0,
        "totalDatabaseUsers": 0,
        "totalDatasetAccounts": 50,
        "existingMatchingAccounts": [],
        "notYetRegisteredEmails": [a["email"] for a in synthetic_accounts()],
        "unexpectedExistingUsers": [],
        "duplicateDatasetEmails": [],
        "identityMismatchEmails": [],
    }


class FakeResponse:
    status = 200

    def __init__(self, value):
        self.value = json.dumps(value).encode("utf-8")

    def read(self, _limit=-1):
        return self.value


class FakeSocket:
    def __init__(self, peer="127.0.0.1"):
        self.peer = peer

    def getpeername(self):
        return self.peer, 47000


class FakeConnection:
    response_value = verified_preflight()
    peer = "127.0.0.1"
    last_request = None

    def __init__(self, host, port, timeout):
        self.host, self.port, self.timeout = host, port, timeout
        self.sock = FakeSocket(self.peer)

    def connect(self):
        pass

    def request(self, method, path, body, headers):
        type(self).last_request = method, path, body, headers

    def getresponse(self):
        return FakeResponse(self.response_value)

    def close(self):
        pass


class DatasetValidationTests(unittest.TestCase):
    def test_accepts_exact_fifty_synthetic_alumni(self):
        with tempfile.TemporaryDirectory() as directory:
            dataset = Path(directory) / "accounts.json"
            dataset.write_text(json.dumps({"accounts": synthetic_accounts()}), encoding="utf-8")
            accounts, problems, unsupported, duplicates = TOOL.load_and_validate(dataset)
        self.assertEqual(50, len(accounts))
        self.assertEqual([], problems)
        self.assertEqual([], unsupported)
        self.assertEqual([], duplicates)

    def test_dataset_fingerprint_ignores_embedded_passwords_and_binds_profile_data(self):
        records = synthetic_accounts()
        original = TOOL.dataset_fingerprint(records)
        records[0]["password"] = "different-unused-value"
        records[0]["signup_request"]["password"] = "different-unused-value"
        self.assertEqual(original, TOOL.dataset_fingerprint(records))
        records[0]["signup_request"]["bio"] = "Changed profile content"
        self.assertNotEqual(original, TOOL.dataset_fingerprint(records))

    def test_rejects_email_outside_pinned_synthetic_domain(self):
        records = synthetic_accounts()
        records[0]["email"] = "person@outside.test"
        records[0]["signup_request"]["email"] = "person@outside.test"
        with tempfile.TemporaryDirectory() as directory:
            dataset = Path(directory) / "accounts.json"
            dataset.write_text(json.dumps({"accounts": records}), encoding="utf-8")
            _, problems, _, _ = TOOL.load_and_validate(dataset)
        self.assertTrue(any("approved synthetic domain" in problem for problem in problems))

    def test_rejects_identity_mismatch_and_duplicate_dataset_email(self):
        records = synthetic_accounts()
        records[1]["signup_request"]["name"] = "Different Name"
        records[1]["signup_request"]["email"] = records[0]["email"]
        with tempfile.TemporaryDirectory() as directory:
            dataset = Path(directory) / "accounts.json"
            dataset.write_text(json.dumps({"accounts": records}), encoding="utf-8")
            _, problems, _, duplicates = TOOL.load_and_validate(dataset)
        self.assertTrue(any("name do not match" in problem for problem in problems))
        self.assertEqual(["alumni001@example.com"], duplicates)

    def test_rejects_non_synthetic_or_wrong_role(self):
        records = synthetic_accounts()
        records[0]["is_synthetic"] = False
        records[1]["signup_request"]["role"] = "STUDENT"
        with tempfile.TemporaryDirectory() as directory:
            dataset = Path(directory) / "accounts.json"
            dataset.write_text(json.dumps({"accounts": records}), encoding="utf-8")
            _, problems, _, _ = TOOL.load_and_validate(dataset)
        self.assertTrue(any("is_synthetic must be true" in problem for problem in problems))
        self.assertTrue(any("roles must be ALUMNI" in problem for problem in problems))


class LocalTargetAndDatabasePreflightTests(unittest.TestCase):
    def test_rejects_remote_hosts_wrong_ports_and_paths(self):
        for url in (
            "https://localhost:18080",
            "http://example.com:18080",
            "http://localhost:8080",
            "http://localhost:18080/other",
        ):
            with self.subTest(url=url):
                self.assertFalse(TOOL.is_permitted_local_api(url))
        self.assertTrue(TOOL.is_permitted_local_api("http://127.0.0.1:18080"))

    def test_preflight_posts_only_to_readonly_route_with_token(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            local = root / "local_test_data"
            local.mkdir()
            (local / "mentorax-preflight-token.txt").write_text("T" * 48, encoding="utf-8")
            FakeConnection.response_value = verified_preflight()
            FakeConnection.peer = "127.0.0.1"
            with mock.patch.object(TOOL, "_is_git_ignored", return_value=True), \
                    mock.patch.object(TOOL, "verify_private_local_file"), \
                    mock.patch.object(TOOL.http.client, "HTTPConnection", FakeConnection):
                result, error = TOOL.request_database_preflight(
                    "http://127.0.0.1:18080", synthetic_accounts(), root)
        self.assertIsNone(error)
        self.assertEqual("mentorax_test", result["schema"])
        method, path, body, headers = FakeConnection.last_request
        self.assertEqual("POST", method)
        self.assertEqual("/__local-test/preflight", path)
        self.assertEqual("T" * 48, headers["X-Mentorax-Local-Verification"])
        request = json.loads(body)
        self.assertEqual(50, len(request["datasetAccounts"]))
        self.assertNotIn("password", request["datasetAccounts"][0])
        self.assertEqual("Example", request["datasetAccounts"][0]["company"])

    def test_missing_token_and_non_loopback_peer_fail_closed(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            result, error = TOOL.request_database_preflight(
                "http://127.0.0.1:18080", synthetic_accounts(), root)
            self.assertIsNone(result)
            self.assertIn("token", error)

            local = root / "local_test_data"
            local.mkdir()
            (local / "mentorax-preflight-token.txt").write_text("T" * 48, encoding="utf-8")
            FakeConnection.peer = "203.0.113.10"
            with mock.patch.object(TOOL, "_is_git_ignored", return_value=True), \
                    mock.patch.object(
                        TOOL, "verify_private_local_file",
                        side_effect=lambda path: None if path.exists()
                        else TOOL.AclVerificationError("missing token fixture")), \
                    mock.patch.object(TOOL.http.client, "HTTPConnection", FakeConnection):
                result, error = TOOL.request_database_preflight(
                    "http://127.0.0.1:18080", synthetic_accounts(), root)
        self.assertIsNone(result)
        self.assertIn("loopback", error)

    def test_wrong_datasource_identity_is_rejected(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            local = root / "local_test_data"
            local.mkdir()
            (local / "mentorax-preflight-token.txt").write_text("T" * 48, encoding="utf-8")
            response = verified_preflight()
            response["schema"] = "defaultdb"
            FakeConnection.response_value = response
            FakeConnection.peer = "127.0.0.1"
            with mock.patch.object(TOOL, "_is_git_ignored", return_value=True), \
                    mock.patch.object(TOOL, "verify_private_local_file"), \
                    mock.patch.object(TOOL.http.client, "HTTPConnection", FakeConnection):
                result, error = TOOL.request_database_preflight(
                    "http://127.0.0.1:18080", synthetic_accounts(), root)
        self.assertIsNone(result)
        self.assertIn("datasource", error)

    def test_rejects_wrong_profile_host_port_tls_or_migration_version(self):
        mutations = (
            ("profile", "production"),
            ("host", "shared-db.example.test"),
            ("port", 3306),
            ("tlsActive", False),
            ("flywayEnabled", False),
            ("flywayVersion", "25"),
            ("pendingMigrations", 1),
        )
        for key, value in mutations:
            with self.subTest(key=key):
                with tempfile.TemporaryDirectory() as directory:
                    root = Path(directory)
                    local = root / "local_test_data"
                    local.mkdir()
                    (local / "mentorax-preflight-token.txt").write_text("T" * 48, encoding="utf-8")
                    response = verified_preflight()
                    response[key] = value
                    FakeConnection.response_value = response
                    FakeConnection.peer = "127.0.0.1"
                    with mock.patch.object(TOOL, "_is_git_ignored", return_value=True), \
                            mock.patch.object(TOOL, "verify_private_local_file"), \
                            mock.patch.object(TOOL.http.client, "HTTPConnection", FakeConnection):
                        result, error = TOOL.request_database_preflight(
                            "http://127.0.0.1:18080", synthetic_accounts(), root)
                self.assertIsNone(result)
                self.assertIsNotNone(error)

    def test_unexpected_users_and_identity_mismatches_make_preview_fail(self):
        preflight = verified_preflight()
        preflight["totalDatabaseUsers"] = 1
        preflight["unexpectedExistingUsers"] = [{"userId": 4, "role": "STUDENT", "status": "APPROVED"}]
        output = io.StringIO()
        with contextlib.redirect_stdout(output):
            status = TOOL.print_preview(Path("accounts.json"), "http://127.0.0.1:18080",
                                       synthetic_accounts(), [], [], [], preflight, None, False)
        self.assertEqual(2, status)
        self.assertIn("Unexpected existing DB users: 1", output.getvalue())

        preflight["totalDatabaseUsers"] = 1
        preflight["unexpectedExistingUsers"] = []
        preflight["existingMatchingAccounts"] = [{
            "email": "alumni001@example.com", "role": "ALUMNI", "status": "PENDING",
            "emailVerified": False, "identityMatches": False,
        }]
        preflight["notYetRegisteredEmails"] = [a["email"] for a in synthetic_accounts()[1:]]
        preflight["identityMismatchEmails"] = ["alumni001@example.com"]
        output = io.StringIO()
        with contextlib.redirect_stdout(output):
            status = TOOL.print_preview(Path("accounts.json"), "http://127.0.0.1:18080",
                                       synthetic_accounts(), [], [], [], preflight, None, False)
        self.assertEqual(2, status)
        self.assertIn("alumni001@example.com", output.getvalue())

    def test_preview_never_prints_dataset_password(self):
        records = synthetic_accounts()
        output = io.StringIO()
        with contextlib.redirect_stdout(output):
            TOOL.print_preview(Path("accounts.json"), "http://127.0.0.1:18080", records,
                               [], [], [], verified_preflight(), None, False)
        self.assertNotIn("DO_NOT_PRINT_THIS_PASSWORD", output.getvalue())
        self.assertIn("Signup requests: 0", output.getvalue())
        self.assertIn("dry-run only", output.getvalue())

    def test_execute_flag_still_refuses_without_signup_requests(self):
        with tempfile.TemporaryDirectory() as directory:
            dataset = Path(directory) / "accounts.json"
            records = synthetic_accounts()
            dataset.write_text(json.dumps({"accounts": records}), encoding="utf-8")
            output = io.StringIO()
            error = io.StringIO()
            with mock.patch.object(TOOL, "EXPECTED_DATASET_FINGERPRINT", TOOL.dataset_fingerprint(records)), \
                    mock.patch.object(TOOL, "request_database_preflight",
                                      return_value=(verified_preflight(), None)) as preflight, \
                    mock.patch.object(TOOL, "_load_or_create_passwords") as create_passwords, \
                    mock.patch.object(TOOL, "request_synthetic_provisioning") as provision:
                with contextlib.redirect_stdout(output), contextlib.redirect_stderr(error):
                    status = TOOL.main(["--dataset", str(dataset), "--execute"])
        self.assertEqual(3, status)
        preflight.assert_called_once()
        self.assertIn("confirm-local-test-provisioning", error.getvalue())
        self.assertIn("Signup requests: 0", output.getvalue())
        self.assertNotIn("DO_NOT_PRINT_THIS_PASSWORD", output.getvalue())
        create_passwords.assert_not_called()
        provision.assert_not_called()

    def test_execute_preflight_blockers_prevent_password_generation(self):
        with tempfile.TemporaryDirectory() as directory:
            dataset = Path(directory) / "accounts.json"
            records = synthetic_accounts()
            dataset.write_text(json.dumps({"accounts": records}), encoding="utf-8")
            preflight = verified_preflight()
            preflight["unexpectedExistingUsers"] = [{"userId": 1, "role": "STUDENT", "status": "APPROVED"}]
            output = io.StringIO()
            error = io.StringIO()
            with mock.patch.object(TOOL, "EXPECTED_DATASET_FINGERPRINT", TOOL.dataset_fingerprint(records)), \
                    mock.patch.object(TOOL, "request_database_preflight",
                                      return_value=(preflight, None)), \
                    mock.patch.object(TOOL, "read_provisioning_token", return_value="T" * 48), \
                    mock.patch.object(TOOL, "_load_or_create_passwords") as create_passwords:
                with contextlib.redirect_stdout(output), contextlib.redirect_stderr(error):
                    status = TOOL.main(["--dataset", str(dataset), "--execute",
                                        "--confirm-local-test-provisioning"])
        self.assertEqual(3, status)
        self.assertIn("unexpected users", error.getvalue())
        create_passwords.assert_not_called()

    def test_secure_credentials_are_generated_only_for_missing_accounts(self):
        records = synthetic_accounts()
        missing = {records[0]["email"], records[1]["email"]}
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            (root / "local_test_data").mkdir()
            with mock.patch.object(TOOL, "_restrict_windows_acl"), \
                    mock.patch.object(TOOL.secrets, "token_urlsafe", side_effect=["A" * 43, "B" * 43]):
                generated = TOOL._load_or_create_passwords(
                    root, records, missing, TOOL.dataset_fingerprint(records))
            self.assertEqual(missing, set(generated))
            credential_file = root / "local_test_data" / TOOL.CREDENTIALS_FILE
            content = credential_file.read_text(encoding="utf-8")
            self.assertNotIn("DO_NOT_PRINT_THIS_PASSWORD", content)
            if TOOL.os.name != "nt":
                self.assertEqual(0o600, credential_file.stat().st_mode & 0o777)

    def test_credential_file_is_reused_for_safe_resume_without_new_passwords(self):
        records = synthetic_accounts()
        missing = {records[0]["email"], records[1]["email"]}
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            (root / "local_test_data").mkdir()
            with mock.patch.object(TOOL, "_restrict_windows_acl"), \
                    mock.patch.object(TOOL.secrets, "token_urlsafe", side_effect=["A" * 43, "B" * 43]):
                first = TOOL._load_or_create_passwords(
                    root, records, missing, TOOL.dataset_fingerprint(records))
            with mock.patch.object(TOOL.secrets, "token_urlsafe", side_effect=AssertionError("must reuse")):
                resumed = TOOL._load_or_create_passwords(
                    root, records, missing, TOOL.dataset_fingerprint(records))
        self.assertEqual(first, resumed)

    def test_partial_execution_reports_failure_without_printing_credentials(self):
        records = synthetic_accounts()
        preflight = verified_preflight()
        response = {"created": 2, "skippedExisting": 0, "failed": 1, "notProcessed": 47,
                    "outcomes": [{"datasetIndex": 3, "result": "FAILED", "failureType": "PROVISIONING_FAILED"}]}
        with tempfile.TemporaryDirectory() as directory:
            dataset = Path(directory) / "accounts.json"
            dataset.write_text(json.dumps({"accounts": records}), encoding="utf-8")
            output = io.StringIO()
            with mock.patch.object(TOOL, "EXPECTED_DATASET_FINGERPRINT", TOOL.dataset_fingerprint(records)), \
                    mock.patch.object(TOOL, "request_database_preflight", return_value=(preflight, None)), \
                    mock.patch.object(TOOL, "read_provisioning_token", return_value="P" * 48), \
                    mock.patch.object(TOOL, "_load_or_create_passwords",
                                      return_value={account["email"]: "A" * 43 for account in records}), \
                    mock.patch.object(TOOL, "request_synthetic_provisioning",
                                      return_value=(response, None)):
                with contextlib.redirect_stdout(output):
                    status = TOOL.main(["--dataset", str(dataset), "--execute",
                                        "--confirm-local-test-provisioning"])
        self.assertEqual(4, status)
        self.assertIn("created=2", output.getvalue())
        self.assertIn("failed=1", output.getvalue())
        self.assertNotIn("DO_NOT_PRINT_THIS_PASSWORD", output.getvalue())
        self.assertNotIn("A" * 43, output.getvalue())

    def test_provision_request_is_local_only_and_contains_no_dataset_password(self):
        records = synthetic_accounts()
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            local = root / "local_test_data"
            local.mkdir()
            (local / TOOL.PROVISIONING_TOKEN_FILE).write_text("P" * 48, encoding="utf-8")
            FakeConnection.peer = "127.0.0.1"
            FakeConnection.response_value = {"requested": 50, "created": 50, "skippedExisting": 0,
                                             "failed": 0, "notProcessed": 0, "outcomes": []}
            passwords = {account["email"]: "A" * 43 for account in records}
            with mock.patch.object(TOOL.http.client, "HTTPConnection", FakeConnection):
                result, error = TOOL.request_synthetic_provisioning(
                    "http://127.0.0.1:18080", records, verified_preflight(), passwords,
                    TOOL.dataset_fingerprint(records), root)
        self.assertIsNone(error)
        self.assertEqual(50, result["created"])
        method, path, body, headers = FakeConnection.last_request
        self.assertEqual("POST", method)
        self.assertEqual(TOOL.PROVISIONING_PATH, path)
        self.assertEqual("P" * 48, headers["X-Mentorax-Local-Provisioning"])
        payload = json.loads(body)
        self.assertNotIn("DO_NOT_PRINT_THIS_PASSWORD", body.decode("utf-8"))
        self.assertEqual("A" * 43, payload["accounts"][0]["password"])

    def test_all_existing_accounts_are_sent_for_owner_registration_without_passwords(self):
        records = synthetic_accounts()
        preflight = verified_preflight()
        preflight["existingMatchingAccounts"] = [
            {
                "email": account["signup_request"]["email"],
                "role": "ALUMNI",
                "status": "APPROVED",
                "emailVerified": True,
                "identityMatches": True,
                "alumniProfileExists": True,
                "alumniApprovalStatus": "APPROVED",
            }
            for account in records
        ]
        preflight["notYetRegisteredEmails"] = []
        preflight["totalDatabaseUsers"] = 50

        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            local = root / "local_test_data"
            local.mkdir()
            (local / TOOL.PROVISIONING_TOKEN_FILE).write_text("P" * 48, encoding="utf-8")
            FakeConnection.peer = "127.0.0.1"
            FakeConnection.response_value = {
                "requested": 50,
                "created": 0,
                "skippedExisting": 50,
                "failed": 0,
                "notProcessed": 0,
                "outcomes": [],
            }
            with mock.patch.object(TOOL, "_load_or_create_passwords") as generate_passwords, \
                    mock.patch.object(TOOL.http.client, "HTTPConnection", FakeConnection):
                provisioning, error = TOOL.request_synthetic_provisioning(
                    "http://127.0.0.1:18080", records, preflight,
                    {}, TOOL.dataset_fingerprint(records), root)

        generate_passwords.assert_not_called()
        self.assertIsNone(error)
        self.assertEqual(50, provisioning["skippedExisting"])
        _, _, body, _ = FakeConnection.last_request
        payload = json.loads(body)
        self.assertEqual(50, len(payload["accounts"]))
        self.assertTrue(all(account["password"] is None for account in payload["accounts"]))
        self.assertNotIn("DO_NOT_PRINT_THIS_PASSWORD", body.decode("utf-8"))

    def test_mixed_existing_and_missing_accounts_only_generate_missing_passwords(self):
        records = synthetic_accounts()
        existing = records[:5]
        missing = records[5:]
        preflight = verified_preflight()
        preflight["existingMatchingAccounts"] = [
            {
                "email": account["signup_request"]["email"],
                "role": "ALUMNI",
                "status": "APPROVED",
                "emailVerified": True,
                "identityMatches": True,
                "alumniProfileExists": True,
                "alumniApprovalStatus": "APPROVED",
            }
            for account in existing
        ]
        preflight["notYetRegisteredEmails"] = [
            account["signup_request"]["email"] for account in missing
        ]

        passwords = {
            account["signup_request"]["email"].casefold(): "A" * 43
            for account in missing
        }
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            local = root / "local_test_data"
            local.mkdir()
            (local / TOOL.PROVISIONING_TOKEN_FILE).write_text("P" * 48, encoding="utf-8")
            FakeConnection.peer = "127.0.0.1"
            FakeConnection.response_value = {
                "requested": 50,
                "created": 45,
                "skippedExisting": 5,
                "failed": 0,
                "notProcessed": 0,
                "outcomes": [],
            }
            with mock.patch.object(TOOL.http.client, "HTTPConnection", FakeConnection):
                provisioning, error = TOOL.request_synthetic_provisioning(
                    "http://127.0.0.1:18080", records, preflight,
                    passwords, TOOL.dataset_fingerprint(records), root)

        self.assertIsNone(error)
        _, _, body, _ = FakeConnection.last_request
        payload = json.loads(body)
        by_email = {account["email"].casefold(): account for account in payload["accounts"]}
        self.assertTrue(all(by_email[account["signup_request"]["email"].casefold()]["password"] is None
                            for account in existing))
        self.assertTrue(all(by_email[account["signup_request"]["email"].casefold()]["password"] == "A" * 43
                            for account in missing))

    def test_repeated_all_existing_registration_is_safe_and_idempotent(self):
        records = synthetic_accounts()
        preflight = verified_preflight()
        preflight["existingMatchingAccounts"] = [
            {
                "email": account["signup_request"]["email"],
                "role": "ALUMNI",
                "status": "APPROVED",
                "emailVerified": True,
                "identityMatches": True,
                "alumniProfileExists": True,
                "alumniApprovalStatus": "APPROVED",
            }
            for account in records
        ]
        preflight["notYetRegisteredEmails"] = []

        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            local = root / "local_test_data"
            local.mkdir()
            (local / TOOL.PROVISIONING_TOKEN_FILE).write_text("P" * 48, encoding="utf-8")
            FakeConnection.peer = "127.0.0.1"
            FakeConnection.response_value = {
                "requested": 50,
                "created": 0,
                "skippedExisting": 50,
                "failed": 0,
                "notProcessed": 0,
                "outcomes": [],
            }
            with mock.patch.object(TOOL.http.client, "HTTPConnection", FakeConnection):
                first, first_error = TOOL.request_synthetic_provisioning(
                    "http://127.0.0.1:18080", records, preflight,
                    {}, TOOL.dataset_fingerprint(records), root)
                second, second_error = TOOL.request_synthetic_provisioning(
                    "http://127.0.0.1:18080", records, preflight,
                    {}, TOOL.dataset_fingerprint(records), root)

        self.assertIsNone(first_error)
        self.assertIsNone(second_error)
        self.assertEqual(first["skippedExisting"], 50)
        self.assertEqual(second["skippedExisting"], 50)

    def test_main_all_existing_accounts_calls_provisioning_and_generates_no_passwords(self):
        records = synthetic_accounts()
        preflight = verified_preflight()
        preflight["existingMatchingAccounts"] = [
            {
                "email": account["signup_request"]["email"],
                "role": "ALUMNI",
                "status": "APPROVED",
                "emailVerified": True,
                "identityMatches": True,
                "alumniProfileExists": True,
                "alumniApprovalStatus": "APPROVED",
            }
            for account in records
        ]
        preflight["notYetRegisteredEmails"] = []
        preflight["totalDatabaseUsers"] = 50

        with tempfile.TemporaryDirectory() as directory:
            dataset = Path(directory) / "accounts.json"
            dataset.write_text(json.dumps({"accounts": records}), encoding="utf-8")
            fingerprint = TOOL.dataset_fingerprint(records)
            response = {
                "requested": 50,
                "created": 0,
                "skippedExisting": 50,
                "failed": 0,
                "notProcessed": 0,
                "outcomes": [],
            }
            with mock.patch.object(TOOL, "EXPECTED_DATASET_FINGERPRINT", fingerprint), \
                    mock.patch.object(TOOL, "request_database_preflight",
                                      return_value=(preflight, None)), \
                    mock.patch.object(TOOL, "read_provisioning_token", return_value="P" * 48), \
                    mock.patch.object(TOOL, "_load_or_create_passwords") as generate_passwords, \
                    mock.patch.object(TOOL, "request_synthetic_provisioning",
                                      return_value=(response, None)) as provision:
                with contextlib.redirect_stdout(io.StringIO()), contextlib.redirect_stderr(io.StringIO()):
                    status = TOOL.main([
                        "--dataset", str(dataset),
                        "--execute",
                        "--confirm-local-test-provisioning",
                    ])

        self.assertEqual(status, 0)
        generate_passwords.assert_not_called()
        provision.assert_called_once()
        args, _ = provision.call_args
        self.assertEqual(50, len(args[1]))
        self.assertIsInstance(args[3], dict)


if __name__ == "__main__":
    unittest.main()
