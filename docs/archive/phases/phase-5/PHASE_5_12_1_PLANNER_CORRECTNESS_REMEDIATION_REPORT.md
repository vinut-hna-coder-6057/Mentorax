# Phase 5.12.1 — Question Requirement Planner Correctness Remediation

## Summary

**FIXED AND TESTED.** The bounded planner now parses request clauses before classifying them, keeps each clause’s type and scope tied to its own wording, and fails closed when it cannot represent combined alternative/comparison relationships or unsupported coordinated attributes. Recognized requirements are retained where possible; unresolved remainders are recorded in `unsupportedParts`.

The planner remains an isolated, plain Java component. It was not registered as a Spring bean or integrated into the live request path.

## Repository state

- Branch before and after the work: `fix/render-ca-symlink`
- HEAD before and after the work: `51514c0fc1cd80df515a652e1973dd4c3c1b0488`
- No staged changes.
- The pre-existing dirty worktree was preserved. No unrelated tracked files were edited in this phase.

## Reproduced defects and root causes

New regression cases were added before changing the implementation. The first focused run reported **61 tests, 13 failures, 0 errors, 0 skipped**.

1. **Alternative followed by another request:** `parseAlternative()` ran before request-clause splitting and returned `ANY_OF` immediately. It omitted the later task, role, or round-count request.
2. **Comparison followed by another request:** `parseComparison()` ran before clause handling, extracted only technology/outcome keywords, and could return `COMPARISON` while dropping a completion-time request. It also treated any later technology/outcome mention as part of the same comparison, even when it was an independent question.
3. **Clause contamination:** `parseSingle()` built context from `clause + wholeQuestion`. Thus the later company/join wording changed the first “when” clause from `INTERVIEW_DATE` to `JOINING_TIME`, and unrelated company wording could influence type selection. Separately, `isCompanyQuestion()` treated any `what` clause mentioning a company as a company question, misclassifying a role-at-company clause.
4. **Unsupported coordinated attributes:** the old recognizer returned a confident single requirement when only one side of a coordinated attribute was recognized. It also mapped “business impact” to project outcomes without preserving the distinction.
5. **Punctuated requests:** normalization discarded commas and semicolons before clause detection, so independent punctuated requests could be collapsed or marked inconsistently.
6. **Scope bleed:** project-name extraction interpreted phrases such as “project technologies” as a named project.

## Corrections

Changed only:

- `alumni-connect/src/main/java/com/alumni/alumni_connect/service/KnowledgeQuestionRequirementPlanner.java`
- `alumni-connect/src/test/java/com/alumni/alumni_connect/service/KnowledgeQuestionRequirementPlannerTest.java`
- `docs/archive/phases/phase-5/PHASE_5_12_1_PLANNER_CORRECTNESS_REMEDIATION_REPORT.md`

The implementation now:

- Splits explicit request boundaries before parsing. It preserves comma/semicolon-separated recognized clauses but marks their combined relation `UNRESOLVED` because conjunction semantics are ambiguous.
- Combines an alternative with another request as `UNRESOLVED`, retaining the alternative values and any recognized additional requirement. Unsupported remainder or unrepresentable relationship is recorded rather than returning a partial `ANY_OF`.
- Keeps comparison dimensions under `COMPARISON` only when additional clauses are clearly comparison continuations. Independent or unsupported requirements make the plan `UNRESOLVED`; recognized facts are retained. Unmodeled comparison attributes are recorded as unsupported.
- Classifies each clause from its local wording. Only narrowly established follow-ups inherit the immediately preceding type (for example, “and when” after a company question or an interview-round follow-up after an interview fact).
- Narrows company-question recognition and excludes generic dimension words from named-project extraction.
- Detects supported coordinated attributes and marks a plan `UNRESOLVED` if a coordinated attribute is unsupported. This includes an unsupported attribute before or after a recognized one, a terminal unrecognized attribute, and “business impact.”
- Retains incidental conjunctions such as “Java and Spring Boot,” “research and development,” and “the alumnus and their experience.”

No citation, grounding, retrieval, provider, configuration, or API behavior was changed.

## Regression coverage

The dedicated planner test suite now covers:

- All three mixed alternative/conjunctive examples, plus an uncued coordinated attribute after an alternative.
- Comparison plus an unmodeled completion fact; comparison dimensions that are recognized together; an unmodeled comparison attribute; and an independent technology question after a comparison.
- Clause-specific interview-date versus joining-time classification and independent interview, project, employment, and role scopes.
- The requested coordinated-attribute cases, including supported task/interviewer pairing and unsupported responsibilities, location, and business impact; also unknown attributes at either end of a pair.
- Three-part requests with one unsupported clause, repeated request cues, comma/semicolon-separated requests, incidental conjunctions, stable identifiers, deterministic equality across repeated calls, immutability, and input boundaries.
- Assertions cover relation, requirement count/order/types, scopes, alternatives, uncertainty, and unsupported parts.

## Test results

All commands ran offline from `alumni-connect`.

```text
.\mvnw.cmd -o -Dtest=KnowledgeQuestionRequirementPlannerTest test
```

Surefire XML: **66 tests, 0 failures, 0 errors, 0 skipped.**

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

The counts were read from the generated Surefire XML files. The full backend suite was not run; no full-suite claim is made. Existing service tests in the selector use mocked providers; no external provider call was made.

## Remaining limitations

This is still a bounded rule-based parser, not general NLP. Its recognized request cues, comparison dimensions, and coordinated-attribute vocabulary are finite. Unfamiliar wording may yield an `UNRESOLVED` plan, by design. This component does not determine evidence sufficiency or prove final-answer completeness and remains unsafe to treat as a standalone grounding decision.

## Safety and final checks

- `git diff --check` passed. Git emitted line-ending conversion notices for pre-existing files only.
- No files outside the two planner files and this new report were changed by this phase; pre-existing dirty worktree content was preserved.
- No staging, commit, push, deployment, database operation, external API request, or provider call occurred.
