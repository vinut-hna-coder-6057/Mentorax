# Phase 4.16 — Attribution, Interviewer Identity, and Negation Safety

## Scope and baseline

This phase remediates attribution classification, shared participation, interviewer identity/completeness, and technology-negation handling. Production edits were limited to `GroundedAnswerValidation.java`; service and cache production code were not changed.

Before editing:

- Branch: `fix/render-ca-symlink`
- HEAD: `51514c0fc1cd80df515a652e1973dd4c3c1b0488`
- Staged paths: none
- Modified tracked paths: 15
- Untracked paths: 53
- `git diff --check`: passed

The Phase 4.15 report and the failing test methods were inspected. No standalone Phase 4.14 report was present in `scripts/evaluation/`; the reported Phase 4.14 failures were cross-checked against the focused tests and the prior session results. No existing work was reset, cleaned, staged, or overwritten.

## Implementation

### Clause-level attribution and scope

`GroundedAnswerValidation` now splits compound sentences at actor/action boundaries before evaluating programming-language support and comparing attribution claims. It keeps first-person, shared, teammate/colleague, and unknown/passive clauses distinct. In particular:

- A teammate's Java claim no longer rides along with a separate first-person Python claim to answer a personal Java question.
- `My teammate and I ...`, `My colleague and I ...`, and `We ...` are recognized as shared participation.
- A query naming both the alumnus and a teammate as joint actors is classified as shared instead of ambiguous.
- A personal-experience introduction does not promote a teammate's action to the alumnus. A personal language claim still requires the alumnus to be the direct actor.
- When a question names a specific language, personal evidence for a different language does not satisfy it.

### Interviewer identity and completeness

Interviewer identity extraction filters generic actors such as “someone,” “an interviewer,” and panels. A named interviewer can support an ordinary identity question without requiring a complete list. For all/every/complete-list questions, the names in the explicit completeness phrase must match the named interviewers identified throughout the evidence; later contradictory names invalidate the list. Ambiguous interviewer labels containing a list joined by “and” remain conservative.

### Negation

Technology negation detection now handles ASCII and curly-apostrophe forms of `don't`, `doesn't`, and `didn't`, alongside existing spaced negations. Positive personal-use and implementation controls remain grounded.

### Cache and lifecycle behavior

The common question-aware validator continues to gate cache hits, provider answers, fallback answers, and cache writes. No service/cache change was needed. Regression coverage confirms an unqualified cached shared claim is invalidated before regeneration, an unqualified generated claim is not cached, and a regenerated answer retaining “My teammate and I” can be cached.

The Microsoft preparation cache fixture was made explicitly company-specific so it tests attribution validation rather than being intercepted by the existing company-scope guard.

## Tests

### Previously failing focused cases

The pre-edit focused selector ran 153 tests and reproduced 11 failures:

- `GroundedAnswerSufficiencyServiceTest.sharedTeammateAndAlumnusAnswerRemainsGroundedAndQualified`
- `GroundedAnswerValidationTest.contradictoryInterviewerDoesNotSatisfyCompleteListQuestion`
- `GroundedAnswerValidationTest.negatedDoesntUseJavaDoesNotCountAsPositiveImplementation`
- `GroundedAnswerValidationTest.explicitSharedTeammateAndAlumnusParticipationIsNotLost`
- `GroundedAnswerValidationTest.negatedDontUseJavaDoesNotCountAsPositiveImplementation`
- `GroundedAnswerValidationTest.teammateLanguageInMixedSentenceDoesNotSatisfyPersonalJavaQuestion`
- `GroundedAnswerValidationTest.anonymousInterviewerDoesNotSatisfyCompleteIdentityQuestion`
- `GroundedAnswerValidationTest.anonymousInterviewerDoesNotSatisfyGenericIdentityQuestion`
- `GroundedAnswerValidationTest.personallyAttributedExperienceDoesNotPromoteTeammateImplementation`
- `GroundedKnowledgeAnswerCacheTest.unsafeAttributionCacheHitIsInvalidatedBeforeRegeneration`
- `GroundedKnowledgeAnswerCacheTest.unsafeAttributionAnswerIsNotWrittenToCache`

All 11 now pass.

### New tests

Seven new tests were added; existing tests were retained:

- `GroundedAnswerValidationTest.sharedParticipationRecognizesTeammateColleagueAndWeAsActors`
- `GroundedAnswerValidationTest.genericInterviewerRolesDoNotEstablishAnIdentifiedPerson`
- `GroundedAnswerValidationTest.contractionsStayNegativeAndPositivePersonalJavaClaimsRemainSupported`
- `GroundedAnswerSufficiencyServiceTest.sharedAnswerThatDropsTheActorsFallsBackToQualifiedSharedEvidence`
- `GroundedAnswerSufficiencyServiceTest.teammateTechnologyDoesNotAnswerPersonalServiceQuestion`
- `GroundedAnswerSufficiencyServiceTest.anonymousInterviewerAbstainsButNamedInterviewerAnswersGenericIdentityQuestion`
- `GroundedKnowledgeAnswerCacheTest.sharedAttributionCacheHitIsInvalidatedAndQualifiedRegenerationIsCached`

The existing mixed-personal/teammate test also gained a positive control confirming Python remains grounded for the personal Python question.

### Offline Maven results

Focused command:

```text
mvnw.cmd -o -f alumni-connect/pom.xml -Dtest=GroundedAnswerValidationTest,GroundedAnswerSufficiencyServiceTest,GroundedKnowledgeAnswerServiceTest,GroundedKnowledgeAnswerCacheTest test
```

Result: **118 tests, 0 failures, 0 errors, 0 skipped**.

This selector includes the Phase 4.15 controls for named interviewer identity and positive control, named offer-recipient mismatch, Project A/B summary identity, arbitrary company-specific preparation advice, interview-date versus offer-date handling, compound dates, and the wrong-company cache/provider boundary. They remain passing.

Broad regression command:

```text
mvnw.cmd -o -f alumni-connect/pom.xml -Dtest=Phase4_2AdversarialEvidenceValidationTest,Phase4_5ExtendedAdversarialGroundingTest,Phase4_8ExpandedAdversarialEvaluationTest,Phase4_10AttributionSafetyTest,Phase4_11TypedAttributionValidationTest test
```

Result: **151 tests, 1 failure, 0 errors**. Phase 4.5, 4.8, 4.10, and 4.11 all passed. The sole failure remains `Phase4_2AdversarialEvidenceValidationTest.positiveOfferEvidenceDoesNotBecomeANegativeAnswerToANegatedQuestion` (`Did the alumnus not receive an offer?`). It is outside this phase's attribution scope and was already failing in the Phase 4.15 broad regression run; it was not changed or masked.

The full Maven suite was not run. Tests used offline mode and mocks; no live provider, API, or database was invoked.

## Remaining limitations

- The existing Phase 4.2 negated-offer-answer expectation remains unresolved and should be handled separately.
- The full repository test suite was not executed.
- A standalone Phase 4.14 report could not be located.

## Files changed in Phase 4.16

Production:

- `alumni-connect/src/main/java/com/alumni/alumni_connect/service/GroundedAnswerValidation.java`

Tests:

- `alumni-connect/src/test/java/com/alumni/alumni_connect/service/GroundedAnswerValidationTest.java`
- `alumni-connect/src/test/java/com/alumni/alumni_connect/service/GroundedAnswerSufficiencyServiceTest.java`
- `alumni-connect/src/test/java/com/alumni/alumni_connect/service/GroundedKnowledgeAnswerCacheTest.java`

No other production files were changed in this phase.

## Final Git state

- Branch: `fix/render-ca-symlink`
- HEAD: `51514c0fc1cd80df515a652e1973dd4c3c1b0488`
- Staged paths: none
- Modified tracked paths: 15 (listed below; these include pre-existing work)
- Untracked paths: 54 (listed below; these include pre-existing work and this report)
- `git diff --check`: passed. Git emitted only existing LF-to-CRLF working-copy warnings for unrelated scripts; no whitespace errors were reported.

Modified tracked paths:

- `alumni-connect/pom.xml`
- `alumni-connect/src/main/java/com/alumni/alumni_connect/service/GroundedAnswerValidation.java`
- `alumni-connect/src/main/java/com/alumni/alumni_connect/service/GroundedKnowledgeAnswerService.java`
- `alumni-connect/src/test/java/com/alumni/alumni_connect/service/GroundedKnowledgeAnswerCacheTest.java`
- `alumni-connect/src/test/java/com/alumni/alumni_connect/service/GroundedKnowledgeAnswerServiceTest.java`
- `mentorax-ai/README.md`
- `mentorax-ai/app.py`
- `mentorax-ai/semantic_ranker.py`
- `mentorax-ai/tests/test_app.py`
- `mentorax-ai/tests/test_semantic_ranker.py`
- `scripts/DATASET_V2_CONTRIBUTION_IMPORT.md`
- `scripts/import_dataset_v2_contributions.py`
- `scripts/reconcile_dataset_v2_contributions.py`
- `scripts/tests/test_import_dataset_v2_contributions.py`
- `scripts/tests/test_reconcile_dataset_v2_contributions.py`

Untracked paths:

- The Phase 4.12 report and diff artifacts are archived under
  `docs/archive/reviews/phase-4.12/`. Four Java test snapshots are archived
  under `docs/archive/reviews/phase-4.12/snapshots/`.
- `alumni-connect/src/test/java/com/alumni/alumni_connect/service/GroundedAnswerSufficiencyServiceTest.java`
- `alumni-connect/src/test/java/com/alumni/alumni_connect/service/GroundedAnswerValidationTest.java`
- `alumni-connect/src/test/java/com/alumni/alumni_connect/service/Phase3KnowledgeRagEvaluationTest.java`
- `alumni-connect/src/test/java/com/alumni/alumni_connect/service/Phase3_1KnowledgeRagEvaluationTest.java`
- `alumni-connect/src/test/java/com/alumni/alumni_connect/service/Phase3_2EvidenceSufficiencyAuditTest.java`
- `alumni-connect/src/test/java/com/alumni/alumni_connect/service/Phase4_10AttributionSafetyTest.java`
- `alumni-connect/src/test/java/com/alumni/alumni_connect/service/Phase4_11TypedAttributionValidationTest.java`
- `alumni-connect/src/test/java/com/alumni/alumni_connect/service/Phase4_2AdversarialEvidenceValidationTest.java`
- `alumni-connect/src/test/java/com/alumni/alumni_connect/service/Phase4_5ExtendedAdversarialGroundingTest.java`
- `alumni-connect/src/test/java/com/alumni/alumni_connect/service/Phase4_8ExpandedAdversarialEvaluationTest.java`
- `docs/archive/reviews/phase-4.12/snapshots/GroundedAnswerSufficiencyServiceTest.java`
- `docs/archive/reviews/phase-4.12/snapshots/GroundedAnswerValidationTest.java`
- `docs/archive/reviews/phase-4.12/snapshots/GroundedKnowledgeAnswerServiceTest.java`
- `docs/archive/reviews/phase-4.12/PHASE_4_12_COMPLETE_GROUNDED_VALIDATION_REPORT.md`
- `docs/archive/reviews/phase-4.12/snapshots/Phase4_8ExpandedAdversarialEvaluationTest.java`
- `docs/archive/reviews/phase-4.12/phase412-cache-tests.diff`
- `docs/archive/reviews/phase-4.12/phase412-service.diff`
- `docs/archive/reviews/phase-4.12/phase412-validation-tests.diff`
- `docs/archive/reviews/phase-4.12/phase412-validation.diff`
- `scripts/correct_rag_evaluation_v2_1.py`
- `scripts/dataset_v2_product_company_allowlist.json`
- `docs/archive/rag/phase-3/PHASE_3_1_EVALUATION_CORRECTION_REPORT.md`
- `docs/archive/rag/phase-3/PHASE_3_2_EVIDENCE_SUFFICIENCY_AUDIT.md`
- `docs/archive/rag/phase-3/PHASE_3_RAG_EVALUATION_REPORT.md`
- `docs/archive/rag/phase-4/PHASE_4_10_2_QUESTION_SCOPE_AND_ATTRIBUTION_CONTRACT.md`
- `docs/archive/rag/phase-4/PHASE_4_10_3_CONTRACT_CONSISTENCY_REVIEW.md`
- `docs/archive/rag/phase-4/PHASE_4_10_5_IMPLEMENTATION_MAPPING.md`
- `docs/archive/rag/phase-4/PHASE_4_10_ATTRIBUTION_SAFETY_IMPLEMENTATION_REPORT.md`
- `docs/archive/rag/phase-4/PHASE_4_11_TYPED_ATTRIBUTION_VALIDATION_REPORT.md`
- `docs/archive/rag/phase-4/PHASE_4_12_COMPLETE_GROUNDED_VALIDATION_REPORT.md`
- `docs/archive/rag/phase-4/PHASE_4_15_QUESTION_SCOPE_REMEDIATION_REPORT.md`
- `docs/archive/rag/phase-4/PHASE_4_16_ATTRIBUTION_AND_IDENTITY_SAFETY_REPORT.md`
- `docs/archive/rag/phase-4/PHASE_4_1_EVIDENCE_VALIDATION_REPORT.md`
- `docs/archive/rag/phase-4/PHASE_4_2_ADVERSARIAL_VALIDATION_REPORT.md`
- `docs/archive/rag/phase-4/PHASE_4_3_P0_REMEDIATION_REPORT.md`
- `docs/archive/rag/phase-4/PHASE_4_4_P1_PROJECT_AND_SUMMARY_GROUNDING_REPORT.md`
- `docs/archive/rag/phase-4/PHASE_4_5_EXTENDED_ADVERSARIAL_AUDIT.md`
- `docs/archive/rag/phase-4/PHASE_4_6_ATTRIBUTION_REMEDIATION_REPORT.md`
- `docs/archive/rag/phase-4/PHASE_4_7_FINAL_CODE_REVIEW_REPORT.md`
- `docs/archive/rag/phase-4/PHASE_4_8_EXPANDED_ADVERSARIAL_EVALUATION_REPORT.md`
- `docs/archive/rag/phase-4/PHASE_4_9_ATTRIBUTION_AND_COMPLETENESS_DESIGN.md`
- `scripts/evaluation/rag_evaluation_v2.jsonl`
- `scripts/evaluation/rag_evaluation_v2_1.jsonl`
- `scripts/generate_dataset_v2.py`
- `scripts/generate_dataset_v2_evaluation.py`
- `scripts/tests/test_dataset_v2_evaluation.py`
- `scripts/tests/test_generate_dataset_v2.py`
- `scripts/validate_dataset_v2_candidate.py`
