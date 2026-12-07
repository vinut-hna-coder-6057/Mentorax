#!/usr/bin/env python3
"""Independently validate a generated Dataset V2 candidate without network access."""

from __future__ import annotations

import argparse
import json
import re
from collections import Counter, defaultdict
from pathlib import Path
from urllib.parse import urlsplit

import generate_dataset_v2 as generator


EXPECTED_CONTRIBUTION_COUNT = 200
CONTRIBUTIONS_PER_OWNER = 4
ALLOWED_CATEGORIES = {
    "INTERVIEW_EXPERIENCE", "PREPARATION_STRATEGY", "PROJECT_EXPERIENCE",
    "CAREER_JOURNEY", "PROFESSIONAL_ADVICE",
}
ALLOWED_ENTRY_TYPES = {
    "TECHNOLOGY", "INTERVIEW_ROUND", "INTERVIEW_TOPIC", "INTERVIEW_QUESTION",
    "RESOURCE", "CHALLENGE", "LESSON", "ROLE_TRANSITION",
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
ROW_FIELDS = {
    "synthetic_contribution_id", "synthetic_alumni_id", "is_synthetic",
    "intended_lifecycle", "student_visibility_consent", "ai_retrieval_consent",
    "dataset_note", "request",
}
REQUEST_FIELDS = {
    "category", "title", "narrative", "companyName", "jobRole",
    "experienceYear", "entries",
}
ENTRY_FIELDS = {
    "type", "position", "parentPosition", "value", "detail", "url",
    "fromRole", "toRole", "year",
}
SYNTHETIC_PHRASES = (
    "synthetic testing data",
    "not a verified",
    "fictional",
)


class CandidateValidationError(ValueError):
    """Safe validation reason; never contains account or contribution content."""


def _require(condition: bool, code: str) -> None:
    if not condition:
        raise CandidateValidationError(code)


def _valid_resource_url(value: object, catalog: dict[str, dict]) -> bool:
    if not isinstance(value, str) or value not in catalog:
        return False
    try:
        parsed = urlsplit(value)
        resource = catalog[value]
        return (
            parsed.scheme == "https"
            and parsed.hostname == resource["host"]
            and parsed.username is None
            and parsed.password is None
            and parsed.port in (None, 443)
            and bool(parsed.path)
            and not parsed.query
            and not parsed.fragment
        )
    except ValueError:
        return False


def _normalized_text(value: str) -> str:
    return " ".join(value.casefold().split())


def validate_candidate(document: object, account_ids: list[str],
                       allowlist: dict | None = None) -> dict:
    """Check all generation invariants and return only sanitized audit aggregates."""
    allowlist = allowlist or generator.load_allowlist()
    _require(isinstance(document, dict), "TOP_LEVEL_SHAPE")
    _require(set(document) == {"dataset_version", "schema_source", "synthetic", "contributions"},
             "TOP_LEVEL_FIELDS")
    _require(document.get("dataset_version") == generator.DATASET_VERSION, "DATASET_VERSION")
    _require(document.get("synthetic") is True, "DATASET_NOT_SYNTHETIC")
    _require(document.get("schema_source") ==
             "alumni-connect KnowledgeContributionRequest; synthetic generator v1",
             "SCHEMA_SOURCE")
    _require(len(account_ids) == generator.EXPECTED_ACCOUNT_COUNT
             and len(set(account_ids)) == generator.EXPECTED_ACCOUNT_COUNT,
             "PINNED_ACCOUNT_COUNT")

    companies = {item["name"]: item["sector"] for item in allowlist["companies"]}
    roles = set(allowlist["roles"])
    resources = {item["url"]: item for item in allowlist["resources"]}
    rows = document.get("contributions")
    _require(isinstance(rows, list) and len(rows) == EXPECTED_CONTRIBUTION_COUNT,
             "CONTRIBUTION_COUNT")

    account_id_set = set(account_ids)
    owner_rows: dict[str, list[dict]] = defaultdict(list)
    source_ids: set[str] = set()
    narratives: set[str] = set()
    narrative_templates: set[str] = set()
    category_counts: Counter[str] = Counter()
    entry_type_counts: Counter[str] = Counter()
    company_owner_profiles: dict[str, tuple[str, str, int]] = {}
    resource_count = 0

    for row in rows:
        _require(isinstance(row, dict) and set(row) == ROW_FIELDS, "ROW_FIELDS")
        source_id = row.get("synthetic_contribution_id")
        owner_id = row.get("synthetic_alumni_id")
        _require(isinstance(source_id, str) and source_id and source_id not in source_ids,
                 "SOURCE_ID")
        _require(isinstance(owner_id, str) and owner_id in account_id_set, "OWNER_ID")
        source_ids.add(source_id)
        owner_rows[owner_id].append(row)
        _require(row.get("is_synthetic") is True, "ROW_NOT_SYNTHETIC")
        _require(row.get("intended_lifecycle") ==
                 ["create unpublished draft only; never publish during import"],
                 "LIFECYCLE")
        _require(row.get("student_visibility_consent") is False
                 and row.get("ai_retrieval_consent") is False, "CONSENT")
        note = row.get("dataset_note")
        _require(isinstance(note, str) and all(phrase in note.casefold()
                                               for phrase in SYNTHETIC_PHRASES),
                 "SYNTHETIC_NOTE")

        request = row.get("request")
        _require(isinstance(request, dict) and set(request) == REQUEST_FIELDS, "REQUEST_FIELDS")
        category = request.get("category")
        _require(isinstance(category, str) and category in ALLOWED_CATEGORIES, "CATEGORY")
        category_counts[category] += 1
        title, narrative = request.get("title"), request.get("narrative")
        _require(isinstance(title, str) and title.strip() and len(title) <= 160, "TITLE")
        _require(isinstance(narrative, str) and narrative.strip() and len(narrative) <= 6000,
                 "NARRATIVE")
        _require(all(phrase in narrative.casefold() for phrase in SYNTHETIC_PHRASES),
                 "NARRATIVE_SYNTHETIC_NOTICE")
        normalized_narrative = _normalized_text(narrative)
        _require(normalized_narrative not in narratives, "DUPLICATE_NARRATIVE")
        narratives.add(normalized_narrative)
        template = normalized_narrative
        for name in sorted((*companies, *roles), key=len, reverse=True):
            template = template.replace(name.casefold(), "[persona]")
        template = re.sub(r"\bcase \d+\b", "case", template)
        _require(template not in narrative_templates, "DUPLICATE_NARRATIVE_TEMPLATE")
        narrative_templates.add(template)

        company, role, year = (request.get("companyName"), request.get("jobRole"),
                               request.get("experienceYear"))
        _require(isinstance(company, str) and company in companies, "COMPANY_ALLOWLIST")
        _require(isinstance(role, str) and role in roles, "ROLE_ALLOWLIST")
        _require(type(year) is int and 1950 <= year <= 2100, "EXPERIENCE_YEAR")
        profile = (company, role, year)
        if owner_id in company_owner_profiles:
            _require(company_owner_profiles[owner_id] == profile, "OWNER_PROFILE_INCONSISTENT")
        else:
            company_owner_profiles[owner_id] = profile

        entries = request.get("entries")
        _require(isinstance(entries, list) and 1 <= len(entries) <= 300, "ENTRIES")
        positions: set[tuple[str, int]] = set()
        all_positions = {
            entry.get("position") for entry in entries
            if isinstance(entry, dict) and type(entry.get("position")) is int
        }
        entry_counts: Counter[str] = Counter()
        has_resource = False
        for entry in entries:
            _require(isinstance(entry, dict) and set(entry) == ENTRY_FIELDS, "ENTRY_FIELDS")
            entry_type = entry.get("type")
            position = entry.get("position")
            _require(isinstance(entry_type, str) and entry_type in ALLOWED_ENTRY_TYPES, "ENTRY_TYPE")
            _require(type(position) is int and 0 <= position <= 100, "ENTRY_POSITION")
            _require((entry_type, position) not in positions, "DUPLICATE_ENTRY_POSITION")
            positions.add((entry_type, position))
            entry_counts[entry_type] += 1
            _require(entry_counts[entry_type] <= ENTRY_LIMITS[entry_type], "ENTRY_TYPE_LIMIT")
            entry_type_counts[entry_type] += 1
            for field, limit in (("value", 1000), ("detail", 2000), ("url", 500),
                                 ("fromRole", 150), ("toRole", 150)):
                value = entry.get(field)
                _require(value is None or (isinstance(value, str) and len(value) <= limit),
                         "ENTRY_FIELD_LENGTH")
            if entry_type == "RESOURCE":
                resource_count += 1
                has_resource = True
                _require(isinstance(entry.get("value"), str)
                         and _valid_resource_url(entry.get("url"), resources),
                         "RESOURCE_URL")
                _require(entry["value"] == resources[entry["url"]]["title"], "RESOURCE_TITLE")
            else:
                _require(entry.get("url") is None, "UNEXPECTED_URL")
            if entry.get("parentPosition") is not None:
                _require(type(entry["parentPosition"]) is int
                         and 0 <= entry["parentPosition"] <= 100
                         and entry["parentPosition"] in all_positions, "PARENT_POSITION")
            for field in ("fromRole", "toRole"):
                _require(entry.get(field) is None or isinstance(entry.get(field), str),
                         "ROLE_TRANSITION_FIELD")
            if entry_type == "ROLE_TRANSITION":
                _require(isinstance(entry.get("fromRole"), str)
                         and isinstance(entry.get("toRole"), str), "ROLE_TRANSITION")
        _require(has_resource, "MISSING_RESOURCE")
        _require(all(entry.get("value") is not None or entry.get("fromRole") is not None
                     or entry.get("toRole") is not None for entry in entries),
                 "EMPTY_ENTRY")

    _require(len(source_ids) == EXPECTED_CONTRIBUTION_COUNT, "SOURCE_ID_COUNT")
    _require(set(owner_rows) == account_id_set, "OWNER_COVERAGE")
    _require(all(len(owner_rows[owner]) == CONTRIBUTIONS_PER_OWNER for owner in account_ids),
             "CONTRIBUTIONS_PER_OWNER")
    _require(len(company_owner_profiles) == generator.EXPECTED_ACCOUNT_COUNT, "OWNER_PROFILE_COUNT")
    _require(category_counts == Counter({
        "INTERVIEW_EXPERIENCE": 50,
        "PREPARATION_STRATEGY": 50,
        "PROJECT_EXPERIENCE": 50,
        "CAREER_JOURNEY": 25,
        "PROFESSIONAL_ADVICE": 25,
    }), "CATEGORY_COUNTS")
    _require(all(kind in entry_type_counts for kind in ALLOWED_ENTRY_TYPES), "ENTRY_TYPE_COVERAGE")

    return {
        "validation": "PASSED",
        "contribution_count": len(rows),
        "unique_synthetic_alumni": len(owner_rows),
        "contributions_per_alumnus": CONTRIBUTIONS_PER_OWNER,
        "company_count": len({profile[0] for profile in company_owner_profiles.values()}),
        "role_count": len({profile[1] for profile in company_owner_profiles.values()}),
        "category_counts": dict(sorted(category_counts.items())),
        "entry_type_counts": dict(sorted(entry_type_counts.items())),
        "resource_entries": resource_count,
        "all_synthetic": True,
        "all_draft_only": True,
        "all_consents_false": True,
        "evaluation_cases_included": False,
        "network_requests": 0,
        "database_calls": 0,
    }


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--dataset", type=Path,
                        default=Path.home() / "Downloads" / generator.OUTPUT_FILENAME)
    parser.add_argument("--accounts-dataset", type=Path,
                        default=Path.home() / "Downloads" / "accounts_test_only.json")
    args = parser.parse_args(argv)
    try:
        account_ids = generator.load_pinned_account_ids(args.accounts_dataset.resolve())
        document = json.loads(args.dataset.read_text(encoding="utf-8"))
        summary = validate_candidate(document, account_ids)
    except CandidateValidationError as failure:
        summary = {"validation": "FAILED", "error": str(failure)}
    except Exception:
        summary = {"validation": "FAILED", "error": "OFFLINE_VALIDATION_FAILED"}
    print(json.dumps(summary, sort_keys=True))
    return 0 if summary["validation"] == "PASSED" else 2


if __name__ == "__main__":
    raise SystemExit(main())
