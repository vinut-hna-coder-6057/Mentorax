# Dataset V2 local-test provisioning design

## Scope

This workflow is for the 50 synthetic alumni records in the local source file
`%USERPROFILE%\Downloads\accounts_test_only.json`. It does not read or reuse either
password field in that file. Contributions are a separate dataset and are not created,
imported, consented, or published by this workflow.

The backend pins a SHA-256 fingerprint over the sorted source records' synthetic ID,
name, email, role, synthetic flag, company, job role, and bio. The expected fingerprint
is `cbf96aa9649c823c7c11db2c5512f47420ec50199cf5dbb97a5bf0d62832afdd`. A changed
source is rejected until a reviewer deliberately verifies and updates the pin in both
the local profile and `LocalTestDatabaseGuard`.

## Lifecycle

Normal `POST /signup` remains unchanged: it hashes the submitted password, creates the
user and alumni profile transactionally, leaves alumni pending, and generates/enqueues
email verification OTP when verification is required. Normal administrator approval
continues through `AuthService.approveUser`.

The separate local-test operation calls the shared transactional account/profile
creation logic through `createSyntheticAlumniForLocalTest`. For the exact pinned
Dataset V2 rows only, it stores a BCrypt password hash, marks email verification true,
and marks the alumni and alumni profile approved. It does not call OTP generation or
email outbox services. `approvedBy` remains unset to distinguish local test approval
from a real administrator action. The local operation is unavailable outside the
`local-test` Spring profile.

Provisioned alumni can log in and create contributions. Publishing a contribution
still requires both student-visibility and AI-retrieval consent through the existing
contribution service; this workflow never publishes contributions. Knowledge
Companion retrieval also requires a separate approved student caller and published,
fresh contributions with both consents. Account provisioning alone does not create
those prerequisites.

## Isolation and authorization

The backend rejects startup or provisioning unless the effective datasource URL is
the pinned `127.0.0.1:3309/mentorax_test` URL with `sslMode=VERIFY_IDENTITY`, the
dedicated test username is active, the server binds only to `127.0.0.1`, Flyway is
enabled without location overrides, the email outbox dispatcher is disabled, and
email verification remains required for ordinary signup. The live preflight also
checks the JDBC metadata URL/catalog, a nonempty MySQL TLS cipher, Flyway v27, and no
pending migrations.

The write route is registered only under `local-test`, is restricted to loopback,
requires a separate cryptographically random provisioning token in an HTTP header,
and compares that token in constant time. It accepts only the pinned 50 ALUMNI records
with `example.com` addresses. Existing unexpected users, identity mismatches, duplicate
emails, or incomplete verification/approval state stop the operation. Existing
accounts are skipped and never reset or deleted.

After the pinned identity fingerprint and database preflight are accepted, each
successfully provisioned or verified existing account is associated server-side
with its synthetic ID, normalized email, and database user ID in
`dataset_v2_registered_owner`. This is the authoritative Dataset V2 owner set
used by the read-only reconciliation endpoint. Reconciliation requires all 50
registered owners and rejects arbitrary approved alumni, partial batches, and
mixed sets. The registry is keyed by the server-pinned dataset fingerprint; a
client-supplied batch name is not trusted.

The service processes accounts sequentially, with one database transaction per
account. It stops on the first failure. A retry re-runs the read-only preflight and
skips accounts already created in the expected state. The CLI retries a transport or
server failure at most once; it does not retry an account-level failure automatically.

## Credentials and commands

The default `scripts/register_dataset_v2_alumni.py` mode remains dry-run. A dry-run
does not generate passwords or issue provisioning requests. Actual execution requires
both `--execute` and `--confirm-local-test-provisioning`, the existing read-only
database preflight, and the separate provisioning token created by
`scripts/start_mentorax_local_test.ps1`.

Only after a separate explicit decision to provision, the CLI generates a fresh
43-character URL-safe random password for each missing account and stores the mapping
in `local_test_data/dataset_v2_test_credentials.json`. The directory is ignored by Git;
the CLI restricts directory and file ACLs to the current user and SYSTEM on Windows or
owner-only permissions on POSIX. The file is created before any provisioning request
so an interrupted run can safely resume without changing a password. Passwords are
never printed, included in API responses, or sent to an email provider.

The intended command for a later, separately authorized execution is:

```powershell
python scripts/register_dataset_v2_alumni.py `
  --dataset "$env:USERPROFILE\Downloads\accounts_test_only.json" `
  --api-url http://127.0.0.1:18080 `
  --execute --confirm-local-test-provisioning
```

This command was not run while implementing the workflow. No alumni accounts,
passwords, or contributions were created in this change.
