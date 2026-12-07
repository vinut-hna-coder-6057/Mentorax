# Mentorax Knowledge Companion — End-to-End Staging Readiness Report

## 1. Executive verdict

**READY WITH LIMITATIONS**

The Knowledge Companion implementation is ready for staging validation with the following limitations:

- Live Groq, OpenAI, Ollama, production database, production deployment, and Android-device integration were not executed.
- The broad backend suite had one reproducible-in-suite email-outbox order/test failure in `SecurityApiIntegrationTest`; the failing test passed in isolation.
- Local MySQL migration verification passed.
- A concrete named-person/project attribution defect was reproduced and fixed.

## 2. Initial and final Git state

Initial and final branch: `fix/render-ca-symlink`

Initial and final HEAD: `51514c0fc1cd80df515a652e1973dd4c3c1b0488`

The worktree was dirty at baseline and remains dirty. Existing modified and untracked files were preserved.

Implementation changes made by this task:

- `GroundedAnswerValidation.java`: added named-person technology-attribution guards.
- `GroundedAnswerValidationTest.java`: added `namedPersonTechnologyQuestionRequiresPersonSpecificEvidence`.

No existing file was reverted or discarded. No file was staged, committed, pushed, merged, or deployed.

## 3. Work completed

- Re-ran source and test audit.
- Executed dedicated MySQL migration tests with an isolated loopback container.
- Reset only the two exact migration-test schemas and reran the migration class.
- Exercised focused RAG, cache, provider, and planner suites.
- Exercised the broad offline backend suite.
- Ran Flutter static analysis.
- Ran relevant Flutter Knowledge Companion widget tests.
- Reproduced and fixed named-person/project attribution.
- Rechecked privacy and private-chat boundaries.
- Rechecked consent and cache invalidation implementation and tests.
- Ran `git diff --check`.

## 4. MySQL migration verification

Dedicated container: `mentorax-mysql-migration-test`

Host port: loopback `127.0.0.1:3307`

Schemas:

- `mentorax_migration_test`
- `mentorax_recovery_test`

Commands:

```text
.\mvnw.cmd -o "-Dtest=FreshMySqlMigrationTest#freshMySqlSchemaMigratesAndPassesHibernateValidation" test
.\mvnw.cmd -o "-Dtest=FreshMySqlMigrationTest#knownFailedLegacyV2AfterNormalizedV1IsRepairedAndMigrated" test
.\mvnw.cmd -o -Dtest=FreshMySqlMigrationTest test
```

Final complete migration class result:

- **2 tests**
- **0 failures**
- **0 errors**
- **0 skipped**
- `BUILD SUCCESS`

The fresh migration and legacy recovery paths both passed. After verification, both dedicated schemas were reset to empty database schemas with the MySQL 8 default collation.

No production or hosted database was accessed.

## 5. Consent revocation and cache invalidation

Source and tests confirm:

- Retrieval uses only published, approved, student-visible, AI-consented alumni contributions.
- Consent changes recheck exact source versions.
- Cached entries are invalidated when source eligibility or freshness fails.
- Cache entries are invalidated for malformed entries, stale versions, incomplete answers, and invalid citations.
- One eligible source and one revoked source cannot produce a citation for the revoked source.

Relevant tests include:

- `eligibilityRecheckStillRemovesEvidenceBeforeAResponseIsReturned`
- `sourceFreshnessGateInvalidatesCacheBeforeReuse`
- `malformedOrOldPromptCacheEntryIsInvalidatedBeforeRegeneration`
- `cachedMixedPersonalAndTeammateClaimsAreInvalidatedBeforeReturn`
- `consentGrantsAreVersionSpecificAndPublicationActivatesOnlyCurrentVersion`

Specific end-to-end database revocation APIs were not exercised with a live staged Spring server. Those scenarios remain unit/integration-test coverage rather than live deployment verification.

## 6. Provider and fallback verification

Provider tests passed offline using mocks:

- Groq: 11 tests
- Ollama provider: 5 tests
- OpenAI: 4 tests
- Deterministic/fallback service coverage: included in RAG suites

The provider implementation:

- validates extractive citations;
- rejects unsupported claims;
- rejects missing/wrong citations;
- sends fallback output through final answer validation;
- does not bypass evidence sufficiency.

No live Groq, OpenAI, or Ollama request was made.

## 7. Person and project attribution fix

Concrete defect reproduced:

- “What technologies did Person A use in Project Alpha?”
- Project-only evidence was incorrectly grounded.
- Wrong-person evidence was incorrectly grounded.
- Joint Person A/Person B evidence was incorrectly grounded.

Fix:

- `GroundedAnswerValidation.supports` now applies a named-person evidence guard to programming-language, technology, and project-technology requirements.
- Synthetic or possessive named-person references require an exact named-person match.
- Multiple `Person A`/`Person B` labels are treated as ambiguous.
- Project-only evidence does not establish named-person ownership.

Regression test:

- `namedPersonTechnologyQuestionRequiresPersonSpecificEvidence`

Result: **1 test, 0 failures, 0 errors, 0 skipped**.

Project-level comparisons remain independently verified.

## 8. Backend API integration

The broad suite exercised backend integration for:

- Knowledge contribution consent and publication.
- General guidance and human fallback responses.
- Security and authorization.
- Conversation and messaging services.
- Source and response DTO behavior.
- Cross-user and invalid access paths.

No live Spring server was started for manual HTTP scenario execution.

No private 1:1 message repository is used by `KnowledgeRetrievalService`.

## 9. Flutter/backend integration

Flutter static analysis:

- `flutter analyze`
- **No issues found**

Relevant Knowledge Companion tests:

- `knowledge_companion_test.dart`
- `knowledge_companion_timeout_test.dart`
- `knowledge_contribution_repository_test.dart`

Result: **6 tests passed**

Coverage included:

- grounded source rendering;
- deterministic answer rendering;
- roadmap repository behavior;
- contribution creation/editing;
- publication consent;
- Knowledge Companion send timeout behavior.

No live backend/device integration was executed.

## 10. Ten end-to-end adversarial scenarios

| Scenario | Result |
|---|---|
| Multi-part question with all evidence | Passed focused RAG coverage test |
| Multi-part question missing one requirement | Passed omitted-facet tests |
| Conflicting alumni contributions | Passed conflict tests |
| Two named-project comparison | Passed per-project comparison tests |
| Ambiguous Person/project ownership | Named-person regression passes; ambiguous evidence abstains |
| Consent revoked after cache hit | Cache invalidation tests pass |
| Contribution unpublished | Eligibility recheck tests pass |
| Human request routes to discovery | Human-fallback tests pass |
| General career question uses general guidance | General-guidance tests pass |
| Question abstains instead of hallucinating | Insufficient/evidence and adversarial tests pass |

## 11. Final regression results

### Focused RAG suite

Command:

```text
.\mvnw.cmd -o "-Dtest=KnowledgeQuestionRequirementPlannerTest,GroundedAnswerValidationTest,GroundedAnswerSufficiencyServiceTest,GroundedKnowledgeAnswerServiceTest,GroundedKnowledgeAnswerCacheTest" test
```

| Suite | Tests | Failures | Errors | Skipped |
|---|---:|---:|---:|---:|
| Planner | 81 | 0 | 0 | 0 |
| Validation | 57 | 0 | 0 | 0 |
| Sufficiency | 30 | 0 | 0 | 0 |
| Answer service | 12 | 0 | 0 | 0 |
| Cache | 35 | 0 | 0 | 0 |
| **Combined** | **215** | **0** | **0** | **0** |

### Broad backend suite

Command:

```text
.\mvnw.cmd -o test
```

Final result:

- **872 tests**
- **1 failure**
- **0 errors**
- **10 skipped**

The only failure was:

`SecurityApiIntegrationTest.emailVerificationOutboxEntriesUseTheEncryptedDeliveryPipeline`

It failed in the broad suite because the expected mocked `EmailService.sendEmailVerificationOtp` call was not observed. The same test passed alone:

- **1 test**
- **0 failures**
- **0 errors**
- **0 skipped**

This failure is outside the Knowledge Companion RAG implementation and appears to be suite-order or shared-test-state dependent. No RAG assertion failed.

### Migration suite

- Complete `FreshMySqlMigrationTest`: 2 tests, 0 failures, 0 errors, 0 skipped.
- Migration tests passed inside the broad suite in the successful MySQL rerun.

### Flutter

- Static analysis: no issues.
- Relevant Knowledge Companion tests: 6 passed.

## 12. Implementation defects found and fixes

One concrete defect was found and fixed:

- Named-person technology questions could accept project-only, wrong-person, or joint-person evidence.
- `GroundedAnswerValidation.supports` now rejects evidence unless it matches the named-person reference and remains non-ambiguous.
- Added a focused synthetic regression test.

No unrelated implementation defects were changed.

## 13. Remaining blockers and actions

Remaining staging blockers or actions:

- Run a live local Spring profile with synthetic accounts for manual API verification.
- Run Ollama locally only if the local model is intentionally available.
- Run live Groq/OpenAI staging checks only with authorized staging credentials.
- Run Android/device or emulator integration against a safe local backend.
- Investigate the email-outbox suite-order failure if the full suite must be clean before staging.
- Preserve the dedicated MySQL container and recreate empty schemas before each migration class invocation.

## 14. Privacy and staging safety

Confirmed:

- No production database was accessed.
- No personal or real student/alumni data was used.
- No private 1:1 chat messages were used for RAG evidence or fallback.
- No live external provider was called.
- No secrets or environment values were printed or added to reports.
- No production provider settings or timeouts were changed.
- No database migration, API, or schema change was introduced for the person-attribution fix.
- No staged, committed, pushed, or deployed changes were created.

## 15. Staging validation decision

**Staging validation may safely begin** for offline unit, integration, cache, migration, provider-mock, and Flutter-widget workflows.

Do not interpret this as production readiness. Live provider, live backend, live database, Android integration, and the suite-order email test require separate staging validation.
