# Phase 5.12.2 — Planner Fail-Closed Audit and Remediation

## Result

**FIXED AND TESTED** for the focused planner and requested regression selector. The planner remains isolated; it was not registered with Spring or connected to the production request path. The full backend suite was not run, so no full-suite pass is claimed.

## Repository state

- Branch before and after: `fix/render-ca-symlink`
- HEAD before and after: `51514c0fc1cd80df515a652e1973dd4c3c1b0488`
- No staged changes were present at final verification.
- The worktree was already dirty before this phase. Existing RAG, provider, test, dataset, and evaluation work was preserved. The planner implementation and tests were already present as untracked files from the preceding phases; this phase continued editing those files and added this report.
- No commit, push, deployment, reset, clean, stash, database operation, external API request, or external provider call occurred.

## Defects reproduced

The earlier Phase 5.12.2 regression run, before the first implementation corrections, reported **78 tests, 11 failures, 0 errors, 0 skipped**. It reproduced these silent-loss cases:

1. **Alternative with trailing or preceding request text.** `alternative()` could accept recognized alternatives and return `ANY_OF` without accounting for a meaningful suffix or prefix, including a conjunctive fact, qualifier, or application-building request.
2. **Multiple alternative clauses.** Separate `ANY_OF` requests could be combined without an expressible combined relationship or a useful explanation.
3. **Comparison plus `or`.** Comparison parsing could return `COMPARISON` despite a dimension-level alternative or an alternative between the comparison and another request.
4. **Unsupported coordinated attributes.** Finding a supported pair could prevent unknown-left detection elsewhere in the same list. Unknown first, middle, and last list items could be lost.

After those corrections, the full planner suite passed at 79 tests. A further source audit added two focused regressions. The subsequent run reported **81 tests, 2 failures, 0 errors, 0 skipped**, reproducing:

5. **False project name from a verb.** `"Which project used more technologies, Project A or Project B?"` included `"project used"` in comparison scope because `used` matched the project-name pattern.
6. **Ignored modality qualifier.** `"Was the interview remote for the final round?"` returned confident `SINGLE`, omitting the unrepresented qualifier.

## Corrections

Changed or created in this phase:

- `alumni-connect/src/main/java/com/alumni/alumni_connect/service/KnowledgeQuestionRequirementPlanner.java`
- `alumni-connect/src/test/java/com/alumni/alumni_connect/service/KnowledgeQuestionRequirementPlannerTest.java`
- `docs/archive/phases/phase-5/PHASE_5_12_2_PLANNER_FAIL_CLOSED_REMEDIATION_REPORT.md`

The planner now:

- Returns `ANY_OF` only when the entire request is accounted for. It retains recognized alternatives and additional recognized requirements when possible, and marks the plan `UNRESOLVED` with the unparsed remainder when it cannot account for all text.
- Marks incompatible multiple alternative/comparison relationships `UNRESOLVED` with an explicit unsupported explanation, retaining recognized requirements in order.
- Rejects comparison/`or` combinations that the current model cannot represent, while retaining recognized comparison dimensions and recording the unrepresentable relationship.
- Scans the full coordinated attribute list even if another supported pair was found. Unsupported items are retained in `unsupportedParts`, recognized requirements preserve question order, and duplicates are removed. Incidental conjunctions such as `"Java and Spring Boot"` remain intact.
- Excludes common grammar verbs and other non-name terms (including `used`) from named-project extraction.
- Detects unrepresented text following a single interview-modality match, preserves the recognized modality, and returns `UNRESOLVED` with the suffix recorded.
- Ensures `uncertain()` is true for every `UNRESOLVED` plan and that an unresolved plan has a meaningful explanation, including when its relationship alone is unsupported.

No broader NLP or data-model redesign was attempted.

## Regression coverage

The planner test suite covers the reported mixed alternative/conjunctive requests, including an unparsed suffix; separate alternative clauses; comparisons containing alternatives and additional independent facts; and lists with unsupported first, middle, and last attributes. It checks full relationship, requirement count and order, types, scopes, alternatives, unsupported parts, `multipleRequirements()`, and `uncertain()` values.

The additional source-audit cases assert that `"project used"` is not treated as a named project and that `"for the final round"` is not discarded after recognizing interview modality. Existing tests also cover deterministic output, recognized single requirements, incidental conjunctions, and immutable plan data.

## Verification

Commands were run offline from `alumni-connect`.

Initial regression reproduction:

```text
.\mvnw.cmd -o -Dtest=KnowledgeQuestionRequirementPlannerTest test
```

Surefire: **81 tests, 2 failures, 0 errors, 0 skipped.** The two failures were the project-scope and unparsed-modality-qualifier cases described above.

After corrections:

```text
.\mvnw.cmd -o -Dtest=KnowledgeQuestionRequirementPlannerTest test
```

Surefire XML: **81 tests, 0 failures, 0 errors, 0 skipped.**

Requested existing regression selector:

```text
.\mvnw.cmd -o "-Dtest=QuestionIntentClassifierTest,GroundedAnswerValidationTest,GroundedAnswerSufficiencyServiceTest" test
```

Surefire XML:

| Test class | Tests | Failures | Errors | Skipped |
|---|---:|---:|---:|---:|
| `QuestionIntentClassifierTest` | 8 | 0 | 0 | 0 |
| `GroundedAnswerValidationTest` | 56 | 0 | 0 | 0 |
| `GroundedAnswerSufficiencyServiceTest` | 21 | 0 | 0 | 0 |
| **Combined** | **85** | **0** | **0** | **0** |

`git diff --check` passed. The full backend suite was not executed.

## Limitations

- **Per-project comparison scope — PARTIALLY VERIFIED / NOT REPRESENTABLE:** comparison dimensions currently carry a combined scope such as `"project alpha versus project beta"`. The plan does not model each project's evidence/attribute association as separate structured requirements. It must not be interpreted as proving which value belongs to which project. A future data-model change would be needed to represent that relationship explicitly.
- This is a bounded deterministic parser with finite vocabulary. Unknown constructions may be marked `UNRESOLVED`; that is intentional fail-closed behavior, not a guarantee of general natural-language coverage.
- The requested focused tests passed, but the complete backend test suite was not run.

## Final safety checks

- Branch and HEAD remained unchanged.
- No staged changes; no commit, push, or deployment.
- Existing dirty worktree content was preserved.
- No external provider/API calls or database operations were made. The selected grounding tests use test doubles; provider names in test logs do not indicate external requests.
- The planner remains a standalone component and is not integrated into production.
