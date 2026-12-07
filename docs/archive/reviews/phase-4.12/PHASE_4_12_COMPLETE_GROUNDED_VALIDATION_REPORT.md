# Phase 4.12 — Complete Grounded Validation

## Scope and preservation

This phase implemented a bounded question-aware validation increment for the
remaining Phase 4.8 interviewer and interview-summary cases. It did not replace
the validator or change retrieval/ranking, provider adapters or prompts, API
contracts, cache implementation/schema, eligibility, consent, publication, or
database behavior.

Initial repository state:

- Branch: `fix/render-ca-symlink`
- HEAD: `51514c0fc1cd80df515a652e1973dd4c3c1b0488`
- Staged paths: none
- Worktree: 15 modified tracked paths and 36 untracked paths
- Initial `git diff --check`: passed; Git printed existing LF-to-CRLF
  conversion notices for unrelated `scripts/` files.

All pre-existing changes were preserved. Two test files that were already
untracked before this phase were edited in place; no existing test or source
file was overwritten.

## Verified failure causes

The implementation was checked against the approved Phase 4.10.2 contract,
the Phase 4.10.3 consistency review, the Phase 4.10.5 implementation mapping,
the Phase 4.11 report, current validator/service/provider code, and the exact
Phase 4.8 cases.

| Case | Contract-correct result | Previously failing stage | Verified limitation |
|---|---|---|---|
| C02 — “Who interviewed me?” | GROUNDED for the two named interviewers; this is not an exhaustive-list claim. | Question parsing / interviewer evidence. | Generic identity and completeness had been handled by one singular interviewer fact. |
| C04 — “Who interviewed the alumnus?” | GROUNDED for Rahul only. | Interviewer evidence parsing. | The parser recognized interviewer labels before a name and direct “Rahul interviewed me,” but not “Rahul was the interviewer.” |
| C10 — “Who were all the interviewers?” | INSUFFICIENT. | Completeness requirement. | The evidence names two interviewers but does not state that the list is complete. |
| C11 — “Who were all the interviewers?” | GROUNDED only when the evidence says “Only Rahul and Arjun interviewed me.” | Question parsing and completeness evidence. | Plural “interviewers” was not recognized and no complete-list requirement was represented. |
| F06 — “What did the alumnus report for the engineer interview?” | GROUNDED as a reported, role-scoped event; do not imply this is the complete interview process. | Interview-summary relation matching. | `included` was absent from the interview relation vocabulary; role scope was not checked. |
| F09 — “What did the alumnus experience in the interview?” | GROUNDED only with explicit personal-experience attribution retained. | Interview-summary attribution. | The event relation was missed, and “In my experience” was not recognized unless followed by a first-person action. |

The contract distinctions were retained: C02 is a generic identity question,
C10 requires completeness and abstains, and F06 is a report-level question
while F09 explicitly requests personal experience.

## Implementation

Only the existing internal validator was extended:

- Added `COMPLETE_INTERVIEWER_LIST` as a separate requirement. Singular and
  plural interviewer questions are recognized; requests containing “all,”
  “every,” “complete,” or “entire” require an explicit completeness pattern.
- Added bounded completeness forms, including “Only Rahul and Arjun
  interviewed me,” “the only interviewers were …,” and “complete list of
  interviewers was …”. Merely finding two names remains insufficient for an
  exhaustive request.
- Added name-before-role recognition for “Rahul was the interviewer.” The
  existing sentence-level scan keeps the separate “Arjun was a teammate”
  sentence from contaminating Rahul's relation.
- Added `include/included` to interview topic relations and required the
  interview relation to occur in the same sentence as the interview mention.
- When a question identifies a role before “interview” (for example,
  “engineer interview”), the evidence, source title, or role metadata must
  contain that role term.
- Personal interview-experience questions require an `ALUMNUS_PERSONAL`
  attribution. A leading “In my experience” is recognized as personal, and
  final-answer claim validation rejects an answer that drops that qualifier.

No public API, DTO, database, cache schema, provider, prompt, or service
implementation was changed. The internal `QuestionScope`, `EvidenceAttribution`,
`AttributionClaim`, and common `validateAnswer` path remain in use.

## Final-answer, provider, fallback, and cache safety

The service's existing common validation path was verified and retained:

```text
Fresh request
  -> retrieve evidence
  -> assessEvidence(question, eligible sources)
  -> configured provider generates extractive/cited claims
  -> validateAnswer(question, answer, sources)
       -> GROUNDED: return validated answer
       -> otherwise: try deterministic fallback
            -> validateAnswer(question, fallback, sources)
                 -> GROUNDED: return qualified fallback
                 -> otherwise: abstain

Cache-enabled request
  -> retrieve and assess evidence before cache access
  -> validatedHit
       -> verify entry, citations, question/source versions
       -> validateAnswer against current sources
       -> recheck source eligibility, consent/version, and freshness
       -> invalid answer/source: invalidate and regenerate
  -> generated answer
       -> cacheable calls validateAnswer again
       -> recheck freshness/eligibility before cache write
```

Provider adapters' citation checks remain provenance checks, not attribution
proof. The final service validator remains authoritative for provider output,
deterministic fallback, cache hits, and cache writes. Existing cache tests for
unsafe attribution, invalidation, source freshness, and revocation were kept
in the regression selector. No changes were made to consent or source
eligibility checks.

## Tests and verification

### Focused offline run

Command:

```powershell
Set-Location 'C:\Users\vinut\Mentorax\alumni-connect'
.\mvnw.cmd -o "-Dtest=GroundedAnswerValidationTest,GroundedAnswerSufficiencyServiceTest,Phase4_8ExpandedAdversarialEvaluationTest" test
```

Result: **104 tests, 0 failures, 0 errors, 0 skipped; BUILD SUCCESS**.

The Phase 4.8 class passed all **65** tests, including C02, C04, C10, C11,
F06, and F09. The added direct validator tests also prove:

- A cited answer naming Arjun as a teammate does not answer C04.
- C10 remains insufficient while C11 is grounded.
- Removing “Only” from the answer to C11 makes final-answer validation
  insufficient.
- A generic “Who interviewed me?” question can use the two named interviewers
  without claiming that the list is exhaustive.
- An engineer-interview claim does not answer for another role or combine an
  interview mention and round relation from separate sentences.
- F09 requires and preserves “In my experience”; a paraphrase dropping it is
  insufficient.
- A provider answer omitting the C11 completeness or F09 personal qualifier
  is rejected and the qualified deterministic fallback is used.

### Broad offline regression selector

Command:

```powershell
Set-Location 'C:\Users\vinut\Mentorax\alumni-connect'
.\mvnw.cmd -o "-Dtest=GroundedAnswerValidationTest,Phase4_11TypedAttributionValidationTest,Phase4_10AttributionSafetyTest,GroundedAnswerSufficiencyServiceTest,GroundedKnowledgeAnswerServiceTest,GroundedKnowledgeAnswerCacheTest,KnowledgeAnswerCachePolicyTest,JdbcKnowledgeAnswerCacheStoreTest,Phase4_2AdversarialEvidenceValidationTest,Phase4_5ExtendedAdversarialGroundingTest,Phase4_8ExpandedAdversarialEvaluationTest,Phase3KnowledgeRagEvaluationTest,Phase3_1KnowledgeRagEvaluationTest,Phase3_2EvidenceSufficiencyAuditTest,GroqGroundedAnswerProviderTest,OpenAiGroundedAnswerProviderTest,OllamaGroundedAnswerProviderTest" test
```

Result: **268 tests, 0 failures, 0 errors, 0 skipped; BUILD SUCCESS**.
Included results: Phase 4.2 (20), Phase 4.5 (24), Phase 4.8 (65), Phase 4.10
(20), Phase 4.11 (22), Phase 3 (1), Phase 3.1 (1), Phase 3.2 (13), cache,
service, validator, and Groq/OpenAI/Ollama adapter unit tests all passed.

Maven ran offline. No live AI provider or external API was called. The
property-gated `OllamaGroundedAnswerProviderLocalTest` was not selected. The
full Maven suite was not run; the focused and broad offline selectors covered
the requested regressions without running unrelated application/integration
tests.

## Files changed in Phase 4.12

- `alumni-connect/src/main/java/com/alumni/alumni_connect/service/GroundedAnswerValidation.java`
- `alumni-connect/src/test/java/com/alumni/alumni_connect/service/GroundedAnswerValidationTest.java`
- `alumni-connect/src/test/java/com/alumni/alumni_connect/service/GroundedAnswerSufficiencyServiceTest.java`
- `docs/archive/rag/phase-4/PHASE_4_12_COMPLETE_GROUNDED_VALIDATION_REPORT.md`

The two test files listed above were pre-existing untracked files before this
phase. No production service, provider adapter, prompt, retrieval, cache,
eligibility, consent, API, schema, Python, dataset, or unrelated test file was
changed.

## Limitations

- Attribution, role extraction, and completeness use bounded regular
  expressions; they are not general semantic parsing.
- Completeness is accepted only for recognized explicit forms. Other
  ambiguous wording fails closed rather than treating a list as exhaustive.
- Role matching is lexical across the question, excerpt, title, and role
  metadata; similar but differently worded roles may abstain.
- Extractive citations establish textual provenance, not semantic entailment.
  Complex pronouns, cross-sentence relations, compound requests, and
  conflicting or similarly named entities remain limitations.
- This phase does not implement a general actor-identity answer generator or
  resolve arbitrary UNKNOWN referents from conversation history.

## Final Git preservation

- Branch: `fix/render-ca-symlink`
- HEAD: `51514c0fc1cd80df515a652e1973dd4c3c1b0488`
- Staged paths: none
- Final worktree: 15 modified tracked paths and 37 untracked paths. The
  additional untracked path is this report; all 36 initially untracked paths
  and all 15 initially modified tracked paths remain present.
- Final `git diff --check`: passed. Existing line-ending conversion notices
  for unrelated `scripts/` files are not whitespace errors.
- No files were staged, committed, deployed, imported, or published.
