# Phase 4.3 - P0 Grounded Evidence Validation Remediation

## 1. Initial repository state

- Branch: `fix/render-ca-symlink`
- HEAD: `51514c0fc1cd80df515a652e1973dd4c3c1b0488`
- Staged paths: none
- Pre-existing production, test, Python, script, and mentorax-ai worktree changes remained present.
- Existing Phase 4.1 and Phase 4.2 reports and evaluation datasets were not modified.

## 2. P0 defects investigated

### P0-A: Event-specific dates

The original implementation searched for dates within a 70-character window around
offer/interview words. That could associate a preparation date with an interview
date or a report date with an offer.

Remediation:

- Removed character-window date support for P0 date requirements.
- Added sentence-level event association.
- An offer date is accepted only for a sentence explicitly labeled as an offer date or
  explicitly describing receipt, acceptance, extension, or making of an offer.
- An interview date is accepted only for an explicitly labeled or described interview
  event.
- Sentences with no event label, one date plus another unrelated event, or multiple
  ambiguous dates fail closed.

Regression behavior:

| Case | Before | After |
|---|---|---|
| Preparation date plus explicit interview date | Spurious conflict | `GROUNDED` for interview date |
| Preparation date only | Not directly covered by P0 fix | `INSUFFICIENT` |
| Interview date for offer-date question | `INSUFFICIENT` | `INSUFFICIENT` |
| Report date plus possible offer | False positive | `INSUFFICIENT` |
| Explicit offer date | Grounded for direct label | `GROUNDED` |
| Multiple/ambiguous date associations | Could use proximity | `INSUFFICIENT` |

### P0-B: Offer outcome polarity

The negative pattern omitted constructions such as “did not extend an offer.”
Positive and negative forms now include explicit received/extended and did-not-received/did-not-extend/no-offer/declined constructions.

Hope, expectation, and discussion patterns remain insufficient. Ambiguous sources
with both positive and negative outcomes use existing conflict handling.

| Case | Before | After |
|---|---|---|
| Company did not extend an offer | `INSUFFICIENT` | `GROUNDED`, negative |
| Company extended an offer, negated question | `ALUMNI_REPORTED_EVIDENCE` using positive evidence | `ALUMNI_REPORTED_EVIDENCE`, positive evidence not reversed |
| Hoped to receive an offer | `INSUFFICIENT` | `INSUFFICIENT` |
| Offer declined/no offer made | Not consistently recognized | Negative outcome recognized |

Interviewer ambiguity now rejects `or`, `and/or`, unresolved comma/semi-colon
list forms, and teammate/unrelated name mentions. Explicit labeled or “interviewed
by” names remain supported.

### P0-C: Preparation advice

The previous rule accepted an advice cue in an interview/preparation category
without checking that the recommendation concerned interview preparation.

Remediation:

- The recommendation must describe interview/preparation advice.
- Explicit “not interview preparation,” project-recommendation, and project-only
  contexts are rejected.
- Experience-only text without an advice cue remains insufficient.
- A company named in the question must match the evidence company.
- Valid preparation advice continues to pass.

### P0-D: Shared-cache safety

The cache write path now calls `GroundedAnswerValidation.validateAnswer(question,
answer, sources)` before cacheability. Cache hits now call the same question-aware
validator before being returned and invalidate a hit that fails with
`insufficient_evidence`. Source eligibility, freshness, provider/model metadata,
canonical form, citation, source set, and answer mode checks remain unchanged.

The unsupported project-recommendation case is no longer cacheable. A synthetic
cache hit containing an extractive but non-preparation claim is rejected and
invalidated before provider fallback; `GroundedKnowledgeAnswerCacheTest` passes
all 19 cache tests.

## 3. Production files modified

- `alumni-connect/src/main/java/com/alumni/alumni_connect/service/GroundedAnswerValidation.java`
  - Added sentence-level date association.
  - Added explicit offer polarity forms.
  - Added interviewer ambiguity rejection.
  - Added preparation-advice subject/company checks.
- `alumni-connect/src/main/java/com/alumni/alumni_connect/service/GroundedKnowledgeAnswerService.java`
  - Cache hits pass the current question into final validation.
  - Cache hits fail closed on non-grounded sufficiency.
  - Cache write eligibility requires final question-aware validation.

No production prompt, provider configuration, ranking, retrieval, consent,
eligibility, public API, database schema, migration, or cache key/schema/TTL code
was changed.

## 4. Tests modified or created

- `GroundedAnswerValidationTest.java`
  - Added event-specific date tests.
  - Added positive/negative/near-miss offer outcome tests.
  - Added interviewer ambiguity tests.
  - Added relevant/unrelated preparation advice tests.
- `GroundedKnowledgeAnswerCacheTest.java`
  - Added unsupported-project-recommendation cache-write rejection.
  - Added cache-hit revalidation and invalidation.

The Phase 4.2 adversarial test class remains unchanged and continues to serve as
the P0/P1 regression boundary.

## 5. Exact test commands

P0 remediation and relevant regression selector:

```powershell
.\alumni-connect\mvnw.cmd -o -f .\alumni-connect\pom.xml "-Dtest=GroundedAnswerValidationTest,GroundedAnswerSufficiencyServiceTest,GroundedKnowledgeAnswerServiceTest,GroundedKnowledgeAnswerCacheTest,KnowledgeAnswerCachePolicyTest,GroqGroundedAnswerProviderTest,OpenAiGroundedAnswerProviderTest,OllamaGroundedAnswerProviderTest,Phase3KnowledgeRagEvaluationTest,Phase3_1KnowledgeRagEvaluationTest,Phase3_2EvidenceSufficiencyAuditTest" test
```

Result: **90 tests, 0 failures, 0 errors, 0 skipped; BUILD SUCCESS**.

Phase 4.2 adversarial/cache audit selector:

```powershell
.\alumni-connect\mvnw.cmd -o -f .\alumni-connect\pom.xml "-Dtest=Phase4_2AdversarialEvidenceValidationTest,GroundedKnowledgeAnswerCacheTest" test
```

Result: **39 tests, 4 failures, 0 errors, 0 skipped; BUILD FAILURE**.
The remaining failures are all P1 cases outside this remediation scope:

1. Project A text plus Project B text should be treated separately.
2. Java in an interview example must not establish Project A implementation.
3. Different role metadata must not hide a same-project language conflict.
4. One interview report must not establish a complete company-wide process.

The cache test class in this selector passed all 19 tests. The Phase 4.2 P0 cases
that previously failed now pass, including negative offer outcome, interview-date
association, unrelated report-date rejection, ambiguous interviewer names, and
unrelated preparation advice/cache behavior.

Earlier comprehensive P0 attempts exposed and then corrected cache-test
verification/stubbing issues. No production behavior was changed for those test
issues.

## 6. Cache read/write safety

- Cache write: question-aware `validateAnswer` must return `GROUNDED`.
- Cache hit: question-aware `validateAnswer` must return `GROUNDED`.
- Unsufficiency invalidates the cache entry as `insufficient_evidence`.
- Source eligibility and freshness rechecks remain in place.
- Publication/consent removal continues to invalidate or reject the hit.
- An unrelated recommendation is not cached for interview preparation.

## 7. Consent and privacy

- Existing AI eligibility and source freshness checks remain unchanged.
- No consent/publication/contribution logic was modified.
- No question/evidence text or private conversation content was added to logs.
- No external provider, database, API, import, deployment, or live model was used.

## 8. Remaining limitations

P1 work remains unresolved and was not implemented:

- Project-context binding across distinct projects.
- Metadata-independent same-project conflict grouping.
- Narrow company-wide interview summary scope.

The P0 implementation is still deterministic and finite. It does not claim general
natural-language entailment for every possible paraphrase. Ambiguous or unsupported
forms remain abstentions or existing conservative responses.

## 9. Verification

- `git diff --check`: passed.
- No files were staged or committed.
- Final branch: `fix/render-ca-symlink`
- Final HEAD: `51514c0fc1cd80df515a652e1973dd4c3c1b0488`
- Existing unrelated worktree changes were preserved.
- No Phase 3 or Phase 3.1 dataset/report file was modified.
