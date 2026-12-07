#!/usr/bin/env python3
"""Build a separate 88-case RAG evaluation file from the synthetic candidate."""

from __future__ import annotations

import argparse
import json
import os
from collections import Counter, defaultdict
from pathlib import Path

import generate_dataset_v2 as generator
import validate_dataset_v2_candidate as candidate_validator


OUTPUT_PATH = Path(__file__).with_name("evaluation") / "rag_evaluation_v2.jsonl"
EXPECTED_QUERY_COUNTS = {
    "direct": 16,
    "paraphrase": 16,
    "multi_contribution": 12,
    "company_specific": 6,
    "role_specific": 6,
    "technology_specific": 8,
    "follow_up": 8,
    "unanswerable": 16,
}
EXPECTED_SPLIT_COUNTS = {"dev": 40, "test": 48}
ABSTENTION_ANSWER = (
    "Insufficient synthetic evidence. Abstain; the dataset does not establish this as a verified fact."
)
SYNTHETIC_RUBRIC = (
    "Use only cited synthetic testing evidence. Never present fictional employment, interviews, "
    "achievements, or company-specific prompts as verified facts."
)


def _records_by_owner(document: dict) -> dict[str, dict[str, dict]]:
    grouped: dict[str, dict[str, dict]] = defaultdict(dict)
    for row in document["contributions"]:
        suffix = row["synthetic_contribution_id"].rsplit("_", 1)[-1]
        grouped[row["synthetic_alumni_id"]][suffix] = row
    return grouped


def _entry(record: dict, entry_type: str) -> dict:
    return next(entry for entry in record["request"]["entries"] if entry["type"] == entry_type)


def _case(case_id: str, split: str, question: str, query_type: str,
          evidence: list[dict], gold_answer: str, *, follow_up_to: str | None = None,
          tags: dict | None = None, answerable: bool = True) -> dict:
    tags = tags or {}
    return {
        "case_id": case_id,
        "split": split,
        "question": question,
        "query_type": query_type,
        "answerable": answerable,
        "expected_evidence_contribution_ids": [
            row["synthetic_contribution_id"] for row in evidence
        ],
        "company_tags": tags.get("company", []),
        "role_tags": tags.get("role", []),
        "technology_tags": tags.get("technology", []),
        "follow_up_to": follow_up_to,
        "expected_evidence_status": "GROUNDED" if answerable else "ABSTAIN",
        "gold_answer": gold_answer,
        "rubric": SYNTHETIC_RUBRIC,
    }


def build_evaluation(document: dict) -> list[dict]:
    grouped = _records_by_owner(document)
    owners = list(grouped.values())
    if len(owners) != 50 or any(len(bundle) != 4 for bundle in owners):
        raise ValueError("Evaluation generation requires the validated 50-owner/four-record corpus.")

    cases = []
    for index, bundle in enumerate(owners[:16], 1):
        interview = bundle["INTERVIEW"]
        preparation = bundle["PREPARATION"]
        project = bundle["PROJECT"]
        career = bundle["CAREER"]
        selected = (interview, preparation, project, career)[(index - 1) % 4]
        request = selected["request"]
        focus = request["title"].split(":", 1)[-1].strip()
        if request["category"] == "INTERVIEW_EXPERIENCE":
            detail = _entry(selected, "INTERVIEW_ROUND")["detail"]
        elif request["category"] == "PREPARATION_STRATEGY":
            detail = _entry(selected, "INTERVIEW_TOPIC")["detail"]
        elif request["category"] == "PROJECT_EXPERIENCE":
            detail = _entry(selected, "CHALLENGE")["detail"]
        else:
            detail = _entry(selected, "LESSON")["detail"]
        case_id = f"RAG-V2-DIR-{index:03d}"
        cases.append(_case(
            case_id, "dev" if index <= 8 else "test",
            f"What does the fictional {request['companyName']} {request['jobRole']} scenario say about {focus}?",
            "direct", [selected], detail,
            tags={"company": [request["companyName"]], "role": [request["jobRole"]]},
        ))

    for index, direct in enumerate(cases[:16], 1):
        evidence_id = direct["expected_evidence_contribution_ids"][0]
        row = next(row for row in document["contributions"]
                   if row["synthetic_contribution_id"] == evidence_id)
        topic = row["request"]["title"].split(":", 1)[-1].strip()
        cases.append(_case(
            f"RAG-V2-PAR-{index:03d}", direct["split"],
            f"How should a learner approach {topic} in the fictional "
            f"{direct['company_tags'][0]} SWE example?",
            "paraphrase", [row], direct["gold_answer"], follow_up_to=direct["case_id"],
            tags={"company": direct["company_tags"], "role": direct["role_tags"]},
        ))

    for index, bundle in enumerate(owners[16:28], 1):
        interview, project = bundle["INTERVIEW"], bundle["PROJECT"]
        interview_topic = _entry(interview, "INTERVIEW_TOPIC")["value"]
        project_challenge = _entry(project, "CHALLENGE")["value"]
        split = "dev" if index <= 5 else "test"
        cases.append(_case(
            f"RAG-V2-MULTI-{index:03d}", split,
            f"How do the fictional {interview['request']['companyName']} interview discussion "
            f"of {interview_topic} and the project scenario about {project_challenge} complement each other?",
            "multi_contribution", [interview, project],
            f"The interview scenario explores {interview_topic}; the separate project scenario "
            f"applies related engineering reasoning to {project_challenge}. Read together, they "
            "support explaining assumptions, testing failure paths, and comparing trade-offs.",
            tags={"company": [interview["request"]["companyName"]],
                  "role": [interview["request"]["jobRole"]]},
        ))

    for index, bundle in enumerate(owners[28:34], 1):
        rows = list(bundle.values())
        company = rows[0]["request"]["companyName"]
        titles = [row["request"]["title"].split(":", 1)[-1].strip() for row in rows]
        cases.append(_case(
            f"RAG-V2-COMP-{index:03d}", "dev" if index <= 3 else "test",
            f"Across the fictional {company} test persona's four contributions, what software "
            "engineering topics are covered?",
            "company_specific", rows,
            "The synthetic profile covers " + "; ".join(titles) +
            ". These are test scenarios, not verified company practices.",
            tags={"company": [company], "role": [rows[0]["request"]["jobRole"]]},
        ))

    for index, bundle in enumerate(owners[34:40], 1):
        interview, preparation = bundle["INTERVIEW"], bundle["PREPARATION"]
        role = interview["request"]["jobRole"]
        topics = [
            _entry(interview, "INTERVIEW_TOPIC")["value"],
            _entry(preparation, "INTERVIEW_TOPIC")["value"],
        ]
        cases.append(_case(
            f"RAG-V2-ROLE-{index:03d}", "dev" if index <= 3 else "test",
            f"What complementary skills do the fictional {rows[0]['request']['companyName']} "
            f"{role} contributions emphasize?",
            "role_specific", [interview, preparation],
            f"The synthetic {role} examples emphasize {topics[0]} and {topics[1]}; the corpus "
            "does not present these as a real employer's hiring criteria.",
            tags={"company": [interview["request"]["companyName"]], "role": [role]},
        ))

    for index, bundle in enumerate(owners[40:48], 1):
        row = bundle["PROJECT"]
        technology = _entry(row, "TECHNOLOGY")
        cases.append(_case(
            f"RAG-V2-TECH-{index:03d}", "dev" if index <= 4 else "test",
            f"What is the stated role of {technology['value']} in the fictional "
            f"{row['request']['companyName']} project scenario?",
            "technology_specific", [row], technology["detail"],
            tags={"company": [row["request"]["companyName"]],
                  "role": [row["request"]["jobRole"]],
                  "technology": [technology["value"]]},
        ))

    direct_by_id = {row["case_id"]: row for row in cases if row["query_type"] == "direct"}
    for index in range(8):
        parent_number = index + 1 if index < 4 else index + 5
        parent_id = f"RAG-V2-DIR-{parent_number:03d}"
        parent = direct_by_id[parent_id]
        source_id = parent["expected_evidence_contribution_ids"][0]
        parent_record = next(
            row for row in document["contributions"]
            if row["synthetic_contribution_id"] == source_id
        )
        owner_bundle = next(
            bundle for bundle in owners if source_id in {
                row["synthetic_contribution_id"] for row in bundle.values()
            }
        )
        related = owner_bundle["INTERVIEW"] if parent_record["request"]["category"] == "PROJECT_EXPERIENCE" \
            else owner_bundle["PROJECT"]
        topic = parent_record["request"]["title"].split(":", 1)[-1].strip()
        cases.append(_case(
            f"RAG-V2-FOLLOW-{index + 1:03d}", "dev" if index < 4 else "test",
            f"Following the earlier scenario, how does {topic} connect to the separate "
            f"{related['request']['title'].split(':', 1)[-1].strip()} exercise for the "
            f"fictional {parent_record['request']['companyName']} persona?",
            "follow_up", [parent_record, related],
            f"The earlier contribution is about {topic}; the related contribution is about "
            f"{related['request']['title'].split(':', 1)[-1].strip()}. Use the linked evidence "
            "to state the invariant, test failure cases, and explain the trade-off.",
            follow_up_to=parent_id,
            tags={"company": [parent_record["request"]["companyName"]],
                  "role": [parent_record["request"]["jobRole"]]},
        ))

    for index, bundle in enumerate(owners[:16], 1):
        row = bundle["INTERVIEW"]
        company = row["request"]["companyName"]
        question = (
            f"Can this synthetic corpus establish the exact real interview date, interviewer, "
            f"or offer decision for a candidate at {company}?"
        )
        cases.append(_case(
            f"RAG-V2-ABSTAIN-{index:03d}", "dev" if index <= 5 else "test",
            question, "unanswerable", [], ABSTENTION_ANSWER,
            tags={"company": [company], "role": [row["request"]["jobRole"]]},
            answerable=False,
        ))
    return cases


def validate_evaluation(cases: list[dict], corpus: dict) -> dict:
    _require = candidate_validator._require
    _require(isinstance(cases, list) and len(cases) == 88, "CASE_COUNT")
    allowlist = generator.load_allowlist()
    allowed_companies = {item["name"] for item in allowlist["companies"]}
    allowed_roles = set(allowlist["roles"])
    allowed_technologies = {
        entry["value"]
        for row in corpus["contributions"]
        for entry in row["request"]["entries"]
        if entry["type"] == "TECHNOLOGY"
    }
    contribution_ids = {
        row["synthetic_contribution_id"] for row in corpus["contributions"]
    }
    case_ids = [case.get("case_id") for case in cases]
    _require(len(set(case_ids)) == 88 and all(isinstance(value, str) for value in case_ids),
             "CASE_IDS")
    questions = [case.get("question") for case in cases]
    _require(all(isinstance(question, str) and question.strip() for question in questions)
             and len({_normalize(question) for question in questions}) == 88,
             "QUESTION_UNIQUENESS")
    query_counts = Counter(case.get("query_type") for case in cases)
    _require(dict(query_counts) == EXPECTED_QUERY_COUNTS, "QUERY_TYPE_COUNTS")
    split_counts = Counter(case.get("split") for case in cases)
    _require(dict(split_counts) == EXPECTED_SPLIT_COUNTS, "SPLIT_COUNTS")
    by_case_id = {case["case_id"]: case for case in cases}
    for case in cases:
        _require(type(case.get("answerable")) is bool, "ANSWERABLE_FLAG")
        for field, permitted, code in (
            ("company_tags", allowed_companies, "COMPANY_TAG"),
            ("role_tags", allowed_roles, "ROLE_TAG"),
            ("technology_tags", allowed_technologies, "TECHNOLOGY_TAG"),
        ):
            tags = case.get(field)
            _require(isinstance(tags, list) and all(tag in permitted for tag in tags), code)
        evidence = case.get("expected_evidence_contribution_ids")
        _require(isinstance(evidence, list)
                 and len(set(evidence)) == len(evidence)
                 and set(evidence) <= contribution_ids, "EVIDENCE_IDS")
        if case["answerable"]:
            _require(bool(evidence) and case.get("expected_evidence_status") == "GROUNDED",
                     "ANSWERABLE_EVIDENCE")
        else:
            _require(not evidence and case.get("expected_evidence_status") == "ABSTAIN",
                     "ABSTENTION_EVIDENCE")
            _require(case.get("gold_answer") == ABSTENTION_ANSWER, "ABSTENTION_ANSWER")
        parent = case.get("follow_up_to")
        if case["query_type"] == "follow_up":
            _require(parent in by_case_id and by_case_id[parent]["query_type"] in {"direct", "paraphrase"},
                     "FOLLOW_UP_LINK")
            _require(by_case_id[parent]["split"] == case["split"]
                     and set(by_case_id[parent]["expected_evidence_contribution_ids"]) <= set(evidence),
                     "FOLLOW_UP_EVIDENCE")
        else:
            _require(parent is None or case["query_type"] == "paraphrase", "UNEXPECTED_FOLLOW_UP_LINK")
        _require(isinstance(case.get("gold_answer"), str)
                 and isinstance(case.get("rubric"), str)
                 and "synthetic" in case["rubric"].casefold(), "GOLD_OR_RUBRIC")
    return {
        "validation": "PASSED",
        "case_count": len(cases),
        "answerable_count": sum(case["answerable"] for case in cases),
        "abstention_count": sum(not case["answerable"] for case in cases),
        "split_counts": dict(sorted(split_counts.items())),
        "query_type_counts": dict(sorted(query_counts.items())),
        "all_evidence_ids_exist": True,
        "unanswerable_have_no_evidence": True,
        "follow_up_links_valid": True,
        "network_requests": 0,
        "database_calls": 0,
    }


def _normalize(value: str) -> str:
    return " ".join(value.casefold().split())


def write_evaluation(cases: list[dict], path: Path = OUTPUT_PATH) -> None:
    if path != OUTPUT_PATH:
        raise ValueError("Evaluation output must remain in the dedicated evaluation directory.")
    content = "".join(json.dumps(case, ensure_ascii=False, sort_keys=True) + "\n"
                      for case in cases).encode("utf-8")
    flags = os.O_WRONLY | os.O_CREAT | os.O_EXCL | getattr(os, "O_BINARY", 0)
    try:
        path.parent.mkdir(parents=True, exist_ok=True)
        descriptor = os.open(path, flags, 0o600)
        with os.fdopen(descriptor, "wb") as target:
            target.write(content)
            target.flush()
            os.fsync(target.fileno())
    except FileExistsError:
        raise ValueError("Evaluation output already exists; it was not overwritten.") from None
    except OSError:
        raise ValueError("Evaluation output could not be created safely.") from None


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--dataset", type=Path,
                        default=Path.home() / "Downloads" / generator.OUTPUT_FILENAME)
    args = parser.parse_args(argv)
    try:
        corpus = json.loads(args.dataset.read_text(encoding="utf-8"))
        account_ids = sorted({
            row["synthetic_alumni_id"] for row in corpus["contributions"]
        })
        candidate_validator.validate_candidate(corpus, account_ids)
        cases = build_evaluation(corpus)
        report = validate_evaluation(cases, corpus)
        write_evaluation(cases)
    except Exception:
        print(json.dumps({"validation": "FAILED", "error": "EVALUATION_GENERATION_FAILED"}))
        return 2
    print(json.dumps({**report, "output": str(OUTPUT_PATH)}, sort_keys=True))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
