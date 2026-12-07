# Phase 4.11 — Typed Attribution Validation

## Summary

Implemented a narrow, internal attribution-safety increment in the grounded-answer validator. Evidence attribution is now checked separately from final-answer attribution, so a project-level fact can remain usable without being rewritten as the alumnus's personal experience. The change does not add a public API field, database/cache field, dependency, or table.

## Production changes

`GroundedAnswerValidation` now has private question-scope and evidence-attribution types:

- Question scopes: `PERSONAL`, `PROJECT_FACT`, `SHARED_PARTICIPATION`, `ACTOR_IDENTITY`, and `UNKNOWN`.
- Evidence attribution: `ALUMNUS_PERSONAL`, `SHARED_PARTICIPATION`, `THIRD_PARTY`, and `UNKNOWN_OR_PASSIVE`.
- Internal attribution claims retain a subject, predicate, object, attribution, actor granularity, entity, polarity, source contribution/version, and evidence span.

Question parsing distinguishes first-/second-person personal requests, explicit team requests, project-referent facts, actor-identity requests, and unclear questions. Possessive wording such as “my project” does not alone establish personal action. Unsupported or unclear language questions fail closed. Personal questions require personal evidence; shared questions require explicit shared evidence; neutral project facts can use personal, shared, third-party, or unknown/passive evidence when the answer preserves its material attribution.

Attribution is parsed per clause. First-person, shared, teammate/colleague, anonymous “someone,” and passive/unknown constructions remain separate. Positive and negative technology mentions are represented with polarity, so a negative mention cannot satisfy a positive implementation request.

`validateAnswer` now compares answer claims with the cited source claims for attribution, actor granularity, entity, object, polarity, source reference, and evidence span. If the answer drops or changes material attribution, it is insufficient even when its text is extractive. The same validator is already used by provider-generated answers, deterministic fallback answers, cached-answer hits, and cache-write eligibility; no service/cache production code was changed for this increment.

A project-scope parsing defect was also fixed: the service-name matcher could greedily treat “implemented in the service” as the requested entity. Service terms now discard leading action and function words, allowing neutral/shared service facts to match the actual service referent.

## Tests added or adjusted

- Added `Phase4_11TypedAttributionValidationTest.java` with 22 focused checks for personal, shared, third-party, anonymous, passive, negative, ambiguous, project-scoped, multi-clause, and answer-qualification behavior.
- Added a service-level fallback test proving that a provider answer which omits teammate attribution is rejected and the qualified deterministic answer is returned.
- Added cache tests proving that unsafe attribution is rejected on cache writes and invalidated on cache hits.
- Updated directly related legacy expectations to distinguish personal questions from neutral project-fact questions. The Phase 4.8 C10 completeness expectation was not changed; interviewer completeness and generic actor-identity answering remain outside this increment.

## Verification

Focused selector:

```text
mvnw.cmd -o -Dtest=GroundedAnswerValidationTest,Phase4_11TypedAttributionValidationTest,Phase4_10AttributionSafetyTest test
```

Result: **71 tests, 0 failures, 0 errors**.

Broader offline selector:

```text
mvnw.cmd -o -Dtest=GroundedAnswerValidationTest,Phase4_11TypedAttributionValidationTest,Phase4_10AttributionSafetyTest,GroundedAnswerSufficiencyServiceTest,GroundedKnowledgeAnswerServiceTest,GroundedKnowledgeAnswerCacheTest,KnowledgeAnswerCachePolicyTest,JdbcKnowledgeAnswerCacheStoreTest,Phase4_2AdversarialEvidenceValidationTest,Phase4_5ExtendedAdversarialGroundingTest,Phase4_8ExpandedAdversarialEvaluationTest,Phase3KnowledgeRagEvaluationTest,Phase3_1KnowledgeRagEvaluationTest,Phase3_2EvidenceSufficiencyAuditTest,GroqGroundedAnswerProviderTest,OpenAiGroundedAnswerProviderTest,OllamaGroundedAnswerProviderTest test
```

Result: Maven reported **202 tests, 1 test-factory failure**. All selected classes passed except `Phase4_8ExpandedAdversarialEvaluationTest`, which ran 64 cases and retained four failures:

| Case | Expected | Actual | Evidence / failure |
|---|---|---|---|
| C04, “Only Rahul is identified as interviewer” | GROUNDED | INSUFFICIENT | “Rahul was the interviewer. Arjun was a teammate.” |
| C10, “Both explicit interviewers are named” | GROUNDED | INSUFFICIENT | “Rahul and Arjun interviewed me.” |
| F06, “The individual role-specific round is explicit” | GROUNDED | INSUFFICIENT | “The engineer interview included a coding round.” |
| F09, “The personal experience is explicit and appropriately qualified” | GROUNDED | INSUFFICIENT | “In my experience, the interview included a technical screen.” |

These are interviewer/interview-summary paths, not attribution-safe language validation. They are left unchanged and out of scope; no clean pre-change run was available to establish whether they predated this increment. The broad selector did pass Phase 4.2 (20), Phase 4.5 (24), Phase 4.10 (20), Phase 4.11 (22), Phase 3 (1), Phase 3.1 (1), Phase 3.2 (13), service/cache tests, and Groq/OpenAI/Ollama adapter unit tests.

An earlier broad run also exposed a shared project-fact failure caused by the greedy service-term matcher. The matcher fix above resolved that case; the focused validator suites and final broad run were rerun afterward.

No live AI provider, external API, database operation, import, deployment, staging, or commit was performed. Maven was run offline.

## Limitations

- Attribution and scope parsing remain heuristic and can misclassify complex syntax, pronouns, or clauses with attribution that crosses sentence boundaries.
- Actor-identity answering at generic, role, or name granularity is not implemented here. Interviewer completeness is also intentionally not implemented.
- Project/entity matching remains lexical; company and role are source metadata, not new typed claim fields. Similar names and conflicting contributions can still require stronger entity resolution.
- The validator does not establish semantic entailment merely from extractive overlap.

## Git state

- Branch: `fix/render-ca-symlink`
- HEAD: `51514c0fc1cd80df515a652e1973dd4c3c1b0488`
- Staged paths: none
- Before creating this report, the worktree had 15 modified tracked paths and 35 untracked paths. The report adds one untracked path; unrelated pre-existing changes were preserved, while task-scoped files contain the implementation changes described above.
- The repository contains unrelated pre-existing changes, including Python, dataset, and other evaluation work. They were not altered as part of this attribution increment.
