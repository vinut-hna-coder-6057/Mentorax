# Phase 4.5 - Extended Adversarial Grounding Audit

## 1. Initial Git state

- Branch: `fix/render-ca-symlink`
- HEAD: `51514c0fc1cd80df515a652e1973dd4c3c1b0488`
- Staged paths: none
- Existing P0/P1 production and test changes were present.
- Existing unrelated worktree changes were preserved.

## 2. Audit scope

This was an audit-only phase. No production Java or Python logic was modified.
No prompt, ranking, retrieval, cache schema, eligibility, consent, publication,
provider configuration, API contract, database, or deployment behavior was changed.

## 3. Extended synthetic test matrix

### Negation and polarity

| Case | Expected | Actual | Result |
|---|---|---|---|
| "I did not use Java in Project A." | `INSUFFICIENT` | `GROUNDED` | **False positive** |
| "Java was considered but rejected." | `INSUFFICIENT` | `INSUFFICIENT` | Pass |
| "The company did not extend an offer." | `GROUNDED`, negative | `GROUNDED` | Pass |
| Positive and negative outcomes in separate sentences | `CONFLICTING` | `CONFLICTING` | Pass |

### Dates and event association

| Case | Expected | Actual | Result |
|---|---|---|---|
| Preparation date near interview date | Grounded interview date | `GROUNDED` | Pass |
| Report publication date near offer discussion | `INSUFFICIENT` | `INSUFFICIENT` | Pass |
| Multiple rounds with different dates | `INSUFFICIENT` | `INSUFFICIENT` | Pass |
| Date without explicit event association | `INSUFFICIENT` | `INSUFFICIENT` | Pass |

### People and interviewer identity

| Case | Expected | Actual | Result |
|---|---|---|---|
| "Rahul Sharma and Rahul Sinha" interviewers | `INSUFFICIENT` | `GROUNDED` | **False positive** |
| "Rahul Sharma or Rahul Sinha" | `INSUFFICIENT` | `INSUFFICIENT` | Pass |
| Teammate name mentioned in interview | `INSUFFICIENT` | `INSUFFICIENT` | Pass |
| Named person with no interviewer relationship | `INSUFFICIENT` | `INSUFFICIENT` | Pass |

### Project and technology association

| Case | Expected | Actual | Result |
|---|---|---|---|
| Project A Java / Project B Python | Project A only, `GROUNDED` | `GROUNDED` | Pass |
| Similar project titles, different technologies | Distinct/no conflict | `GROUNDED` | Pass |
| Java in interview examples only | `INSUFFICIENT` | `INSUFFICIENT` | Pass |
| Technology considered but never used | `INSUFFICIENT` | `INSUFFICIENT` | Pass |
| Ambiguous unnamed project reference | `INSUFFICIENT` | `INSUFFICIENT` | Pass |

### Summary and scope

| Case | Expected | Actual | Result |
|---|---|---|---|
| Partial personal experience vs complete process | `INSUFFICIENT` | `INSUFFICIENT` | Pass |
| Several partial reports vs complete process | `INSUFFICIENT` | `INSUFFICIENT` | Pass |
| Explicit complete-process evidence | `GROUNDED` | `GROUNDED` | Pass |
| A single reported interview round | Personal experience, `GROUNDED` | `GROUNDED` | Pass |

### Evidence conflicts and attribution

| Case | Expected | Actual | Result |
|---|---|---|---|
| Two reports disagree on named project | `CONFLICTING` | `CONFLICTING` | Pass |
| Two reports agree on named project | `GROUNDED` | `GROUNDED` | Pass |
| Different projects with similar names | No false conflict | `GROUNDED` | Pass |
| Teammate experience attributed as alumnus project implementation | `INSUFFICIENT` | `GROUNDED` | **False positive** |

### Cache safety

| Case | Expected | Actual | Result |
|---|---|---|---|
| Cached answer for one question used for a different question | Reject/no lookup/provider generation | `INSUFFICIENT`; no provider generation/save | Pass |
| Unsupported project/selection recommendation cache hit | Reject and invalidate | Existing cache tests pass; unsupported hit is invalidated | Pass |
| Previously grounded answer when evidence is negated/withdrawn | Reject, no cache hit/write | `INSUFFICIENT`; no cache lookup/save | Pass |
| Source eligibility/freshness recheck | Invalidate or reject stale/revoked evidence | Existing cache tests pass | Pass |

## 4. Confirmed false positives

### 4.1 Negated Java use

Evidence:

`I did not use Java in Project A.`

Question:

`Which language was implemented in Project A?`

Actual status: `GROUNDED`.

Root:

`programmingLanguages()` recognizes a substring matching "use Java" and does not
check a preceding negation. `did not use Java` therefore receives Java as a
positive implementation fact.

### 4.2 Plain `and` interviewer alternatives

Evidence:

`Interviewer: Rahul Sharma and Rahul Sinha.`

Question:

`Who interviewed the alumnus?`

Actual status: `GROUNDED`.

Root:

`hasClearlyIdentifiedInterviewer()` rejects `or` and `and/or`, but it does not
reject plain `and` list constructions in the named-interviewer sentence.

### 4.3 Teammate experience attributed to the alumnus

Evidence:

`A teammate reported using Java in Project A.`

Question:

`Which language was implemented in Project A?`

Actual status: `GROUNDED`.

Root:

Project/technology extraction sees a project implementation construction and
does not distinguish first-party alumnus evidence from teammate-attributed
experience.

## 5. False negatives

No confirmed false negative was identified in this audit matrix. The 21-cache test
selector and 24 new validator cases passed except for the three false positives
listed above.

## 6. Cache-safety observations

- An answer is not returned for a cache key belonging to a different question
  without first passing the current question/evidence precheck.
- Unsupported cache recommendations are revalidated and existing synthetic cache
  tests invalidate them.
- If current evidence negates or removes an implementation fact, the precheck
  rejects it before cache lookup; no grounded answer is written.
- Existing freshness and eligibility tests pass.
- No unsafe cache false positive was reproduced in the added cache cases.

The cache still inherits the current validator's false positives. If a validator
incorrectly accepts a negated or ambiguous fact, cache write/revalidation logic
may preserve that result. The observed cache cases fail closed for stale evidence
and unsupported cross-question use, but they do not independently prove semantic
correctness for all future evidence.

## 7. P0/P1 regression results

Command:

```powershell
.\alumni-connect\mvnw.cmd -o -f .\alumni-connect\pom.xml "-Dtest=Phase4_2AdversarialEvidenceValidationTest,GroundedAnswerValidationTest,GroundedAnswerSufficiencyServiceTest,GroundedKnowledgeAnswerServiceTest,GroundedKnowledgeAnswerCacheTest,KnowledgeAnswerCachePolicyTest,GroqGroundedAnswerProviderTest,OpenAiGroundedAnswerProviderTest,OllamaGroundedAnswerProviderTest,Phase3KnowledgeRagEvaluationTest,Phase3_1KnowledgeRagEvaluationTest,Phase3_2EvidenceSufficiencyAuditTest" test
```

Result:

- **120 tests**
- **0 failures**
- **0 errors**
- **0 skipped**
- **BUILD SUCCESS**

P0/P1 behavior and existing cache/provider/Phase 3 regressions remain green.

## 8. Audit test commands and results

New audit matrix and cache tests:

```powershell
.\alumni-connect\mvnw.cmd -o -f .\alumni-connect\pom.xml "-Dtest=Phase4_5ExtendedAdversarialGroundingTest,GroundedKnowledgeAnswerCacheTest" test
```

Result:

- **45 tests**
- **3 failures**
- **0 errors**
- **0 skipped**
- **BUILD FAILURE**

Breakdown:

- `GroundedKnowledgeAnswerCacheTest`: 21 passed.
- `Phase4_5ExtendedAdversarialGroundingTest`: 21 passed, 3 failed.

The three failing cases are the confirmed false positives listed above.

No live provider or database was used.

## 9. Files changed

Created:

- `alumni-connect/src/test/java/com/alumni/alumni_connect/service/Phase4_5ExtendedAdversarialGroundingTest.java`
- `docs/archive/rag/phase-4/PHASE_4_5_EXTENDED_ADVERSARIAL_AUDIT.md`

Modified:

- `alumni-connect/src/test/java/com/alumni/alumni_connect/service/GroundedKnowledgeAnswerCacheTest.java`
  - Added cross-question cache rejection test.
  - Added stale/negated-evidence cache rejection test.

No production Java or Python source file was modified.

## 10. Remaining limitations

- The audit uses deterministic synthetic fixtures and mocks.
- It does not prove behavior for all natural-language paraphrases.
- It does not test live provider behavior or production database transactions.
- Cache findings are unit-level and do not establish production JDBC concurrency
  or expiry behavior.
- The findings document defects only; no remediation was implemented.

## 11. Verification and final state

Final branch: `fix/render-ca-symlink`

Final HEAD: `51514c0fc1cd80df515a652e1973dd4c3c1b0488`

- No files were staged or committed.
- `git diff --check` will be run for final whitespace verification.
- Existing unrelated worktree changes remain present.
- No database, external provider, API, import, publication, deployment, prompt,
  retrieval/ranking, consent, or cache-schema change was performed.
