# Dataset V2 local contribution importer

`import_dataset_v2_contributions.py` is an offline dry-run by default. It reads
`contributions.json` and `accounts_test_only.json` from the current user's
Downloads folder, validates both pinned fingerprints, and reports the 200 source
contributions mapped four each to the 50 pinned alumni identities without contacting the backend. It does not read the importer
credentials or either preflight token in dry-run mode, and it does not create
the private directory or import state.

```powershell
python .\scripts\import_dataset_v2_contributions.py --dry-run
```

## Read-only Dataset V2 contribution reconciliation

`reconcile_dataset_v2_contributions.py` checks the pinned 200-record contribution
source against each registered Dataset V2 alumni owner's existing contributions through the
local backend API. It validates the source fingerprints and mapping first,
accepts only `http://127.0.0.1:18080`, verifies the connected peer, uses a
15-second timeout, makes no retries, and issues only these GET requests:

```text
GET /users/email/{owner-email}
GET /api/admin/knowledge/reconciliation?ownerIds={registered-owner-ids}&size=50[&cursor={cursor}]
```

The contribution endpoint is available only with the `local-test` Spring profile
and requires a normally authenticated administrator JWT. The provisioning
operation records the pinned synthetic ID, normalized source email, and resolved
user ID in `dataset_v2_registered_owner` after account preflight and per-account
verification. Reconciliation is accepted only when owner IDs exactly equal the
complete 50-owner set stored for the server-pinned Dataset V2 fingerprint and
every mapped account remains approved and verified. Arbitrary, partial, or mixed
owner sets are rejected; a caller-supplied batch label is not authorization. If
accounts predate the registry, rerun guarded provisioning to associate existing
compliant accounts; they are skipped and passwords are not reset.

The only approved source directory is `C:\Users\vinut\Downloads`, and the
filenames must be exactly `contributions.json` and `accounts_test_only.json`.
Both paths must be absolute regular files directly in that directory. The
utility rejects symlinks, Windows reparse points, hard links, paths under
`local_test_data`, relative or ambiguous paths, and any other directory. It
does not search for alternate copies if either file is missing or fails a
filesystem check.

To validate those two source files without requesting JWTs or contacting the
backend, run the dedicated validation-only mode from the repository root:

```powershell
& 'C:\Users\vinut\AppData\Local\Python\bin\python.exe' `
  .\scripts\reconcile_dataset_v2_contributions.py `
  --dataset 'C:\Users\vinut\Downloads\contributions.json' `
  --accounts-dataset 'C:\Users\vinut\Downloads\accounts_test_only.json' `
  --validate-only
```

This mode uses the same secure path checks, pinned fingerprints, and 200-contribution / 50-owner
mapping validation (exactly four contributions per owner) as reconciliation. It exits immediately with a sanitized
count and fingerprint-status summary. Its output confirms zero JWT prompts,
HTTP requests, database writes, and import operations. It does not validate or
use `--api-url`. A failed validation returns a nonzero exit code without
printing source values.

Redirects are not followed. The script never uses the database, importer state,
registration flow, or any mutating API. It writes a sanitized JSON summary to
stdout only. It omits emails, titles, narratives, entry contents, bearer tokens,
and response bodies. Equal normalized payloads are labelled `CONTENT_MATCH`;
they do not prove that Dataset V2 created the contribution. The reconciliation
API provides stable keyset ordering, an exact total, and a revision-bound
snapshot cursor. The utility validates totals, cursor progress, ordering,
duplicate IDs, and a stable revision before reporting completeness. Failures or
inconsistent pages are `INCOMPLETE`, never evidence of absence. No result
authorizes or performs an import.

The tool does not read account password fields: its account-source parser selects
only the pinned identity and profile fields and lexically skips other values.
It prompts once for an already-issued local-test administrator JWT using
explicit terminal echo control, with no visible-input fallback. The token stays
in memory and is never persisted or reported. If terminal echo cannot be
disabled or restored, the run aborts before requests. Do not paste tokens into
command arguments, files, shell history, or reports.

Run from the repository root in an interactive PowerShell terminal only when
you have authorized a live, read-only local API check. This command was not run
as part of implementation or tests:

```powershell
& 'C:\Users\vinut\AppData\Local\Python\bin\python.exe' `
  .\scripts\reconcile_dataset_v2_contributions.py `
  --dataset 'C:\Users\vinut\Downloads\contributions.json' `
  --accounts-dataset 'C:\Users\vinut\Downloads\accounts_test_only.json'
```

Tests use synthetic in-memory responses and temporary files; they do not contact
the backend. Reconciliation is not an import-readiness decision and does not
alter the importer state file.

## 200-contribution source and company scenario labels

The current importer source contract is exactly 200 synthetic contribution records across the existing 50 synthetic alumni identities (four contributions per owner). See `DATASET_V2_200_CONTRIBUTIONS.md` for the category mix, source fingerprint, and safety rules. The corpus contains both service-based and product-based company scenario labels. Those labels are fictional test tags only; they do not change or verify any account profile employment history.

The source and its separate curator manifest are distributed as external files and must be placed at the exact approved Downloads paths named above. Do not commit the synthetic corpus to production resources or use it to publish alumni knowledge. The manifest is never an API request payload.

## Isolated importer storage

The previous design repaired `local_test_data` itself. That directory also
contains backend and MySQL environment files, registration/preflight tokens,
and TLS material. Directory ACEs with inheritance could therefore affect
unrelated children. The importer no longer repairs or changes ownership of the
shared directory or any of its children.

Importer-only files belong in:

```text
local_test_data\dataset_v2_import_private\
  dataset_v2_test_credentials.json
  mentorax-preflight-token.txt
  dataset_v2_contribution_import_state.json
  .dataset_v2_contribution_import.lock
```

The only persistent files accepted by directory preparation are those four
names. The lock file contains one nonsecret byte and remains in place after
every run. State and secret write temporaries use their corresponding `.tmp` names;
atomic-write probes use
`.dataset_v2_contribution_import_state.json.probe-<32 lowercase hex digits>`
and the same name with `.tmp`. A stale temporary, unknown file, directory,
reparse point, or multi-link file blocks preparation for manual review. The
import lock uses a nonblocking OS-managed byte-range lock (`msvcrt` on Windows,
`flock` on POSIX). It is acquired before state preparation, credentials, API
preflight, owner reconciliation, or any contribution POST, and held through all
state updates. A competing process stops before API calls or import-state
changes. The operating system releases the lock when its process exits or
crashes; the lock file is deliberately never deleted or declared stale by age.

On Windows, the private directory and each file must have a protected,
canonical DACL with exactly two explicit Allow ACEs: Full Control for the
current process-token SID and SYSTEM. The private directory owner must be the
current process-token SID. Directory ACEs do not inherit. File owners may be
the current SID or SYSTEM. Deny, inherited, broad, additional, or noncanonical
rules fail closed. SID identity comes from `WindowsIdentity.GetCurrent()`, not
environment variables. On POSIX systems, the directory and files must be owned
by the current user or root and use owner-only `0700`/`0600` modes.

The ACL helper accepts only the normalized path to the exact importer-private
directory or explicitly allowlisted importer files below it. It does not
recurse and never receives the shared `local_test_data` directory as a target.
No real ACL or owner change was performed while implementing this design; real
Windows behavior remains to be verified in a separately authorized setup.

## Explicit importer-secret relocation

`migrate_dataset_v2_import_secrets.py` is a separate copy-only utility. Its default mode is a metadata-only dry run. It checks the two exact legacy source paths, the exact private destination path and filename allowlist, and reports which names would be copied. It does not open secret contents, initialize the private directory, or modify ACLs:

```powershell
Set-Location C:\Users\vinut\Mentorax
& 'C:\Users\vinut\AppData\Local\Python\bin\python.exe' `
  .\scripts\migrate_dataset_v2_import_secrets.py --dry-run
```

The only source/destination pairs are:

```text
local_test_data\dataset_v2_test_credentials.json
  -> local_test_data\dataset_v2_import_private\dataset_v2_test_credentials.json
local_test_data\mentorax-preflight-token.txt
  -> local_test_data\dataset_v2_import_private\mentorax-preflight-token.txt
```

Actual relocation is a separately authorized setup action. It requires both `--migrate` and `--confirm-migration`, an interactive terminal, and typing the exact confirmation phrase shown by the program. Before copying any bytes, the utility checks every selected source as a nonempty regular, non-reparse, single-link file within its size limit; verifies its file ACL/permissions; validates the exact private directory and destination names; initializes and verifies the existing restricted private-storage ACL policy; verifies the directory owner and existing allowlisted file ACLs; and refuses any existing destination or staging file. It does not modify source ACLs or the shared `local_test_data` ACL.

```powershell
& 'C:\Users\vinut\AppData\Local\Python\bin\python.exe' `
  .\scripts\migrate_dataset_v2_import_secrets.py --migrate --confirm-migration
```

The program stages each file in an exclusively created, allowlisted `.tmp` inside the verified private directory, applies and verifies the private-file ACL before opening the source, streams the copy, compares SHA-256 digests without displaying them, validates the token format in memory, and publishes each destination atomically without replacing an existing name. It reports filenames and step status only. The sources are retained in all cases.

Afterward, verify private directory and destination ACLs without displaying file contents:

```powershell
& 'C:\Users\vinut\AppData\Local\Python\bin\python.exe' -c "import sys; from pathlib import Path; sys.path.insert(0, 'scripts'); import register_dataset_v2_alumni as h; r=Path.cwd(); h.verify_import_private_directory(r); [h.verify_private_import_file(r/'local_test_data'/'dataset_v2_import_private'/n, r) for n in ('dataset_v2_test_credentials.json','mentorax-preflight-token.txt')]; print('Importer-private ACLs verified')"
```

If a batch stops partway through, the source files remain. Successful destinations are never overwritten or removed. Review the reported completed filenames and use `--dry-run --only credentials` or `--dry-run --only preflight-token` to inspect a single remaining item. If one destination already exists, do not delete or replace it; verify it through an independently approved process. Then retry only the remaining item with `--only <name> --migrate --confirm-migration`. An existing staging `.tmp` is a manual-review stop condition and is never automatically removed.

**The legacy source credential and preflight-token files remain in place after this copy.** Review and remove those source files manually only in a later, separately authorized operation. The utility never deletes, overwrites, regenerates, or changes ACLs on sources. It does not touch registration or provisioning credentials/tokens, environment files, TLS certificates, or private keys. The registration/provisioning flow continues using its separate existing paths, and the contribution importer has no legacy-secret fallback.
## Execution safeguards and recovery

Execution requires both flags and accepts only
`http://127.0.0.1:18080`. It verifies the connected API peer, the isolated
directory and state, both secret-file ACLs before reading either secret, and an
atomic state write/readback probe before the first HTTP request. It then
requires the authenticated local-test datasource preflight (loopback MySQL,
`mentorax_test`, TLS identity verification, Flyway version 27 with no pending
migrations, and reconciliation of all 50 expected accounts).

Every contribution is created through its alumni owner's normal login and
authenticated API. All existing state and owner listings are reconciled
before the first contribution POST. Requests are sequential. An ambiguous POST
is reconciled through a read-only owner listing and is never automatically
retried. A verified contribution whose state mapping cannot be persisted stops
the batch and requires read-only owner reconciliation before resume.

Each of the 200 created contribution records must verify as version 1 `DRAFT`, unpublished, with student
visibility and AI retrieval consent both false. The importer does not call
publish, consent, retrieval, embedding, or indexing endpoints.

```powershell
python .\scripts\import_dataset_v2_contributions.py `
  --execute `
  --confirm-local-test-contribution-import
```

Do not execute until a separate authorization covers secret setup, real ACL
preparation, the isolated local database preflight, and the contribution
import. This documentation is not evidence that those steps have occurred.
