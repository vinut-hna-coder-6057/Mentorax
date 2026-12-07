# Phase 3 CI Fixture Reproducibility Report

## Result

The two Phase 3 evaluation tests now load their candidate corpus from a
repository-local test classpath fixture by default. An explicitly supplied
`phase3.candidate.path` remains supported and takes precedence. The tests no
longer depend on `user.home`, a Downloads directory, or the candidate file being
present on a developer machine.

## Root cause

Both `Phase3KnowledgeRagEvaluationTest` and
`Phase3_1KnowledgeRagEvaluationTest` defaulted to
`${user.home}/Downloads/contributions_v2_candidate.json`. That file was
available on the developer workstation but is not part of a fresh GitHub
Actions checkout, causing the tests to fail with “Synthetic candidate file is
required.”

## Original dataset validation

The original local file was inspected without printing its contents or being
modified. Its verified SHA-256 was
`C4E06A3D83985076A37FE2CAE04ED663D4CA5CC028F390E149BEAD890158CEB2`.

| Check | Result |
|---|---|
| Top-level `synthetic` flag | `true` |
| Contribution count | 200 |
| Every contribution has `is_synthetic=true` | Yes |
| Every `student_visibility_consent` flag is false | Yes |
| Every `ai_retrieval_consent` flag is false | Yes |
| Synthetic contribution IDs are unique | Yes |
| Evaluation v2 cases / expected IDs | 88 cases / 92 distinct IDs; all IDs present |
| Evaluation v2.1 cases / expected IDs | 88 cases / 92 distinct IDs; all IDs present |
| Email, phone, and credential-pattern scan | 0 matches for each |

The fixture schema contains synthetic identifiers and contribution/request
fields; it has no personal-name, email, or phone fields. The scan is a
pattern-based validation, not a guarantee against every possible form of
personal information.

## Changes

- Added
  `alumni-connect/src/test/resources/knowledge/contributions_v2_candidate.synthetic.json`
  as the test-only copy of the validated synthetic dataset. The copied file's
  SHA-256 matches the original.
- Added
  `alumni-connect/src/test/java/com/alumni/alumni_connect/service/Phase3CandidateDataset.java`.
  It reads an explicitly configured path first; otherwise it reads the fixture
  from the test classpath. A missing or invalid explicit path and a missing
  classpath fixture produce clear I/O errors instead of a developer-home
  fallback.
- Updated both Phase 3 evaluation tests to use the shared loader.
- No production RAG, retrieval, ranking, answer-generation, attribution,
  validation, or evaluation metric logic was changed.

## CI configuration

`.github/workflows/ci.yml` already checks out the whole repository and runs
Maven with `alumni-connect` as the backend working directory. Maven includes
`src/test/resources` on the test classpath, so the repository-local fixture is
available in CI without a workflow change, external download, or secret.

## Test results

Commands were run from `alumni-connect`.

| Run | Result |
|---|---|
| `mvnw.cmd -Dtest=Phase3KnowledgeRagEvaluationTest test` | 1 run, 0 failures, 0 errors, 0 skipped; 200 contributions and 88 cases |
| `mvnw.cmd -Dtest=Phase3_1KnowledgeRagEvaluationTest test` | 1 run, 0 failures, 0 errors, 0 skipped; 200 contributions and 88 cases |
| Both Phase 3 tests with `-Dphase3.candidate.path=<original local dataset>` | 2 run, 0 failures, 0 errors, 0 skipped; confirms the explicit-path override |
| Full `mvnw.cmd test` backend suite | 875 run, 0 failures, 0 errors, 11 skipped; build succeeded |
| `git diff --check` | Passed |

The evaluation assertions and reported metrics were not altered:

- v2: 72 answerable and 16 unanswerable cases; unanswerable abstention rate
  1.0, grounded-answer rate 1.0, and citation-reference rate 1.0.
- v2.1: 72 answerable and 16 unanswerable cases; unanswerable abstention rate
  1.0, grounded-answer rate 1.0, and citation-reference rate 1.0.

The full-suite report listed 11 skipped tests: 2 in
`MySqlTlsUrlPostProcessorTest`, 1 each in `InboxAssistantE2ETest` and
`MentorDiscoveryE2ETest`, 5 in
`ExperienceClaimProcessingMySqlLifecycleTest`, 1 in
`ExperienceEvidenceAnalysisStructuredResponseTest`, and 1 in
`OllamaGroundedAnswerProviderLocalTest`.

## Evaluation diagnostic limitations

The evaluation tests pass, but their existing diagnostic output is not an
assertion that every retrieval expectation passed. The v2 evaluation reported
6 expected-evidence misses and 16 unanswerable cases with retrieved sources.
The v2.1 evaluation reported 16 unanswerable cases with retrieved sources.
Both reported zero answer-grounding failures, and the final answer abstention
rate for the 16 unanswerable cases was 1.0. These diagnostics are documented
without changing evaluation expectations or RAG behavior.

## Preservation audit

The worktree was clean before this task. No files were staged, committed,
pushed, or deployed. The only intended changes are the two test updates, the
shared test loader, the test fixture, and this report. CI configuration and
production source files were not modified.
