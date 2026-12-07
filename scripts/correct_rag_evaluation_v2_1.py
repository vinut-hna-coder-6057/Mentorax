#!/usr/bin/env python3
"""Create a corrected copy of the Phase 3 evaluation without changing v2."""

from __future__ import annotations

import argparse
import json
from pathlib import Path
from typing import Any


ROOT = Path(__file__).resolve().parents[1]
SOURCE = ROOT / "scripts" / "evaluation" / "rag_evaluation_v2.jsonl"
DEFAULT_CANDIDATE = Path.home() / "Downloads" / "contributions_v2_candidate.json"
OUTPUT = ROOT / "scripts" / "evaluation" / "rag_evaluation_v2_1.jsonl"
ROLE_CASE_IDS = {f"RAG-V2-ROLE-{index:03d}" for index in range(1, 7)}
STALE_QUESTION_COMPANY = "Freshworks"


def read_jsonl(path: Path) -> list[dict[str, Any]]:
    return [json.loads(line) for line in path.read_text(encoding="utf-8").splitlines()
            if line.strip()]


def build_corrected_cases(
    cases: list[dict[str, Any]], candidate: dict[str, Any]
) -> list[dict[str, Any]]:
    if not candidate.get("synthetic"):
        raise ValueError("Candidate corpus is not marked synthetic")

    contributions = {
        row["synthetic_contribution_id"]: row
        for row in candidate.get("contributions", [])
    }
    if len(cases) != 88:
        raise ValueError(f"Expected 88 source cases; got {len(cases)}")

    result = json.loads(json.dumps(cases))
    changed: set[str] = set()
    for case in result:
        if case.get("case_id") not in ROLE_CASE_IDS:
            continue

        company_tags = case.get("company_tags", [])
        role_tags = case.get("role_tags", [])
        evidence_ids = case.get("expected_evidence_contribution_ids", [])
        if len(company_tags) != 1 or len(role_tags) != 1 or len(evidence_ids) != 2:
            raise ValueError(f"Unexpected role-case shape: {case.get('case_id')}")

        company = company_tags[0]
        role = role_tags[0]
        evidence = [contributions.get(identifier) for identifier in evidence_ids]
        if any(row is None for row in evidence):
            raise ValueError(f"Role case references missing evidence: {case['case_id']}")
        for row in evidence:
            request = row.get("request", {})
            if (request.get("companyName") != company
                    or request.get("jobRole") != role
                    or row.get("is_synthetic") is not True
                    or row.get("student_visibility_consent") is not False
                    or row.get("ai_retrieval_consent") is not False):
                raise ValueError(
                    f"Company, role, or synthetic-state mismatch: {case['case_id']}"
                )

        stale = f"fictional {STALE_QUESTION_COMPANY} "
        if case.get("question", "").count(stale) != 1:
            raise ValueError(f"Expected one stale company label: {case['case_id']}")
        case["question"] = case["question"].replace(
            stale, f"fictional {company} ", 1
        )
        changed.add(case["case_id"])

    if changed != ROLE_CASE_IDS:
        raise ValueError(f"Unexpected corrected role cases: {sorted(changed)}")
    if len({case["case_id"] for case in result}) != 88:
        raise ValueError("Evaluation case IDs are not unique")
    return result


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--candidate", type=Path, default=DEFAULT_CANDIDATE)
    parser.add_argument("--output", type=Path, default=OUTPUT)
    args = parser.parse_args()

    if args.output.exists():
        raise FileExistsError(f"Refusing to overwrite existing output: {args.output}")
    cases = read_jsonl(SOURCE)
    candidate = json.loads(args.candidate.read_text(encoding="utf-8"))
    corrected = build_corrected_cases(cases, candidate)
    args.output.parent.mkdir(parents=True, exist_ok=True)
    with args.output.open("x", encoding="utf-8", newline="\n") as output:
        for case in corrected:
            output.write(json.dumps(case, ensure_ascii=False) + "\n")

    changed = [
        case["case_id"] for source, case in zip(cases, corrected)
        if source != case
    ]
    print(json.dumps({
        "output": str(args.output.resolve()),
        "cases": len(corrected),
        "changedCaseIds": changed,
        "answerable": sum(bool(case["answerable"]) for case in corrected),
        "unanswerable": sum(not bool(case["answerable"]) for case in corrected),
    }, ensure_ascii=False))


if __name__ == "__main__":
    main()
