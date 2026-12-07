# Phase 4.6 - Attribution and Negation Remediation

## 1. Initial Git state

- Branch: `fix/render-ca-symlink`
- HEAD: `51514c0fc1cd80df515a652e1973dd4c3c1b0488`
- Staged paths: none
- Existing P0/P1/4.5 production and test changes were present.
- Existing unrelated worktree changes were preserved.

## 2. Root causes and remediation

### Negated technology usage

Root cause:

`programmingLanguages()` matched positive implementation constructions without
checking preceding or surrounding negation. This turned `"I did not use Java"`
and similar statements into positive Java evidence.

Remediation:

- Added per-technology negation detection in `programmingLanguages()`.
- Recognizes explicit did-not-use, never-used, not-used, not-implemented,
  rejected, and “was not used” constructions.
- A negative Java mention does not suppress a positive Python mention in another
  sentence.
- Existing considered-but-unused and interview-example guards remain in place.

### Interviewer conjunction versus alternative

Root cause:

`hasClearlyIdentifiedInterviewer()` rejected `or` and `and/or`, but did not
distinguish a plain conjunction of two interviewers from an unresolved list.

Remediation:

- Two names explicitly joined with “and” and followed by “interviewed me/us” are
  accepted as two interviewers.
- `or` and `and/or` alternatives remain insufficient.
- An explicit interviewer label with a plain `and` list remains insufficient.
- `"Rahul interviewed me, and Arjun was my teammate"` accepts Rahul as the
  interviewer without attributing the teammate role to the interviewer.

### Teammate versus personal attribution

Root cause:

Project-language extraction checked only the project/technology relationship
and did not reject evidence explicitly attributed to a teammate.

Remediation:

- Sentences attributed to “my/the/a teammate” or “a teammate reported...” are
  excluded from alumnus project-implementation evidence.
- Personal constructions such as `I built/implemented/developed/used` remain
  supported.
- `We built` remains supported as shared participation.
- Teammate and personal facts in separate sentences or semicolon-separated clauses
  remain separated.

## 3. Before and after the three Phase 4.5 failures

| Case | Before | After |
|---|---|---|
| "I did not use Java in Project A." | `GROUNDED` | `INSUFFICIENT` |
| "Interviewer: Rahul Sharma and Rahul Sinha." | `GROUNDED` | `INSUFFICIENT` |
| "A teammate reported using Java in Project A." | `GROUNDED` | `INSUFFICIENT` |

The new P2 tests also preserve:

- `"Rahul and Arjun interviewed me."` as grounded.
- `"Rahul or Arjun interviewed me."` as insufficient.
- `"Rahul interviewed me, and Arjun was my teammate."` with only Rahul grounded.
- `"I built the payment service using Java."` as personal grounded evidence.
- `"My teammate built ...; I built ..."` with attribution separated.
- `"We built the service using Java."` as shared grounded evidence.

## 4. Production and test files changed

Production:

- `alumni-connect/src/main/java/com/alumni/alumni_connect/service/GroundedAnswerValidation.java`
  - Added per-language negation filtering.
  - Added interviewer conjunction/alternative handling.
  - Added teammate-attribution filtering.
  - Added personal/shared participation handling.

No production cache, service, provider, prompt, ranking, retrieval, consent,
eligibility, publication, API, schema, or cache-key behavior was changed.

Tests:

- `alumni-connect/src/test/java/com/alumni/alumni_connect/service/GroundedAnswerValidationTest.java`
  - Added negated technology variants.
  - Added negative-one-language/positive-other-language coverage.
  - Added interviewer conjunction and alternative coverage.
  - Added teammate/personal/shared attribution coverage.

Existing Phase 4.5 adversarial tests were not weakened or rewritten.

## 5. P0/P1 and cache preservation

The complete selector passed P0/P1 behavior, including:

- Event-specific dates.
- Positive and negative offer outcomes.
- Ambiguous interviewer rejection.
- Preparation advice subject/company checks.
- Project and summary grounding.
- Cache write and cache-hit question-aware validation.
- Existing eligibility and freshness checks.

No cache schema, key, TTL, invalidation policy, consent, publication, or
eligibility rule was modified.

## 6. Exact Maven command

```powershell
.\alumni-connect\mvnw.cmd -o -f .\alumni-connect\pom.xml "-Dtest=Phase4_5ExtendedAdversarialGroundingTest,Phase4_2AdversarialEvidenceValidationTest,GroundedAnswerValidationTest,GroundedAnswerSufficiencyServiceTest,GroundedKnowledgeAnswerServiceTest,GroundedKnowledgeAnswerCacheTest,KnowledgeAnswerCachePolicyTest,GroqGroundedAnswerProviderTest,OpenAiGroundedAnswerProviderTest,OllamaGroundedAnswerProviderTest,Phase3KnowledgeRagEvaluationTest,Phase3_1KnowledgeRagEvaluationTest,Phase3_2EvidenceSufficiencyAuditTest" test
```

Full result:

- **148 tests**
- **0 failures**
- **0 errors**
- **0 skipped**
- **BUILD SUCCESS**

Provider tests used mocks/offline Maven only. No live Groq, OpenAI, Ollama,
database, or production API was accessed.

## 7. Remaining limitations

- Negation handling remains deterministic and bounded; unusual paraphrases may
  still abstain conservatively.
- Interviewer-name conjunction detection is finite and does not provide general
  named-entity or relation extraction.
- Teammate attribution is recognized only for explicit teammate constructions;
  ambiguous third-party descriptions may still require conservative abstention.
- No second LLM entailment call was introduced.

## 8. Final verification

- `git diff --check`: passed.
- No files were staged or committed.
- Existing unrelated worktree changes were preserved.
- No database, external provider, API, import, publication, deployment, prompt,
  ranking, retrieval, consent, eligibility, cache schema, or API contract change
  was made.
