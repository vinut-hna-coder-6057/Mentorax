# Mentorax Knowledge Companion — RAG HTTP Verification Report

## 1. Environment and database isolation

- Git branch: `fix/render-ca-symlink`
- HEAD: `51514c0fc1cd80df515a652e1973dd4c3c1b0488`
- Local backend profile: `local-test`
- Backend bind: loopback `127.0.0.1:18080`
- Database: isolated loopback `127.0.0.1:3309/mentorax_test`
- Database TLS: `VERIFY_IDENTITY`
- Flyway: current at migration `27`
- Answer provider: deterministic; no external provider call
- Private 1:1 conversations were not used as RAG evidence

The dedicated migration schemas were reset to empty after verification.

## 2. Synthetic accounts and setup

The existing 50 Dataset V2 synthetic alumni accounts were already present and approved.

One additional synthetic student was created temporarily:

- Role: `STUDENT`
- Status: `APPROVED`
- Email identity: `http-student@example.com`
- Synthetic only

The student was removed after verification. Synthetic HTTP contributions 5–9 were removed after verification.

No passwords or tokens are included in this report.

## 3. Conflicting evidence HTTP verification

Fresh student conversation:

- Conversation ID: `2`
- Question:

```text
What technologies did Person A use in Synthetic Project Alpha?
```

Published evidence:

| Contribution | Version | Report |
|---|---:|---|
| 5 | 1 | Person A used Java in Synthetic Project Alpha |
| 6 | 1 | Person A used Python in Synthetic Project Alpha |

Actual response:

- HTTP status: `200`
- `evidenceStatus`: `CONFLICTING_REPORTS`
- `answerMode`: `EVIDENCE_VALIDATION_CONFLICT`
- Sources: contribution `5` version `1`; contribution `6` version `1`
- Response abstained by stating that eligible alumni reports disagree and no definitive selection was possible.

Expected: conflict abstention.

Actual: **PASS**.

The response was not a generic missing-evidence fallback.

## 4. Single-source multiple technology verification

Person/project:

- Person C
- Synthetic Project Gamma
- One published contribution

Contribution:

| Contribution | Version | Report |
|---|---:|---|
| 8 | 1 | Person C used Java and Spring Boot in Synthetic Project Gamma |

Fresh conversation:

- Conversation ID: `5`
- Question:

```text
What technologies did Person C use in Synthetic Project Gamma?
```

Actual response:

- HTTP status: `200`
- `evidenceStatus`: `ALUMNI_REPORTED_EVIDENCE`
- `answerMode`: `DETERMINISTIC_GROUNDED`
- Sources: contribution `8`, version `1`

Expected: grounded without conflict.

Actual: **PASS**.

## 5. Person and project attribution HTTP verification

| Case | Question | Actual status | Sources |
|---|---|---|---|
| Wrong person, same Alpha project | `What technologies did Person B use in Synthetic Project Alpha?` | `INSUFFICIENT_EVIDENCE` | None |
| Correct person, unrelated Gamma project | `What technologies did Person A use in Synthetic Project Gamma?` | `INSUFFICIENT_EVIDENCE` | None |
| Project-only question | `What technologies were used in Synthetic Project Gamma?` | `ALUMNI_REPORTED_EVIDENCE` | Contribution `8`, v1 |
| Person with no evidence | `What technologies did Person Z use in Synthetic Project Gamma?` | `INSUFFICIENT_EVIDENCE` | None |
| Correct Person C + correct Gamma project | `What technologies did Person C use in Synthetic Project Gamma?` | `ALUMNI_REPORTED_EVIDENCE` | Contribution `8`, v1 |

All HTTP responses used fresh conversations.

Expected: no inferred cross-person or cross-project ownership.

Actual: **PASS**.

## 6. Synthetic Beta version 2 HTTP verification

Contribution:

| Contribution | Published version | Evidence |
|---|---:|---|
| 9 | 1 | Person B used Python in Synthetic Project Beta |
| 9 | 2 | Person B used Python and Rust in Synthetic Project Beta |

Question after publishing version 2:

```text
What technologies did Person B use in Synthetic Project Beta?
```

First identical question:

- HTTP status: `200`
- `evidenceStatus`: `ALUMNI_REPORTED_EVIDENCE`
- `answerMode`: `DETERMINISTIC_GROUNDED`
- Source: contribution `9`, version `2`

Repeated identical question:

- HTTP status: `200`
- `evidenceStatus`: `ALUMNI_REPORTED_EVIDENCE`
- `answerMode`: `DETERMINISTIC_GROUNDED`
- Source: contribution `9`, version `2`

Stale version `1` was not used.

Expected: current version 2 only.

Actual: **PASS**.

## 7. Consent revocation HTTP verification

Contribution `8`, Synthetic Project Gamma, was used for sequential revocation checks.

| State | Question | HTTP | Evidence status | Sources |
|---|---|---:|---|---|
| Before revocation | Person C Gamma technologies | `200` | `ALUMNI_REPORTED_EVIDENCE` | `8:1` |
| AI retrieval consent revoked | Same question | `200` | `INSUFFICIENT_EVIDENCE` | None |
| Student visibility revoked | Same question | `200` | `INSUFFICIENT_EVIDENCE` | None |
| Contribution withdrawn | Same question | `200` | `INSUFFICIENT_EVIDENCE` | None |

Withdrawal response status:

- `WITHDRAWN`

No revoked or withdrawn source was returned after the corresponding change.

Each revocation used a fresh conversation.

## 8. Unpublish API limitation

The current controller exposes withdrawal:

- `POST /api/alumni/knowledge/{id}/withdraw`

It does not expose a separate unpublish endpoint or an explicit `UNPUBLISHED` status.

The withdrawal path sets the contribution status to `WITHDRAWN` and invalidates cached answers.

Therefore:

- Separate AI consent revocation: **PASS**
- Separate student visibility revocation: **PASS**
- Withdrawal: **PASS**
- Separate unpublish operation: **NOT AVAILABLE / INCONCLUSIVE**

This does not indicate a missing safety behavior for the implementation surface; it reflects the current API contract.

## 9. Cache verification

- Repeated Beta question returned the same current source/version in both calls.
- Cache did not bypass AI consent revocation.
- Cache did not bypass student visibility revocation.
- Cache did not bypass withdrawal.
- Stale Beta version `1` was not returned after version `2` publication.

Cache behavior: **PASS**.

## 10. Test totals

Focused RAG suite:

- Command:

```text
.\mvnw.cmd -o "-Dtest=KnowledgeQuestionRequirementPlannerTest,GroundedAnswerValidationTest,GroundedAnswerSufficiencyServiceTest,GroundedKnowledgeAnswerServiceTest,GroundedKnowledgeAnswerCacheTest" test
```

- 218 tests
- 0 failures
- 0 errors
- 0 skipped

Conflict and attribution validation suite:

- `GroundedAnswerValidationTest`: 60 tests
- `Phase4_5ExtendedAdversarialGroundingTest`: 24 tests
- Combined 84 tests
- 0 failures
- 0 errors
- 0 skipped

Broad backend suite:

- 875 tests
- 0 failures
- 0 errors
- 11 skipped
- `BUILD SUCCESS`

Migration suite:

- 2 tests
- 0 failures
- 0 errors
- 0 skipped

## 11. Implementation changes

No implementation change was required for the live HTTP cases.

The implementation fixes already present in `GroundedAnswerValidation.java` were verified:

- named-person and named-project attribution
- distinct-source conflict detection
- single-source multi-technology support
- conflict grouping by named project

No RAG implementation change was made during this verification pass.

## 12. Cleanup confirmation

The following synthetic state was removed:

- HTTP synthetic student: `http-student@example.com`
- HTTP synthetic contributions: IDs `5`–`9`
- HTTP synthetic conversations and message sources
- HTTP synthetic cache references

Final database cleanup counts:

- HTTP synthetic student count: `0`
- HTTP synthetic contributions 5–9 count: `0`

The existing 50 synthetic Dataset V2 alumni accounts were not deleted.

Dedicated migration schemas were reset to empty:

- `mentorax_migration_test`
- `mentorax_recovery_test`

## 13. Git and process state

- Local Spring backend stopped.
- No paid provider call occurred.
- No production database or real user data was used.
- No secret, token, or password is included.
- No file was staged or committed.
- Existing worktree modifications were preserved.
- `git diff --check` passed.

## 14. Remaining limitations

- No separate unpublish API exists; withdrawal is the only supported publication removal path.
- No Android/provider testing was performed in this pass.
- No production deployment or live production provider call was verified.
- HTTP conflict, consent, cache, version, and attribution results are verified in the isolated local-test environment only.

