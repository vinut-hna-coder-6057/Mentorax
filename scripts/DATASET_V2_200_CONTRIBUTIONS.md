# Dataset V2: 200 synthetic contribution scenarios

## Scope

This revision keeps the existing 50 pinned synthetic alumni account identities unchanged and expands the contribution corpus to exactly 200 records: four distinct contributions per account.

The contribution scenarios include both service-based and product-based company labels:
- 100 service-company scenarios
- 100 product-company scenarios

Company names are scenario tags only. They do not assert that an account holder worked for, interviewed with, received an offer from, or was mentored by the named company. The records are fictional evaluation/import fixtures, not alumni testimonials or verified career histories.

## Source contract

The external `contributions.json` source uses the existing KnowledgeContributionRequest DTO fields only. It includes:
- 50 `INTERVIEW_EXPERIENCE`
- 50 `PREPARATION_STRATEGY`
- 50 `PROJECT_EXPERIENCE`
- 17 `CAREER_JOURNEY`
- 17 `PROFESSIONAL_ADVICE`
- 16 `MENTORSHIP_GUIDANCE`

Every contribution has a unique source ID and maps to one of the existing 50 synthetic account IDs. The company and role fields describe a fictional scenario, not the alumni profile's employment history.

The current source fingerprint is:

`0031555540d08c043673d34940f2780fa56ea3c26e80917687eb401198063385`

The account identity fingerprint remains unchanged:

`cbf96aa9649c823c7c11db2c5512f47420ec50199cf5dbb97a5bf0d62832afdd`

A separate curator manifest records the service/product scenario labels and distribution. It is not an API payload and must not be imported.

## Importer behavior

`import_dataset_v2_contributions.py` now distinguishes:
- `EXPECTED_ACCOUNT_COUNT = 50`
- `EXPECTED_CONTRIBUTION_COUNT = 200`
- `CONTRIBUTIONS_PER_ACCOUNT = 4`

It authenticates and snapshots each owner once, but processes each contribution separately. Import-state mappings remain keyed by unique source contribution ID; repeated alumni IDs are expected. Before the first POST, every existing owner contribution must map uniquely to one of the four expected source records and remain an unpublished version-1 draft with both consent flags false. Unknown, duplicate, published, withdrawn, or otherwise unsafe owner records stop the batch.

The existing loopback-only target, local-test datasource preflight, isolated private state/credential storage, single-process lock, no-automatic-retry rule for ambiguous POSTs, and draft-only lifecycle checks remain required.

## Reconciliation behavior

The read-only reconciler resolves each of the 50 unique owner identities once, then compares all 200 source contributions against the owner's paginated contribution snapshot. It reports per-owner expected/observed counts and per-source contribution matches. Unknown rows, duplicate matches, missing expected records, pagination inconsistency, or source mismatch are not treated as successful reconciliation.

Reconciliation remains GET-only and informational. It does not authorize or perform imports.

## Synthetic-data safety

- Keep every record marked synthetic in source and explicitly labeled synthetic in its title/narrative.
- Never grant student-visibility or AI-retrieval consent to synthetic records.
- Never publish synthetic records or mix them into a production retrieval corpus.
- Do not alter the 50 existing account identities, profile company fields, or employment histories to fit the scenario company labels.
- Do not represent scenario tags as real company hiring rubrics or actual interview experiences.
- Company-sector classification and external resource legitimacy/reachability require independent curator review.

## Validation status

The generated external source passed structural checks for count, owner distribution, unique source IDs, DTO text/entry limits, and HTTPS URL rules. This is not a live database preflight, an API import, or evidence that the 50 accounts are currently registered and eligible.

Run the importer's offline dry-run only after placing the exact approved source files in the documented Downloads location. Actual import remains a separate local-test operation requiring its explicit confirmation flags and all existing preflight safeguards.
