#!/usr/bin/env python3
"""Read-only, admin-authorized local reconciliation of Dataset V2 contributions.

The tool performs GET requests only. It accepts one already-issued administrator
JWT through a hidden interactive prompt instead of calling the backend's POST
/login endpoint. Tokens are held only in memory and never included in output or
diagnostics. Reconciliation is informational; it never authorizes or performs
an import.
"""

from __future__ import annotations

import argparse
import http.client
import importlib.util
import ipaddress
import json
import os
import re
import socket
import stat
import sys
from collections import Counter
from dataclasses import dataclass
from pathlib import Path
from urllib.parse import quote, urlsplit
from typing import Callable


EXPECTED_API_URL = "http://127.0.0.1:18080"
EXPECTED_API_HOST = "127.0.0.1"
EXPECTED_API_PORT = 18080
HTTP_TIMEOUT_SECONDS = 15
MAX_HTTP_BODY = 2 * 1024 * 1024
MAX_OWNER_PAGES = 20
MAX_RECONCILIATION_PAGES = 1000
PAGE_SIZE = 50
MAX_RECONCILIATION_RECORDS = MAX_RECONCILIATION_PAGES * PAGE_SIZE
MAX_ACCOUNT_SOURCE_BYTES = 2 * 1024 * 1024
MAX_ACCOUNT_JSON_NESTING = 128
APPROVED_SOURCE_DIRECTORY = Path("C:/Users/vinut/Downloads")
APPROVED_CONTRIBUTION_FILENAMES = {
    "contributions.json", "contributions_v2_candidate.json",
}
JWT_PATTERN = re.compile(r"^[^\s.]+\.[^\s.]+\.[^\s.]+$")

PROFILE_FIELDS = {
    "id", "name", "email", "role", "status", "college", "branch", "passoutYear",
    "rollno", "section", "bio", "skills", "company", "jobRole", "linkedin", "github",
    "profileImage", "interests", "location",
}
PROFILE_OPTIONAL_STRING_FIELDS = PROFILE_FIELDS - {"id", "name", "email", "role", "status"}
CONTRIBUTION_FIELDS = {
    "id", "version", "publishedVersion", "category", "title", "narrative", "companyName",
    "jobRole", "experienceYear", "status", "studentVisibilityConsent", "aiRetrievalConsent",
    "publishedAt", "entries",
}
ENTRY_FIELDS = {
    "type", "position", "parentPosition", "value", "detail", "url", "fromRole", "toRole", "year",
}
ENTRY_TYPES = {
    "TECHNOLOGY", "INTERVIEW_ROUND", "INTERVIEW_TOPIC", "INTERVIEW_QUESTION",
    "RESOURCE", "CHALLENGE", "LESSON", "ROLE_TRANSITION",
}
CONTRIBUTION_STATUSES = {"DRAFT", "PUBLISHED", "WITHDRAWN"}


class ReconciliationError(Exception):
    """Safe classification only; never includes response bodies or credentials."""

    def __init__(self, code: str, *, http_status: int | None = None):
        self.code = code
        self.http_status = http_status
        super().__init__(code)


class _SafeArgumentParser(argparse.ArgumentParser):
    def error(self, message):
        # argparse's default error includes unrecognized values (which could be
        # a token passed to a forbidden command-line option).
        self.print_usage(sys.stderr)
        self.exit(2, "Invalid arguments; values were not echoed.\n")


@dataclass(frozen=True)
class ApiResponse:
    status: int
    body: bytes


class _SelectiveJsonReader:
    """Parse selected account fields while lexically skipping all other values."""

    def __init__(self, stream):
        self.stream = stream
        self.lookahead = ""

    def _peek(self) -> str:
        if not self.lookahead:
            self.lookahead = self.stream.read(1)
        return self.lookahead

    def _take(self) -> str:
        value = self._peek()
        self.lookahead = ""
        return value

    def _space(self) -> None:
        while self._peek() in (" ", "\t", "\r", "\n"):
            self._take()

    def _expect(self, char: str) -> None:
        self._space()
        if self._take() != char:
            raise ReconciliationError("ACCOUNT_SOURCE_INVALID")

    def _string(self, *, decode: bool) -> str | None:
        self._space()
        if self._take() != '"':
            raise ReconciliationError("ACCOUNT_SOURCE_INVALID")
        raw = ['"'] if decode else None
        while True:
            char = self._take()
            if not char:
                raise ReconciliationError("ACCOUNT_SOURCE_INVALID")
            if char == '"':
                if raw is None:
                    return None
                raw.append('"')
                try:
                    value = json.loads("".join(raw))
                except (json.JSONDecodeError, UnicodeError):
                    raise ReconciliationError("ACCOUNT_SOURCE_INVALID") from None
                if not isinstance(value, str):
                    raise ReconciliationError("ACCOUNT_SOURCE_INVALID")
                return value
            if ord(char) < 0x20:
                raise ReconciliationError("ACCOUNT_SOURCE_INVALID")
            if char == "\\":
                escape = self._take()
                if escape not in '"\\/bfnrtu':
                    raise ReconciliationError("ACCOUNT_SOURCE_INVALID")
                if raw is not None:
                    raw.extend(("\\", escape))
                if escape == "u":
                    for _ in range(4):
                        digit = self._take()
                        if digit not in "0123456789abcdefABCDEF":
                            raise ReconciliationError("ACCOUNT_SOURCE_INVALID")
                        if raw is not None:
                            raw.append(digit)
            elif raw is not None:
                raw.append(char)

    def _scalar(self):
        token = []
        while self._peek() and self._peek() not in ",]} \t\r\n":
            token.append(self._take())
            if len(token) > 64:
                raise ReconciliationError("ACCOUNT_SOURCE_INVALID")
        if not token:
            raise ReconciliationError("ACCOUNT_SOURCE_INVALID")
        try:
            value = json.loads("".join(token))
        except (json.JSONDecodeError, UnicodeError):
            raise ReconciliationError("ACCOUNT_SOURCE_INVALID") from None
        if isinstance(value, (dict, list, str)):
            raise ReconciliationError("ACCOUNT_SOURCE_INVALID")
        return value

    def _skip_value(self, depth: int = 0) -> None:
        if depth > MAX_ACCOUNT_JSON_NESTING:
            raise ReconciliationError("ACCOUNT_SOURCE_NESTING_LIMIT")
        self._space()
        char = self._peek()
        if char == '"':
            self._string(decode=False)
            return
        if char == "{":
            self._take()
            self._space()
            if self._peek() == "}":
                self._take()
                return
            seen = set()
            while True:
                key = self._string(decode=True)
                if key in seen:
                    raise ReconciliationError("ACCOUNT_SOURCE_INVALID")
                seen.add(key)
                self._expect(":")
                self._skip_value(depth + 1)
                self._space()
                delimiter = self._take()
                if delimiter == "}":
                    return
                if delimiter != ",":
                    raise ReconciliationError("ACCOUNT_SOURCE_INVALID")
        elif char == "[":
            self._take()
            self._space()
            if self._peek() == "]":
                self._take()
                return
            while True:
                self._skip_value(depth + 1)
                self._space()
                delimiter = self._take()
                if delimiter == "]":
                    return
                if delimiter != ",":
                    raise ReconciliationError("ACCOUNT_SOURCE_INVALID")
        else:
            self._scalar()

    def _selected_scalar(self):
        self._space()
        char = self._peek()
        if char == '"':
            return self._string(decode=True)
        if char in ("{", "["):
            self._skip_value()
            return _INVALID_ACCOUNT_FIELD
        return self._scalar()

    def _selected_object(self, selected: set[str], allowed: set[str] | None = None) -> dict:
        self._expect("{")
        result = {}
        seen = set()
        self._space()
        if self._peek() == "}":
            self._take()
            return result
        while True:
            key = self._string(decode=True)
            if key in seen:
                raise ReconciliationError("ACCOUNT_SOURCE_INVALID")
            seen.add(key)
            self._expect(":")
            if key in selected:
                result[key] = self._selected_scalar()
            else:
                if allowed is not None and key not in allowed:
                    raise ReconciliationError("ACCOUNT_SOURCE_UNSUPPORTED_FIELD")
                self._skip_value()
            self._space()
            delimiter = self._take()
            if delimiter == "}":
                return result
            if delimiter != ",":
                raise ReconciliationError("ACCOUNT_SOURCE_INVALID")

    def _account_record(self, outer_fields: set[str], signup_fields: set[str],
                        allowed_signup: set[str]) -> dict:
        self._expect("{")
        result = {}
        seen = set()
        self._space()
        if self._peek() == "}":
            self._take()
            return result
        while True:
            key = self._string(decode=True)
            if key in seen:
                raise ReconciliationError("ACCOUNT_SOURCE_INVALID")
            seen.add(key)
            self._expect(":")
            if key == "signup_request":
                if self._peek_after_space() != "{":
                    self._skip_value()
                    result[key] = _INVALID_ACCOUNT_FIELD
                else:
                    result[key] = self._selected_object(signup_fields, allowed_signup)
            elif key in outer_fields:
                result[key] = self._selected_scalar()
            else:
                self._skip_value()
            self._space()
            delimiter = self._take()
            if delimiter == "}":
                return result
            if delimiter != ",":
                raise ReconciliationError("ACCOUNT_SOURCE_INVALID")

    def _peek_after_space(self) -> str:
        self._space()
        return self._peek()

    def _accounts(self, outer_fields: set[str], signup_fields: set[str],
                  allowed_signup: set[str]) -> list[dict]:
        self._expect("[")
        records = []
        self._space()
        if self._peek() == "]":
            self._take()
            return records
        while True:
            records.append(self._account_record(outer_fields, signup_fields, allowed_signup))
            if len(records) > IMPORTER.EXPECTED_ACCOUNT_COUNT:
                raise ReconciliationError("ACCOUNT_SOURCE_COUNT_MISMATCH")
            self._space()
            delimiter = self._take()
            if delimiter == "]":
                return records
            if delimiter != ",":
                raise ReconciliationError("ACCOUNT_SOURCE_INVALID")

    def read_accounts(self, outer_fields: set[str], signup_fields: set[str],
                      allowed_signup: set[str]) -> list[dict]:
        self._expect("{")
        seen = set()
        records = None
        self._space()
        if self._peek() == "}":
            self._take()
            raise ReconciliationError("ACCOUNT_SOURCE_INVALID")
        while True:
            key = self._string(decode=True)
            if key in seen:
                raise ReconciliationError("ACCOUNT_SOURCE_INVALID")
            seen.add(key)
            self._expect(":")
            if key == "accounts":
                records = self._accounts(outer_fields, signup_fields, allowed_signup)
            else:
                self._skip_value()
            self._space()
            delimiter = self._take()
            if delimiter == "}":
                break
            if delimiter != ",":
                raise ReconciliationError("ACCOUNT_SOURCE_INVALID")
        self._space()
        if self._peek() or records is None:
            raise ReconciliationError("ACCOUNT_SOURCE_INVALID")
        return records


_INVALID_ACCOUNT_FIELD = object()


def load_reconciliation_account_records(account_path: Path, repository_root: Path):
    """Read only identity/profile fields; skip password and all other values."""
    try:
        account_path = _validated_source_path(
            account_path, "accounts_test_only.json", repository_root,
        )
        if account_path.stat().st_size > MAX_ACCOUNT_SOURCE_BYTES:
            raise ReconciliationError("ACCOUNT_SOURCE_TOO_LARGE")
        account_tool = IMPORTER._load_account_tool(repository_root)
        outer_fields = {"synthetic_id", "name", "email", "role", "is_synthetic"}
        signup_fields = {"name", "email", "role", "company", "jobRole", "bio"}
        with account_path.open("r", encoding="utf-8", newline="") as source:
            records = _SelectiveJsonReader(source).read_accounts(
                outer_fields, signup_fields, account_tool.SUPPORTED_SIGNUP_FIELDS,
            )
        if len(records) != IMPORTER.EXPECTED_ACCOUNT_COUNT:
            raise ReconciliationError("ACCOUNT_SOURCE_COUNT_MISMATCH")
        seen_ids = set()
        seen_emails = set()
        for account in records:
            signup = account.get("signup_request")
            if not isinstance(signup, dict) or _INVALID_ACCOUNT_FIELD in account.values():
                raise ReconciliationError("ACCOUNT_SOURCE_INVALID")
            required_outer = ("synthetic_id", "name", "email", "role", "is_synthetic")
            if any(key not in account for key in required_outer):
                raise ReconciliationError("ACCOUNT_SOURCE_INVALID")
            if any(not isinstance(account.get(key), str) or not account[key].strip()
                   for key in ("synthetic_id", "name", "email", "role")):
                raise ReconciliationError("ACCOUNT_SOURCE_INVALID")
            if account["is_synthetic"] is not True or account["role"] != "ALUMNI":
                raise ReconciliationError("ACCOUNT_SOURCE_INVALID")
            if (signup.get("role") != "ALUMNI"
                    or any(not isinstance(signup.get(key), str) or not signup[key].strip()
                           for key in ("name", "email", "company", "jobRole", "bio"))):
                raise ReconciliationError("ACCOUNT_SOURCE_INVALID")
            if any(account[key].strip() != signup[key].strip()
                   for key in ("name", "email", "role")):
                raise ReconciliationError("ACCOUNT_SOURCE_INVALID")
            email = signup["email"].strip().casefold()
            if (not account_tool.EMAIL_PATTERN.fullmatch(signup["email"].strip())
                    or email.rsplit("@", 1)[-1] != account_tool.APPROVED_SYNTHETIC_DOMAIN
                    or account["synthetic_id"] in seen_ids or email in seen_emails):
                raise ReconciliationError("ACCOUNT_SOURCE_INVALID")
            seen_ids.add(account["synthetic_id"])
            seen_emails.add(email)
        account_fingerprint = account_tool.dataset_fingerprint(records)
        if account_fingerprint != IMPORTER.EXPECTED_ACCOUNT_FINGERPRINT:
            raise ReconciliationError("SOURCE_FINGERPRINT_MISMATCH")
        return records, account_tool
    except ReconciliationError:
        raise
    except Exception:
        raise ReconciliationError("ACCOUNT_SOURCE_INVALID") from None


def load_reconciliation_dataset_files(contribution_path: Path, account_path: Path,
                                      repository_root: Path):
    """Use the pinned importer validator with a password-free account projection."""
    try:
        contribution_path = _validated_source_path(
            contribution_path, APPROVED_CONTRIBUTION_FILENAMES, repository_root,
        )
        contribution_document = json.loads(contribution_path.read_text(encoding="utf-8"))
        account_records, account_tool = load_reconciliation_account_records(
            account_path, repository_root,
        )
        return IMPORTER.validate_documents(
            contribution_document,
            account_records,
            expected_contribution_fingerprint=IMPORTER.EXPECTED_CONTRIBUTION_FINGERPRINT,
            expected_account_fingerprint=IMPORTER.EXPECTED_ACCOUNT_FINGERPRINT,
            account_tool=account_tool,
        )
    except ReconciliationError:
        raise
    except Exception:
        raise ReconciliationError("SOURCE_VALIDATION_FAILED") from None


def _validated_source_path(path: Path, expected_name: str | set[str],
                           repository_root: Path) -> Path:
    try:
        if not path.is_absolute() or ".." in path.parts:
            raise ReconciliationError("SOURCE_PATH_NOT_ALLOWED")
        expected_names = {expected_name} if isinstance(expected_name, str) else expected_name
        normalized_names = {os.path.normcase(name) for name in expected_names}
        if os.path.normcase(path.name) not in normalized_names:
            raise ReconciliationError("SOURCE_PATH_NOT_ALLOWED")
        _reject_reparse_components(path)
        approved = APPROVED_SOURCE_DIRECTORY
        _reject_reparse_components(approved)
        resolved = path.resolve(strict=True)
        approved_resolved = approved.resolve(strict=True)
        expected_paths = {
            os.path.normcase(str(approved_resolved / name)) for name in expected_names
        }
        if os.path.normcase(str(resolved)) not in expected_paths:
            raise ReconciliationError("SOURCE_PATH_NOT_ALLOWED")
        info = resolved.stat()
        if not stat.S_ISREG(info.st_mode):
            raise ReconciliationError("SOURCE_PATH_NOT_ALLOWED")
        links = getattr(info, "st_nlink", None)
        if type(links) is not int or links != 1:
            raise ReconciliationError("SOURCE_HARDLINK_OR_LINK_COUNT_UNVERIFIED")
        shared_data = (repository_root / "local_test_data").resolve(strict=False)
        try:
            resolved.relative_to(shared_data)
        except ValueError:
            return resolved
        raise ReconciliationError("SOURCE_PATH_NOT_ALLOWED")
    except ReconciliationError:
        raise
    except Exception:
        raise ReconciliationError("SOURCE_PATH_VALIDATION_FAILED") from None


def _reject_reparse_components(path: Path) -> None:
    """Reject symlinks/reparse points in every existing path component."""
    try:
        absolute = path.absolute()
        current = Path(absolute.anchor)
        for part in absolute.parts[1:]:
            current = current / part
            info = current.lstat()
            if stat.S_ISLNK(info.st_mode):
                raise ReconciliationError("SOURCE_PATH_NOT_ALLOWED")
            if os.name == "nt":
                attributes = getattr(info, "st_file_attributes", None)
                reparse_flag = getattr(stat, "FILE_ATTRIBUTE_REPARSE_POINT", 0x400)
                if type(attributes) is not int:
                    raise ReconciliationError("SOURCE_REPARSE_CHECK_UNAVAILABLE")
                if attributes & reparse_flag:
                    raise ReconciliationError("SOURCE_PATH_NOT_ALLOWED")
    except ReconciliationError:
        raise
    except Exception:
        raise ReconciliationError("SOURCE_REPARSE_CHECK_UNAVAILABLE") from None


def _load_importer_module():
    script = Path(__file__).resolve().with_name("import_dataset_v2_contributions.py")
    spec = importlib.util.spec_from_file_location("mentorax_dataset_v2_importer_readonly", script)
    if spec is None or spec.loader is None:
        raise ReconciliationError("IMPORTER_VALIDATOR_UNAVAILABLE")
    module = importlib.util.module_from_spec(spec)
    # Dataclasses consult sys.modules while their class bodies are executed.
    # Register only for the duration of module loading; this module has no
    # import-time execution side effects.
    sys.modules[spec.name] = module
    try:
        spec.loader.exec_module(module)
    except Exception:
        sys.modules.pop(spec.name, None)
        raise ReconciliationError("IMPORTER_VALIDATOR_UNAVAILABLE") from None
    return module


IMPORTER = _load_importer_module()


def validate_dataset(dataset) -> None:
    """Recheck the pins and four-to-one owner mapping before any prompt or HTTP call."""
    if (dataset.fingerprint != IMPORTER.EXPECTED_CONTRIBUTION_FINGERPRINT
            or dataset.account_fingerprint != IMPORTER.EXPECTED_ACCOUNT_FINGERPRINT):
        raise ReconciliationError("SOURCE_FINGERPRINT_MISMATCH")
    if len(dataset.records) != IMPORTER.EXPECTED_CONTRIBUTION_COUNT:
        raise ReconciliationError("SOURCE_COUNT_MISMATCH")
    source_ids = []
    owner_counts: Counter[str] = Counter()
    owner_email: dict[str, str] = {}
    email_owner: dict[str, str] = {}
    for record in dataset.records:
        source_id = record.source_id
        owner_id = record.alumni_id
        if not all(isinstance(value, str) and value.strip()
                   for value in (source_id, owner_id, record.email)):
            raise ReconciliationError("OWNER_MAPPING_INVALID")
        email = record.email.strip().casefold()
        source_ids.append(source_id)
        owner_counts[owner_id] += 1
        if ((owner_id in owner_email and owner_email[owner_id] != email)
                or (email in email_owner and email_owner[email] != owner_id)):
            raise ReconciliationError("OWNER_MAPPING_INVALID")
        owner_email[owner_id] = email
        email_owner[email] = owner_id
    if (len(source_ids) != IMPORTER.EXPECTED_CONTRIBUTION_COUNT
            or len(set(source_ids)) != IMPORTER.EXPECTED_CONTRIBUTION_COUNT
            or len(owner_counts) != IMPORTER.EXPECTED_ACCOUNT_COUNT
            or len(email_owner) != IMPORTER.EXPECTED_ACCOUNT_COUNT
            or any(count != IMPORTER.CONTRIBUTIONS_PER_OWNER for count in owner_counts.values())):
        raise ReconciliationError("OWNER_MAPPING_INVALID")


def _validation_only_summary(dataset=None, *, passed: bool = False) -> dict:
    """Return counts and pin status only; never include source values."""
    records = getattr(dataset, "records", ()) if dataset is not None else ()
    try:
        contribution_count = len(records)
    except (TypeError, AttributeError):
        records = ()
        contribution_count = 0
    try:
        owner_count = len({record.alumni_id for record in records})
    except (AttributeError, TypeError):
        owner_count = 0
    try:
        entry_count = sum(
            len(record.request.get("entries", ()))
            for record in records
            if isinstance(record.request.get("entries", ()), (list, tuple))
        )
    except (AttributeError, TypeError):
        entry_count = 0
    return {
        "validation": "PASSED" if passed else "FAILED",
        "contribution_count": contribution_count,
        "unique_owner_mapping_count": owner_count,
        "contributions_per_owner": IMPORTER.CONTRIBUTIONS_PER_OWNER,
        "structured_entry_count": entry_count,
        "contribution_fingerprint_match": bool(
            dataset is not None
            and getattr(dataset, "fingerprint", None)
            == IMPORTER.EXPECTED_CONTRIBUTION_FINGERPRINT
        ),
        "account_fingerprint_match": bool(
            dataset is not None
            and getattr(dataset, "account_fingerprint", None)
            == IMPORTER.EXPECTED_ACCOUNT_FINGERPRINT
        ),
        "jwt_prompts": 0,
        "http_requests": 0,
        "database_writes": 0,
        "import_operations": 0,
    }


def is_exact_local_target(api_url: str) -> bool:
    try:
        parsed = urlsplit(api_url)
        return (
            api_url == EXPECTED_API_URL and parsed.scheme == "http"
            and parsed.hostname == EXPECTED_API_HOST and parsed.port == EXPECTED_API_PORT
            and parsed.username is None and parsed.password is None
            and parsed.path == "" and not parsed.query and not parsed.fragment
        )
    except ValueError:
        return False


def _allowed_get_path(path: str) -> bool:
    if re.fullmatch(r"/users/email/[^/?#]+", path):
        return True
    return re.fullmatch(
        r"/api/admin/knowledge/reconciliation\?ownerIds=[1-9][0-9]*(?:,[1-9][0-9]*){0,49}"
        r"&size=(?:[1-9]|[1-4][0-9]|50)(?:&cursor=[A-Za-z0-9_-]{1,256})?",
        path,
    ) is not None


def request_get(path: str, bearer_token: str) -> ApiResponse:
    """Make one fixed-loopback GET; never follows redirects and never retries."""
    if not _allowed_get_path(path):
        raise ReconciliationError("GET_PATH_NOT_ALLOWED")
    connection = http.client.HTTPConnection(
        EXPECTED_API_HOST, EXPECTED_API_PORT, timeout=HTTP_TIMEOUT_SECONDS,
    )
    try:
        connection.connect()
        peer = ipaddress.ip_address(connection.sock.getpeername()[0].split("%", 1)[0])
        if not peer.is_loopback or str(peer) != EXPECTED_API_HOST:
            raise ReconciliationError("LOOPBACK_PEER_MISMATCH")
        connection.request("GET", path, headers={
            "Accept": "application/json",
            "Authorization": "Bearer " + bearer_token,
            "Connection": "close",
        })
        response = connection.getresponse()
        if response.status != 200:
            # Do not read error bodies; redirects are reported and never followed.
            return ApiResponse(response.status, b"")
        body = response.read(MAX_HTTP_BODY + 1)
        if len(body) > MAX_HTTP_BODY:
            raise ReconciliationError("RESPONSE_TOO_LARGE")
        return ApiResponse(response.status, body)
    except ReconciliationError:
        raise
    except (OSError, http.client.HTTPException, socket.timeout, ValueError):
        raise ReconciliationError("NETWORK_ERROR") from None
    finally:
        connection.close()


def _get_json(path: str, token: str, *, request: Callable = request_get):
    response = request(path, token)
    if response.status in {401, 403}:
        raise ReconciliationError("AUTHENTICATION_FAILED", http_status=response.status)
    if response.status != 200:
        raise ReconciliationError("HTTP_ERROR", http_status=response.status)
    try:
        return json.loads(response.body.decode("utf-8"))
    except (UnicodeError, json.JSONDecodeError):
        raise ReconciliationError("UNEXPECTED_RESPONSE") from None


def _valid_token(token: object) -> bool:
    return (isinstance(token, str) and len(token) <= 8192
            and JWT_PATTERN.fullmatch(token) is not None)


def _validate_profile(profile: object, expected_email: str) -> None:
    if not isinstance(profile, dict) or set(profile) != PROFILE_FIELDS:
        raise ReconciliationError("UNEXPECTED_PROFILE_SCHEMA")
    if (type(profile.get("id")) is not int or profile["id"] < 1
            or not isinstance(profile.get("name"), str)
            or not isinstance(profile.get("email"), str)
            or not isinstance(profile.get("role"), str)
            or not isinstance(profile.get("status"), str)
            or any(value is not None and not isinstance(value, str)
                   for key, value in profile.items() if key in PROFILE_OPTIONAL_STRING_FIELDS)):
        raise ReconciliationError("UNEXPECTED_PROFILE_SCHEMA")
    if (profile["email"].strip().casefold() != expected_email.strip().casefold()
            or profile["role"] != "ALUMNI" or profile["status"] != "APPROVED"):
        raise ReconciliationError("AUTHENTICATION_FAILED")


def _validate_contribution(row: object) -> dict:
    if not isinstance(row, dict) or set(row) != CONTRIBUTION_FIELDS:
        raise ReconciliationError("UNEXPECTED_CONTRIBUTION_SCHEMA")
    if (type(row.get("id")) is not int or row["id"] < 1
            or type(row.get("version")) is not int or row["version"] < 1
            or (row["publishedVersion"] is not None
                and (type(row["publishedVersion"]) is not int or row["publishedVersion"] < 1))
            or not isinstance(row.get("category"), str)
            or row["category"] not in IMPORTER.CATEGORIES
            or not isinstance(row.get("title"), str) or not isinstance(row.get("narrative"), str)
            or not isinstance(row.get("status"), str)
            or row["status"] not in CONTRIBUTION_STATUSES
            or type(row.get("studentVisibilityConsent")) is not bool
            or type(row.get("aiRetrievalConsent")) is not bool
            or (row["publishedAt"] is not None and not isinstance(row["publishedAt"], str))
            or any(row.get(key) is not None and not isinstance(row.get(key), str)
                   for key in ("companyName", "jobRole"))
            or (row["experienceYear"] is not None and type(row["experienceYear"]) is not int)):
        raise ReconciliationError("UNEXPECTED_CONTRIBUTION_SCHEMA")
    entries = row.get("entries")
    if not isinstance(entries, list) or len(entries) > IMPORTER.MAX_ENTRIES_PER_REQUEST:
        raise ReconciliationError("UNEXPECTED_CONTRIBUTION_SCHEMA")
    for entry in entries:
        if not isinstance(entry, dict) or set(entry) != ENTRY_FIELDS:
            raise ReconciliationError("UNEXPECTED_ENTRY_SCHEMA")
        if (not isinstance(entry.get("type"), str) or entry["type"] not in ENTRY_TYPES
                or type(entry.get("position")) is not int
                or (entry["parentPosition"] is not None and type(entry["parentPosition"]) is not int)
                or (entry["year"] is not None and type(entry["year"]) is not int)
                or any(entry.get(key) is not None and not isinstance(entry.get(key), str)
                       for key in ("value", "detail", "url", "fromRole", "toRole"))):
            raise ReconciliationError("UNEXPECTED_ENTRY_SCHEMA")
    return row


def _resolve_owner_ids(dataset, token: str, get_json: Callable) -> dict[str, int]:
    by_email: dict[str, int] = {}
    unique_records = {}
    for record in dataset.records:
        unique_records.setdefault(record.alumni_id, record)
    for record in unique_records.values():
        profile = get_json("/users/email/" + quote(record.email, safe=""), token)
        _validate_profile(profile, record.email)
        key = record.email.strip().casefold()
        if key in by_email or profile["id"] in by_email.values():
            raise ReconciliationError("OWNER_MAPPING_INVALID")
        by_email[key] = profile["id"]
    if len(by_email) != IMPORTER.EXPECTED_ACCOUNT_COUNT:
        raise ReconciliationError("OWNER_MAPPING_INVALID")
    return by_email


def _list_reconciliation_contributions(owner_ids: list[int], token: str,
                                       get_json: Callable) -> list[dict]:
    owner_query = ",".join(str(owner_id) for owner_id in owner_ids)
    cursor = None
    seen_cursors: set[str] = set()
    seen_ids: set[int] = set()
    rows: list[dict] = []
    expected_total = None
    expected_revision = None
    last_key = None

    for _ in range(MAX_RECONCILIATION_PAGES):
        path = (f"/api/admin/knowledge/reconciliation?ownerIds={owner_query}"
                f"&size={PAGE_SIZE}")
        if cursor is not None:
            path += "&cursor=" + quote(cursor, safe="")
        page = get_json(path, token)
        page_fields = {"pageSize", "totalRecords", "nextCursor", "hasNext",
                       "snapshotRevision", "contributions"}
        if not isinstance(page, dict) or set(page) != page_fields:
            raise ReconciliationError("UNEXPECTED_PAGE_SCHEMA")
        if (type(page["pageSize"]) is not int or page["pageSize"] != PAGE_SIZE
                or type(page["totalRecords"]) is not int
                or not 0 <= page["totalRecords"] <= MAX_RECONCILIATION_RECORDS
                or type(page["snapshotRevision"]) is not int or page["snapshotRevision"] < 0
                or type(page["hasNext"]) is not bool
                or not isinstance(page["contributions"], list)
                or len(page["contributions"]) > PAGE_SIZE):
            raise ReconciliationError("UNEXPECTED_PAGE_SCHEMA")
        if expected_total is None:
            expected_total = page["totalRecords"]
            expected_revision = page["snapshotRevision"]
        elif (page["totalRecords"] != expected_total
              or page["snapshotRevision"] != expected_revision):
            raise ReconciliationError("SNAPSHOT_CHANGED")

        for item in page["contributions"]:
            if (not isinstance(item, dict) or set(item) != {"ownerId", "contribution"}
                    or type(item["ownerId"]) is not int
                    or item["ownerId"] not in owner_ids):
                raise ReconciliationError("OWNER_SCOPE_MISMATCH")
            row = _validate_contribution(item["contribution"])
            if row["id"] in seen_ids:
                raise ReconciliationError("DUPLICATE_RESPONSE_IDS")
            key = (item["ownerId"], row["id"])
            if last_key is not None and key <= last_key:
                raise ReconciliationError("UNSTABLE_PAGE_ORDER")
            last_key = key
            seen_ids.add(row["id"])
            rows.append({"ownerId": item["ownerId"], **row})

        next_cursor = page["nextCursor"]
        if page["hasNext"]:
            if (not isinstance(next_cursor, str) or not next_cursor
                    or len(page["contributions"]) != PAGE_SIZE
                    or len(next_cursor) > 256 or next_cursor == cursor
                    or next_cursor in seen_cursors):
                raise ReconciliationError("INVALID_CURSOR")
            seen_cursors.add(next_cursor)
            cursor = next_cursor
        else:
            if next_cursor is not None:
                raise ReconciliationError("UNEXPECTED_PAGE_SCHEMA")
            if len(rows) != expected_total:
                raise ReconciliationError("INCOMPLETE_PAGE_SET")
            return rows
    raise ReconciliationError("PAGE_LIMIT_EXCEEDED")


def _classify_row(records, row: dict) -> dict:
    if not isinstance(records, (list, tuple)):
        records = [records]
    matches = [record for record in records
               if IMPORTER.response_matches_request(row, record.request)]
    exact = len(matches) == 1
    category_only = not matches and any(
        row.get("category") == record.request["category"] for record in records
    )
    lifecycle_safe = (
        row.get("status") == "DRAFT"
        and row.get("publishedVersion") is None
        and row.get("publishedAt") is None
        and row.get("studentVisibilityConsent") is False
        and row.get("aiRetrievalConsent") is False
    )
    if len(matches) > 1:
        classification = "AMBIGUOUS_CONTENT_MATCH"
    elif exact and not lifecycle_safe:
        classification = "UNSAFE_LIFECYCLE_MATCH"
    elif exact:
        classification = "CONTENT_MATCH"
    elif category_only:
        classification = "UNRESOLVED_CATEGORY_ONLY"
    else:
        classification = "UNRESOLVED_CONTENT_MISMATCH"
    return {
        "contribution_id": row["id"],
        "category": row["category"],
        "status": row["status"],
        "version": row["version"],
        "published_version": row["publishedVersion"],
        "published": row["publishedVersion"] is not None or row["publishedAt"] is not None,
        "student_visibility_consent": row["studentVisibilityConsent"],
        "ai_retrieval_consent": row["aiRetrievalConsent"],
        "structured_entry_count": len(row["entries"]),
        "exact_payload_match": exact,
        "category_only_match": category_only,
        "lifecycle_safe": lifecycle_safe,
        "matched_source_contribution_id": matches[0].source_id if exact else None,
        "dataset_provenance": "NOT_VERIFIED",
        "classification": classification,
    }


def _safe_owner_error(error: ReconciliationError) -> dict:
    result = {"result": error.code}
    if error.http_status is not None:
        result["http_status"] = error.http_status
    return result


def reconcile_dataset(dataset, token: str, get_json: Callable) -> dict:
    validate_dataset(dataset)
    if not _valid_token(token):
        raise ReconciliationError("AUTHENTICATION_FAILED")
    base_report = {
        "type": "summary", "owners_total": IMPORTER.EXPECTED_ACCOUNT_COUNT,
        "expected_contributions_total": IMPORTER.EXPECTED_CONTRIBUTION_COUNT,
        "expected_contributions_per_owner": IMPORTER.CONTRIBUTIONS_PER_OWNER,
        "source_fingerprint_verified": True, "http_methods": ["GET"],
        "informational_only": True, "import_authorized": False,
        "import_performed": False,
    }
    try:
        owner_ids_by_email = _resolve_owner_ids(dataset, token, get_json)
        owner_ids = sorted(owner_ids_by_email.values())
        rows = _list_reconciliation_contributions(owner_ids, token, get_json)
    except ReconciliationError as error:
        return {**base_report, "status": "INCOMPLETE", "pagination_completeness": "UNVERIFIED",
                "error": error.code, "owners_api_responses_validated": 0, "owners": []}
    except Exception:
        return {**base_report, "status": "INCOMPLETE", "pagination_completeness": "UNVERIFIED",
                "error": "API_ERROR", "owners_api_responses_validated": 0, "owners": []}

    grouped: dict[int, list[dict]] = {owner_id: [] for owner_id in owner_ids}
    for row in rows:
        grouped[row["ownerId"]].append(row)
    records_by_owner: dict[str, list] = {}
    for record in dataset.records:
        records_by_owner.setdefault(record.alumni_id, []).append(record)
    owner_summaries = []
    for alumni_id, owner_records in records_by_owner.items():
        record = owner_records[0]
        owner_id = owner_ids_by_email[record.email.strip().casefold()]
        owner_rows = grouped[owner_id]
        summaries = [_classify_row(owner_records, row) for row in owner_rows]
        matched_sources = [
            summary["matched_source_contribution_id"]
            for summary in summaries if summary["matched_source_contribution_id"] is not None
        ]
        if not owner_rows:
            result = "NO_CONTRIBUTIONS"
        elif any(summary["classification"] in {
                "UNSAFE_LIFECYCLE_MATCH", "AMBIGUOUS_CONTENT_MATCH",
        } for summary in summaries) or len(matched_sources) != len(set(matched_sources)):
            result = "UNSAFE_OR_DUPLICATE"
        elif (len(owner_rows) == IMPORTER.CONTRIBUTIONS_PER_OWNER
              and len(matched_sources) == IMPORTER.CONTRIBUTIONS_PER_OWNER
              and all(summary["classification"] == "CONTENT_MATCH" for summary in summaries)):
            result = "ALL_CONTENT_MATCH"
        else:
            result = "UNRESOLVED"
        owner_summaries.append({
            "source_contribution_ids": [record.source_id for record in owner_records],
            "synthetic_alumni_id": alumni_id,
            "result": result,
            "expected_contribution_count": len(owner_records),
            "observed_contribution_count": len(owner_rows),
            "contributions": summaries,
            "api_response_validated": True,
            "pagination_completeness": "VERIFIED",
            "reconciled": False,
        })
    return {
        **base_report,
        "status": "COMPLETE",
        "owners_api_responses_validated": IMPORTER.EXPECTED_ACCOUNT_COUNT,
        "pagination_completeness": "VERIFIED",
        "snapshot_consistency": "VERIFIED",
        "contributions_observed": len(rows),
        "owners": owner_summaries,
    }


def prompt_for_admin_token():
    return _read_hidden_input("Existing local-test administrator JWT: ")


def _read_hidden_input(prompt: str, *, stdin=None, stderr=None) -> str:
    """Read without an echo-capable fallback; fail if secure terminal control fails."""
    input_stream = stdin or sys.stdin
    output_stream = stderr or sys.stderr
    if not input_stream.isatty() or not output_stream.isatty():
        raise ReconciliationError("SECURE_TOKEN_INPUT_UNAVAILABLE")

    if os.name == "nt":
        try:
            import msvcrt
            output_stream.write(prompt)
            output_stream.flush()
            characters = []
            too_long = False
            while True:
                char = msvcrt.getwch()
                if char in ("\r", "\n"):
                    output_stream.write("\n")
                    output_stream.flush()
                    break
                if char == "\x03":
                    raise KeyboardInterrupt
                if char in ("\x00", "\xe0"):
                    msvcrt.getwch()
                    continue
                if char == "\x08":
                    if characters:
                        characters.pop()
                    continue
                if len(char) != 1 or not char.isascii() or ord(char) < 0x21:
                    continue
                if len(characters) < 8192:
                    characters.append(char)
                else:
                    too_long = True
            if too_long:
                raise ReconciliationError("TOKEN_INPUT_INVALID")
            return "".join(characters)
        except KeyboardInterrupt:
            raise
        except ReconciliationError:
            raise
        except Exception:
            raise ReconciliationError("SECURE_TOKEN_INPUT_UNAVAILABLE") from None

    try:
        import termios
        descriptor = input_stream.fileno()
        original = termios.tcgetattr(descriptor)
        hidden = original.copy()
        hidden[3] &= ~termios.ECHO
        termios.tcsetattr(descriptor, termios.TCSAFLUSH, hidden)
    except Exception:
        raise ReconciliationError("SECURE_TOKEN_INPUT_UNAVAILABLE") from None

    try:
        output_stream.write(prompt)
        output_stream.flush()
        line = input_stream.readline()
        if not line.endswith(("\n", "\r")):
            raise ReconciliationError("TOKEN_INPUT_UNAVAILABLE")
        token = line.rstrip("\r\n")
        if len(token) > 8192:
            raise ReconciliationError("TOKEN_INPUT_INVALID")
        return token
    except ReconciliationError:
        raise
    except Exception:
        raise ReconciliationError("SECURE_TOKEN_INPUT_FAILED") from None
    finally:
        try:
            termios.tcsetattr(descriptor, termios.TCSADRAIN, original)
        except Exception:
            # Do not return a token unless terminal echo was restored safely.
            raise ReconciliationError("SECURE_TOKEN_INPUT_FAILED") from None


def collect_admin_token(token_provider: Callable) -> str:
    """Collect one administrator JWT before any request; never expose failures."""
    try:
        token = token_provider()
    except KeyboardInterrupt:
        raise
    except ReconciliationError:
        raise
    except Exception:
        raise ReconciliationError("TOKEN_INPUT_FAILED") from None
    if not _valid_token(token):
        raise ReconciliationError("AUTHENTICATION_FAILED")
    return token


def run(argv: list[str] | None = None, *, dataset_loader: Callable | None = None,
        token_provider: Callable | None = None, get_json: Callable | None = None,
        stdout=None, stderr=None) -> int:
    parser = _SafeArgumentParser(description=__doc__)
    parser.add_argument("--dataset", type=Path, required=True,
                        help="path to the pinned contributions.json source")
    parser.add_argument("--accounts-dataset", type=Path, required=True,
                        help="path to the pinned accounts_test_only.json identity source")
    parser.add_argument("--api-url", default=EXPECTED_API_URL)
    parser.add_argument("--validate-only", action="store_true",
                        help="validate pinned source files without JWT prompts or network access")
    args = parser.parse_args(argv)
    out = stdout or sys.stdout
    err = stderr or sys.stderr
    loader = dataset_loader if dataset_loader is not None else load_reconciliation_dataset_files
    dataset = None
    try:
        root = Path(__file__).resolve().parents[1]
        dataset = loader(args.dataset.absolute(), args.accounts_dataset.absolute(), root)
        validate_dataset(dataset)
    except Exception:
        if args.validate_only:
            print(json.dumps(_validation_only_summary(dataset), sort_keys=True), file=out)
            return 2
        print(json.dumps({"status": "INCOMPLETE", "error": "SOURCE_VALIDATION_FAILED",
                          "informational_only": True, "import_performed": False}), file=err)
        return 2
    if args.validate_only:
        print(json.dumps(_validation_only_summary(dataset, passed=True), sort_keys=True), file=out)
        return 0
    if not is_exact_local_target(args.api_url):
        print(json.dumps({"status": "INCOMPLETE", "error": "TARGET_NOT_ALLOWED",
                          "informational_only": True, "import_performed": False}), file=err)
        return 2
    provider = token_provider if token_provider is not None else prompt_for_admin_token
    reader = get_json or (lambda path, token: _get_json(path, token))
    if token_provider is None and (not sys.stdin.isatty() or not sys.stderr.isatty()):
        print(json.dumps({"status": "INCOMPLETE", "error": "SECURE_TOKEN_INPUT_UNAVAILABLE",
                          "informational_only": True, "import_performed": False}), file=err)
        return 2
    try:
        token = collect_admin_token(provider)
    except KeyboardInterrupt:
        print(json.dumps({"status": "INCOMPLETE", "error": "INTERRUPTED",
                          "owners_total": IMPORTER.EXPECTED_ACCOUNT_COUNT,
                          "informational_only": True, "import_performed": False}), file=err)
        return 2
    except ReconciliationError as error:
        safe_codes = {
            "SECURE_TOKEN_INPUT_UNAVAILABLE", "SECURE_TOKEN_INPUT_FAILED",
            "TOKEN_INPUT_UNAVAILABLE", "TOKEN_INPUT_INVALID", "TOKEN_INPUT_FAILED",
            "AUTHENTICATION_FAILED",
        }
        error_code = error.code if error.code in safe_codes else "TOKEN_INPUT_FAILED"
        print(json.dumps({"status": "INCOMPLETE", "error": error_code,
                          "owners_total": IMPORTER.EXPECTED_ACCOUNT_COUNT,
                          "informational_only": True, "import_performed": False}), file=err)
        return 2
    try:
        report = reconcile_dataset(dataset, token, reader)
    except KeyboardInterrupt:
        print(json.dumps({"status": "INCOMPLETE", "error": "INTERRUPTED",
                          "owners_total": IMPORTER.EXPECTED_ACCOUNT_COUNT,
                          "informational_only": True, "import_performed": False}), file=err)
        return 2
    finally:
        token = ""
    print(json.dumps(report, ensure_ascii=True, sort_keys=True), file=out)
    return 0 if report["status"] == "COMPLETE" else 2


if __name__ == "__main__":
    raise SystemExit(run())
