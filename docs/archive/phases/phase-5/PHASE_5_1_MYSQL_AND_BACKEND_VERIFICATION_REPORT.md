# Phase 5.1 — MySQL and Backend Verification Report

Updated: 2026-12-06

## Final status

**BLOCKED.** The required isolated MySQL migration infrastructure is not
available in this session. No MySQL migration test or full backend suite was
started. Docker Engine is unreachable, required migration/recovery credentials
and TLS truststore settings are unset, and the only running local MySQL service
cannot be assumed to be disposable or safe to modify. The independent focused
RAG selector was rerun and passed.

No database, container, account, schema, truststore, or test configuration was
provisioned or modified.

## Initial Git state

- Branch: `fix/render-ca-symlink`
- HEAD: `51514c0fc1cd80df515a652e1973dd4c3c1b0488`
- Staged paths: none
- Modified tracked paths: 17
- Untracked files: 55
- Existing dirty work, including the previous readiness report and artifacts,
  was preserved.

The branch and commit match the expected starting state.

## Required MySQL test infrastructure

The migration test source, `DATABASE_MIGRATION.md`, Docker Compose definition,
and CI workflow establish these requirements:

- **MySQL version:** MySQL 8.0; the canonical local/CI image is **8.0.46**.
- **Databases:** two distinct, pre-created, disposable schemas:
  `mentorax_migration_test` and `mentorax_recovery_test`.
- **Endpoint:** loopback only, MySQL port 3306, exact schema-specific URLs
  without embedded credentials or query options.
- **Environment variables:**
  - `MENTORAX_MYSQL_MIGRATION_TEST_URL`
  - `MENTORAX_MYSQL_MIGRATION_TEST_USERNAME`
  - `MENTORAX_MYSQL_MIGRATION_TEST_PASSWORD`
  - `MENTORAX_MYSQL_RECOVERY_TEST_URL`
  - `MENTORAX_MYSQL_RECOVERY_TEST_USERNAME`
  - `MENTORAX_MYSQL_RECOVERY_TEST_PASSWORD`
  - `DB_CA_TRUSTSTORE_PATH`
  - `DB_CA_TRUSTSTORE_PASSWORD`
  - `DB_CA_TRUSTSTORE_TYPE` (defaults to `PKCS12`)
- **Privileges:** the dedicated accounts need metadata access and Flyway DDL
  and data privileges scoped to the corresponding test schema. The tests do
  not need global privileges or database create/drop privileges. No root
  account is required.
- **Schema effects:** each schema must be empty before its test starts. The
  fresh test creates and alters tables through migrations, seeds disposable
  synthetic rows, and tests cache-store writes/cleanup. The recovery test
  applies normalized V1, inserts a synthetic failed V2 history row, and starts
  the application to validate repair/migration. The application migrations
  inspected do not issue `DROP DATABASE`, `DROP SCHEMA`, or `DROP TABLE`.
  Neither test creates nor drops the database itself; neither empties its
  schema afterward. Recreate both schemas before a later full-suite run, as
  the CI workflow does.
- **Independence/parallelism:** the two test methods use different fixed
  schema names and have no intended shared database state; they are logically
  independent and can use one isolated MySQL instance. Parallel execution is
  safe only when each schema is dedicated, empty at start, and no other task
  uses either schema. Sequential execution is simpler and minimizes resource
  contention.
- **Safest setup:** use a task-owned disposable MySQL 8.0.46 instance bound
  only to loopback, with TLS identity verification and a test CA truststore;
  create the two empty schemas and one limited account per schema. Follow the
  repository CI provisioning recipe. Do not reuse the existing MySQL service,
  production/Aiven credentials, the separate `mentorax_test` database, or
  real data.

## Infrastructure availability and decision

Observed without reading or printing credential values:

- All six `MENTORAX_MYSQL_{MIGRATION_TEST,RECOVERY_TEST}_{URL,USERNAME,PASSWORD}`
  environment variables are unset.
- `DB_CA_TRUSTSTORE_PATH` and `DB_CA_TRUSTSTORE_PASSWORD` are unset.
- Docker CLI is installed, but Docker Engine is unavailable: it cannot connect
  to the local Docker Desktop named pipe.
- A Windows `MySQL80` service is running and local port 3306 is listening.
  Its ownership, schema contents, version, database grants, and suitability
  for disposable migration testing were not verified. It was not queried or
  modified.
- A local `ca.pem` file exists, but its relationship to the running MySQL
  server and a usable Java PKCS12 truststore are unverified.

Therefore the available service is **not verified safe isolated test
infrastructure**. In accordance with the test safeguards, this phase stopped
before connecting, creating schemas, or running migration tests. If another
attempt is desired, provide an already provisioned disposable local MySQL 8
test instance and environment variables through a secure local environment,
or explicitly authorize provisioning a task-owned local container. No cloud
or production setup is requested or authorized here.

## Commands and test outcomes

### Migration tests

The following were **not run** because the required safe local infrastructure
was unavailable:

- `FreshMySqlMigrationTest.freshMySqlSchemaMigratesAndPassesHibernateValidation`
- `FreshMySqlMigrationTest.knownFailedLegacyV2AfterNormalizedV1IsRepairedAndMigrated`
- Complete `FreshMySqlMigrationTest` class

Maven exit code: **N/A — command not run**. No schema was modified.

### Full backend suite

`.\mvnw.cmd -o test` was **not run in Phase 5.1** because the full suite
includes the blocked migration tests and would not establish a passing
complete suite without that infrastructure. Maven exit code: **N/A — command
not run**.

The previous readiness report recorded an earlier full-suite attempt:
780 tests, 0 assertion failures, 2 missing-MySQL-configuration errors, and
11 skipped. That prior run is not a Phase 5.1 full-suite pass. It also
identified five opt-in MySQL lifecycle tests and an opt-in local Ollama test
among the skips. These remain unverified in this phase.

### Focused RAG selector

The existing offline selector was rerun from `alumni-connect`:

```powershell
.\mvnw.cmd -o "-Dtest=GroundedAnswerValidationTest,GroundedAnswerSufficiencyServiceTest,GroundedKnowledgeAnswerServiceTest,GroundedKnowledgeAnswerCacheTest,KnowledgeAnswerCachePolicyTest,KnowledgeRetrievalServiceTest,KnowledgeRetrievalEvaluationTest,KnowledgeConversationContextResolverTest,JdbcKnowledgeAnswerCacheStoreTest,KnowledgeContributionIntegrationTest,OpenAiGroundedAnswerProviderTest,GroqGroundedAnswerProviderTest,OllamaGroundedAnswerProviderTest,Phase3KnowledgeRagEvaluationTest,Phase3_1KnowledgeRagEvaluationTest,Phase3_2EvidenceSufficiencyAuditTest,Phase4_2AdversarialEvidenceValidationTest,Phase4_5ExtendedAdversarialGroundingTest,Phase4_8ExpandedAdversarialEvaluationTest,Phase4_10AttributionSafetyTest,Phase4_11TypedAttributionValidationTest" test
```

Surefire result: **354 tests, 0 failures, 0 errors, 0 skipped; BUILD SUCCESS**.
`KnowledgeContributionIntegrationTest`: **22 tests, 0 failures, 0 errors,
0 skipped**.

Verified in covered tests and code:

- Approved alumni, published current versions, student visibility consent, and
  AI retrieval consent remain required for retrieval and eligibility rechecks.
- Revoked/superseded sources are removed or redacted; conversation history
  cannot make stale cited sources eligible.
- Provider output, deterministic fallback output, and cache hits use common
  grounding validation; cache writes require validated answers and current
  source eligibility.
- Private 1:1 conversation messages may inform query context but are not
  retrieved, cited, or treated as evidence; conversation answer requests
  bypass the shared answer cache.
- Both keyword-fragment cases abstain with no evidence sources. Explicit
  evidence-supported positive controls still answer.
- Attribution, company/project/role association, interview/event scope, and
  polarity/negation regressions in the selected Phase 3 and Phase 4 tests pass.
  These checks remain bounded lexical/pattern-based, not general semantic
  proof.

Provider adapter unit tests use mocked HTTP transports. No external provider
call was made. RAG integration tests used their test database; no production
database was accessed.

## Final Git and safety checks

- Branch and HEAD unchanged: `fix/render-ca-symlink`,
  `51514c0fc1cd80df515a652e1973dd4c3c1b0488`.
- No existing dirty files were reverted or overwritten.
- No paths were staged; no commit, push, deployment, or cleanup occurred.
- No credentials were printed, placed in source, or committed.
- No production/shared database, cloud database, or existing MySQL service was
  modified.
- `git diff --check`: passed; only the existing LF-to-CRLF notices for script
  files were emitted.
- Final `git status --short`: 17 modified tracked paths and 56 untracked
  files, including this new report; zero staged paths. The extra untracked
  file is `docs/archive/phases/phase-5/PHASE_5_1_MYSQL_AND_BACKEND_VERIFICATION_REPORT.md`.

## Remaining blockers

1. Provide or authorize a disposable, isolated local MySQL 8.0.46 setup with
   both exact empty schemas, limited schema-specific accounts, TLS identity
   verification, and the required environment variables.
2. Run each migration test independently, then the complete
   `FreshMySqlMigrationTest` class.
3. Rerun `.\mvnw.cmd -o test` and resolve any reproducible failures without
   skipping or weakening tests.
4. The five database-backed lifecycle tests and local Ollama integration test
   remain opt-in and were not enabled in this phase.

**Conclusion: BLOCKED.** Focused RAG verification passes; complete backend
verification cannot be established until safe dedicated MySQL infrastructure
is available.
