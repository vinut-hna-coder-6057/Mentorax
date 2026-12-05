import dataclasses
import importlib.util
import io
import json
import os
import socket
import sys
import tempfile
import unittest
from pathlib import Path
from unittest import mock
from urllib.parse import parse_qs, unquote, urlsplit


ROOT = Path(__file__).resolve().parents[2]
IMPORTER_TEST_PATH = ROOT / "scripts" / "tests" / "test_import_dataset_v2_contributions.py"
IMPORTER_TEST_SPEC = importlib.util.spec_from_file_location("dataset_v2_importer_tests", IMPORTER_TEST_PATH)
IMPORTER_TESTS = importlib.util.module_from_spec(IMPORTER_TEST_SPEC)
sys.modules[IMPORTER_TEST_SPEC.name] = IMPORTER_TESTS
IMPORTER_TEST_SPEC.loader.exec_module(IMPORTER_TESTS)
IMPORTER = IMPORTER_TESTS.TOOL

SCRIPT = ROOT / "scripts" / "reconcile_dataset_v2_contributions.py"
SPEC = importlib.util.spec_from_file_location("dataset_v2_reconciliation", SCRIPT)
TOOL = importlib.util.module_from_spec(SPEC)
sys.modules[SPEC.name] = TOOL
SPEC.loader.exec_module(TOOL)


def dataset_fixture():
    _, _, source = IMPORTER_TESTS.validated_fixture()
    return dataclasses.replace(
        source,
        fingerprint=IMPORTER.EXPECTED_CONTRIBUTION_FINGERPRINT,
        account_fingerprint=IMPORTER.EXPECTED_ACCOUNT_FINGERPRINT,
    )


def owner_id_for(record):
    return int(record.alumni_id.rsplit("_", 1)[1])


def profile_for(record):
    return {
        "id": owner_id_for(record),
        "name": "Synthetic Person",
        "email": record.email,
        "role": "ALUMNI",
        "status": "APPROVED",
        "college": None,
        "branch": None,
        "passoutYear": None,
        "rollno": None,
        "section": None,
        "bio": None,
        "skills": None,
        "company": None,
        "jobRole": None,
        "linkedin": None,
        "github": None,
        "profileImage": None,
        "interests": None,
        "location": None,
    }


def api_contribution(record, contribution_id=1, *, lifecycle="DRAFT", matching=True):
    source = IMPORTER_TESTS.api_contribution(record, contribution_id)
    if not matching:
        source["title"] = "Unrelated private title sentinel"
    source.update({
        "createdAt": "2026-01-01T00:00:00",
        "updatedAt": "2026-01-01T00:00:00",
        "publishedAt": "2026-01-02T00:00:00" if lifecycle == "PUBLISHED" else None,
        "status": lifecycle,
        "publishedVersion": 1 if lifecycle == "PUBLISHED" else None,
    })
    return source


def reconciliation_page(rows, *, total=None, revision=7, cursor=None, has_next=False):
    return {
        "pageSize": TOOL.PAGE_SIZE,
        "totalRecords": len(rows) if total is None else total,
        "nextCursor": cursor,
        "hasNext": has_next,
        "snapshotRevision": revision,
        "contributions": rows,
    }


def wrapped_contribution(owner_id, record, contribution_id):
    contribution = api_contribution(record, contribution_id)
    contribution.pop("createdAt")
    contribution.pop("updatedAt")
    return {"ownerId": owner_id, "contribution": contribution}


def reconciliation_pages(rows, *, revision=7):
    pages = {}
    chunks = [rows[index:index + TOOL.PAGE_SIZE]
              for index in range(0, len(rows), TOOL.PAGE_SIZE)]
    if not chunks:
        return {None: reconciliation_page([], total=0, revision=revision)}
    for index, chunk in enumerate(chunks):
        cursor = f"next_{index + 1}" if index + 1 < len(chunks) else None
        pages[None if index == 0 else f"next_{index}"] = reconciliation_page(
            chunk, total=len(rows), revision=revision,
            cursor=cursor, has_next=cursor is not None,
        )
    return pages


class ReconciliationTests(unittest.TestCase):
    def setUp(self):
        self.dataset = dataset_fixture()
        self.record = self.dataset.records[0]
        self.token = "header.payload.signature"

    def get_json_for(self, dataset, pages):
        profile_by_email = {record.email.casefold(): profile_for(record)
                            for record in dataset.records}
        calls = []

        def get_json(path, token):
            calls.append((path, token))
            if path.startswith("/users/email/"):
                email = unquote(path.rsplit("/", 1)[-1]).casefold()
                return profile_by_email[email]
            cursor = parse_qs(urlsplit(path).query).get("cursor", [None])[0]
            return pages[cursor]

        return get_json, calls

    def test_pinned_fingerprints_require_200_contributions_across_50_owners(self):
        TOOL.validate_dataset(self.dataset)
        self.assertEqual(len(self.dataset.records), 200)
        self.assertEqual(len({record.alumni_id for record in self.dataset.records}), 50)
        with self.assertRaisesRegex(TOOL.ReconciliationError, "SOURCE_FINGERPRINT_MISMATCH"):
            TOOL.validate_dataset(dataclasses.replace(self.dataset, fingerprint="0" * 64))
        duplicate = dataclasses.replace(
            self.dataset.records[0], alumni_id=self.dataset.records[1].alumni_id,
        )
        with self.assertRaisesRegex(TOOL.ReconciliationError, "OWNER_DISTRIBUTION_INVALID"):
            TOOL.validate_dataset(dataclasses.replace(
                self.dataset, records=(duplicate, *self.dataset.records[1:]),
            ))

    def test_empty_result_is_complete_only_with_snapshot_and_total_metadata(self):
        page = reconciliation_page([], total=0)
        get_json, calls = self.get_json_for(self.dataset, {None: page})
        report = TOOL.reconcile_dataset(self.dataset, self.token, get_json)
        self.assertEqual(report["status"], "COMPLETE")
        self.assertEqual(report["pagination_completeness"], "VERIFIED")
        self.assertEqual(report["contributions_observed"], 0)
        self.assertTrue(all(owner["result"] == "PARTIAL_CONTRIBUTIONS"
                            for owner in report["owners"]))
        self.assertEqual(len(calls), 51)
        self.assertEqual(calls[-1][0].split("?", 1)[0],
                         "/api/admin/knowledge/reconciliation")
        self.assertTrue(all(token == self.token for _, token in calls))

    def test_exact_content_match_does_not_claim_dataset_v2_provenance(self):
        draft = TOOL._classify_row(self.record, api_contribution(self.record))
        published = TOOL._classify_row(
            self.record, api_contribution(self.record, lifecycle="PUBLISHED"),
        )
        self.assertEqual(draft["classification"], "CONTENT_MATCH")
        self.assertEqual(published["classification"], "CONTENT_MATCH")
        self.assertEqual(draft["dataset_provenance"], "NOT_VERIFIED")
        self.assertEqual(published["dataset_provenance"], "NOT_VERIFIED")
        self.assertNotIn("title", draft)
        self.assertNotIn("narrative", published)

    def test_category_alone_is_unresolved(self):
        row = api_contribution(self.record, matching=False)
        summary = TOOL._classify_row(self.record, row)
        self.assertEqual(summary["classification"], "UNRESOLVED_CATEGORY_ONLY")
        rows = [wrapped_contribution(owner_id_for(record), record, i + 1)
                for i, record in enumerate(self.dataset.records)]
        # The reconciliation endpoint DTO excludes the general-purpose response timestamps.
        row.pop("createdAt")
        row.pop("updatedAt")
        rows[0] = {"ownerId": owner_id_for(self.record), "contribution": row}
        get_json, _ = self.get_json_for(
            self.dataset, reconciliation_pages(rows))
        report = TOOL.reconcile_dataset(self.dataset, self.token, get_json)
        self.assertEqual(next(owner for owner in report["owners"] if owner["synthetic_alumni_id"] == self.record.alumni_id)["result"], "UNRESOLVED_UNKNOWN_CONTRIBUTIONS")
        first_owner = next(owner for owner in report["owners"]
                           if owner["synthetic_alumni_id"] == self.record.alumni_id)
        first_result = next(item for item in first_owner["contributions"]
                            if item["source_contribution_id"] == self.record.source_id)
        self.assertEqual(first_result["result"], "NO_MATCH")

    def test_multiple_rows_are_never_deduplicated_and_mark_incomplete(self):
        rows = [wrapped_contribution(owner_id_for(self.record), self.record, 1),
                wrapped_contribution(owner_id_for(self.record), self.record, 2)]
        get_json, _ = self.get_json_for(
            self.dataset, {None: reconciliation_page(rows, total=len(rows))})
        result = TOOL.reconcile_dataset(self.dataset, self.token, get_json)
        first_owner = next(owner for owner in result["owners"]
                           if owner["synthetic_alumni_id"] == self.record.alumni_id)
        self.assertEqual(first_owner["result"], "MULTIPLE_CONTRIBUTIONS")
        self.assertEqual(first_owner["observed_contribution_count"], 2)

    def test_auth_http_network_and_schema_failures_are_not_absence(self):
        cases = [
            (lambda *_: (_ for _ in ()).throw(TOOL.ReconciliationError(
                "AUTHENTICATION_FAILED", http_status=401)), "AUTHENTICATION_FAILED"),
            (lambda *_: (_ for _ in ()).throw(TOOL.ReconciliationError(
                "HTTP_ERROR", http_status=503)), "HTTP_ERROR"),
            (lambda *_: (_ for _ in ()).throw(TOOL.ReconciliationError("NETWORK_ERROR")),
             "NETWORK_ERROR"),
            (lambda *_: {}, "UNEXPECTED_PROFILE_SCHEMA"),
        ]
        for get_json, expected in cases:
            with self.subTest(expected=expected):
                report = TOOL.reconcile_dataset(self.dataset, self.token, get_json)
                self.assertEqual(report["status"], "INCOMPLETE")
                self.assertEqual(report["error"], expected)

    def test_dataset_partial_failure_is_incomplete(self):
        def get_json(path, _):
            if path.startswith("/users/"):
                email = unquote(path.rsplit("/", 1)[-1]).casefold()
                record = next(r for r in self.dataset.records if r.email.casefold() == email)
                return profile_for(record)
            return {"incomplete": True}

        report = TOOL.reconcile_dataset(self.dataset, self.token, get_json)
        self.assertEqual(report["status"], "INCOMPLETE")
        self.assertEqual(report["owners_total"], 50)
        self.assertFalse(report["import_authorized"])
        self.assertFalse(report["import_performed"])

    def test_run_output_is_sanitized_and_creates_no_private_state_or_changes_sources(self):
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary)
            source = root / "contributions.json"
            accounts = root / "accounts_test_only.json"
            source.write_text("fixture source sentinel", encoding="utf-8")
            accounts.write_text("fixture account sentinel", encoding="utf-8")
            before = (source.read_bytes(), accounts.read_bytes())
            output, errors = io.StringIO(), io.StringIO()

            def get_json(path, _):
                if path.startswith("/users/"):
                    email = unquote(path.rsplit("/", 1)[-1])
                    record = next(r for r in self.dataset.records if r.email == email)
                    return profile_for(record)
                return reconciliation_page([], total=0)

            code = TOOL.run(
                ["--dataset", str(source), "--accounts-dataset", str(accounts)],
                dataset_loader=lambda *_: self.dataset,
                token_provider=lambda: "secret.payload.sentinel",
                get_json=get_json,
                stdout=output,
                stderr=errors,
            )
            rendered = output.getvalue() + errors.getvalue()
            self.assertEqual(code, 0, rendered[:1000])
            for secret in ("secret.payload.sentinel", "@example.com", "Synthetic contribution",
                           "Synthetic narrative", "fixture source sentinel", "fixture account sentinel"):
                self.assertNotIn(secret, rendered)
            self.assertEqual((source.read_bytes(), accounts.read_bytes()), before)
            self.assertFalse((root / "local_test_data").exists())
            report = json.loads(output.getvalue())
            self.assertEqual(report["http_methods"], ["GET"])
            self.assertEqual(report["status"], "COMPLETE")
            self.assertEqual(report["pagination_completeness"], "VERIFIED")
            self.assertFalse(report["import_performed"])
            self.assertFalse(report["import_authorized"])

    def _run_validate_only(self, dataset):
        output, errors = io.StringIO(), io.StringIO()
        loader = mock.Mock(return_value=dataset)
        forbidden = mock.Mock(side_effect=AssertionError("validate-only reached a live path"))
        argv = ["--dataset", "C:/synthetic/contributions.json",
                "--accounts-dataset", "C:/synthetic/accounts_test_only.json",
                "--api-url", "https://must-not-be-validated.invalid", "--validate-only"]
        with mock.patch.object(TOOL, "load_reconciliation_dataset_files", loader), \
                mock.patch.object(TOOL, "is_exact_local_target", forbidden), \
                mock.patch.object(TOOL, "collect_admin_token", forbidden), \
                mock.patch.object(TOOL, "prompt_for_admin_token", forbidden), \
                mock.patch.object(TOOL.http.client, "HTTPConnection", forbidden), \
                mock.patch.object(IMPORTER, "execute_import", forbidden), \
                mock.patch.object(IMPORTER, "load_state", forbidden), \
                mock.patch.object(IMPORTER, "save_state", forbidden), \
                mock.patch.object(TOOL.sys, "stdin", mock.Mock(isatty=forbidden)):
            code = TOOL.run(argv, token_provider=forbidden, get_json=forbidden,
                            stdout=output, stderr=errors)
        loader.assert_called_once()
        forbidden.assert_not_called()
        return code, output.getvalue(), errors.getvalue()

    def test_validate_only_passes_with_sanitized_summary_and_no_live_paths(self):
        code, output, errors = self._run_validate_only(self.dataset)
        report = json.loads(output)
        self.assertEqual(code, 0, errors)
        self.assertEqual(report["validation"], "PASSED")
        self.assertEqual(report["contribution_count"], 200)
        self.assertEqual(report["unique_owner_mapping_count"], 50)
        self.assertEqual(report["structured_entry_count"], sum(
            len(record.request["entries"]) for record in self.dataset.records
        ))
        self.assertTrue(report["contribution_fingerprint_match"])
        self.assertTrue(report["account_fingerprint_match"])
        for field in ("jwt_prompts", "http_requests", "database_writes", "import_operations"):
            self.assertEqual(report[field], 0)
        rendered = output + errors
        for sentinel in ("NEVER-PRINT-SOURCE-PASSWORD-1", "@example.com",
                         "Synthetic contribution", "Synthetic narrative"):
            self.assertNotIn(sentinel, rendered)

    def test_validate_only_rejects_bad_fingerprints_and_owner_mapping(self):
        cases = (
            (dataclasses.replace(self.dataset, fingerprint="0" * 64), False, True),
            (dataclasses.replace(self.dataset, account_fingerprint="0" * 64), True, False),
            (dataclasses.replace(
                self.dataset,
                records=(dataclasses.replace(self.dataset.records[0],
                                             alumni_id=self.dataset.records[1].alumni_id),
                         *self.dataset.records[1:]),
            ), True, True),
        )
        for invalid_dataset, contribution_pin, account_pin in cases:
            with self.subTest(contribution_pin=contribution_pin, account_pin=account_pin,
                              mapping=invalid_dataset is cases[-1][0]):
                code, output, errors = self._run_validate_only(invalid_dataset)
                self.assertEqual(code, 2, errors)
                report = json.loads(output)
                self.assertEqual(report["validation"], "FAILED")
                self.assertEqual(report["contribution_fingerprint_match"], contribution_pin)
                self.assertEqual(report["account_fingerprint_match"], account_pin)
                self.assertEqual(report["http_requests"], 0)
                self.assertEqual(report["import_operations"], 0)

    def test_only_exact_local_target_and_allowlisted_get_paths_are_accepted(self):
        self.assertTrue(TOOL.is_exact_local_target("http://127.0.0.1:18080"))
        for target in ("http://localhost:18080", "http://127.0.0.1:18081", "https://127.0.0.1:18080"):
            self.assertFalse(TOOL.is_exact_local_target(target))
        with mock.patch.object(TOOL.http.client, "HTTPConnection") as connection:
            with self.assertRaisesRegex(TOOL.ReconciliationError, "GET_PATH_NOT_ALLOWED"):
                TOOL.request_get("/login", self.token)
            connection.assert_not_called()

    def test_transport_uses_get_only_and_does_not_follow_redirects(self):
        response = mock.Mock(status=302)
        connection = mock.Mock()
        connection.sock.getpeername.return_value = ("127.0.0.1", 18080)
        connection.getresponse.return_value = response
        with mock.patch.object(TOOL.http.client, "HTTPConnection", return_value=connection):
            result = TOOL.request_get("/users/email/a%40example.com", self.token)
        connection.request.assert_called_once()
        self.assertEqual(connection.request.call_args.args[0], "GET")
        self.assertEqual(result.status, 302)
        self.assertEqual(result.body, b"")
        self.assertEqual(connection.getresponse.call_count, 1)

    def test_socket_timeout_is_reported_without_exception_details(self):
        connection = mock.Mock()
        connection.connect.side_effect = socket.timeout("secret diagnostic sentinel")
        with mock.patch.object(TOOL.http.client, "HTTPConnection", return_value=connection):
            with self.assertRaises(TOOL.ReconciliationError) as captured:
                TOOL.request_get("/users/email/a%40example.com", self.token)
        self.assertEqual(captured.exception.code, "NETWORK_ERROR")
        self.assertNotIn("secret diagnostic sentinel", str(captured.exception))

    def test_error_response_and_malformed_json_fail_closed(self):
        with self.assertRaisesRegex(TOOL.ReconciliationError, "AUTHENTICATION_FAILED"):
            TOOL._get_json("/allowed", self.token,
                           request=lambda *_: TOOL.ApiResponse(401, b"secret response"))
        with self.assertRaisesRegex(TOOL.ReconciliationError, "UNEXPECTED_RESPONSE"):
            TOOL._get_json("/allowed", self.token,
                           request=lambda *_: TOOL.ApiResponse(200, b"not-json"))

    def test_selective_parser_skips_nested_objects_arrays_and_json_like_strings(self):
        contribution_document, account_document = IMPORTER_TESTS.fixture_documents()
        account = account_document["accounts"][0]
        escaped_sample = 'quote " and slash \\ with snowman \u2603'
        json_like_sample = 'text containing JSON: {"x": [1, 2]}'
        account["ignored_outer"] = {
            "objects": [{"array": [[escaped_sample,
                                      {"json_text": '{"password":"not-a-field"}'}]]}],
            "unicode": "snowman \u2603",
        }
        account["signup_request"]["password"] = "PASSWORD_SENTINEL_NESTED_TEST"
        account["signup_request"]["optional_blob"] = {
            "array": [json_like_sample, [True, None]],
        }
        unicode_sample = "snowman " + chr(0x2603)
        account["ignored_outer"]["unicode"] = unicode_sample
        raw = json.dumps({"accounts": [account]}, ensure_ascii=True)
        self.assertIn(r"\u2603", raw)
        decoded = []
        original = TOOL._SelectiveJsonReader._string

        def track(reader, *, decode):
            value = original(reader, decode=decode)
            if decode and value is not None:
                decoded.append(value)
            return value

        reader = TOOL._SelectiveJsonReader(io.StringIO(raw))
        with mock.patch.object(TOOL._SelectiveJsonReader, "_string", track):
            projected = reader.read_accounts(
                {"synthetic_id", "name", "email", "role", "is_synthetic"},
                {"name", "email", "role", "company", "jobRole", "bio"},
                IMPORTER_TESTS.ACCOUNT_TOOL.SUPPORTED_SIGNUP_FIELDS | {"optional_blob"},
            )
        self.assertEqual(len(projected), 1)
        self.assertNotIn("optional_blob", projected[0]["signup_request"])
        self.assertNotIn("password", projected[0]["signup_request"])
        self.assertNotIn("PASSWORD_SENTINEL_NESTED_TEST", decoded)
        self.assertNotIn("PASSWORD_SENTINEL_NESTED_TEST", repr(projected))
        self.assertNotIn(unicode_sample, decoded)
        self.assertNotIn(escaped_sample, decoded)
        self.assertNotIn("snowman \u2603", decoded)
        self.assertNotIn(json_like_sample, decoded)

    def test_selective_parser_rejects_duplicate_keys_in_skipped_objects(self):
        raw = (r'{"accounts":[{"ignored":{"duplicate":1,"duplicate":2}}]}')
        with self.assertRaisesRegex(TOOL.ReconciliationError, "ACCOUNT_SOURCE_INVALID"):
            TOOL._SelectiveJsonReader(io.StringIO(raw)).read_accounts(set(), set(), set())

    def test_selective_parser_rejects_malformed_escapes_in_skipped_strings(self):
        raw = r'{"accounts":[{"ignored":"invalid escape: \q"}]}'
        with self.assertRaisesRegex(TOOL.ReconciliationError, "ACCOUNT_SOURCE_INVALID"):
            TOOL._SelectiveJsonReader(io.StringIO(raw)).read_accounts(set(), set(), set())

    def test_selective_parser_fails_safely_on_excessive_nesting(self):
        nested = "[" * (TOOL.MAX_ACCOUNT_JSON_NESTING + 2) + "0" + "]" * (
            TOOL.MAX_ACCOUNT_JSON_NESTING + 2
        )
        raw = '{"accounts":[{"ignored":' + nested + "}]}"
        with self.assertRaisesRegex(TOOL.ReconciliationError,
                                    "ACCOUNT_SOURCE_NESTING_LIMIT"):
            TOOL._SelectiveJsonReader(io.StringIO(raw)).read_accounts(set(), set(), set())

    def test_source_paths_require_exact_approved_directory_regular_single_link_files(self):
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary)
            approved = root / "Downloads"
            approved.mkdir()
            contribution = approved / "contributions.json"
            account = approved / "accounts_test_only.json"
            contribution.write_text("{}", encoding="utf-8")
            account.write_text("{}", encoding="utf-8")
            with mock.patch.object(TOOL, "APPROVED_SOURCE_DIRECTORY", approved):
                self.assertEqual(
                    TOOL._validated_source_path(contribution.absolute(), "contributions.json", root),
                    contribution.resolve(),
                )
                self.assertEqual(
                    TOOL._validated_source_path(account.absolute(), "accounts_test_only.json", root),
                    account.resolve(),
                )
                with self.assertRaisesRegex(TOOL.ReconciliationError, "SOURCE_PATH_NOT_ALLOWED"):
                    TOOL._validated_source_path(Path("contributions.json"), "contributions.json", root)
                ambiguous = approved / ".." / "Downloads" / "contributions.json"
                with self.assertRaisesRegex(TOOL.ReconciliationError, "SOURCE_PATH_NOT_ALLOWED"):
                    TOOL._validated_source_path(ambiguous, "contributions.json", root)
                with self.assertRaisesRegex(TOOL.ReconciliationError, "SOURCE_PATH_NOT_ALLOWED"):
                    TOOL._validated_source_path(approved / "renamed.json", "contributions.json", root)
                with self.assertRaises(TOOL.ReconciliationError):
                    TOOL._validated_source_path(approved, "contributions.json", root)

                outside = root / "Elsewhere"
                outside.mkdir()
                outside_file = outside / "contributions.json"
                outside_file.write_text("{}", encoding="utf-8")
                with self.assertRaisesRegex(TOOL.ReconciliationError, "SOURCE_PATH_NOT_ALLOWED"):
                    TOOL._validated_source_path(outside_file, "contributions.json", root)

                private = root / "local_test_data"
                private.mkdir()
                private_file = private / "contributions.json"
                private_file.write_text("{}", encoding="utf-8")
                with self.assertRaisesRegex(TOOL.ReconciliationError, "SOURCE_PATH_NOT_ALLOWED"):
                    TOOL._validated_source_path(private_file, "contributions.json", root)

    def test_source_paths_reject_symlinks_and_hard_links_when_supported(self):
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary)
            approved = root / "Downloads"
            approved.mkdir()
            target = approved / "target.json"
            target.write_text("{}", encoding="utf-8")
            link = approved / "contributions.json"
            with mock.patch.object(TOOL, "APPROVED_SOURCE_DIRECTORY", approved):
                try:
                    link.symlink_to(target)
                except (OSError, NotImplementedError):
                    self.skipTest("filesystem does not permit symlink creation")
                with self.assertRaisesRegex(TOOL.ReconciliationError, "SOURCE_PATH_NOT_ALLOWED"):
                    TOOL._validated_source_path(link, "contributions.json", root)
                link.unlink()

                contribution = approved / "contributions.json"
                contribution.write_text("{}", encoding="utf-8")
                hardlink = approved / "hardlink.json"
                try:
                    os.link(contribution, hardlink)
                except (OSError, NotImplementedError):
                    self.skipTest("filesystem does not support hard links")
                with self.assertRaisesRegex(
                        TOOL.ReconciliationError, "SOURCE_HARDLINK_OR_LINK_COUNT_UNVERIFIED"):
                    TOOL._validated_source_path(contribution, "contributions.json", root)

    def test_multi_page_snapshot_reconciles_once_with_one_admin_token(self):
        rows = []
        contribution_id = 1
        for record in self.dataset.records:
            owner_id = owner_id_for(record)
            rows.append(wrapped_contribution(owner_id, record, contribution_id))
            contribution_id += 1
            if record.alumni_id == self.record.alumni_id and record.source_id == self.record.source_id:
                rows.append(wrapped_contribution(owner_id, record, contribution_id))
                contribution_id += 1
        pages = reconciliation_pages(rows)
        get_json, calls = self.get_json_for(self.dataset, pages)
        report = TOOL.reconcile_dataset(self.dataset, self.token, get_json)
        self.assertEqual(report["status"], "COMPLETE")
        self.assertEqual(report["snapshot_consistency"], "VERIFIED")
        self.assertEqual(report["contributions_observed"], 201)
        first_owner = next(owner for owner in report["owners"]
                           if owner["synthetic_alumni_id"] == self.record.alumni_id)
        self.assertEqual(first_owner["result"], "MULTIPLE_CONTRIBUTIONS")
        reconciliation_calls = [path for path, _ in calls if path.startswith("/api/")]
        self.assertEqual(len(reconciliation_calls), 5)
        self.assertIn("cursor=next_1", reconciliation_calls[1])
        self.assertTrue(all(token == self.token for _, token in calls))

    def test_pagination_snapshot_or_totals_change_is_incomplete(self):
        rows = [wrapped_contribution(owner_id_for(record), record, i + 1)
                for i, record in enumerate(self.dataset.records)]
        calls = 0

        def get_json(path, _):
            nonlocal calls
            if path.startswith("/users/"):
                email = unquote(path.rsplit("/", 1)[-1]).casefold()
                return profile_for(next(r for r in self.dataset.records
                                        if r.email.casefold() == email))
            calls += 1
            if calls == 1:
                return reconciliation_page(rows[:50], total=200, cursor="next_1", has_next=True)
            return reconciliation_page(rows[50:100], total=200, revision=8)

        report = TOOL.reconcile_dataset(self.dataset, self.token, get_json)
        self.assertEqual(report["status"], "INCOMPLETE")
        self.assertEqual(report["error"], "SNAPSHOT_CHANGED")
        self.assertEqual(report["pagination_completeness"], "UNVERIFIED")

    def test_duplicate_ids_owner_mismatch_and_missing_totals_are_incomplete(self):
        base_rows = [wrapped_contribution(owner_id_for(record), record, i + 1)
                     for i, record in enumerate(self.dataset.records)]
        cases = (
            ([base_rows[0], base_rows[0]], 2, "DUPLICATE_RESPONSE_IDS"),
            ([{"ownerId": 999, "contribution": base_rows[0]["contribution"]}],
             1, "OWNER_SCOPE_MISMATCH"),
            (base_rows[:TOOL.PAGE_SIZE], 200, "INCOMPLETE_PAGE_SET"),
        )
        for rows, total, expected in cases:
            with self.subTest(expected=expected):
                get_json, _ = self.get_json_for(
                    self.dataset, {None: reconciliation_page(rows, total=total)})
                report = TOOL.reconcile_dataset(self.dataset, self.token, get_json)
                self.assertEqual(report["status"], "INCOMPLETE")
                self.assertEqual(report["error"], expected)

    def test_hidden_input_fails_closed_without_visible_fallback(self):
        terminal_in = mock.Mock()
        terminal_in.isatty.return_value = True
        terminal_in.fileno.return_value = 17
        terminal_out = mock.Mock()
        terminal_out.isatty.return_value = True
        if os.name == "nt":
            fake_msvcrt = mock.Mock()
            fake_msvcrt.getwch.side_effect = OSError("terminal unavailable")
            with mock.patch.dict(sys.modules, {"msvcrt": fake_msvcrt}):
                with self.assertRaisesRegex(TOOL.ReconciliationError,
                                            "SECURE_TOKEN_INPUT_UNAVAILABLE"):
                    TOOL._read_hidden_input("hidden: ", stdin=terminal_in, stderr=terminal_out)
        else:
            with mock.patch("termios.tcgetattr", side_effect=OSError("terminal unavailable")):
                with self.assertRaisesRegex(TOOL.ReconciliationError,
                                            "SECURE_TOKEN_INPUT_UNAVAILABLE"):
                    TOOL._read_hidden_input("hidden: ", stdin=terminal_in, stderr=terminal_out)
        terminal_in.readline.assert_not_called()

    def test_hidden_input_failure_aborts_before_any_http_request(self):
        output, errors = io.StringIO(), io.StringIO()
        terminal_in = mock.Mock()
        terminal_in.isatty.return_value = True
        terminal_out = mock.Mock()
        terminal_out.isatty.return_value = True
        with mock.patch.object(sys, "stdin", terminal_in), \
                mock.patch.object(sys, "stderr", terminal_out), \
                mock.patch.object(TOOL, "prompt_for_admin_token",
                                  side_effect=TOOL.ReconciliationError(
                                      "SECURE_TOKEN_INPUT_UNAVAILABLE")), \
                mock.patch.object(TOOL, "request_get") as request:
            code = TOOL.run(
                ["--dataset", "contributions.json", "--accounts-dataset",
                 "accounts_test_only.json"],
                dataset_loader=lambda *_: self.dataset,
                stdout=output, stderr=errors,
            )
        self.assertEqual(code, 2)
        request.assert_not_called()

    def test_single_admin_token_input_failure_happens_before_any_http_request(self):
        calls = 0

        def provider():
            nonlocal calls
            calls += 1
            raise TOOL.ReconciliationError("SECURE_TOKEN_INPUT_FAILED")

        output, errors = io.StringIO(), io.StringIO()
        with mock.patch.object(TOOL, "request_get") as request:
            code = TOOL.run(
                ["--dataset", "contributions.json", "--accounts-dataset",
                 "accounts_test_only.json"],
                dataset_loader=lambda *_: self.dataset,
                token_provider=provider,
                stdout=output,
                stderr=errors,
            )
        self.assertEqual(code, 2)
        self.assertEqual(calls, 1)
        request.assert_not_called()

    def test_cli_has_no_token_argument(self):
        output, errors = io.StringIO(), io.StringIO()
        with mock.patch.object(sys, "stderr", errors):
            with self.assertRaises(SystemExit) as caught:
                TOOL.run(["--dataset", "contributions.json", "--accounts-dataset",
                          "accounts_test_only.json", "--token", "synthetic.placeholder.token"],
                         stdout=output, stderr=errors)
        self.assertEqual(caught.exception.code, 2)
        self.assertNotIn("synthetic.placeholder.token", output.getvalue() + errors.getvalue())

    def test_account_loader_skips_password_value_and_keeps_pin_checks(self):
        contribution_document, account_document = IMPORTER_TESTS.fixture_documents()
        account_fingerprint = IMPORTER_TESTS.ACCOUNT_TOOL.dataset_fingerprint(
            account_document["accounts"],
        )
        contribution_fingerprint = IMPORTER.contribution_fingerprint(contribution_document)
        decoded_strings = []
        original_string = TOOL._SelectiveJsonReader._string

        def track_decoded(reader, *, decode):
            value = original_string(reader, decode=decode)
            if decode and value is not None:
                decoded_strings.append(value)
            return value

        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary)
            account_path = root / "accounts_test_only.json"
            contribution_path = root / "contributions.json"
            account_path.write_text(json.dumps(account_document), encoding="utf-8")
            contribution_path.write_text(json.dumps(contribution_document), encoding="utf-8")
            account_tool = IMPORTER_TESTS.ACCOUNT_TOOL
            with account_path.open("r", encoding="utf-8") as source:
                parsed_records = TOOL._SelectiveJsonReader(source).read_accounts(
                    {"synthetic_id", "name", "email", "role", "is_synthetic"},
                    {"name", "email", "role", "company", "jobRole", "bio"},
                    account_tool.SUPPORTED_SIGNUP_FIELDS,
                )
            self.assertEqual(account_tool.dataset_fingerprint(parsed_records), account_fingerprint)
            with mock.patch.object(TOOL._SelectiveJsonReader, "_string", track_decoded), \
                    mock.patch.object(TOOL, "APPROVED_SOURCE_DIRECTORY", root), \
                    mock.patch.object(TOOL.IMPORTER, "_load_account_tool",
                                      return_value=IMPORTER_TESTS.ACCOUNT_TOOL), \
                    mock.patch.object(TOOL.IMPORTER, "EXPECTED_ACCOUNT_FINGERPRINT", account_fingerprint), \
                    mock.patch.object(TOOL.IMPORTER, "EXPECTED_CONTRIBUTION_FINGERPRINT",
                                      contribution_fingerprint):
                dataset = TOOL.load_reconciliation_dataset_files(
                    contribution_path, account_path, root,
                )
            self.assertEqual(len(dataset.account_records), 50)
            self.assertNotIn("password", repr(dataset.account_records))
            self.assertNotIn("NEVER-PRINT-SOURCE-PASSWORD-1", decoded_strings)
            self.assertEqual(dataset.account_fingerprint, account_fingerprint)
            with mock.patch.object(TOOL, "APPROVED_SOURCE_DIRECTORY", root), \
                    mock.patch.object(TOOL.IMPORTER, "EXPECTED_ACCOUNT_FINGERPRINT", "0" * 64), \
                    self.assertRaisesRegex(TOOL.ReconciliationError,
                                           "SOURCE_FINGERPRINT_MISMATCH"):
                TOOL.load_reconciliation_account_records(account_path, root)


if __name__ == "__main__":
    unittest.main()
