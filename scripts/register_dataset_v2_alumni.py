#!/usr/bin/env python3
"""Validate and preview Dataset V2 alumni signup requests.

Dry-run is the only enabled mode. ``--execute`` deliberately fails closed until
the backend provides an independently verifiable local-database identity and
duplicate-account check. This prevents a localhost URL from being mistaken for
a safe local database.
"""

from __future__ import annotations

import argparse
import hashlib
import http.client
import ipaddress
import json
import os
import re
import secrets
import shutil
import stat
import subprocess
import sys
from collections import Counter
from datetime import datetime, timezone
from pathlib import Path
from urllib.parse import urlsplit


DEFAULT_DATASET = Path.home() / "Downloads" / "accounts_test_only.json"
DEFAULT_API_URL = "http://localhost:18080"
EXPECTED_COUNT = 50
EXPECTED_DATASET_FINGERPRINT = "cbf96aa9649c823c7c11db2c5512f47420ec50199cf5dbb97a5bf0d62832afdd"
APPROVED_SYNTHETIC_DOMAIN = "example.com"
PROVISIONING_PATH = "/__local-test/provision-dataset-v2"
PROVISIONING_TOKEN_FILE = "mentorax-provisioning-token.txt"
CREDENTIALS_FILE = "dataset_v2_test_credentials.json"
IMPORT_PRIVATE_DIRECTORY = "dataset_v2_import_private"
IMPORT_PREFLIGHT_TOKEN_FILE = "mentorax-preflight-token.txt"
IMPORT_PRIVATE_FILES = frozenset({
    CREDENTIALS_FILE,
    IMPORT_PREFLIGHT_TOKEN_FILE,
    "dataset_v2_contribution_import_state.json",
    ".dataset_v2_contribution_import.lock",
    "dataset_v2_test_credentials.json.tmp",
    "mentorax-preflight-token.txt.tmp",
    "dataset_v2_contribution_import_state.json.tmp",
})
SUPPORTED_SIGNUP_FIELDS = {
    "name",
    "email",
    "password",
    "role",
    "college",
    "branch",
    "passoutYear",
    "rollno",
    "section",
    "bio",
    "skills",
    "company",
    "jobRole",
    "linkedin",
    "github",
    "profileImage",
    "interests",
    "location",
}
EMAIL_PATTERN = re.compile(r"^[^\s@]+@[^\s@]+\.[^\s@]+$")
GENERATED_PASSWORD_PATTERN = re.compile(r"^[A-Za-z0-9_-]{43}$")


class DatasetError(Exception):
    """Safe-to-display dataset validation failure."""


class AclInspectionError(DatasetError):
    """Windows refused or could not provide ACL metadata."""


class AclVerificationError(DatasetError):
    """ACL metadata was read, but it did not meet the protected-storage policy."""


def _nonblank_string(record: dict, key: str) -> bool:
    value = record.get(key)
    return isinstance(value, str) and bool(value.strip())


def load_and_validate(dataset_path: Path) -> tuple[list[dict], list[str], list[str], list[str]]:
    """Return accounts, validation problems, unsupported fields, and duplicate emails."""
    try:
        with dataset_path.open("r", encoding="utf-8") as source:
            document = json.load(source)
    except FileNotFoundError as exc:
        raise DatasetError(f"Dataset file not found: {dataset_path}") from exc
    except (OSError, UnicodeError, json.JSONDecodeError) as exc:
        # Do not include exception text; malformed JSON diagnostics may echo data.
        raise DatasetError("Dataset could not be safely read as UTF-8 JSON.") from exc

    if not isinstance(document, dict) or not isinstance(document.get("accounts"), list):
        raise DatasetError("Dataset must be a JSON object containing an accounts array.")

    accounts = document["accounts"]
    problems: list[str] = []
    unsupported: set[str] = set()
    if len(accounts) != EXPECTED_COUNT:
        problems.append(f"Expected exactly {EXPECTED_COUNT} account records; found {len(accounts)}.")

    emails: list[str] = []
    synthetic_ids: list[str] = []
    for index, account in enumerate(accounts, start=1):
        label = f"record {index}"
        if not isinstance(account, dict):
            problems.append(f"{label}: record must be an object.")
            continue

        request = account.get("signup_request")
        if not isinstance(request, dict):
            problems.append(f"{label}: signup_request must be an object.")
            continue

        for key in ("synthetic_id", "name", "email", "role"):
            if key == "synthetic_id":
                if not _nonblank_string(account, key):
                    problems.append(f"{label}: {key} is required.")
                else:
                    synthetic_ids.append(account[key].strip())
                continue
            if not _nonblank_string(request, key):
                problems.append(f"{label}: signup_request.{key} is required.")

        email = request.get("email")
        if isinstance(email, str) and email.strip():
            normalized_email = email.strip().casefold()
            emails.append(normalized_email)
            if not EMAIL_PATTERN.fullmatch(email.strip()):
                problems.append(f"{label}: signup_request.email is not a valid email address.")
            elif normalized_email.rsplit("@", 1)[-1] != APPROVED_SYNTHETIC_DOMAIN:
                problems.append(f"{label}: email is outside the approved synthetic domain.")

        if request.get("role") != "ALUMNI" or account.get("role") != "ALUMNI":
            problems.append(f"{label}: both dataset and signup_request roles must be ALUMNI.")
        if account.get("is_synthetic") is not True:
            problems.append(f"{label}: is_synthetic must be true.")

        for identity_key in ("name", "email", "role"):
            outer = account.get(identity_key)
            inner = request.get(identity_key)
            if not isinstance(outer, str) or not isinstance(inner, str) or outer.strip() != inner.strip():
                problems.append(f"{label}: outer and signup_request {identity_key} do not match.")

        unsupported.update(set(request) - SUPPORTED_SIGNUP_FIELDS)

    duplicates = sorted(email for email, count in Counter(emails).items() if count > 1)
    if duplicates:
        problems.append(f"Duplicate dataset email addresses found ({len(duplicates)} unique duplicate values).")
    duplicate_ids = sorted(id_value for id_value, count in Counter(synthetic_ids).items() if count > 1)
    if duplicate_ids:
        problems.append(f"Duplicate synthetic IDs found ({len(duplicate_ids)} unique duplicate values).")

    return accounts, problems, sorted(unsupported), duplicates


def dataset_fingerprint(accounts: list[dict]) -> str:
    """Hash only source identity/profile fields; dataset passwords are never accessed."""
    digest = hashlib.sha256()

    def add_field(value: str) -> None:
        encoded = value.encode("utf-8")
        digest.update(str(len(encoded)).encode("ascii"))
        digest.update(b":")
        digest.update(encoded)

    ordered = sorted(accounts, key=lambda account: account["synthetic_id"])
    add_field(str(len(ordered)))
    for account in ordered:
        signup = account["signup_request"]
        fields = (
            account["synthetic_id"], signup["name"], signup["email"], signup["role"],
            "true" if account["is_synthetic"] is True else "false",
            signup["company"], signup["jobRole"], signup["bio"],
        )
        for field in fields:
            if not isinstance(field, str):
                raise DatasetError("Dataset source fields are incomplete or unsupported.")
            add_field(field)
    return digest.hexdigest()


def is_permitted_local_api(api_url: str) -> bool:
    try:
        parsed = urlsplit(api_url)
        return (
            parsed.scheme == "http"
            and parsed.hostname in {"localhost", "127.0.0.1", "::1"}
            and parsed.username is None
            and parsed.password is None
            and parsed.port == 18080
            and parsed.path in ("", "/")
            and not parsed.query
            and not parsed.fragment
        )
    except ValueError:
        return False


def print_preview(dataset_path: Path, api_url: str, accounts: list[dict],
                  problems: list[str], unsupported: list[str],
                  duplicates: list[str], preflight: dict | None,
                  preflight_error: str | None, execute_requested: bool) -> int:
    # Validation is all-or-nothing for the exact 50-row source-of-truth dataset.
    validated_count = EXPECTED_COUNT if len(accounts) == EXPECTED_COUNT and not problems else 0
    print("Mentorax Dataset V2 alumni signup dry run")
    print(f"Dataset: {dataset_path}")
    print(f"Records found: {len(accounts)}")
    print(f"Records validated: {validated_count}")
    print(f"Local API target: {api_url}")
    print("Signup endpoint: POST /signup (never called; signup is delegated to the guarded local-test service)")
    print("Read-only preflight endpoint: POST /__local-test/preflight")
    print(f"Read-only preflight requests: {1 if preflight is not None else 0}")
    print("Signup requests: 0")
    print("Dataset provisioning requests: 0 (preflight phase)")
    print("Database modifications: 0")
    if preflight is None:
        print("Database isolation: UNVERIFIED")
    else:
        print("Database isolation: VERIFIED against the backend's active JDBC connection")
        print(f"Verified target: {preflight.get('host')}:{preflight.get('port')}/{preflight.get('schema')}")
        print(f"TLS active: {preflight.get('tlsActive')}; Flyway enabled: {preflight.get('flywayEnabled')}")
        print(f"Flyway: version {preflight.get('flywayVersion')}, "
              f"{preflight.get('appliedMigrations')} applied, {preflight.get('pendingMigrations')} pending")
        print(f"Database users: {preflight.get('totalDatabaseUsers')}")
        matches = preflight.get("existingMatchingAccounts", [])
        missing = preflight.get("notYetRegisteredEmails", [])
        unexpected = preflight.get("unexpectedExistingUsers", [])
        mismatches = preflight.get("identityMismatchEmails", [])
        print(f"Existing matching accounts: {len(matches)}")
        for account in matches:
            print(f"  - {account.get('email')} | role={account.get('role')} "
                  f"status={account.get('status')} emailVerified={account.get('emailVerified')} "
                  f"identityMatches={account.get('identityMatches')}")
        print(f"Not yet registered: {len(missing)}")
        for email in missing:
            print(f"  - {email}")
        print(f"Unexpected existing DB users: {len(unexpected)}")
        for user in unexpected:
            print(f"  - userId={user.get('userId')} role={user.get('role')} status={user.get('status')}")
        print("Identity mismatches: " + (", ".join(mismatches) if mismatches else "none"))
    if preflight_error:
        print(f"Database preflight: BLOCKED ({preflight_error})")
    unregistered_count = len(preflight.get("notYetRegisteredEmails", [])) \
        if preflight is not None else 0
    print(f"Dataset accounts not already present: {unregistered_count}")
    print("Existing account status: checked against the verified test datasource" if preflight
          else "Existing account status: UNVERIFIED")
    print("\nField mapping: signup_request.name/email/role/company/jobRole/bio are read from the dataset;")
    print("Dataset passwords are never read or reused. Fresh passwords are generated only after all")
    print("execution gates pass, and are written to restricted ignored local storage.")
    print("All profile fields supported by the SignupRequest DTO are preserved. Fields absent from")
    print("the dataset are omitted; unsupported signup_request fields are listed below.")
    if unsupported:
        print("Unsupported signup_request fields: " + ", ".join(unsupported))
    else:
        print("Unsupported signup_request fields: none")
    print("Dataset-only metadata not sent to signup: synthetic_id, first_name, last_name, "
          "is_synthetic, account_type, notes, required_admin_step")
    print("Duplicate emails within dataset: " + (", ".join(duplicates) if duplicates else "none"))

    print("\nExact alumni preview (dataset identity and signup_request cross-check):")
    for index, account in enumerate(accounts, start=1):
        request = account.get("signup_request") if isinstance(account, dict) else None
        request = request if isinstance(request, dict) else {}
        name = request.get("name", "<invalid>")
        email = request.get("email", "<invalid>")
        role = request.get("role", "<invalid>")
        print(f"{index:02d}. {name} | {email} | {role}")

    if problems:
        print("\nValidation problems:")
        for problem in problems:
            print(f"- {problem}")
    if execute_requested:
        print("\nExecution status: explicitly requested; provisioning safeguards are being evaluated.")
    else:
        print("\nExecution status: dry-run only; no credentials were generated and no writes were requested.")

    # Keep concise sanitized accounting available for reproducible review.
    report = {
        "dataset_file": str(dataset_path),
        "records_found": len(accounts),
        "records_validated": validated_count,
        "attempted": 0,
        "successful": 0,
        "existing_skipped": 0,
        "failed": 0,
        "remaining": unregistered_count if preflight is not None else validated_count,
        "sanitized_errors": problems,
        "dataset_duplicate_emails": duplicates,
        "execution_timestamp_utc": datetime.now(timezone.utc).isoformat(),
        "target_local_api": api_url,
        "database_isolation": "VERIFIED" if preflight is not None else "UNVERIFIED",
        "preflight_requests_made": 1 if preflight is not None else 0,
        "signup_requests_made": 0,
        "database_modifications": 0,
        "unexpected_database_users": len(preflight.get("unexpectedExistingUsers", []))
        if preflight is not None else None,
        "identity_mismatch_count": len(preflight.get("identityMismatchEmails", []))
        if preflight is not None else None,
        "execute_requested": execute_requested,
        "registration_requested": execute_requested,
        "report_phase": "pre_execution_preflight" if execute_requested else "dry_run",
    }
    print("\nSanitized report:")
    print(json.dumps(report, indent=2))
    db_safe = preflight is not None and not preflight.get("unexpectedExistingUsers") \
        and not preflight.get("identityMismatchEmails") \
        and not preflight.get("duplicateDatasetEmails")
    return 0 if not problems and db_safe and not preflight_error else 2


def read_verification_token(repository_root: Path) -> str | None:
    """Read the isolated local preflight token file; never echo its contents."""
    credential_file = repository_root / "local_test_data" / "mentorax-preflight-token.txt"
    if not _is_git_ignored(credential_file, repository_root):
        raise DatasetError("Local verification token is not in ignored local storage.")
    try:
        verify_private_local_file(credential_file)
    except AclInspectionError:
        raise DatasetError("Local verification-token ACL inspection failed.") from None
    except AclVerificationError:
        raise DatasetError("Local verification token is missing or not protected.") from None
    try:
        token = credential_file.read_text(encoding="utf-8").strip()
    except OSError:
        return None
    if len(token) < 43 or "\n" in token or "\r" in token:
        return None
    return token


def read_import_preflight_token(repository_root: Path) -> str | None:
    """Read only the importer-private preflight token after isolated ACL checks."""
    path = _import_private_directory(repository_root) / IMPORT_PREFLIGHT_TOKEN_FILE
    if not _is_git_ignored(path, repository_root):
        raise DatasetError("Importer preflight token is not in ignored private storage.")
    try:
        verify_private_import_file(path, repository_root)
    except AclInspectionError:
        raise DatasetError("Importer preflight-token ACL inspection failed.") from None
    except AclVerificationError:
        raise DatasetError("Importer preflight token is missing or not protected.") from None
    try:
        token = path.read_text(encoding="utf-8").strip()
    except OSError:
        return None
    return token if len(token) >= 43 and "\n" not in token and "\r" not in token else None


def request_database_preflight(api_url: str, accounts: list[dict],
                               repository_root: Path, *,
                               private_import_storage: bool = False) -> tuple[dict | None, str | None]:
    """Call only the loopback read-only preflight route; never the signup route."""
    parsed = urlsplit(api_url)
    port = parsed.port
    host = parsed.hostname
    if host is None or port != 18080 or not is_permitted_local_api(api_url):
        return None, "API target is not the permitted local-test endpoint"

    try:
        token = (read_import_preflight_token(repository_root) if private_import_storage
                 else read_verification_token(repository_root))
    except DatasetError as exc:
        return None, str(exc)
    if token is None:
        return None, "local verification token is missing or invalid"

    request_accounts = []
    for account in accounts:
        signup = account["signup_request"]
        request_accounts.append({
            "syntheticId": account["synthetic_id"],
            "name": signup["name"],
            "email": signup["email"],
            "role": signup["role"],
            "synthetic": account["is_synthetic"],
            "company": signup["company"],
            "jobRole": signup["jobRole"],
            "bio": signup["bio"],
        })
    body = json.dumps({"datasetAccounts": request_accounts}, separators=(",", ":")).encode("utf-8")
    if len(body) > 16 * 1024:
        return None, "dataset preflight payload exceeds the local request limit"

    connection = http.client.HTTPConnection(host, port, timeout=5)
    try:
        connection.connect()
        peer = connection.sock.getpeername()[0].split("%", 1)[0]
        if not ipaddress.ip_address(peer).is_loopback:
            return None, "API socket did not connect to a loopback address"
        connection.request(
            "POST",
            "/__local-test/preflight",
            body=body,
            headers={
                "Content-Type": "application/json",
                "Accept": "application/json",
                "X-Mentorax-Local-Verification": token,
                "Connection": "close",
            },
        )
        response = connection.getresponse()
        if response.status != 200:
            response.read(64 * 1024 + 1)
            return None, f"local preflight endpoint returned HTTP {response.status}"
        raw = response.read(64 * 1024 + 1)
        if len(raw) > 64 * 1024:
            return None, "local preflight response exceeded the size limit"
        try:
            result = json.loads(raw)
        except (UnicodeError, json.JSONDecodeError):
            return None, "local preflight response was not valid JSON"
        if not isinstance(result, dict):
            return None, "local preflight response had an unexpected format"
        expected = {
            "profile": "local-test",
            "host": "127.0.0.1",
            "port": 3309,
            "schema": "mentorax_test",
            "tlsActive": True,
            "flywayEnabled": True,
            "flywayVersion": "27",
            "pendingMigrations": 0,
            "totalDatasetAccounts": EXPECTED_COUNT,
        }
        if any(result.get(key) != value for key, value in expected.items()):
            return None, "backend datasource or migration verification did not match the dedicated test target"
        required_lists = (
            "existingMatchingAccounts", "notYetRegisteredEmails", "unexpectedExistingUsers",
            "duplicateDatasetEmails", "identityMismatchEmails",
        )
        if any(not isinstance(result.get(key), list) for key in required_lists):
            return None, "local preflight response was incomplete"
        dataset_emails = {account["signup_request"]["email"].strip().casefold()
                          for account in accounts}
        existing_accounts = result["existingMatchingAccounts"]
        if any(not isinstance(item, dict) or not isinstance(item.get("email"), str)
               for item in existing_accounts):
            return None, "local preflight existing-account results were incomplete"
        existing_emails = {item["email"].strip().casefold() for item in existing_accounts}
        missing_emails = {
            email.strip().casefold()
            for email in result["notYetRegisteredEmails"] if isinstance(email, str)
        }
        if len(missing_emails) != len(result["notYetRegisteredEmails"]) \
                or existing_emails.intersection(missing_emails) \
                or existing_emails.union(missing_emails) != dataset_emails:
            return None, "database preflight account lists did not reconcile to the dataset"
        if result.get("totalDatabaseUsers") != len(existing_accounts) \
                + len(result["unexpectedExistingUsers"]):
            return None, "database preflight user totals did not reconcile"
        if any(not isinstance(item, dict) or not isinstance(item.get("identityMatches"), bool)
               for item in existing_accounts):
            return None, "database preflight identity results were incomplete"
        if any(not isinstance(item.get("alumniProfileExists"), bool)
               or not isinstance(item.get("emailVerified"), bool)
               for item in existing_accounts):
            return None, "database preflight lifecycle results were incomplete"
        return result, None
    except (OSError, http.client.HTTPException, ValueError):
        return None, "could not complete the loopback database preflight"
    finally:
        connection.close()


def read_provisioning_token(repository_root: Path) -> str | None:
    token_file = repository_root / "local_test_data" / PROVISIONING_TOKEN_FILE
    try:
        token = token_file.read_text(encoding="utf-8").strip()
    except OSError:
        return None
    return token if len(token) >= 43 and "\n" not in token and "\r" not in token else None


def _secure_credentials_path(path: Path, create: bool) -> None:
    local_dir = path.parent
    if (local_dir.name != "local_test_data" or not local_dir.is_dir()
            or local_dir.is_symlink() or _is_reparse_point(local_dir)):
        raise DatasetError("Ignored local_test_data storage is unavailable or unsafe.")
    if os.name == "nt":
        _restrict_windows_acl(local_dir, directory=True)
    else:
        try:
            os.chmod(local_dir, 0o700)
            if local_dir.stat().st_mode & 0o077:
                raise DatasetError("Local credential directory permissions are not owner-only.")
        except OSError as exc:
            raise DatasetError("Local credential directory permissions could not be restricted.") from exc
    if path.exists() and (path.is_symlink() or _is_reparse_point(path)):
        raise DatasetError("Credential storage must not be a symbolic link.")
    if create and not path.exists():
        try:
            descriptor = os.open(path, os.O_CREAT | os.O_EXCL | os.O_WRONLY, 0o600)
            os.close(descriptor)
        except FileExistsError:
            pass
    if not path.exists() or not path.is_file():
        raise DatasetError("Credential storage is not a regular local file.")
    if os.name == "nt":
        _restrict_windows_acl(path, directory=False)
    else:
        try:
            os.chmod(path, 0o600)
            if path.stat().st_mode & 0o077:
                raise DatasetError("Credential file permissions are not owner-only.")
        except OSError as exc:
            raise DatasetError("Credential-file permissions could not be restricted.") from exc


_WINDOWS_SYSTEM_SID = "S-1-5-18"
_WINDOWS_FILE_ATTRIBUTE_REPARSE_POINT = 0x400
_WINDOWS_FULL_CONTROL_MASK = 2032127
_WINDOWS_CONTAINER_INHERIT = 1
_WINDOWS_OBJECT_INHERIT = 2


def _is_reparse_point(path: Path) -> bool:
    try:
        metadata = path.lstat()
    except OSError:
        return False
    return bool(getattr(metadata, "st_file_attributes", 0) & _WINDOWS_FILE_ATTRIBUTE_REPARSE_POINT)


def _is_git_ignored(path: Path, repository_root: Path) -> bool:
    try:
        relative = path.resolve().relative_to(repository_root.resolve()).as_posix()
        result = subprocess.run(
            ["git", "check-ignore", "--quiet", "--", relative],
            cwd=repository_root, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL,
            check=False, shell=False,
        )
    except (OSError, ValueError):
        return False
    return result.returncode == 0


def evaluate_windows_acl(snapshot: object, *, directory: bool = False) -> bool:
    """Evaluate a sanitized ACL snapshot without consulting the filesystem."""
    if not isinstance(snapshot, dict):
        return False
    owner_sid = snapshot.get("ownerSid")
    current_sid = snapshot.get("currentSid")
    rules = snapshot.get("rules")
    if (not isinstance(owner_sid, str) or not isinstance(current_sid, str)
            or not current_sid.startswith("S-") or not isinstance(rules, list)):
        return False
    allowed = {current_sid, _WINDOWS_SYSTEM_SID}
    if (snapshot.get("protected") is not True or snapshot.get("canonical") is not True
            or owner_sid not in allowed or len(rules) != 2
            or any(not isinstance(rule, dict) or not isinstance(rule.get("sid"), str)
                   for rule in rules)):
        return False
    if {rule["sid"] for rule in rules} != allowed:
        return False
    expected_inheritance = (
        _WINDOWS_CONTAINER_INHERIT | _WINDOWS_OBJECT_INHERIT if directory else 0
    )
    for rule in rules:
        if not isinstance(rule, dict):
            return False
        rights = rule.get("rights")
        if (rule.get("sid") not in allowed or rule.get("type") != "Allow"
                or rule.get("inherited") is not False or type(rights) is not int
                or (rights & _WINDOWS_FULL_CONTROL_MASK) != _WINDOWS_FULL_CONTROL_MASK
                or type(rule.get("inheritance")) is not int
                or rule["inheritance"] != expected_inheritance):
            return False
    return True


def _windows_acl_snapshot(path: Path) -> dict:
    powershell = shutil.which("powershell.exe") or shutil.which("powershell")
    if not powershell:
        raise AclInspectionError("Windows ACL inspection tooling is unavailable.")
    escaped_path = str(path).replace("'", "''")
    script = (
        f"$p='{escaped_path}'; try {{ $a=Get-Acl -LiteralPath $p -ErrorAction Stop; "
        "$sid=[System.Security.Principal.WindowsIdentity]::GetCurrent().User.Value; "
        "$owner=$a.GetOwner([System.Security.Principal.SecurityIdentifier]).Value; "
        "$rules=@($a.GetAccessRules($true,$true,[System.Security.Principal.SecurityIdentifier])); "
        "$items=@(foreach($r in $rules) { [PSCustomObject]@{ "
        "sid=$r.IdentityReference.Value; type=$r.AccessControlType.ToString(); "
        "rights=[int64]$r.FileSystemRights; inherited=[bool]$r.IsInherited; "
        "inheritance=[int]$r.InheritanceFlags } }); "
        "$snapshot=[PSCustomObject]@{ ownerSid=$owner; currentSid=$sid; "
        "protected=[bool]$a.AreAccessRulesProtected; canonical=[bool]$a.AreAccessRulesCanonical; "
        "rules=$items }; $snapshot | ConvertTo-Json -Compress -Depth 5 "
        "} catch { exit 5 }"
    )
    try:
        result = subprocess.run(
            [powershell, "-NoLogo", "-NoProfile", "-NonInteractive", "-Command", script],
            stdout=subprocess.PIPE, stderr=subprocess.DEVNULL, check=False,
            shell=False, text=True, timeout=10,
        )
    except (OSError, subprocess.TimeoutExpired):
        raise AclInspectionError("Windows ACL inspection failed.") from None
    if result.returncode != 0:
        raise AclInspectionError("Windows ACL inspection failed.")
    try:
        snapshot = json.loads(result.stdout)
    except (TypeError, json.JSONDecodeError):
        raise AclInspectionError("Windows ACL inspection returned invalid metadata.") from None
    if not isinstance(snapshot, dict) or snapshot.get("inspectionError") is True:
        raise AclInspectionError("Windows ACL inspection failed.")
    if (not isinstance(snapshot.get("ownerSid"), str)
            or not isinstance(snapshot.get("currentSid"), str)
            or type(snapshot.get("protected")) is not bool
            or type(snapshot.get("canonical")) is not bool
            or not isinstance(snapshot.get("rules"), list)
            or any(not isinstance(rule, dict)
                   or not isinstance(rule.get("sid"), str)
                   or not isinstance(rule.get("type"), str)
                   or type(rule.get("rights")) is not int
                   or type(rule.get("inherited")) is not bool
                   or type(rule.get("inheritance")) is not int
                   for rule in snapshot["rules"])):
        raise AclInspectionError("Windows ACL inspection returned incomplete metadata.")
    return snapshot


def windows_acl_is_private(path: Path, *, directory: bool = False) -> bool:
    """Return False for a readable but noncompliant ACL; raise on inspection failure."""
    return evaluate_windows_acl(_windows_acl_snapshot(path), directory=directory)


def verify_private_local_file(path: Path) -> None:
    """Require a regular local_test_data file protected for its user and SYSTEM."""
    if (path.parent.name != "local_test_data" or path.parent.is_symlink()
            or _is_reparse_point(path.parent) or not path.parent.is_dir()
            or not path.exists() or path.is_symlink()
            or _is_reparse_point(path)):
        raise AclVerificationError("Protected local secret file is missing or is not a regular file.")
    try:
        metadata = path.stat()
    except OSError:
        raise AclInspectionError("Protected local secret file metadata could not be inspected.") from None
    if not stat.S_ISREG(metadata.st_mode) or metadata.st_nlink != 1:
        raise AclVerificationError("Protected local secret path is not an unlinked regular file.")
    if os.name == "nt":
        if (not windows_acl_is_private(path.parent, directory=True)
                or not windows_acl_is_private(path, directory=False)):
            raise AclVerificationError("Protected local secret file ACL did not meet policy.")
    else:
        mode = stat.S_IMODE(metadata.st_mode)
        directory_metadata = path.parent.stat()
        directory_mode = stat.S_IMODE(directory_metadata.st_mode)
        if (directory_metadata.st_uid not in {os.geteuid(), 0}
                or directory_mode & 0o077 or directory_mode & 0o700 != 0o700
                or metadata.st_uid not in {os.geteuid(), 0} or mode & 0o077
                or mode & 0o600 != 0o600):
            raise AclVerificationError("Protected local secret file permissions did not meet policy.")


def _import_private_directory(repository_root: Path) -> Path:
    return repository_root / "local_test_data" / IMPORT_PRIVATE_DIRECTORY


def _normalized_absolute_path(path: Path) -> Path:
    return Path(os.path.normcase(os.path.abspath(os.fspath(path))))


def _is_import_private_file_name(name: str) -> bool:
    if name in IMPORT_PRIVATE_FILES:
        return True
    state_probe_prefix = ".dataset_v2_contribution_import_state.json.probe-"
    if name.startswith(state_probe_prefix):
        suffix = name[len(state_probe_prefix):]
        return len(suffix) == 32 and all(ch in "0123456789abcdef" for ch in suffix)
    probe_tmp_prefix = state_probe_prefix
    if name.startswith(probe_tmp_prefix) and name.endswith(".tmp"):
        suffix = name[len(probe_tmp_prefix):-4]
        return len(suffix) == 32 and all(ch in "0123456789abcdef" for ch in suffix)
    return False


def _validate_import_private_path(path: Path, repository_root: Path, *, directory: bool) -> Path:
    root = _normalized_absolute_path(repository_root)
    shared = root / "local_test_data"
    private = _import_private_directory(root)
    expected = private if directory else private / path.name
    candidate = _normalized_absolute_path(path)
    if candidate != expected or (not directory and not _is_import_private_file_name(path.name)):
        raise AclVerificationError("Path is outside the allowlisted importer-private storage.")
    if (shared.is_symlink() or _is_reparse_point(shared) or not shared.is_dir()
            or private.is_symlink() or _is_reparse_point(private)):
        raise AclVerificationError("Importer-private storage path is missing or unsafe.")
    return private


def evaluate_import_private_windows_acl(snapshot: object, *, directory: bool = False) -> bool:
    if not evaluate_windows_acl(snapshot, directory=False):
        return False
    if not isinstance(snapshot, dict):
        return False
    current_sid = snapshot.get("currentSid")
    if directory and snapshot.get("ownerSid") != current_sid:
        return False
    rules = snapshot.get("rules")
    return (isinstance(rules, list)
            and all(isinstance(rule, dict) and rule.get("rights") == _WINDOWS_FULL_CONTROL_MASK
                    and rule.get("inheritance") == 0 for rule in rules))


def windows_import_private_acl_is_private(path: Path, repository_root: Path, *,
                                          directory: bool = False) -> bool:
    _validate_import_private_path(path, repository_root, directory=directory)
    return evaluate_import_private_windows_acl(_windows_acl_snapshot(path), directory=directory)


def verify_import_private_directory(repository_root: Path) -> Path:
    private = _validate_import_private_path(
        _import_private_directory(repository_root), repository_root, directory=True,
    )
    if not private.exists() or not private.is_dir():
        raise AclVerificationError("Importer-private directory is missing or not a directory.")
    try:
        metadata = private.lstat()
    except OSError:
        raise AclInspectionError("Importer-private directory metadata could not be inspected.") from None
    if (not stat.S_ISDIR(metadata.st_mode)
            or getattr(metadata, "st_file_attributes", 0) & _WINDOWS_FILE_ATTRIBUTE_REPARSE_POINT):
        raise AclVerificationError("Importer-private directory is a reparse point or not a directory.")
    if not _is_git_ignored(private, repository_root):
        raise AclVerificationError("Importer-private directory is not Git-ignored.")
    if os.name == "nt":
        if not windows_import_private_acl_is_private(private, repository_root, directory=True):
            raise AclVerificationError("Importer-private directory ACL or owner did not meet policy.")
    else:
        try:
            mode = stat.S_IMODE(metadata.st_mode)
            if metadata.st_uid not in {os.geteuid(), 0} or mode & 0o077 or mode & 0o700 != 0o700:
                raise AclVerificationError("Importer-private directory permissions did not meet policy.")
        except OSError:
            raise AclInspectionError("Importer-private directory permissions could not be inspected.") from None
    return private


def verify_private_import_file(path: Path, repository_root: Path) -> None:
    private = verify_import_private_directory(repository_root)
    _validate_import_private_path(path, repository_root, directory=False)
    if path.parent != private or not path.exists() or path.is_symlink() or _is_reparse_point(path):
        raise AclVerificationError("Importer-private file is missing or unsafe.")
    try:
        metadata = path.lstat()
    except OSError:
        raise AclInspectionError("Importer-private file metadata could not be inspected.") from None
    if not stat.S_ISREG(metadata.st_mode) or metadata.st_nlink != 1:
        raise AclVerificationError("Importer-private file is not a single-link regular file.")
    if not _is_git_ignored(path, repository_root):
        raise AclVerificationError("Importer-private file is not Git-ignored.")
    if os.name == "nt":
        if not windows_import_private_acl_is_private(path, repository_root):
            raise AclVerificationError("Importer-private file ACL did not meet policy.")
    else:
        try:
            mode = stat.S_IMODE(metadata.st_mode)
            if metadata.st_uid not in {os.geteuid(), 0} or mode & 0o077 or mode & 0o600 != 0o600:
                raise AclVerificationError("Importer-private file permissions did not meet policy.")
        except OSError:
            raise AclInspectionError("Importer-private file permissions could not be inspected.") from None


def _validate_import_private_children(private: Path) -> None:
    persistent = {CREDENTIALS_FILE, IMPORT_PREFLIGHT_TOKEN_FILE,
                  "dataset_v2_contribution_import_state.json",
                  ".dataset_v2_contribution_import.lock"}
    try:
        children = tuple(private.iterdir())
    except OSError:
        raise AclInspectionError("Importer-private directory contents could not be inspected.") from None
    for child in children:
        if child.name not in persistent:
            raise AclVerificationError("Importer-private storage contains an unexpected entry.")
        try:
            metadata = child.lstat()
        except OSError:
            raise AclInspectionError("Importer-private file metadata could not be inspected.") from None
        if (not stat.S_ISREG(metadata.st_mode) or metadata.st_nlink != 1
                or getattr(metadata, "st_file_attributes", 0) & _WINDOWS_FILE_ATTRIBUTE_REPARSE_POINT):
            raise AclVerificationError("Importer-private storage contains an unsafe file.")


def restrict_import_private_acl(path: Path, repository_root: Path, *, directory: bool = False) -> None:
    """Repair only the exact private directory or an allowlisted importer file."""
    private = _validate_import_private_path(path, repository_root, directory=directory)
    if not path.exists() or path.is_symlink() or _is_reparse_point(path):
        raise AclVerificationError("Importer-private ACL target is missing or unsafe.")
    if directory:
        if not path.is_dir():
            raise AclVerificationError("Importer-private ACL target is not a directory.")
        _validate_import_private_children(private)
    else:
        if not path.is_file() or path.parent != private:
            raise AclVerificationError("Importer-private ACL target is not an allowlisted file.")
        try:
            if path.stat().st_nlink != 1:
                raise AclVerificationError("Importer-private file has multiple hard links.")
        except OSError:
            raise AclInspectionError("Importer-private file metadata could not be inspected.") from None
    if not _is_git_ignored(path, repository_root):
        raise AclVerificationError("Importer-private ACL target is not Git-ignored.")
    if os.name != "nt":
        try:
            os.chmod(path, 0o700 if directory else 0o600)
        except OSError:
            raise AclVerificationError("Importer-private permissions could not be restricted.") from None
        return
    powershell = shutil.which("powershell.exe") or shutil.which("powershell")
    if not powershell:
        raise AclInspectionError("Importer-private ACL tooling is unavailable.")
    _run_import_private_acl_repair(path, directory=directory, powershell=powershell)
    if not windows_import_private_acl_is_private(path, repository_root, directory=directory):
        raise AclVerificationError("Importer-private ACL or owner did not meet policy after repair.")


def _run_import_private_acl_repair(path: Path, *, directory: bool,
                                   powershell: str | None = None) -> None:
    powershell = powershell or shutil.which("powershell.exe") or shutil.which("powershell")
    if not powershell:
        raise AclInspectionError("Importer-private ACL tooling is unavailable.")
    script = _import_private_acl_repair_script(path, directory=directory)
    try:
        result = subprocess.run(
            [powershell, "-NoLogo", "-NoProfile", "-NonInteractive", "-Command", script],
            stdout=subprocess.PIPE, stderr=subprocess.PIPE, check=False,
            shell=False, text=True, timeout=10,
        )
    except (OSError, subprocess.TimeoutExpired):
        raise AclInspectionError("Importer-private ACL repair failed.") from None
    if result.returncode != 0 or result.stdout.strip() != "ACL_REPAIRED":
        # PowerShell reports only a safe exception class; never include its
        # message, which can contain paths or other environment details.
        match = re.fullmatch(r"ACL_REPAIR_FAILED:([A-Za-z][A-Za-z0-9]*)", (result.stderr or "").strip())
        detail = f" ({match.group(1)})" if match else ""
        raise AclVerificationError(
            f"Importer-private DACL repair did not complete safely{detail}."
        )


def _import_private_acl_repair_script(path: Path, *, directory: bool = False) -> str:
    escaped_path = str(path).replace("'", "''")
    descriptor_type = "DirectorySecurity" if directory else "FileSecurity"
    persist_type = "Directory" if directory else "File"
    owner_check = (
        "if ($owner.Value -ne $sid.Value) { throw 'Directory owner must already be the current user.' }; "
        if directory else
        "if ($owner.Value -ne $sid.Value -and $owner.Value -ne 'S-1-5-18') "
        "{ throw 'File owner is outside the permitted principals.' }; "
    )
    return (
        f"$p='{escaped_path}'; try {{ $existing=Get-Acl -LiteralPath $p -ErrorAction Stop; "
        "$sid=[System.Security.Principal.WindowsIdentity]::GetCurrent().User; "
        "$owner=$existing.GetOwner([System.Security.Principal.SecurityIdentifier]); "
        f"{owner_check}"
        f"$system=[System.Security.Principal.SecurityIdentifier]::new('S-1-5-18'); "
        f"$a=New-Object System.Security.AccessControl.{descriptor_type}; "
        "$a.SetAccessRuleProtection($true,$false); "
        "$inherit=[System.Security.AccessControl.InheritanceFlags]::None; "
        "$rights=[System.Security.AccessControl.FileSystemRights]::FullControl; "
        "$none=[System.Security.AccessControl.PropagationFlags]::None; "
        "$allow=[System.Security.AccessControl.AccessControlType]::Allow; "
        "$ur=[System.Security.AccessControl.FileSystemAccessRule]::new($sid,$rights,$inherit,$none,$allow); "
        "$sr=[System.Security.AccessControl.FileSystemAccessRule]::new($system,$rights,$inherit,$none,$allow); "
        "[void]$a.AddAccessRule($ur); [void]$a.AddAccessRule($sr); "
        f"[System.IO.{persist_type}]::SetAccessControl($p,$a); 'ACL_REPAIRED' "
        "} catch { [Console]::Error.WriteLine('ACL_REPAIR_FAILED:' + $_.Exception.GetType().Name); exit 5 }"
    )


def prepare_import_private_storage(repository_root: Path) -> Path:
    shared = repository_root / "local_test_data"
    if (shared.is_symlink() or _is_reparse_point(shared) or not shared.is_dir()):
        raise AclVerificationError("Shared local test-data directory is missing or unsafe.")
    private = _import_private_directory(repository_root)
    if private.is_symlink() or _is_reparse_point(private):
        raise AclVerificationError("Importer-private directory is a reparse point.")
    created = False
    if not private.exists():
        try:
            private.mkdir(mode=0o700)
            created = True
        except OSError:
            raise AclVerificationError("Importer-private directory could not be created.") from None
    if not private.is_dir():
        raise AclVerificationError("Importer-private storage path is not a directory.")
    _validate_import_private_children(private)
    if os.name == "nt":
        restrict_import_private_acl(private, repository_root, directory=True)
    else:
        try:
            os.chmod(private, 0o700)
        except OSError:
            raise AclVerificationError("Importer-private directory permissions could not be restricted.") from None
    try:
        verified = verify_import_private_directory(repository_root)
    except Exception:
        if created:
            try:
                private.rmdir()
            except OSError:
                pass
        raise
    return verified


def _restrict_windows_acl(path: Path, directory: bool) -> None:
    """Legacy registration-store ACL helper; importer code must not call it."""
    allowed_path = path.name == "local_test_data" if directory else path.parent.name == "local_test_data"
    if (not allowed_path or path.is_symlink() or _is_reparse_point(path)
            or (not directory and _is_reparse_point(path.parent))
            or not path.exists() or (directory and not path.is_dir())
            or (not directory and not path.is_file())):
        raise DatasetError("Protected local storage path is not eligible for ACL repair.")
    if not directory:
        try:
            if path.stat().st_nlink != 1:
                raise DatasetError("Protected local storage file has multiple hard links.")
        except OSError:
            raise AclInspectionError("Protected local storage file metadata could not be inspected.") from None
    powershell = shutil.which("powershell.exe") or shutil.which("powershell")
    if not powershell:
        raise AclInspectionError("Windows ACL repair tooling is unavailable.")
    escaped_path = str(path).replace("'", "''")
    inheritance = (
        "[System.Security.AccessControl.InheritanceFlags]::ContainerInherit -bor "
        "[System.Security.AccessControl.InheritanceFlags]::ObjectInherit"
        if directory else "[System.Security.AccessControl.InheritanceFlags]::None"
    )
    script = (
        f"$p='{escaped_path}'; try {{ $a=Get-Acl -LiteralPath $p -ErrorAction Stop; "
        "$sid=[System.Security.Principal.WindowsIdentity]::GetCurrent().User; "
        "$system=[System.Security.Principal.SecurityIdentifier]::new('S-1-5-18'); "
        "$a.SetAccessRuleProtection($true,$false); "
        "foreach($r in @($a.Access)) { [void]$a.RemoveAccessRuleAll($r) }; $a.SetOwner($sid); "
        f"$inherit={inheritance}; "
        "$rights=[System.Security.AccessControl.FileSystemRights]::FullControl; "
        "$none=[System.Security.AccessControl.PropagationFlags]::None; "
        "$allow=[System.Security.AccessControl.AccessControlType]::Allow; "
        "$ur=[System.Security.AccessControl.FileSystemAccessRule]::new($sid,$rights,$inherit,$none,$allow); "
        "$sr=[System.Security.AccessControl.FileSystemAccessRule]::new($system,$rights,$inherit,$none,$allow); "
        "[void]$a.AddAccessRule($ur); [void]$a.AddAccessRule($sr); "
        "Set-Acl -LiteralPath $p -AclObject $a -ErrorAction Stop; 'ACL_REPAIRED' "
        "} catch { 'ACL_REPAIR_FAILED' }"
    )
    try:
        result = subprocess.run(
            [powershell, "-NoLogo", "-NoProfile", "-NonInteractive", "-Command", script],
            stdout=subprocess.PIPE, stderr=subprocess.DEVNULL, check=False,
            shell=False, text=True, timeout=10,
        )
    except (OSError, subprocess.TimeoutExpired):
        raise AclInspectionError("Windows ACL repair could not be completed.") from None
    if result.returncode != 0 or result.stdout.strip() != "ACL_REPAIRED":
        raise AclVerificationError("Windows ACL repair did not complete safely.")
    if not windows_acl_is_private(path, directory=directory):
        raise AclVerificationError("Windows ACL repair did not produce the required protected ACL.")


def _load_or_create_passwords(repository_root: Path, accounts: list[dict],
                              missing_emails: set[str], fingerprint: str) -> dict[str, str]:
    path = repository_root / "local_test_data" / CREDENTIALS_FILE
    passwords: dict[str, str] = {}
    if path.exists():
        _secure_credentials_path(path, create=False)
        try:
            stored = json.loads(path.read_text(encoding="utf-8"))
        except (OSError, UnicodeError, json.JSONDecodeError) as exc:
            raise DatasetError("Existing local credential file is unreadable or malformed; refusing to replace it.") from exc
        if not isinstance(stored, dict) or stored.get("sourceFingerprint") != fingerprint \
                or not isinstance(stored.get("passwords"), dict):
            raise DatasetError("Existing local credential file does not match this Dataset V2 source.")
        allowed_emails = {account["signup_request"]["email"].strip().casefold() for account in accounts}
        for email, password in stored["passwords"].items():
            if email not in allowed_emails or not isinstance(password, str) \
                    or not GENERATED_PASSWORD_PATTERN.fullmatch(password):
                raise DatasetError("Existing local credential file contains an invalid account entry.")
            passwords[email] = password

    changed = False
    for email in sorted(missing_emails):
        if email not in passwords:
            passwords[email] = secrets.token_urlsafe(32)
            if not GENERATED_PASSWORD_PATTERN.fullmatch(passwords[email]):
                raise DatasetError("The local password generator did not return the required format.")
            changed = True
    if changed:
        _write_credentials_atomically(path, fingerprint, passwords)
    return passwords


def _write_credentials_atomically(path: Path, fingerprint: str, passwords: dict[str, str]) -> None:
    temporary = path.with_name(path.name + ".tmp")
    if temporary.exists():
        _secure_credentials_path(temporary, create=False)
        try:
            temporary.unlink()
        except OSError as exc:
            raise DatasetError("A stale temporary credential file could not be safely replaced.") from exc
    try:
        descriptor = os.open(temporary, os.O_CREAT | os.O_EXCL | os.O_WRONLY, 0o600)
        os.close(descriptor)
        _secure_credentials_path(temporary, create=False)
        payload = json.dumps({"sourceFingerprint": fingerprint, "passwords": passwords},
                             sort_keys=True, separators=(",", ":"))
        with temporary.open("w", encoding="utf-8", newline="\n") as target:
            target.write(payload)
            target.flush()
            os.fsync(target.fileno())
        os.replace(temporary, path)
        _secure_credentials_path(path, create=False)
    except (OSError, DatasetError) as exc:
        try:
            temporary.unlink(missing_ok=True)
        except OSError:
            pass
        if isinstance(exc, DatasetError):
            raise
        raise DatasetError("Generated credentials could not be stored securely.") from exc


def request_synthetic_provisioning(api_url: str, accounts: list[dict], preflight: dict,
                                   passwords: dict[str, str], fingerprint: str,
                                   repository_root: Path) -> tuple[dict | None, str | None]:
    token = read_provisioning_token(repository_root)
    if token is None:
        return None, "local provisioning authorization is missing or invalid"
    parsed = urlsplit(api_url)
    if not is_permitted_local_api(api_url):
        return None, "API target is not the permitted local-test endpoint"
    existing = {item["email"].strip().casefold()
                for item in preflight.get("existingMatchingAccounts", [])}
    request_accounts = []
    for account in accounts:
        signup = account["signup_request"]
        email = signup["email"].strip().casefold()
        request_accounts.append({
            "syntheticId": account["synthetic_id"],
            "name": signup["name"],
            "email": signup["email"],
            "role": signup["role"],
            "synthetic": account["is_synthetic"],
            "company": signup["company"],
            "jobRole": signup["jobRole"],
            "bio": signup["bio"],
            "password": None if email in existing else passwords[email],
        })
    body = json.dumps({"datasetFingerprint": fingerprint, "accounts": request_accounts},
                      separators=(",", ":")).encode("utf-8")
    if len(body) > 256 * 1024:
        return None, "provisioning request exceeded the local size limit"

    last_error = "local provisioning request failed"
    for attempt in range(2):
        connection = http.client.HTTPConnection(parsed.hostname, parsed.port, timeout=120)
        try:
            connection.connect()
            peer = connection.sock.getpeername()[0].split("%", 1)[0]
            if not ipaddress.ip_address(peer).is_loopback:
                return None, "provisioning socket did not connect to loopback"
            connection.request("POST", PROVISIONING_PATH, body=body, headers={
                "Content-Type": "application/json",
                "Accept": "application/json",
                "X-Mentorax-Local-Provisioning": token,
                "Connection": "close",
            })
            response = connection.getresponse()
            raw = response.read(64 * 1024 + 1)
            if len(raw) > 64 * 1024:
                return None, "provisioning response exceeded the local size limit"
            if response.status >= 500 and attempt == 0:
                last_error = "local provisioning service returned a transient server error"
                continue
            if response.status != 200:
                return None, f"local provisioning endpoint returned HTTP {response.status}"
            try:
                result = json.loads(raw)
            except (UnicodeError, json.JSONDecodeError):
                return None, "local provisioning response was not valid JSON"
            if not isinstance(result, dict) or not isinstance(result.get("outcomes"), list):
                return None, "local provisioning response was incomplete"
            return result, None
        except (OSError, http.client.HTTPException, ValueError):
            last_error = "local provisioning connection failed; safe retry policy exhausted"
            if attempt == 1:
                return None, last_error
        finally:
            connection.close()
    return None, last_error


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--dataset", type=Path, default=DEFAULT_DATASET,
                        help="path to the original accounts_test_only.json")
    parser.add_argument("--api-url", default=DEFAULT_API_URL,
                        help=f"local backend URL (default: {DEFAULT_API_URL})")
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument("--dry-run", action="store_true", help="validate and preview only (default)")
    mode.add_argument("--execute", action="store_true", help="provision only after all local safeguards pass")
    parser.add_argument("--confirm-local-test-provisioning", action="store_true",
                        help="required second confirmation for local synthetic account provisioning")
    args = parser.parse_args(argv)

    if not is_permitted_local_api(args.api_url):
        print("Refusing: API URL must be plain HTTP on localhost, 127.0.0.1, or ::1.", file=sys.stderr)
        return 2

    try:
        accounts, problems, unsupported, duplicates = load_and_validate(args.dataset.resolve())
    except DatasetError as exc:
        print(str(exc), file=sys.stderr)
        return 2

    fingerprint = None
    if not problems:
        try:
            fingerprint = dataset_fingerprint(accounts)
        except (DatasetError, KeyError, TypeError):
            problems.append("Dataset source identity/profile fields are incomplete.")
        if fingerprint != EXPECTED_DATASET_FINGERPRINT:
            problems.append("Dataset does not match the pinned original Dataset V2 identity/profile source.")

    if problems:
        return print_preview(args.dataset.resolve(), args.api_url, accounts, problems,
                             unsupported, duplicates, None,
                             "dataset integrity validation failed", args.execute)

    repository_root = Path(__file__).resolve().parents[1]
    preflight, preflight_error = request_database_preflight(args.api_url, accounts, repository_root)
    result = print_preview(args.dataset.resolve(), args.api_url, accounts, problems,
                           unsupported, duplicates, preflight, preflight_error, args.execute)
    if not args.execute:
        return result
    if not args.confirm_local_test_provisioning:
        print("\nEXECUTION REFUSED: --confirm-local-test-provisioning is also required. "
              "No passwords were generated and no provisioning request was sent.", file=sys.stderr)
        return 3
    if problems or preflight is None or preflight_error:
        print("\nEXECUTION REFUSED: dataset or read-only database preflight failed. "
              "No passwords were generated and no provisioning request was sent.", file=sys.stderr)
        return 3
    blocked = (
        preflight.get("unexpectedExistingUsers")
        or preflight.get("identityMismatchEmails")
        or preflight.get("duplicateDatasetEmails")
    )
    existing = preflight.get("existingMatchingAccounts", [])
    if blocked or any(
            item.get("identityMatches") is not True
            or item.get("emailVerified") is not True
            or item.get("alumniProfileExists") is not True
            or item.get("status", "").upper() != "APPROVED"
            or item.get("alumniApprovalStatus", "").upper() != "APPROVED"
            for item in existing):
        print("\nEXECUTION REFUSED: unexpected users, identity mismatches, or incomplete existing "
              "account lifecycle state requires manual review. No passwords were generated and "
              "no provisioning request was sent.", file=sys.stderr)
        return 3
    if read_provisioning_token(repository_root) is None:
        print("\nEXECUTION REFUSED: local provisioning authorization is missing. "
              "No passwords were generated and no provisioning request was sent.", file=sys.stderr)
        return 3

    missing = {email.strip().casefold() for email in preflight.get("notYetRegisteredEmails", [])}
    passwords: dict[str, str] = {}
    if missing:
        try:
            passwords = _load_or_create_passwords(repository_root, accounts, missing, fingerprint)
        except DatasetError as exc:
            print(f"\nEXECUTION REFUSED: {exc} No provisioning request was sent.", file=sys.stderr)
            return 3
    provisioning, provisioning_error = request_synthetic_provisioning(
        args.api_url, accounts, preflight, passwords, fingerprint, repository_root)
    if provisioning_error:
        print("\nProvisioning result: not confirmed. " + provisioning_error)
        print("Generated credentials, if any, remain in the restricted ignored local credential file "
              "for a safe read-only preflight and resume.")
        return 4
    created = provisioning.get("created", 0)
    skipped = provisioning.get("skippedExisting", 0)
    failed = provisioning.get("failed", 0)
    not_processed = provisioning.get("notProcessed", 0)
    print("\nProvisioning result (credentials omitted): "
          f"created={created}, existing_skipped={skipped}, failed={failed}, "
          f"not_processed={not_processed}")
    for outcome in provisioning.get("outcomes", []):
        print(f"  dataset_index={outcome.get('datasetIndex')} result={outcome.get('result')} "
              f"failure_type={outcome.get('failureType') or 'none'}")
    return 0 if failed == 0 and not_processed == 0 and created + skipped == EXPECTED_COUNT else 4


if __name__ == "__main__":
    raise SystemExit(main())
