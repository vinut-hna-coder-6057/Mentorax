# Phase 5.12 — Deterministic Question Requirement Planner Report

## 1. Implementation summary

Added an independently testable, deterministic planner in the service package. It extracts a bounded set of requested-information requirements and preserves explicit `ALL`, `ANY_OF`, `COMPARISON`, and `UNRESOLVED` relationships.

The planner is **not wired into the live request path**. No retrieval, provider, answer, citation, or response behavior was changed.

## 2. Planner API and data model

Implementation: `alumni-connect/src/main/java/com/alumni/alumni_connect/service/KnowledgeQuestionRequirementPlanner.java`

- `KnowledgeQuestionRequirementPlanner.plan(String question)` returns an immutable `QuestionPlan`.
- `QuestionPlan` retains the original input, relationship, ordered requirements, and unsupported parts. `multipleRequirements()` is derived from the number of requirement records; `uncertain()` is true when unsupported parts are present.
- Each `Requirement` has a deterministic ID based on its order and type, a typed `RequirementType`, concise requested-information text, scope, and alternatives where applicable.
- Nested lists are defensively copied using `List.copyOf`.
- Null, empty, whitespace-only, unsupported, or over-500-character input returns an unresolved/uncertain plan rather than throwing or silently inventing facts.
- No external NLP or other dependency was added.

## 3. Supported question structures

The bounded patterns cover:

- Single facts such as interview modality/task, company/joining time, technologies, role, interviewer, interview date, offer outcome, interview summary, and round count.
- Two- and three-part conjunctive requests when a subsequent clause has an independent request cue (for example, `and what`, `and when`, or `and how many`).
- Selected coordinated attributes such as project technologies and outcomes.
- Project comparisons with recognized technology/outcome dimensions. The plan retains `COMPARISON` rather than flattening comparison dimensions into unrelated questions.
- Explicit, recognized alternatives such as remote/in-person, named technology choices, company choices, task choices, and round-count choices. Each is represented as one requirement with `ANY_OF` relation and its alternative values.
- Incidental conjunctions such as “Java and Spring Boot,” “research and development,” and “the alumnus and their experience” without splitting at every `and`.

Requirement IDs are stable for identical input and ordering (for example, `req-1-interview-modality`, `req-2-interview-task`).

## 4. Ambiguity behavior and known limitations

- Unknown alternatives or unsupported comparisons return `UNRESOLVED` with an uncertainty indicator.
- If a recognized clause is followed by an unsupported conjunctive clause, the recognized requirement is retained but the plan is marked uncertain; callers must not treat it as complete.
- A second request introduced by a comma/semicolon/question boundary without a supported conjunction is marked uncertain when detected.
- The parser intentionally recognizes only a finite set of domain patterns and alternative vocabularies. It is not a general natural-language parser, semantic entailment checker, or completeness proof.
- Some valid phrasings will remain unresolved. The current component does not validate whether retrieved evidence supports a requirement and must not be used by itself to label an answer grounded.

## 5. Test matrix and results

Dedicated test file: `alumni-connect/src/test/java/com/alumni/alumni_connect/service/KnowledgeQuestionRequirementPlannerTest.java`

The final planner test run exercised 45 cases:

| Category | Cases |
|---|---:|
| Single-fact questions | 5 |
| Two-part questions | 5 |
| Three-part questions | 3 |
| Multiple attributes | 5 |
| Comparisons | 5 |
| Alternatives | 5 |
| Incidental conjunctions | 5 |
| Ambiguous/unsupported decompositions | 6 |
| Stable IDs, immutability, input boundaries, and preserved comparison scope | 6 |

Final focused command:

```text
.\mvnw.cmd -o -Dtest=KnowledgeQuestionRequirementPlannerTest test
```

**Final result: 45 tests, 0 failures, 0 errors, 0 skipped.**

The first focused run had 44 executions with 1 failure, 0 errors, and 0 skipped. The failing alternative used “a system design round”; the task-alternative pattern was updated to recognize the article before the second alternative. An additional unjoined-clause ambiguity case was then added. The final rerun passed all 45 executions.

Requested existing regression command:

```text
.\mvnw.cmd -o "-Dtest=QuestionIntentClassifierTest,GroundedAnswerValidationTest,GroundedAnswerSufficiencyServiceTest" test
```

| Existing test class | Tests | Failures | Errors | Skipped |
|---|---:|---:|---:|---:|
| `QuestionIntentClassifierTest` | 8 | 0 | 0 | 0 |
| `GroundedAnswerValidationTest` | 56 | 0 | 0 | 0 |
| `GroundedAnswerSufficiencyServiceTest` | 21 | 0 | 0 | 0 |
| **Combined existing selector** | **85** | **0** | **0** | **0** |

Counts were confirmed in Maven output and Surefire XML. Both Maven runs used offline mode. The full backend suite was not run; no full-backend regression claim is made. The selected existing service tests use mocks and made no external provider calls.

## 6. Production behavior and change boundaries

The planner is a plain Java class without Spring component registration. A source/test search found references only in the planner and its dedicated test. It is not called by `QuestionIntentClassifier`, `GroundedAnswerValidation`, `GroundedKnowledgeAnswerService`, or retrieval.

Only these new files were created for Phase 5.12:

- `alumni-connect/src/main/java/com/alumni/alumni_connect/service/KnowledgeQuestionRequirementPlanner.java`
- `alumni-connect/src/test/java/com/alumni/alumni_connect/service/KnowledgeQuestionRequirementPlannerTest.java`
- `docs/archive/phases/phase-5/PHASE_5_12_QUESTION_REQUIREMENT_PLANNER_REPORT.md`

Pre-existing dirty worktree changes were preserved. No existing source, test, configuration, migration, API, or report file was edited in this phase.

## 7. Recommended next phase

Review the planner’s bounded output contract, then design a separate integration phase that passes one immutable plan through evidence assessment and answer validation. Integration must fail closed for uncertain plans, assess evidence per requirement, retain exact source/version citations and current eligibility checks, and require answer coverage for every requested requirement. Keep the existing extractive citation validation unchanged. Add service and integration regressions before enabling the planner in the live request path.

## Final verification

- Branch: `fix/render-ca-symlink`
- HEAD: `51514c0fc1cd80df515a652e1973dd4c3c1b0488`
- No staged changes.
- `git diff --check` passed; any line-ending notices concerned pre-existing files.
- Existing dirty worktree changes were preserved.
- No full backend suite, database operation, provider call, Ollama inference, commit, push, or deployment occurred.
