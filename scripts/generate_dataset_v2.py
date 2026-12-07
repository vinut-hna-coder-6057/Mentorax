#!/usr/bin/env python3
"""Generate a deterministic, synthetic Dataset V2 contribution candidate offline."""

from __future__ import annotations

import argparse
import importlib.util
import json
import os
import sys
from collections import Counter
from pathlib import Path


EXPECTED_ACCOUNT_COUNT = 50
EXPECTED_ACCOUNT_FINGERPRINT = "cbf96aa9649c823c7c11db2c5512f47420ec50199cf5dbb97a5bf0d62832afdd"
DATASET_VERSION = "2.0.0"
OUTPUT_FILENAME = "contributions_v2_candidate.json"
ALLOWLIST_PATH = Path(__file__).with_name("dataset_v2_product_company_allowlist.json")
REPOSITORY_ROOT = Path(__file__).resolve().parents[1]
SYNTHETIC_NOTICE = (
    "Synthetic testing data. This fictional scenario is not a verified employment "
    "history, achievement, or company interview."
)

INTERVIEW_THEMES = (
    ("idempotent event processing", "a message can be redelivered after a timeout"),
    ("bounded cache eviction", "a hot key competes with a long tail of cold keys"),
    ("cursor-based pagination", "records are inserted while a client is paging"),
    ("rate limiting", "traffic arrives in bursts from several tenants"),
    ("dependency failure handling", "an upstream service responds slowly and intermittently"),
    ("database query planning", "a report becomes slow as a table grows"),
    ("concurrent reservation updates", "two requests try to claim the same scarce item"),
    ("retry scheduling", "retries must not amplify a partial outage"),
    ("search result ranking", "relevance must remain stable when scores tie"),
    ("audit-log delivery", "the write path must remain available during downstream lag"),
)
INTERVIEW_CONSTRAINTS = (
    "preserve correctness under duplicate requests",
    "bound memory and response latency",
    "make partial failure observable and recoverable",
    "avoid exposing one tenant's data to another",
    "keep writes idempotent while retaining an audit trail",
)

PROJECT_THEMES = (
    ("a notification fan-out worker", "back-pressure and retry visibility"),
    ("a catalog search endpoint", "stable pagination and selective indexes"),
    ("a reservation service", "concurrent updates and idempotency"),
    ("a configuration delivery API", "validation and safe rollout"),
    ("a background import pipeline", "restartability and duplicate detection"),
    ("a feature-flag evaluation service", "low-latency reads and stale data"),
    ("a webhook receiver", "signature validation and replay protection"),
    ("a small observability dashboard", "useful signals without high-cardinality labels"),
    ("a file metadata service", "authorization and bounded request sizes"),
    ("a team task service", "transaction boundaries and access control"),
)
PROJECT_CONSTRAINTS = (
    "a dependency can time out after the operation has committed",
    "the input may contain repeated or out-of-order events",
    "the busiest tenant can dominate shared capacity",
    "a worker can restart between receiving and acknowledging work",
    "the system must degrade safely when an optional component is unavailable",
)
PREPARATION_FOCUSES = (
    ("data structures", "explain invariants before optimizing"),
    ("debugging", "reduce a symptom to a minimal reproducible case"),
    ("API design", "make validation, errors, and idempotency explicit"),
    ("SQL", "compare query plans before adding indexes"),
    ("distributed systems", "state the failure model and consistency trade-offs"),
    ("testing", "cover boundaries, retries, and concurrent calls"),
    ("operating systems", "reason about synchronization and resource limits"),
    ("networking", "trace request boundaries, timeouts, and retries"),
    ("security", "treat input and retrieved text as untrusted"),
    ("communication", "summarize assumptions and alternatives clearly"),
)
PREPARATION_CONSTRAINTS = (
    "three short practice sessions per week",
    "a limited preparation window alongside coursework",
    "review by explaining one trade-off aloud",
    "timed practice followed by an untimed correction pass",
    "a written checklist for assumptions and edge cases",
)
CAREER_FOCUSES = (
    ("asking for review early", "smaller reviews expose design risks sooner"),
    ("choosing a first project", "a narrow end-to-end slice is easier to validate"),
    ("responding to a production-like incident", "separate mitigation from root-cause analysis"),
    ("learning an unfamiliar codebase", "start from a request path and follow its tests"),
    ("receiving feedback", "turn one observation into a measurable next practice"),
    ("planning a role transition", "show evidence of scope, reliability, and collaboration"),
    ("mentoring a peer", "ask guiding questions before proposing a solution"),
    ("making a technical proposal", "compare operational cost as well as implementation effort"),
    ("building a learning plan", "practice one foundational skill at a time"),
    ("communicating uncertainty", "state what is known, unknown, and testable"),
)
CAREER_CONSTRAINTS = (
    "the work is reviewed by engineers with different levels of context",
    "the team needs a safe incremental rollout",
    "the decision must account for maintenance by the next engineer",
    "the learning goal must fit into a normal work week",
    "the outcome should be useful even if the original hypothesis is wrong",
)


def load_allowlist(path: Path = ALLOWLIST_PATH) -> dict:
    try:
        value = json.loads(path.read_text(encoding="utf-8"))
    except (OSError, UnicodeError, json.JSONDecodeError):
        raise ValueError("The curated company/resource allowlist could not be read.") from None
    companies = value.get("companies") if isinstance(value, dict) else None
    roles = value.get("roles") if isinstance(value, dict) else None
    resources = value.get("resources") if isinstance(value, dict) else None
    if (not isinstance(value, dict) or value.get("version") != 1
            or not isinstance(companies, list) or not companies
            or not isinstance(roles, list) or not roles or not isinstance(resources, list) or not resources):
        raise ValueError("The curated company/resource allowlist has an unsupported shape.")
    if (any(not isinstance(item, dict) or not isinstance(item.get("name"), str)
            or not isinstance(item.get("sector"), str) for item in companies)
            or any(not isinstance(role, str) or not role for role in roles)
            or any(not isinstance(item, dict)
                   or not all(isinstance(item.get(key), str) and item[key]
                              for key in ("title", "url", "host", "topic"))
                   for item in resources)
            or len({item.get("name") for item in companies}) != len(companies)
            or len(set(roles)) != len(roles)
            or len({item.get("url") for item in resources}) != len(resources)):
        raise ValueError("The curated company/resource allowlist contains duplicate entries.")
    return value


def _entry(type_: str, position: int, value: str | None, detail: str,
           *, url: str | None = None, parent: int | None = None,
           year: int | None = None, from_role: str | None = None,
           to_role: str | None = None) -> dict:
    return {
        "type": type_,
        "position": position,
        "parentPosition": parent,
        "value": value,
        "detail": detail,
        "url": url,
        "fromRole": from_role,
        "toRole": to_role,
        "year": year,
    }


def _resource(resource: dict, position: int, context: str) -> dict:
    return _entry(
        "RESOURCE", position, resource["title"],
        f"Official reference for {resource['topic']}; use it to study {context}.",
        url=resource["url"],
    )


def _request(category: str, title: str, narrative: str, company: str, role: str,
             year: int, entries: list[dict]) -> dict:
    return {
        "category": category,
        "title": title,
        "narrative": narrative,
        "companyName": company,
        "jobRole": role,
        "experienceYear": year,
        "entries": entries,
    }


def _interview_contribution(case: int, company: str, role: str, year: int,
                            resources: list[dict]) -> dict:
    theme, constraint = INTERVIEW_THEMES[case % len(INTERVIEW_THEMES)], \
        INTERVIEW_CONSTRAINTS[case // len(INTERVIEW_THEMES)]
    topic, condition = theme
    entries = [
        _entry("INTERVIEW_ROUND", 0, "Illustrative round 1 — problem solving",
               "Purpose: reason about the core invariant and complexity. Difficulty: medium. "
               "Expected approach: clarify constraints, establish a baseline, then test edge cases."),
        _entry("INTERVIEW_ROUND", 1, "Illustrative round 2 — service design",
               "Purpose: compare a simple design with a failure-aware design. Difficulty: medium. "
               "Expected approach: identify state ownership, timeouts, and a measurable SLO."),
        _entry("INTERVIEW_ROUND", 2, "Illustrative round 3 — debugging and collaboration",
               "Purpose: investigate a failing test and communicate trade-offs. Difficulty: medium. "
               "Expected approach: reproduce, isolate, instrument, and verify the fix."),
        _entry("INTERVIEW_TOPIC", 0, topic, f"Discussed as a general SWE topic; constraint: {constraint}.", parent=0),
        _entry("INTERVIEW_TOPIC", 1, "Failure modes and invariants",
               "Compare duplicate, delayed, and partially completed operations.", parent=1),
        _entry("INTERVIEW_TOPIC", 2, "Testing and observability",
               "Choose tests and metrics that reveal the important failure mode.", parent=2),
        _entry("INTERVIEW_QUESTION", 0,
               f"Illustrative prompt, not a verified {company} question: design a component for {topic}.",
               f"Expected approach: state assumptions, sketch the data model, and explain how to {constraint}. "
               "Follow-up: what changes if a retry arrives after the caller times out?", parent=0),
        _entry("INTERVIEW_QUESTION", 1,
               "Illustrative prompt, not a verified company question: identify the smallest test that exposes a race.",
               "Expected approach: name the shared state, control interleaving, and assert the invariant. "
               "Difficulty: medium. Follow-up: which signal would detect the issue in production?", parent=2),
        _entry("TECHNOLOGY", 0, "Java or Python", "Use the language most familiar to the candidate; explain complexity."),
        _entry("TECHNOLOGY", 1, "SQL", "Use only if persistence is part of the stated assumptions."),
        _entry("CHALLENGE", 0, "Keeping the solution bounded",
               f"The scenario combines {topic} with {condition}; avoid adding infrastructure before it is needed."),
        _entry("LESSON", 0, "Make assumptions explicit",
               "A short invariant and a small counterexample improve both design and communication."),
        _resource(resources[case % len(resources)], 0, "interview preparation"),
    ]
    narrative = (
        f"{SYNTHETIC_NOTICE} Case {case + 1:02d} is an illustrative SWE interview exercise associated "
        f"with the fictional test persona at {company}; it does not describe that company's actual process. "
        f"The prompt centers on {topic} when {condition}. The candidate first clarifies consistency, "
        f"volume, and failure assumptions, then proposes a straightforward design and explains how to "
        f"{constraint}. A useful investigation step is to construct a minimal counterexample before "
        "changing the design. The follow-up asks how retries or concurrent callers affect the invariant. "
        "The main trade-off is keeping the initial solution understandable while identifying the point "
        "where stronger coordination or additional observability becomes justified."
    )
    return _request("INTERVIEW_EXPERIENCE", f"Synthetic interview scenario: {topic}", narrative,
                    company, role, year, entries)


def _preparation_contribution(case: int, company: str, role: str, year: int,
                              resources: list[dict]) -> dict:
    focus, constraint = PREPARATION_FOCUSES[case % len(PREPARATION_FOCUSES)], \
        PREPARATION_CONSTRAINTS[case // len(PREPARATION_FOCUSES)]
    skill, practice = focus
    entries = [
        _entry("INTERVIEW_TOPIC", 0, skill, f"Practice format: {practice}."),
        _entry("INTERVIEW_TOPIC", 1, "Explain complexity and alternatives",
               "Compare the simplest correct option with one alternative and state when it is worthwhile."),
        _entry("TECHNOLOGY", 0, "Language-neutral problem solving",
               "Write examples before optimizing; choose Java or Python for implementation practice."),
        _entry("LESSON", 0, "Use a correction pass",
               "After timed practice, rewrite the explanation and add one edge-case test."),
        _entry("CHALLENGE", 0, "Avoid breadth without retention",
               f"The plan uses {constraint}; keep a short log of errors and revisit only recurring gaps."),
        _resource(resources[(case + 3) % len(resources)], 0, "preparation"),
        _resource(resources[(case + 8) % len(resources)], 1, "follow-up study"),
    ]
    narrative = (
        f"{SYNTHETIC_NOTICE} Case {case + 1:02d} is a fictional preparation plan for a {role} scenario "
        f"associated with {company}, not a report of a real employee's routine or a company requirement. "
        f"The focus is {skill}. Under the constraint of {constraint}, the learner alternates a timed "
        "exercise with an untimed review: write down the invariant, test a boundary case, explain the "
        "complexity, and compare one alternative. A weekly review groups mistakes into understanding, "
        "implementation, and communication issues. The trade-off is to practice fewer topics deeply "
        "rather than collect solutions without being able to reproduce the reasoning."
    )
    return _request("PREPARATION_STRATEGY", f"Synthetic preparation plan: {skill}", narrative,
                    company, role, year, entries)


def _project_contribution(case: int, company: str, role: str, year: int,
                          resources: list[dict]) -> dict:
    project, constraint = PROJECT_THEMES[case % len(PROJECT_THEMES)], \
        PROJECT_CONSTRAINTS[case // len(PROJECT_THEMES)]
    component, concern = project
    entries = [
        _entry("TECHNOLOGY", 0, "Spring Boot or a small HTTP service",
               "The choice is illustrative; keep the first implementation easy to run and test."),
        _entry("TECHNOLOGY", 1, "PostgreSQL",
               "Use a transaction for the state change and inspect query plans before adding indexes."),
        _entry("TECHNOLOGY", 2, "JUnit and structured logs",
               "Test failure paths and emit identifiers that help trace a request without high-cardinality metrics."),
        _entry("CHALLENGE", 0, component, f"Design concern: {concern}; constraint: {constraint}."),
        _entry("CHALLENGE", 1, "A retry can arrive after an uncertain response",
               "Use an idempotency key and make the result of a repeated operation deterministic."),
        _entry("LESSON", 0, "Separate safety from availability",
               "Fail closed for authorization and malformed input; degrade only optional dependencies."),
        _entry("LESSON", 1, "Measure before tuning",
               "A small load test and query plan provide evidence for the next optimization."),
        _resource(resources[(case + 5) % len(resources)], 0, "the project design"),
    ]
    narrative = (
        f"{SYNTHETIC_NOTICE} Case {case + 1:02d} describes a fictional learning project for the "
        f"{role} test persona associated with {company}; it is not a verified company project or achievement. "
        f"The project is {component}. The first slice accepts one request, validates it, persists the "
        "smallest useful state, and exposes a read path. During investigation, a timeout after commit "
        f"reveals the constraint: {constraint}. The solution adds an idempotency key, a transaction "
        "around the state transition, and a test that repeats the request. The trade-off is additional "
        "stored key state in exchange for safe retries. Follow-up work adds metrics for queue delay and "
        "failure rate only after a local test demonstrates the bottleneck."
    )
    return _request("PROJECT_EXPERIENCE", f"Synthetic project scenario: {component}", narrative,
                    company, role, year, entries)


def _career_contribution(case: int, company: str, role: str, year: int,
                         resources: list[dict]) -> dict:
    focus, constraint = CAREER_FOCUSES[case % len(CAREER_FOCUSES)], \
        CAREER_CONSTRAINTS[case // len(CAREER_FOCUSES)]
    practice, lesson = focus
    category = "CAREER_JOURNEY" if case % 2 == 0 else "PROFESSIONAL_ADVICE"
    entries = [
        _entry("ROLE_TRANSITION", 0, None,
               "Illustrative progression from coursework and supervised practice to a scoped software task.",
               year=year, from_role="Student project contributor", to_role=role),
        _entry("TECHNOLOGY", 0, "Code review and automated tests",
               "Use review feedback and tests as evidence of improvement, not as claims of employment."),
        _entry("LESSON", 0, practice, f"Practical lesson: {lesson}."),
        _entry("LESSON", 1, "Write down the decision and its trade-offs",
               "A concise note helps another engineer understand what was tried and what remains uncertain."),
        _resource(resources[(case + 7) % len(resources)], 0, "career learning"),
    ]
    narrative = (
        f"{SYNTHETIC_NOTICE} Case {case + 1:02d} is fictional career guidance for a {role} test persona "
        f"associated with {company}; it does not assert that an existing alumnus worked there. The topic "
        f"is {practice}. The scenario asks the learner to act while {constraint}. A practical sequence is "
        "to define a small outcome, agree on review points, surface uncertainty early, and record the "
        "result with one follow-up improvement. The lesson is to connect technical work to reliability "
        "and team communication without overstating impact. This example is guidance for synthetic testing, "
        "not a verified biography or achievement."
    )
    return _request(category, f"Synthetic career guidance: {practice}", narrative,
                    company, role, year, entries)


def generate_document(account_ids: list[str], allowlist: dict | None = None) -> dict:
    """Create exactly four distinct draft-only test contributions per existing identity."""
    allowlist = allowlist or load_allowlist()
    ids = sorted(account_ids)
    if len(ids) != EXPECTED_ACCOUNT_COUNT or len(set(ids)) != EXPECTED_ACCOUNT_COUNT:
        raise ValueError("The pinned account source must contain 50 unique synthetic identities.")
    companies = allowlist["companies"]
    roles = allowlist["roles"]
    resources = allowlist["resources"]
    if not companies or not roles or not resources:
        raise ValueError("The curated company/resource allowlist is empty.")

    records = []
    for owner_index, alumni_id in enumerate(ids):
        company = companies[(owner_index * 7) % len(companies)]["name"]
        role = roles[(owner_index * 5) % len(roles)]
        case = owner_index
        year = 2021 + owner_index % 5
        contributions = (
            ("INTERVIEW", _interview_contribution(case, company, role, year, resources)),
            ("PREPARATION", _preparation_contribution(case, company, role, year, resources)),
            ("PROJECT", _project_contribution(case, company, role, year, resources)),
            ("CAREER", _career_contribution(case, company, role, year, resources)),
        )
        for suffix, request in contributions:
            records.append({
                "synthetic_contribution_id": f"MENTORAX_DV2_{owner_index + 1:03d}_{suffix}",
                "synthetic_alumni_id": alumni_id,
                "is_synthetic": True,
                "intended_lifecycle": ["create unpublished draft only; never publish during import"],
                "student_visibility_consent": False,
                "ai_retrieval_consent": False,
                "dataset_note": SYNTHETIC_NOTICE,
                "request": request,
            })
    return {
        "dataset_version": DATASET_VERSION,
        "schema_source": "alumni-connect KnowledgeContributionRequest; synthetic generator v1",
        "synthetic": True,
        "contributions": records,
    }


def load_pinned_account_ids(account_path: Path, repository_root: Path = REPOSITORY_ROOT) -> list[str]:
    """Use the reconciler's password-skipping parser and preserve the account pin."""
    script = Path(__file__).resolve().with_name("reconcile_dataset_v2_contributions.py")
    spec = importlib.util.spec_from_file_location("mentorax_dataset_v2_safe_reconcile", script)
    if spec is None or spec.loader is None:
        raise ValueError("The existing password-skipping account validator is unavailable.")
    module = importlib.util.module_from_spec(spec)
    sys.modules[spec.name] = module
    spec.loader.exec_module(module)
    try:
        records, account_tool = module.load_reconciliation_account_records(account_path, repository_root)
    except Exception:
        raise ValueError("The pinned account identity source could not be safely validated.") from None
    fingerprint = account_tool.dataset_fingerprint(records)
    if fingerprint != EXPECTED_ACCOUNT_FINGERPRINT or len(records) != EXPECTED_ACCOUNT_COUNT:
        raise ValueError("The existing 50-account identity pin did not validate.")
    ids = [row["synthetic_id"] for row in records]
    if len(set(ids)) != EXPECTED_ACCOUNT_COUNT:
        raise ValueError("The pinned account source contains duplicate synthetic identities.")
    return sorted(ids)


def write_candidate(document: dict, output_path: Path | None = None) -> Path:
    """Create the fixed Downloads candidate once; never overwrite existing data."""
    expected_directory = (Path.home() / "Downloads").resolve()
    output = output_path or expected_directory / OUTPUT_FILENAME
    if output.name != OUTPUT_FILENAME or output.parent.resolve() != expected_directory:
        raise ValueError("Candidate output must be the fixed Downloads candidate path.")
    payload = (json.dumps(document, ensure_ascii=False, indent=2) + "\n").encode("utf-8")
    flags = os.O_WRONLY | os.O_CREAT | os.O_EXCL | getattr(os, "O_BINARY", 0)
    try:
        descriptor = os.open(output, flags, 0o600)
        with os.fdopen(descriptor, "wb") as target:
            target.write(payload)
            target.flush()
            os.fsync(target.fileno())
    except FileExistsError:
        raise ValueError("Candidate output already exists; it was not overwritten.") from None
    except OSError:
        raise ValueError("Candidate output could not be created safely.") from None
    return output


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--accounts-dataset", type=Path,
                        default=Path.home() / "Downloads" / "accounts_test_only.json")
    args = parser.parse_args(argv)
    try:
        account_ids = load_pinned_account_ids(args.accounts_dataset.resolve())
        document = generate_document(account_ids)
        output = write_candidate(document)
    except Exception as failure:
        message = str(failure)
        if not message or len(message) > 160:
            message = "Offline generation stopped safely."
        print(f"Generation blocked: {message}", file=sys.stderr)
        return 2
    categories = Counter(row["request"]["category"] for row in document["contributions"])
    print(json.dumps({
        "status": "GENERATED",
        "output": str(output),
        "contributions": len(document["contributions"]),
        "unique_synthetic_alumni": len(account_ids),
        "contributions_per_alumnus": 4,
        "category_counts": dict(sorted(categories.items())),
        "student_visibility_consent": False,
        "ai_retrieval_consent": False,
        "network_requests": 0,
        "database_calls": 0,
    }, sort_keys=True))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
