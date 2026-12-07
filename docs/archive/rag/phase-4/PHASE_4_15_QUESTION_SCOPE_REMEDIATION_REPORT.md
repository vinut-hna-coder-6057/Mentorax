# Phase 4.15 — Question-Scope Remediation Report

## Scope

This phase narrows the validator’s question-to-evidence matching for named interviewer identity, named offer recipients, requested project identity, company-specific preparation advice, and interview/offer dates. Other Phase 4.14 findings involving attribution, shared participation, anonymous identity, interviewer-list contradictions, and negation contractions were left unchanged.

## Changes

### Production

Only `GroundedAnswerValidation.java` received Phase 4.15 production changes:

- Extract a specifically requested interviewer or offer recipient from the question and require that name in a directly associated evidence clause. Generic identity and offer questions retain their prior path.
- Match explicit project references and titles against the project requested by the question. A different explicit project identifier does not satisfy the request.
- Resolve arbitrary company names from preparation questions and require agreement with source company metadata or an explicit advice-to-company relation in the excerpt. Generic technical-interview preparation questions remain supported.
- Recognize “when” interview-date questions when an explicit interview date is present. Questions requesting both interview and offer dates retain both requirements.

No service, provider, cache implementation, retrieval, schema, or API contract code was changed in this phase.

### Tests

- `GroundedAnswerValidationTest.java`
  - Updated the “When did the interview happen?” case to expect `GROUNDED` when an explicit interview date is given.
  - Kept the partial compound-date case non-grounded and added a positive control requiring both explicit dates.
- `GroundedAnswerSufficiencyServiceTest.java`
  - Added `projectSummaryRequiresTheRequestedProjectIdentity`, including a Project B rejection and Project A positive control.
  - Added `preparationAdviceMustMatchTheRequestedCompany`, including a Company B rejection and Company A positive control.
  - Added `whenInterviewDateIsSupportedButInterviewDateCannotAnswerOfferDate`.
  - Added a direct evidence-status assertion to `explicitlyNamedRahulInterviewerRemainsGrounded`.
- `GroundedKnowledgeAnswerCacheTest.java`
  - Added `adviceForAnotherCompanyNeverReachesCacheOrProvider`, asserting abstention and no provider generation, cache lookup, or cache write.

These test files already contained earlier Phase 4.12/4.14 work; that work was preserved.

## Verification

All commands used Maven offline mode.

### Focused validators, service, and cache tests

Command:

```text
mvnw.cmd -o -Dtest=GroundedAnswerValidationTest,GroundedAnswerSufficiencyServiceTest,GroundedKnowledgeAnswerServiceTest,GroundedKnowledgeAnswerCacheTest test
```

Result: **111 tests, 11 failures, 0 errors, 0 skipped**. The Phase 4.15 named-actor, project identity, company identity, date-scope, and cache-boundary cases passed. The 11 failures are confined to existing, out-of-scope attribution/shared-participation, anonymous/completeness, and attribution-cache regressions:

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

These failures were not changed or weakened in this phase.

### Focused positive-control checks

Command:

```text
mvnw.cmd -o -Dtest=Phase4_2AdversarialEvidenceValidationTest#explicitPreparationAdviceSupportsPreparationQuestion,GroundedAnswerSufficiencyServiceTest#projectSummaryRequiresTheRequestedProjectIdentity+preparationAdviceMustMatchTheRequestedCompany+whenInterviewDateIsSupportedButInterviewDateCannotAnswerOfferDate test
```

Result: **4 tests, 0 failures, 0 errors**.

The four named interviewer/offer mismatch and positive-control service cases also passed in a separate focused run: **4 tests, 0 failures, 0 errors**.

After adding a compound-date service-output assertion, `GroundedAnswerSufficiencyServiceTest#whenInterviewDateIsSupportedButInterviewDateCannotAnswerOfferDate` was rerun: **1 test, 0 failures, 0 errors**. The grounded response included both requested dates.

### Broader Phase 4 regression selectors

Command:

```text
mvnw.cmd -o -Dtest=Phase4_2AdversarialEvidenceValidationTest,Phase4_5ExtendedAdversarialGroundingTest,Phase4_8ExpandedAdversarialEvaluationTest,Phase4_10AttributionSafetyTest,Phase4_11TypedAttributionValidationTest test
```

Result: **151 tests, 1 failure, 0 errors**. Phase 4.5, 4.8, 4.10, and 4.11 all passed. The remaining failure is `Phase4_2AdversarialEvidenceValidationTest.positiveOfferEvidenceDoesNotBecomeANegativeAnswerToANegatedQuestion`; negated offer-answer semantics are outside this phase’s scope and were not altered.

The full Maven suite was not run.

## Git preservation

- Branch: `fix/render-ca-symlink`
- HEAD: `51514c0fc1cd80df515a652e1973dd4c3c1b0488`
- Final worktree: 15 modified tracked paths, 53 untracked files, and no staged paths. Before adding this report, the worktree had 15 modified tracked paths and 52 untracked files.
- Existing modified and untracked work was preserved; no reset, checkout, stash, clean, stage, or commit was performed.
- `git diff --check` passed (exit code 0).
