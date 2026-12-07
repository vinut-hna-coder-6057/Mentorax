# Phase 5.2 - Isolated Local MySQL Setup Report

Updated: 2026-12-06

## Final conclusion

**READY.** A disposable, loopback-only MySQL 8.0.46 container now exposes two
empty, distinct migration-test schemas on host port 3307. Separate test
accounts, TLS verification, and the required environment variables are
configured. Both database connections passed with MySQL TLS identity
verification.

No `FreshMySqlMigrationTest` migration test was executed in this phase.
Phase 5.3 may run the migration tests against these two schemas.

## Initial Git state

- Branch: `fix/render-ca-symlink`
- HEAD: `51514c0fc1cd80df515a652e1973dd4c3c1b0488`
- Staged paths: none
- Modified tracked paths: 17
- Untracked files: 56
- Existing worktree changes, including the prior RAG and Phase 5 reports,
  were preserved.

## Docker and container review

- Docker Engine: available.
- Docker Compose: v5.1.4.
- Docker client: 29.5.3.
- Server engine: 29.5.3.
- Existing task container: `mentorax-mysql-migration-test`.
- Image: `mysql:8.0.46`.
- Host exposure: `127.0.0.1:3307 -> 3306`.
- Container network: Docker `bridge`.
- Storage: one private Docker volume at `/var/lib/mysql`.
- Container status: running.
- Existing container health entry: none configured.
- TCP reachability: confirmed.

The existing Compose setup for `mentorax-dataset-v2-test-mysql` is for a
different `mentorax_test` schema on port 3309 and was not used. No Compose
down, volume prune, existing container deletion, or unrelated container change
was performed.

## Compose review

The repository compose file uses:

- MySQL image `mysql:8.0.46`.
- Container name `mentorax-dataset-v2-test-mysql`.
- Host port `127.0.0.1:3309`.
- A dedicated persistent data volume.
- A dedicated TLS certificate volume.
- A dedicated CA-private-key volume.
- `require_secure_transport=ON`.
- A health check for MySQL admin ping.
- Initialization of `mentorax_test` through the compose `MYSQL_DATABASE`
  setting.

That setup does not provide the two exact migration-test schemas and is not
the infrastructure used here. The dedicated pre-existing task container on
port 3307 was instead reset to the exact migration-test schema names.

## TLS and truststore

The migration container previously had generated TLS files but no subject
alternative name and secure transport was disabled. It was reconfigured with:

- Test-only CA: `Mentorax-Local-Test-CA`
- Server certificate subject: `localhost`
- SAN: `DNS:localhost` and `IP:127.0.0.1`
- Server certificate chain: verified against the test CA.
- Persistent `require_secure_transport=ON`.
- Java truststore: PKCS12 outside the repository.

No production private key or credential was copied. The public CA is retained
outside the repository for this local test session. The truststore fingerprint
was verified by `keytool`.

## Database setup

The following exact schemas were recreated inside the task-owned container:

- `mentorax_migration_test`
- `mentorax_recovery_test`

Only those two exact databases were recreated. Both started with zero tables.
Separate least-privilege accounts were created:

- `mentorax_migration_test_user`
- `mentorax_recovery_test_user`

Each account has privileges limited to its corresponding schema. The
previous task-specific `mentorax_migration_test_runner` account was removed.

## Environment variables

The following user-environment variables are configured:

- `MENTORAX_MYSQL_MIGRATION_TEST_URL`
- `MENTORAX_MYSQL_MIGRATION_TEST_USERNAME`
- `MENTORAX_MYSQL_MIGRATION_TEST_PASSWORD`
- `MENTORAX_MYSQL_RECOVERY_TEST_URL`
- `MENTORAX_MYSQL_RECOVERY_TEST_USERNAME`
- `MENTORAX_MYSQL_RECOVERY_TEST_PASSWORD`
- `DB_CA_TRUSTSTORE_PATH`
- `DB_CA_TRUSTSTORE_PASSWORD`
- `DB_CA_TRUSTSTORE_TYPE`

Passwords and connection strings containing credentials were not printed.

The migration environment uses:

- Host: loopback `127.0.0.1`
- Port: `3307`
- Database names: exact fixed schema names
- TLS: `sslMode=VERIFY_IDENTITY`
- Truststore type: `PKCS12`

## Connection verification

Direct MySQL/TLS checks passed:

- Migration account selected `mentorax_migration_test` and returned `SELECT 1`
  over TLS on port 3307.
- Recovery account selected `mentorax_recovery_test` and returned `SELECT 1`
  over TLS on port 3307.
- Server certificate SAN verification covered `localhost` and `127.0.0.1`.
- Server certificate chain verification succeeded against the test CA.
- PKCS12 truststore list verification succeeded.

MySQL reports version `8.0.46`. Secure transport is enabled and the server
bind address is all interfaces inside the container, while Docker publishes
only `127.0.0.1:3307` on the host.

## Configuration test

The infrastructure configuration test was run without migration execution:

`.\mvnw.cmd -o -Dtest=FreshMySqlMigrationTestConfigurationTest test`

Result: **7 tests, 0 failures, 0 errors, 0 skipped; BUILD SUCCESS**.

## Not executed

The following migration executions were intentionally not run:

- `FreshMySqlMigrationTest.freshMySqlSchemaMigratesAndPassesHibernateValidation`
- `FreshMySqlMigrationTest.knownFailedLegacyV2AfterNormalizedV1IsRepairedAndMigrated`
- Complete `FreshMySqlMigrationTest` class

This phase stops before migration execution as requested.

## Git and safety checks

- Branch and HEAD remain unchanged:
  `fix/render-ca-symlink`,
  `51514c0fc1cd80df515a652e1973dd4c3c1b0488`.
- No application or RAG source file was modified during this phase.
- No existing dirty file was overwritten or reverted.
- `git diff --check` remains clean for tracked work.
- No path was staged.
- No commit, push, deployment, production database access, or Aiven/Render
  access occurred.
- Only the dedicated task-owned MySQL container and its exact test schemas,
  accounts, and TLS files were changed.
- No credentials were printed or committed.

## Remaining transition to Phase 5.3

Phase 5.3 may now:

1. Run the fresh-migration test independently.
2. Run the recovery test independently.
3. Run the complete `FreshMySqlMigrationTest` class.
4. Recreate the two schemas before the final complete backend suite if the
   migration tests leave schema state behind.
