# Phase 5.5 — Skipped-Test and Final Readiness Gap Audit

## Recommendation

**BLOCKED — one material provider-integration gap remains before a final
Knowledge Companion readiness decision.** The offline regression evidence is
strong: the full backend suite passed, the 354-test RAG selector passed, and
the two MySQL migration tests passed. Most skipped tests are unrelated to RAG
or are covered at a lower level.

However, no live model/provider call was made. The skipped local Ollama test
would exercise actual generated output against synthetic eligible evidence;
mocked adapter tests do not establish real provider availability, output
compatibility, or reliability. The grounding validator is also bounded
lexical/pattern-based validation, not general semantic-entailment proof.
Those are outstanding production-relevant limitations, not failures of the
Phase 5.4 suite. This outcome is not production certification.

## Repository state

- Branch: `fix/render-ca-symlink`
- HEAD: `51514c0fc1cd80df515a652e1973dd4c3c1b0488`
- Initial `git status --short`: 17 modified tracked paths, 25 untracked status
  entries, no staged paths. Git collapses the existing untracked
  `scripts/evaluation/` directory to one entry.
- No application behavior or test assertions were changed in this audit.

## Phase 5.4 verification evidence

The full backend log was read from the Copilot session-state files directory.
The full-suite run completed with exit code 0 and logged:

- **780 tests; 0 failures; 0 errors; 11 skipped**
- `FreshMySqlMigrationTest`: **2 passed, 0 skipped**
- `KnowledgeContributionIntegrationTest`: **22 passed, 0 skipped**

The exact previously recorded RAG selector was rerun in Phase 5.4:

- **354 tests; 0 failures; 0 errors; 0 skipped**
- All expected selector tests were discovered.

The complete full-suite Surefire XML set was parsed after that run, but
subsequent focused test invocations replaced most files under
`target/surefire-reports`. The full Maven log remains available outside the
repository and records class totals. The current isolated
`MySqlTlsUrlPostProcessorTest` Surefire XML was also inspected; its two
assumption-skip nodes record the exact filesystem reasons below.

## All 11 skipped tests

| # | Test and Surefire skip reason | Condition / subsystem | RAG relevance and other evidence |
|---|---|---|---|
| 1 | `MySqlTlsUrlPostProcessorTest.unreadablePemHasSpecificDiagnosticWhenPosixPermissionsCanEnforceIt` — Surefire: `Assumption failed: POSIX file permissions are not available on this filesystem` | Environment-dependent filesystem test. It exercises rejecting an unreadable PEM CA file. | Not RAG retrieval or answer correctness. The unreadable-file branch is untested on this Windows filesystem; the other TLS configuration tests passed and the dedicated MySQL connections passed TLS identity verification. |
| 2 | `MySqlTlsUrlPostProcessorTest.pemSecretSymbolicLinkResolvesToValidCaAndKeepsIdentityVerification` — Surefire: `Assumption failed: Symbolic links are unavailable on this filesystem: AccessDeniedException` | Environment-dependent symbolic-link test for PEM CA resolution. | Not RAG retrieval or answer correctness. Symlink-specific resolution remains unverified here; normal PEM and live dedicated-DB TLS paths were exercised. |
| 3 | `InboxAssistantE2ETest.authorizedAlumniMessageIsAnalyzedWithoutPersistingAssistantOutput` — Surefire: `System property [mentorax.ai.inbox-e2e] does not exist` | Opt-in HTTP end-to-end test. Source requires a separately running local `uvicorn inbox_app:app` and its test bearer token. Exercises the 1:1 inbox-assistant endpoint and non-persistence of assistant output. | Separate inbox-assistant feature, not Knowledge Companion retrieval. Six `InboxAssistantServiceTest` tests passed for authorization, disabled mode, malformed responses, and upstream outage; the HTTP-level non-persistence check remains unrun. Private inbox text must not become RAG evidence; this test is not a RAG retrieval test. |
| 4 | `MentorDiscoveryE2ETest.studentRequestUsesLocalRankerThenFallsBackWhenItIsUnavailable` — Surefire: `System property [mentorax.ai.e2e] does not exist` | Opt-in HTTP end-to-end test; requires the local `mentorax-ai` service on loopback. Exercises the mentor-discovery route with the ranker available and then unavailable. | Adjacent fallback subsystem. `MentorDiscoveryServiceTest` (22 tests), `MentorDiscoveryPythonIntegrationTest` (9), and `MentorDiscoveryEvaluationTest` passed. RAG integration tests still assert insufficient status and no evidence sources. The E2E does not test the Knowledge Companion route itself; local ranker availability remains unverified. |
| 5 | `ExperienceClaimProcessingMySqlLifecycleTest.retriesRecoverablePythonFailureAndKeepsSuccessfulExtractionIdempotent` — Surefire: `System property [phase26.processing.mysql] does not exist` | Opt-in MySQL lifecycle test. Exercises retry scheduling, successful extraction, and idempotent persistence against a controlled local analysis responder. | Experience-claim processing, not the `knowledge_contributions` source queried by Knowledge Companion. The unit service and persistence tests passed, but MySQL retry/idempotence behavior remains unverified. |
| 6 | `ExperienceClaimProcessingMySqlLifecycleTest.recoversExpiredLeaseAndRejectsAnOldWorkersProcessingAndFailureWrites` — Surefire: `System property [phase26.processing.mysql] does not exist` | Same opt-in MySQL lifecycle setup; exercises expired lease recovery and stale-worker rejection. | Adjacent experience-evidence pipeline, not RAG retrieval or answer grounding. In-memory/service coverage passed; MySQL lease recovery remains unverified. |
| 7 | `ExperienceClaimProcessingMySqlLifecycleTest.leaseTokenRejectsOldProcessingAndFailureWritesWhenVersionAndAttemptAreReused` — Surefire: `System property [phase26.processing.mysql] does not exist` | Same opt-in MySQL lifecycle setup; exercises lease-token uniqueness when version and attempt values are reused. | Adjacent experience-evidence pipeline. Real MySQL token/transaction behavior remains unverified; no direct Knowledge Companion source path is covered by this test. |
| 8 | `ExperienceClaimProcessingMySqlLifecycleTest.newerEvidenceLeaseCannotBeReusedByAWorkerFromThePreviousVersion` — Surefire: `System property [phase26.processing.mysql] does not exist` | Same opt-in MySQL lifecycle setup; exercises superseded evidence versions and stale workers. | Adjacent experience-claim lifecycle. The test does not exercise published contribution retrieval, consent, or RAG eligibility rechecks. |
| 9 | `ExperienceClaimProcessingMySqlLifecycleTest.exhaustsRetriesWithoutWritingSuccessfulExtraction` — Surefire: `System property [phase26.processing.mysql] does not exist` | Same opt-in MySQL lifecycle setup; exercises exhausted retries and prevention of successful extraction writes. | Adjacent experience-claim lifecycle. Unit/service tests passed; the MySQL failure-state behavior is still unverified. |
| 10 | `ExperienceEvidenceAnalysisStructuredResponseTest.acceptsActualPythonRouteResponseThroughStrictValidator` — Surefire: `System property [phase26.python.response] does not exist` | Opt-in cross-language fixture test. It reads a JSON response file produced by the actual Python route and passes it through the Java validator; it does not itself call Python. | Upstream experience-evidence extraction, separate from consented Knowledge Companion contributions. Eight other tests in this class passed with controlled responses, covering mapping, identity/hash mismatch, malformed fields, sensitive content, and provenance. Actual Python-response compatibility remains unverified. |
| 11 | `OllamaGroundedAnswerProviderLocalTest.generatesLocallyFromSyntheticEligibleEvidence` — Surefire: `System property [mentorax.test.ollama] does not exist` | Opt-in real local-model test. Requires Ollama at `127.0.0.1:11434` with `gemma3:1b`; it uses synthetic eligible evidence. It was not enabled or contacted. | Directly relevant to RAG provider integration: actual model output must include the expected model label and citation. Five `OllamaGroundedAnswerProviderTest` mock-transport tests passed, and common grounding/validation paths passed. They do not establish live model output compatibility, availability, or reliability. |

### Opt-in infrastructure details

`ExperienceClaimProcessingMySqlLifecycleTest` is guarded by
`-Dphase26.processing.mysql=true`. Its source restricts the connection to the
dedicated loopback schema `mentorax_phase26_lifecycle_test` on port 3308 and
requires `PHASE26_PROCESSING_MYSQL_URL`, `_USERNAME`, and `_PASSWORD`, plus the
configured CA truststore settings. The repository migration documentation
describes a separate disposable MySQL service for it. That infrastructure was
not verified in Phase 5.4, and this audit did not enable or provision it.

The Ollama test requires `-Dmentorax.test.ollama=true`, a locally available
Ollama service, and the specified model. No availability probe or provider
request was made, as instructed.

## RAG implications and coverage

- **Consent and source eligibility:** The passing integration and retrieval
  tests exercise approved alumni, published/current versions, both required
  consents, withdrawal/revocation, and source rechecks. The skipped lifecycle
  tests use the separate `experience_claims` pipeline; they do not bypass the
  Knowledge Companion contribution eligibility rules.
- **Grounding and abstention:** The passing validator, sufficiency, service,
  cache, adversarial, and integration tests cover evidence-supported answers,
  keyword-fragment abstentions, invalid citations, conflicts, and invalid
  cache/write paths. This remains bounded lexical/pattern-based checking,
  not general semantic entailment proof.
- **Private 1:1 messages:** The Knowledge Companion retrieval path uses
  eligible contribution sources; private conversation context is not itself
  cited as evidence. Passing tests cover conversation privacy and abstention
  behavior. The skipped inbox-assistant E2E is a distinct feature and does not
  provide or remove coverage of RAG retrieval-source exclusion.
- **Mentor discovery:** The controllers expose separate Knowledge Companion
  and mentor-discovery routes. When evidence is insufficient, mentor
  recommendations may be returned in a separate structured `mentors` field;
  they are not added to the evidence `sources` or passed to the answer
  provider as alumni evidence. Explicit human requests use a separate
  `HUMAN_FALLBACK` response. Existing service and integration tests cover the
  status/source distinction; the skipped mentor-discovery E2E leaves local
  ranker availability unverified, not the RAG grounding decision.
- **Provider integration:** Adapter mocks and common validation tests
  establish defensive handling for modeled responses. No live provider
  reliability or availability testing has been performed. The skipped Ollama
  test leaves model-specific formatting and end-to-end compatibility
  unverified.
- **Deployment:** No production deployment path or production database was
  exercised. The Phase 5 MySQL tests establish isolated migration behavior
  only.

## Phase 5 report consistency

The reports are chronologically reconcilable, but the older
`docs/archive/knowledge-companion/FINAL_KNOWLEDGE_COMPANION_RAG_READINESS_REPORT.md` is not a current test
summary:

- It records an earlier full-suite run of 780 tests with two missing-MySQL
  configuration errors. Phase 5.1 likewise records the infrastructure blocker.
  Those results were accurate for those earlier attempts.
- Phase 5.2 records infrastructure preparation without migration execution;
  Phase 5.3 then records the two migration tests passing independently and as
  a class.
- Phase 5.3 explicitly did not run the full backend suite; Phase 5.4 later
  records 780 tests, zero failures/errors, and 11 skips, including both
  migration methods passing.
- Phase 5.4's **READY** is scoped to its verification criteria and explicitly
  is not production-readiness certification. The earlier RAG report's
  production-readiness **BLOCKED** conclusion remains appropriate, but its
  missing-MySQL explanation is superseded by Phase 5.4.
- Git summaries variously count actual untracked files or the directory-
  collapsed `git status --short` entries; those numbers use different units
  and do not indicate lost work.

No earlier report was rewritten. The older “Final” report should be marked
historical or reconciled in a separately authorized documentation update
before it is used as the current readiness summary.

## Remaining evidence before a final readiness decision

1. Select the intended production provider and, if authorized, verify it in a
   controlled synthetic-data environment. Confirm answer formatting, citation
   behavior, timeout/unavailability handling, and safe fallback behavior.
   Do not use real student/alumni data.
2. Obtain an independent review of the lexical/pattern-based grounding
   boundary and decide whether its limits are acceptable for the intended
   deployment. Passing tests do not prove general semantic entailment.
3. Review the current readiness summary after the owner reconciles its
   superseded MySQL blocker with Phase 5.4 evidence.
4. Keep production deployment and production-database behavior explicitly
   unverified until separately assessed.

## Final recommendation

**BLOCKED.** The skipped tests do not undermine the verified offline RAG
regressions, but the live provider integration/reliability gap is material to
a final operational readiness decision. Preserve these limits:

- Grounding validation is bounded lexical/pattern-based validation, not
  general semantic entailment proof.
- No live provider reliability or availability testing has been performed.
- Production deployment behavior is not certified.
- Private 1:1 chat content must remain excluded from RAG evidence and
  retrieval.
- Consent-aware alumni-authored knowledge contributions remain the permitted
  evidence source.
- Insufficient evidence must remain an abstention; any mentor-discovery
  recommendations remain a separate structured path, never evidence for a
  Knowledge Companion answer.

This recommendation is an audit finding, not production certification.

## Audit safety

- No application code or test assertions were modified.
- No skipped test was enabled.
- No live LLM/Ollama or external provider was contacted.
- No MySQL schema was modified or cleaned during this audit.
- No secret values were printed.
- No file was staged, committed, pushed, or deployed.
