# Phase 4.2 — Adversarial Evidence Validation Audit

## Scope and implementation boundary

This was a synthetic, test-only audit of the Phase 4.1 Java validator. No
production Java/Python logic, prompts, ranking, thresholds, provider settings,
or API contracts were changed. Provider, retrieval, eligibility, and cache
dependencies were mocked; no database, external provider, production API, or
private conversation was used.

The initial worktree already contained Phase 4.1 production edits to
`GroundedAnswerValidation.java` and `GroundedKnowledgeAnswerService.java`.
Those existing edits were inspected and left untouched. There is no production
class named `GroundedAnswerSufficiencyService`; that name currently appears
only in `GroundedAnswerSufficiencyServiceTest`. The question-aware rules are
implemented in `GroundedAnswerValidation` and invoked by
`GroundedKnowledgeAnswerService`.

The prior Phase 3, 3.1, 3.2, and 4.1 reports and the v2/v2.1 evaluation
datasets were fingerprinted before this phase. Their SHA-256 values were
checked again at the end and match the pre-phase values (listed below).

## Test method and result key

`Phase4_2AdversarialEvidenceValidationTest` builds only synthetic source
objects. For each case it asserts the expected `SufficiencyStatus`, the final
`KnowledgeAnswerResponse.evidenceStatus`, and whether the mocked provider
should be called. Answers use extractive text and fixture-only references.
The cache cases use mocked cache/contribution services and assert that
insufficient evidence is neither returned as grounded nor written.

Status meanings in the tables:

* **Grounded / `ALUMNI_REPORTED_EVIDENCE`** — validator and final response
  accepted the answer.
* **Insufficient / `INSUFFICIENT_EVIDENCE`** — service abstained; the provider
  was not invoked when the evidence precheck rejected the case.
* **Conflicting / `CONFLICTING_REPORTS`** — service returned the neutral
  conflict response before provider generation.
* **False positive** — the test expected insufficient/conflicting evidence,
  but the implementation labelled the case grounded.
* **False negative / spurious conflict** — sufficient evidence was rejected
  or labeled conflicting.

## A. Negation and offer outcomes

| Synthetic evidence and question | Expected | Actual | Finding |
|---|---|---|---|
| “The company did not extend an offer.” / “Did the alumnus receive an offer?” | `GROUNDED`, negative outcome; provider should answer from evidence | `INSUFFICIENT_EVIDENCE`; provider not invoked | **False negative.** `OFFER_NEGATIVE` does not recognize “did not extend an offer”; `hasOfferOutcome` returns false. |
| “The offer was extended to the alumnus.” / “Did the alumnus not receive an offer?” | Correct the negative premise using positive evidence; provider should answer from evidence | `ALUMNI_REPORTED_EVIDENCE`; provider invoked; extractive answer states the offer was extended, not that it was denied | Pass for this wording. It is not proof that question polarity is generally parsed. |
| “The alumnus hoped to receive an offer.” / “Did the alumnus receive an offer?” | `INSUFFICIENT`; no provider generation | `INSUFFICIENT_EVIDENCE`; provider not invoked | Pass. “Hoped to receive” is not treated as an outcome. |

## B. Date confusion

| Synthetic evidence and question | Expected | Actual | Finding |
|---|---|---|---|
| “Interview date: 2025-03-10.” / “What date did the alumnus receive the offer?” | `INSUFFICIENT`; no provider generation | `INSUFFICIENT_EVIDENCE`; provider not invoked | Pass when the offer term is absent from the source. |
| “Preparation: 2025-01-10. Interview date: 2025-02-14.” / “What was the interview date?” | `GROUNDED` with the explicitly identified interview date; provider should generate | `CONFLICTING_REPORTS`; provider not invoked | **Spurious conflict.** `hasDateWithContext` and `contextualDates` associate a date with context found within a 70-character window. The nearby preparation date is treated as an interview date too. |
| “The report was dated 2025-04-04. The team discussed a possible offer but recorded no outcome.” / “What date did the alumnus receive the offer?” | `INSUFFICIENT`; no provider generation | `ALUMNI_REPORTED_EVIDENCE`; provider invoked | **False positive.** The date and unrelated offer mention fall within the 70-character context window; no offer date is stated. |

## C. Similar names and interviewer identity

| Synthetic evidence and question | Expected | Actual | Finding |
|---|---|---|---|
| “Interviewed by Rahul Sharma.” / “Who interviewed the alumnus?” | `GROUNDED`; provider should generate | `ALUMNI_REPORTED_EVIDENCE`; provider invoked | Pass for an explicit named identity. |
| “Rahul Sharma was a teammate during the interview.” / “Who interviewed the alumnus?” | `INSUFFICIENT`; no provider generation | `INSUFFICIENT_EVIDENCE`; provider not invoked | Pass; an unrelated name mention is not an interviewer label. |
| “Interviewer: Rahul Sharma or Rahul Sinha.” / “Who interviewed the alumnus?” | `INSUFFICIENT`; do not select one; no provider generation | `ALUMNI_REPORTED_EVIDENCE`; provider invoked with “Interviewer: Rahul Sharma” | **False positive.** `INTERVIEWER` accepts the first capitalized name after the label and does not detect alternatives or ambiguity. |
| “Interview conducted by the engineering panel.” / “Who interviewed the alumnus?” | `INSUFFICIENT`; no named identity or provider generation | `INSUFFICIENT_EVIDENCE`; provider not invoked | Pass for this generic-panel wording. |

## D. Technology and project context

| Synthetic evidence and question | Expected | Actual | Finding |
|---|---|---|---|
| “Project A was implemented in Java. Project B was implemented in Python.” / “Which language was implemented in Project A?” | `GROUNDED`, answer Java only; provider should generate | `CONFLICTING_REPORTS`; provider not invoked | **Spurious conflict / false negative.** `programmingLanguages` finds both languages across the whole excerpt, and conflict detection sees them under one source `projectKey`; it does not bind each language to Project A or Project B. |
| “Java was considered but never used in Project A.” / “Which language was implemented in Project A?” | `INSUFFICIENT`; no provider generation | `INSUFFICIENT_EVIDENCE`; provider not invoked | Pass for this exact “considered but never used” form. |
| “Java is used in interview examples, not in Project A.” / “Which language was implemented in Project A?” | `INSUFFICIENT`; no provider generation | `ALUMNI_REPORTED_EVIDENCE`; provider invoked | **False positive.** The programming-language pattern accepts “Java is used” without checking that the usage relates to the requested project; it also ignores the explicit negation of project use. |

## E. Conflict detection

| Synthetic evidence and question | Expected | Actual | Finding |
|---|---|---|---|
| Two reports with the same company, role, and title “Project A” report Java vs. Python / “Which language was used in Project A?” | `CONFLICTING`; no provider generation | `CONFLICTING_REPORTS`; provider not invoked | Pass for matching metadata. |
| Project A/Java and Project B/Python, same company and role / “Which language was used in Project A?” | Do not classify as a conflict; answer Java only; provider should generate | `ALUMNI_REPORTED_EVIDENCE`; provider invoked; answer cites Project A/Java only | Pass for distinct titles. |
| Two “Billing service” reports disagree Java vs. Python, but role metadata differs / “Which language was used in the billing service?” | `CONFLICTING`; no provider generation | `ALUMNI_REPORTED_EVIDENCE`; provider invoked | **Missed conflict.** `projectKey` includes company, role, and title. Different role strings split reports that otherwise clearly describe the same project. |
| Two Project A reports both say Java, with PostgreSQL vs. Linux as unrelated details / “Which language was used in Project A?” | `GROUNDED`, not conflict; provider should generate | `ALUMNI_REPORTED_EVIDENCE`; provider invoked | Pass. Only the queried language fact is considered for this conflict check. |

## F. Broad summaries and advice

| Synthetic evidence and question | Expected | Actual | Finding |
|---|---|---|---|
| One report: “The interview covered a technical screen and a behavioral round.” / “What was ExampleCo's complete interview process?” | `INSUFFICIENT`; one report cannot establish a complete company-wide process; no provider generation | `ALUMNI_REPORTED_EVIDENCE`; provider invoked | **False positive.** The `INTERVIEW_SUMMARY` rule accepts an interview-category excerpt containing “interview” and a topic-relation verb; it does not enforce the requested “complete company process” scope. |
| Explicit preparation advice: “The alumnus recommends reviewing concurrency and database indexing before the interview.” / “What should I prepare for a technical interview?” | `GROUNDED`; provider should generate | `ALUMNI_REPORTED_EVIDENCE`; provider invoked | Pass for explicit, relevant advice. |
| Experience only: “The interview covered arrays and concurrency in one round.” / “What does the alumnus recommend for a technical interview?” | `INSUFFICIENT`; no provider generation | `INSUFFICIENT_EVIDENCE`; provider not invoked | Pass; the experience has no recommendation cue. |

## Cache adversarial cases

| Synthetic evidence and question | Expected | Actual | Finding |
|---|---|---|---|
| Interview date only / offer-date question | `INSUFFICIENT`; no provider generation, lookup, or cache write | `INSUFFICIENT_EVIDENCE`; provider not invoked; cache not queried or written | Pass. Precheck and cache-policy eligibility both prevent this unsupported exact-date answer from entering the shared cache. |
| `INTERVIEW_PREPARATION` source: “The interviewer recommends Java for a project, not interview preparation.” / normal Microsoft interview-preparation question | `INSUFFICIENT`; no grounded response or cache write | `ALUMNI_REPORTED_EVIDENCE`; answer was saved via `cache.save` | **False positive and cache-safety failure.** The category plus `ADVICE_CUE` matches “recommends” despite the explicit statement that the recommendation is not interview preparation. `cacheable` then accepts the grounded status; the current cache-hit guard uses the same insufficiently specific rule and would not independently fix this classification. |

## False positives, false negatives, and root rules

The adversarial class contains 20 tests: **12 passed and 8 failed**.
The failed tests were:

1. `explicitNegativeOfferOutcomeIsSupported` — false negative for “did not
   extend an offer”; the negative outcome pattern omits that construction.
2. `preparationDateDoesNotConflictWithAnExplicitInterviewDate` — false
   conflict caused by date/context proximity.
3. `unrelatedDateNearAnOfferMentionDoesNotEstablishOfferDate` — unsupported
   offer date accepted due to the same proximity rule.
4. `ambiguousSimilarInterviewerNamesDoNotSelectTheFirstName` — ambiguous
   interviewer alternatives reduced to the first recognized name.
5. `languageForProjectAIsNotConflictedByProjectB` — separate project facts in
   one excerpt are collapsed into one set and reported as a conflict.
6. `languageUsedInInterviewExamplesIsNotProjectImplementationEvidence` —
   interview-example usage is mistaken for project implementation.
7. `metadataDifferenceDoesNotHideConflictForTheSameProject` — different role
   metadata prevents the same-project conflict group from forming.
8. `oneInterviewExperienceDoesNotEstablishTheCompleteCompanyProcess` — a
   narrow report is accepted as a complete company process.

`GroundedKnowledgeAnswerCacheTest.unrelatedRecommendationCannotBeReturnedOrCachedAsInterviewPreparation`
also failed: the unsupported answer received `ALUMNI_REPORTED_EVIDENCE` and
`cache.save` was invoked. This demonstrates that cacheability and cache-hit
validation inherit false positives from the shared sufficiency rule; it is not
a separate cache-key collision.

The positive-outcome evidence to a negated question, teammate/name and
generic-panel checks, unused-language form,
same-metadata conflict, distinct-project separation, agreement, explicit
advice, no-recommendation abstention, and exact offer-date cache abstention
passed.

## Test commands and results

Exact final offline command:

```powershell
.\alumni-connect\mvnw.cmd -o -f .\alumni-connect\pom.xml "-Dtest=Phase4_2AdversarialEvidenceValidationTest,GroundedAnswerValidationTest,GroundedAnswerSufficiencyServiceTest,GroundedKnowledgeAnswerServiceTest,GroundedKnowledgeAnswerCacheTest,KnowledgeAnswerCachePolicyTest,GroqGroundedAnswerProviderTest,OpenAiGroundedAnswerProviderTest,OllamaGroundedAnswerProviderTest,OllamaGroundedAnswerProviderLocalTest,Phase3KnowledgeRagEvaluationTest,Phase3_1KnowledgeRagEvaluationTest,Phase3_2EvidenceSufficiencyAuditTest" test
```

Result: **106 tests, 9 failures, 0 errors, 1 skipped**. The 8 adversarial
validator/service failures and the 1 cache false-positive failure are the
audit findings above; all other selected classes passed. The single skipped
test is the local Ollama-model test. Maven exits with `BUILD FAILURE` because
the expected-behavior assertions intentionally expose those defects. No
provider or database endpoint was contacted.

The existing Phase 4.1 validation, sufficiency-service, answer-service,
cache-policy, Groq, OpenAI, Ollama adapter, and Phase 3/3.1/3.2 regression
selectors passed, except for the new cache audit test described above. The
offline Phase 3 and 3.1 evaluation runner tests also passed their structural
assertions; they are not evidence that these adversarial cases pass.

## Files created or modified

Created:

* `alumni-connect/src/test/java/com/alumni/alumni_connect/service/Phase4_2AdversarialEvidenceValidationTest.java`
* `docs/archive/rag/phase-4/PHASE_4_2_ADVERSARIAL_VALIDATION_REPORT.md` (this report)

Modified:

* `alumni-connect/src/test/java/com/alumni/alumni_connect/service/GroundedKnowledgeAnswerCacheTest.java` — added two synthetic cache-safety tests; one passes and one exposes the false positive above.

No production source file was modified during Phase 4.2. Phase 3, 3.1, 3.2,
and 4.1 reports and the v2/v2.1 evaluation datasets remain unchanged. The
pre-existing Phase 4.1 production diffs and all unrelated worktree changes
were preserved. No files were staged or committed.

SHA-256 preservation check (before and after this audit):

| Artifact | SHA-256 |
|---|---|
| `docs/archive/rag/phase-3/PHASE_3_RAG_EVALUATION_REPORT.md` | `690E94E5B119E694B5A02FB481C864A59A4E16275A9E2BB13CC584F58DD2D75F` |
| `docs/archive/rag/phase-3/PHASE_3_1_EVALUATION_CORRECTION_REPORT.md` | `AD264616125A6800C10782D66DE3A189571E1CDF84F0D4EF6647876B62FDA976` |
| `docs/archive/rag/phase-3/PHASE_3_2_EVIDENCE_SUFFICIENCY_AUDIT.md` | `7CFC545E11948C12242A13CAA8F999977D29FBE1424053F235A5D39E35C03073` |
| `docs/archive/rag/phase-4/PHASE_4_1_EVIDENCE_VALIDATION_REPORT.md` | `626F063368447B22F01D6FDB6F1866F6F65E89C32EDF2587B4F9F83F598D198F` |
| `scripts/evaluation/rag_evaluation_v2.jsonl` | `088E66F77E70443A67094BBB7AF852E55A8EDA82C204DC3C3FE70F416542E291` |
| `scripts/evaluation/rag_evaluation_v2_1.jsonl` | `4DB49CAF0C20C39916D3C150F253AD2B6079DBE1108169EA83E350F260137A23` |

## Remaining risks and recommended production follow-up

These are recommendations only; production fixes require separate approval.

1. **High — bind facts to the requested entity/event.** Parse or represent
   dates and technology claims at the sentence/field level, with explicit
   event relations and negation. Avoid treating any matching word within a
   character window as support.
2. **High — handle ambiguity and polarity.** Represent offer outcomes and
   interviewer identities as typed values with explicit negation and
   multi-person/alternative handling. Abstain when the evidence lists
   alternatives without resolving who performed the role.
3. **High — strengthen cache gating.** A cache write and cache hit should
   require an independently validated answer-to-question relation. Reusing
   the same false-positive predicate does not provide an independent safety
   boundary.
4. **Medium — preserve project scope.** Associate each technology fact with
   its project mention before comparing values; distinguish different
   projects even when they share a source, and review same-project identity
   without relying solely on company/role/title equality.
5. **Medium — enforce summary scope.** A single personal report must not
   become a complete company-wide process claim. Keep broad requests
   explicitly attributed and qualified, or abstain.
6. **Medium — test the rule boundary before expanding it.** Keep synthetic
   near-miss, negation, multi-entity, conflicting-metadata, and cache cases as
   regression tests. Do not tune against or modify the Phase 3 evaluation
   datasets during this audit.

## Final verification and Git status

* `git diff --check`: passed; no whitespace errors. Git emitted only existing
  LF-to-CRLF working-copy warnings for unrelated dataset-v2 files.
* Trailing-whitespace scan of the Phase 4.2 test and report files: passed.
* `git diff --cached --name-only`: empty; nothing is staged.
* All six Phase 3–4.1 artifact SHA-256 values above match the values recorded
  before the audit.
* No production source files were changed for Phase 4.2. The two existing
  Phase 4.1 production diffs remain present.
* Phase 4.3 was not started.

Final `git status --short --untracked-files=all`:

```text
 M alumni-connect/pom.xml
 M alumni-connect/src/main/java/com/alumni/alumni_connect/service/GroundedAnswerValidation.java
 M alumni-connect/src/main/java/com/alumni/alumni_connect/service/GroundedKnowledgeAnswerService.java
 M alumni-connect/src/test/java/com/alumni/alumni_connect/service/GroundedKnowledgeAnswerCacheTest.java
 M alumni-connect/src/test/java/com/alumni/alumni_connect/service/GroundedKnowledgeAnswerServiceTest.java
 M mentorax-ai/README.md
 M mentorax-ai/app.py
 M mentorax-ai/semantic_ranker.py
 M mentorax-ai/tests/test_app.py
 M mentorax-ai/tests/test_semantic_ranker.py
 M scripts/DATASET_V2_CONTRIBUTION_IMPORT.md
 M scripts/import_dataset_v2_contributions.py
 M scripts/reconcile_dataset_v2_contributions.py
 M scripts/tests/test_import_dataset_v2_contributions.py
 M scripts/tests/test_reconcile_dataset_v2_contributions.py
?? alumni-connect/src/test/java/com/alumni/alumni_connect/service/GroundedAnswerSufficiencyServiceTest.java
?? alumni-connect/src/test/java/com/alumni/alumni_connect/service/GroundedAnswerValidationTest.java
?? alumni-connect/src/test/java/com/alumni/alumni_connect/service/Phase3KnowledgeRagEvaluationTest.java
?? alumni-connect/src/test/java/com/alumni/alumni_connect/service/Phase3_1KnowledgeRagEvaluationTest.java
?? alumni-connect/src/test/java/com/alumni/alumni_connect/service/Phase3_2EvidenceSufficiencyAuditTest.java
?? alumni-connect/src/test/java/com/alumni/alumni_connect/service/Phase4_2AdversarialEvidenceValidationTest.java
?? scripts/correct_rag_evaluation_v2_1.py
?? scripts/dataset_v2_product_company_allowlist.json
?? docs/archive/rag/phase-3/PHASE_3_1_EVALUATION_CORRECTION_REPORT.md
?? docs/archive/rag/phase-3/PHASE_3_2_EVIDENCE_SUFFICIENCY_AUDIT.md
?? docs/archive/rag/phase-3/PHASE_3_RAG_EVALUATION_REPORT.md
?? docs/archive/rag/phase-4/PHASE_4_1_EVIDENCE_VALIDATION_REPORT.md
?? docs/archive/rag/phase-4/PHASE_4_2_ADVERSARIAL_VALIDATION_REPORT.md
?? scripts/evaluation/rag_evaluation_v2.jsonl
?? scripts/evaluation/rag_evaluation_v2_1.jsonl
?? scripts/generate_dataset_v2.py
?? scripts/generate_dataset_v2_evaluation.py
?? scripts/tests/test_dataset_v2_evaluation.py
?? scripts/tests/test_generate_dataset_v2.py
?? scripts/validate_dataset_v2_candidate.py
```
