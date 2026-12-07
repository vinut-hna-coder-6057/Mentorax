# Phase 5.3 — MySQL Migration and Recovery Test Report

## Final status

**READY** — both migration tests passed independently, and the complete
`FreshMySqlMigrationTest` class passed. This phase did not run the full backend
suite, as instructed.

## Initial Git state

- Branch: `fix/render-ca-symlink`
- HEAD: `51514c0fc1cd80df515a652e1973dd4c3c1b0488`
- Staged paths: none
- Modified tracked paths: 17
- Untracked status entries: 25 (including the existing `scripts/evaluation/`
  directory, which Git reports as a single collapsed entry)
- No existing work was reset, cleaned, overwritten, or staged.

## MySQL preflight and isolation

- Docker container: `mentorax-mysql-migration-test`, running.
- Image/server version: MySQL `8.0.46`.
- Host exposure: `127.0.0.1:3307`.
- Docker healthcheck: not configured; successful database connections were
  used to verify availability.
- Fresh schema: `mentorax_migration_test`.
- Recovery schema: `mentorax_recovery_test`.
- The URLs matched their exact, distinct loopback schemas; neither targeted a
  production or shared development database.
- All six `MENTORAX_MYSQL_MIGRATION_TEST_*` and
  `MENTORAX_MYSQL_RECOVERY_TEST_*` variables were present. The truststore
  settings were present and the configured truststore opened read-only.
- Both schemas were empty before migration execution.
- Both accounts connected with `VERIFY_IDENTITY`; negotiated cipher:
  `TLS_AES_256_GCM_SHA384`.
- Each test account had privileges only on its corresponding test schema.

Passwords and credential-bearing URLs are omitted.

## Test isolation and execution

`FreshMySqlMigrationTest` maps the fresh migration method to
`mentorax_migration_test` and the recovery method to `mentorax_recovery_test`.
Both methods require an empty schema. The recovery test creates the normalized
V1 state and synthetic failed V2 history row itself. The tests use separate
schemas and can run independently; no operations outside those schemas were
found in the test paths.

Commands were run from `alumni-connect` using the existing Maven wrapper in
offline mode:

1. `.\mvnw.cmd -o "-Dtest=FreshMySqlMigrationTest#freshMySqlSchemaMigratesAndPassesHibernateValidation" test`
   - Maven exit code: `0`
   - Surefire: **1 test, 0 failures, 0 errors, 0 skipped**
   - Fresh migration chain passed; Hibernate/application startup and final
     schema assertions passed.
2. `.\mvnw.cmd -o "-Dtest=FreshMySqlMigrationTest#knownFailedLegacyV2AfterNormalizedV1IsRepairedAndMigrated" test`
   - Maven exit code: `0`
   - Surefire: **1 test, 0 failures, 0 errors, 0 skipped**
   - Legacy V2 recovery path passed; repaired V2 and final schema assertions
     passed.
3. `.\mvnw.cmd -o -Dtest=FreshMySqlMigrationTest test`
   - Maven exit code: `0`
   - Surefire: **2 tests, 0 failures, 0 errors, 0 skipped**
   - Both methods passed in the same class invocation.

The Surefire report was
`alumni-connect/target/surefire-reports/TEST-com.alumni.alumni_connect.FreshMySqlMigrationTest.xml`.

## Migration history and final database state

Both schemas remain present in the running dedicated container. Each contains
40 base tables after the complete class run; both histories contain only
successful migrations and zero failed rows.

- Fresh schema history: `1, 2, 3, 10–26` (20 successful entries).
- Recovery schema history: `1, 2, 3, 4, 10–26` (21 successful entries).
- The recovery V2 row is recorded as `complete current baseline`, successful.
- Fresh-schema migration assertions found the seeded active evidence and
  published knowledge source.
- The test class's final schema assertions passed for both paths.

After the independent runs, each schema contained exactly 40 base tables and
no views, routines, or triggers. Since both schemas were empty before the
tests, those test-created tables were removed from the two exact schemas to
restore the class-level empty-schema precondition. The databases and container
were not deleted or recreated; Flyway history was not manually edited. The
complete class then repopulated and verified both schemas.

An initial scoped cleanup SQL construction had an identifier-quoting error
and dropped no tables; the unchanged count of 40 was checked before a corrected
cleanup removed the test-created objects.

## Credential handling note

A malformed preliminary PowerShell connection probe caused its authentication
error to include part of a test-only credential. Both dedicated database
account passwords were subsequently rotated, stored again only in the
user-scope environment variables, and verified by successful TLS identity
connections. No password value is included in this report.

## Full backend suite and remaining limitations

The full backend suite was **not run** in Phase 5.3, per instruction. This
report establishes only the two migration methods and their complete test
class. The earlier full-suite result and the RAG selector results are not
re-run or re-certified here.

No external provider calls, production database access, application-code
changes, deployment, commit, or push occurred in this phase.

## Final Git and safety state

- Branch and HEAD unchanged: `fix/render-ca-symlink` /
  `51514c0fc1cd80df515a652e1973dd4c3c1b0488`.
- Existing modified and untracked work was preserved.
- No files staged; no commit, push, or deployment.
- No application or RAG code modified.
- `git diff --check` passed for tracked changes.
- This report is newly created inside the already-untracked
  `scripts/evaluation/` directory.
- The two dedicated schemas and Docker container remain available; no
  unrelated schema was targeted.
