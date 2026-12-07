# Phase 5.4 — Full Backend Regression Verification Report

## Result

**READY — the Phase 5.4 verification criteria passed.** The complete offline
backend suite exited successfully with zero failures and zero errors, both
MySQL migration tests passed inside that suite, and the documented focused
Knowledge Companion RAG selector passed all 354 expected tests.

Eleven tests were skipped under their existing platform or opt-in conditions.
Those are reported below and are not counted as passed. This result is not a
production-readiness certification.

## Initial repository state

- Branch: `fix/render-ca-symlink`
- HEAD: `51514c0fc1cd80df515a652e1973dd4c3c1b0488`
- Initial `git status --short`: 17 modified tracked paths, 25 untracked status
  entries, no staged paths. The untracked `scripts/evaluation/` directory was
  collapsed to one entry by Git.
- Existing changes were preserved. No reset, clean, stage, commit, push, or
  deployment was performed.

## MySQL infrastructure and cleanup

- Container: `mentorax-mysql-migration-test`, running.
- Image/server: MySQL `8.0.46`.
- Host binding: `127.0.0.1:3307`; no Docker healthcheck is configured.
- Fresh migration schema: `mentorax_migration_test`.
- Recovery schema: `mentorax_recovery_test`.
- URLs were verified to target those distinct local schemas. All six required
  `MENTORAX_MYSQL_*` variables and truststore settings were present; secrets
  were loaded from user-scope environment variables without printing values.
- The truststore was readable. Both accounts connected with
  `VERIFY_IDENTITY` and negotiated `TLS_AES_256_GCM_SHA384`.
- Each account had privileges only on its corresponding schema.

Before cleanup, both schemas contained exactly 40 base tables matching the
test's required migration-table inventory plus `experience_claims` and
`flyway_schema_history`. There were no views, routines, or triggers. The
schemas had been empty after Phase 5.3 and had only been used by its migration
tests since then. To satisfy `FreshMySqlMigrationTest.assertEmptySchema`, only
those 40 test-created tables were dropped in each exact schema. The schema
names, table inventory, object types, account scope, and selected database
were checked before cleanup. Neither database, the container, volumes, nor any
other schema was dropped, recreated, or touched. Both schemas were confirmed
empty before the backend run.

## Complete backend test suite

From `alumni-connect`, the exact command was:

```powershell
.\mvnw.cmd -o test
```

- Maven exit code: `0`
- Build: `BUILD SUCCESS`
- Surefire XML reports: 77
- Total tests: **780**
- Failures: **0**
- Errors: **0**
- Skipped: **11**

`FreshMySqlMigrationTest` ran in the full suite: **2 tests, 0 failures,
0 errors, 0 skipped**. The Maven log records both
`freshMySqlSchemaMigratesAndPassesHibernateValidation` and
`knownFailedLegacyV2AfterNormalizedV1IsRepairedAndMigrated` as passing.
`FreshMySqlMigrationTestConfigurationTest` also passed **7/7**.

### Skipped tests and their conditions

- `MySqlTlsUrlPostProcessorTest`:
  - `unreadablePemHasSpecificDiagnosticWhenPosixPermissionsCanEnforceIt` —
    the test requires POSIX file-permission support, unavailable on this
    Windows filesystem.
  - `pemSecretSymbolicLinkResolvesToValidCaAndKeepsIdentityVerification` —
    skipped by its assumption when symbolic-link creation is unavailable or
    denied by the filesystem.
- `InboxAssistantE2ETest.authorizedAlumniMessageIsAnalyzedWithoutPersistingAssistantOutput`
  — `mentorax.ai.inbox-e2e` was not enabled.
- `MentorDiscoveryE2ETest.studentRequestUsesLocalRankerThenFallsBackWhenItIsUnavailable`
  — `mentorax.ai.e2e` was not enabled.
- Five tests in `ExperienceClaimProcessingMySqlLifecycleTest` — the opt-in
  `phase26.processing.mysql` property was not enabled. Its separate lifecycle
  infrastructure was not part of this phase.
- `ExperienceEvidenceAnalysisStructuredResponseTest.acceptsActualPythonRouteResponseThroughStrictValidator`
  — `phase26.python.response` was not configured.
- `OllamaGroundedAnswerProviderLocalTest.generatesLocallyFromSyntheticEligibleEvidence`
  — `mentorax.test.ollama` was not enabled.

No opt-in E2E, lifecycle, Python-response, or local Ollama test was enabled
without its required infrastructure.

## Focused Knowledge Companion RAG verification

After the full suite passed, the exact selector from the existing evaluation
record was rerun:

```powershell
.\mvnw.cmd -o "-Dtest=GroundedAnswerValidationTest,GroundedAnswerSufficiencyServiceTest,GroundedKnowledgeAnswerServiceTest,GroundedKnowledgeAnswerCacheTest,KnowledgeAnswerCachePolicyTest,KnowledgeRetrievalServiceTest,KnowledgeRetrievalEvaluationTest,KnowledgeConversationContextResolverTest,JdbcKnowledgeAnswerCacheStoreTest,KnowledgeContributionIntegrationTest,OpenAiGroundedAnswerProviderTest,GroqGroundedAnswerProviderTest,OllamaGroundedAnswerProviderTest,Phase3KnowledgeRagEvaluationTest,Phase3_1KnowledgeRagEvaluationTest,Phase3_2EvidenceSufficiencyAuditTest,Phase4_2AdversarialEvidenceValidationTest,Phase4_5ExtendedAdversarialGroundingTest,Phase4_8ExpandedAdversarialEvaluationTest,Phase4_10AttributionSafetyTest,Phase4_11TypedAttributionValidationTest" test
```

- Maven exit code: `0`
- Surefire XML reports: 21
- Total tests: **354** (all 354 expected tests discovered)
- Failures: **0**
- Errors: **0**
- Skipped: **0**
- `KnowledgeContributionIntegrationTest`: **22 tests, 0 failures, 0 errors,
  0 skipped**; included in the selector, so no additional run was needed.

## Final database state

The container remained running and both schemas remained accessible using TLS
identity verification. Each schema contains 40 base tables, and each
`flyway_schema_history` has zero unsuccessful migrations:

- Fresh schema: versions `1, 2, 3, 10–26`, all successful.
- Recovery schema: versions `1, 2, 3, 4, 10–26`, all successful.

No schema outside the two dedicated test schemas was targeted. No production
database was accessed.

## Final Git and safety state

- Branch and HEAD unchanged: `fix/render-ca-symlink` /
  `51514c0fc1cd80df515a652e1973dd4c3c1b0488`.
- Before adding this report, Git still showed 17 modified tracked paths,
  25 untracked status entries, and no staged paths.
- No application or RAG source was modified in this phase.
- No secrets were printed or written to tracked files.
- `git diff --check` passed.
- This report is the only file created by this phase and resides inside the
  already-untracked `scripts/evaluation/` directory.
- No commit, push, deployment, production database access, or unrelated
  database modification occurred.

The complete Maven log and focused selector log were stored outside the
repository in the existing Copilot session-state files directory.
