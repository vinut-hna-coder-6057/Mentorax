# Final Knowledge Companion RAG Readiness Report

Updated: 2026-12-06 (reconciled through Phase 5.8)

## Executive decision

**BLOCKED — production readiness is not established.** The latest full
offline backend suite passed in Phase 5.4: 780 tests, zero failures, zero
errors, and 11 skipped. Both isolated MySQL migration tests passed. The
focused RAG selector passed all 354 tests, including all 22
`KnowledgeContributionIntegrationTest` tests.

Phase 5.6's opt-in Java/Ollama test reached the local service but timed out
after 30.711 seconds. Phase 5.7 then made one synthetic, direct loopback
inference that returned HTTP 200 in 1.39 seconds after the model was loaded.
After approval in Phase 5.8, the provider prompt and opt-in test were
corrected: citations are now supplied as runtime-derived allowed tokens, and
the test uses a test-only 90-second read timeout and checks the provider
contract. The live test no longer times out, but `gemma3:1b` still produced
a claim rejected by the unchanged exact-substring validator. Five mocked
provider tests and the 94-test grounding/sufficiency/service regression
selector passed; no successful live Java-provider answer was accepted.

The existing service-level failure path is bounded: an Ollama runtime
failure is caught, a deterministic answer from the same eligible evidence is
validated, and insufficient or invalid fallback evidence yields an
abstention. The default `auto` selection does not choose Ollama; it chooses
configured Groq or deterministic, while Ollama is selected explicitly.
Nevertheless, no production availability or concurrency certification has
been performed. Grounding remains lexical/pattern-based rather than general
semantic entailment, local cold-start behavior remains a concern, and
production deployment behavior is unverified. The Phase 5.4 test result is
not production certification. The earlier full-suite attempt with missing
MySQL configuration is historical and superseded by Phase 5.4.

The two previously described “keyword-fragment” failures were not defects
requiring less conservative answers. Both requests lack a supported,
evidence-backed fact request; abstaining agrees with the Phase 4.10 contract.
The saved Surefire report also exposed an outdated conversation-message index,
not a wrong RAG answer.

## Worktree preservation

Initial capture for this continuation:

- Branch: `fix/render-ca-symlink`
- HEAD: `51514c0fc1cd80df515a652e1973dd4c3c1b0488`
- 16 modified tracked paths and 55 untracked files; no staged paths.
- Existing modified and untracked paths, including the prior readiness report,
were preserved. No reset, clean, staging, commit, push, or deployment was
performed.

## Diagnosis of the two reported integration cases

### `authenticationRoleConsentVersionAndRevocationAreEnforced`

- **Question:** `bounded example project Java`
- **Eligible source:** category `PROJECT_EXPERIENCE`, title `First draft`,
  narrative `Built a bounded example project.`, structured entry
  `TECHNOLOGY: Java`.
- **Retrieved excerpt:** `Built a bounded example project. Relevant
  structured details: TECHNOLOGY: Java.`
- **Previously expected:** a grounded answer citing the contribution.
- **Actual and current expected:** `INSUFFICIENT_EVIDENCE`, no cited sources.
- **Retrieval and sufficiency:** The integration test confirms the published,
  consented contribution is returned by the retrieval endpoint. The answer
  validator recognizes a project-summary requirement from the `project` term,
  but extracts `project Java` as the requested project reference; neither the
  title nor evidence identifies a project by that name. Evidence therefore
  does not support the request and final answer generation is not entered.
- **Phase 4.10 contract:** Abstention is correct. The fragment does not ask a
  scoped fact question, and the source does not establish a project named
  “Java”. A positive control asks `Is Java part of the bounded example
  project?`; that explicit project fact is answered with
  `ALUMNI_REPORTED_EVIDENCE` and a source.

### `freshnessReminderIsClaimedOnceAndRoadmapsHideRevokedSources`

- **Question:** `backend internship Java preparation`
- **Eligible source:** category `PROJECT_EXPERIENCE`, title
  `Backend internship Java`, narrative `Built a bounded example project.`,
  structured entry `TECHNOLOGY: Java`.
- **Previously expected:** an answer citing the contribution.
- **Actual and current expected:** `INSUFFICIENT_EVIDENCE`, no cited sources.
- **Retrieval and sufficiency:** The search terms can retrieve the source by
  title and technology, but the source contains no internship interview
  preparation advice. This fragment does not match a supported preparation
  question or another recognized fact request. Evidence sufficiency returns
  insufficient before provider/fallback generation. The insufficient response
  has no sources; the separate mentor-discovery fallback may provide mentor
  suggestions, not alumni evidence or citations.
- **Phase 4.10 contract:** Abstention is correct. A positive control in the
  same conversation asks `Is Java part of the bounded example project?` and
  gets a grounded response. After withdrawal, that grounded response is
  correctly redacted as `SOURCE_REVOKED`.

### Surefire artifact reconciliation

The previous report described two failing keyword-fragment assertions. The
Surefire XML present before this continuation did **not** show the first
method failing; it showed one failure in
`freshnessReminderIsClaimedOnceAndRoadmapsHideRevokedSources`: the stale
assertion expected `$[1].evidenceStatus == SOURCE_REVOKED`, but `$[1]` is the
assistant response to the first, insufficient query. Adding the explicit
positive-control turn makes the withdrawn-source answer `$[3]`. The existing
worktree test had already been corrected to assert `$[3]`; the full integration
class now passes.

The prior edits to both fragment assertions were contract-correct: they assert
insufficient evidence and no sources, while retaining explicit grounded
positive controls. The misleading test comment suggesting that the first
query was classified as `UNKNOWN` was corrected; it is rejected because the
inferred project reference is unsupported.

## Corrections and changed files in this continuation

- `GroundedAnswerValidation.java`: recognize common explicit interview
  preparation requests phrased as “what should I study”, “interview prep”, or
  a “preparation roadmap”. The evidence category, advice text, company, role,
  and attribution checks remain required; search fragments without these
  cues still abstain.
- `GroundedAnswerValidationTest.java`: regressions cover those supported
  phrasings and prove an ambiguous project keyword fragment is insufficient
  while the explicit `What project?` positive control remains grounded.
- `KnowledgeAnswerCacheBenchmarkTest.java`: align generation counters with
  current behavior. Of 1,000 synthetic requests, 200 personal/profile
  selection questions bypass shared-cache eligibility and do not reach
  provider generation because they lack answerable evidence; the 800
  cache-eligible requests retain the 792-hit, 8-miss, >=99% reuse assertions.
  This corrects the benchmark’s prior assumption that ineligible requests
  invoke the provider.
- `KnowledgeContributionIntegrationTest.java`: corrected the inaccurate
  contract comment. Existing abstention assertions, positive controls, and
  `$[3]` revocation index were preserved.

The prior session’s implementation and unrelated dirty worktree changes were
not reverted or overwritten.

## Verification

All commands used the existing Maven wrapper in offline mode.

### Integration class

`.\mvnw.cmd -o -Dtest=KnowledgeContributionIntegrationTest test`

Final focused run: **22 tests, 0 failures, 0 errors, 0 skipped; BUILD SUCCESS**.

### Focused RAG selector

The final selector included:

`GroundedAnswerValidationTest`,
`GroundedAnswerSufficiencyServiceTest`,
`GroundedKnowledgeAnswerServiceTest`,
`GroundedKnowledgeAnswerCacheTest`,
`KnowledgeAnswerCachePolicyTest`,
`KnowledgeRetrievalServiceTest`,
`KnowledgeRetrievalEvaluationTest`,
`KnowledgeConversationContextResolverTest`,
`JdbcKnowledgeAnswerCacheStoreTest`,
`KnowledgeContributionIntegrationTest`,
OpenAI/Groq/Ollama provider adapter tests,
Phase 3, 3.1, 3.2, 4.2, 4.5, 4.8, 4.10, and 4.11 regression tests.

Result: **354 tests, 0 failures, 0 errors, 0 skipped; BUILD SUCCESS**.

### Full offline backend suite

The earlier full-suite attempt, recorded before the isolated MySQL test
infrastructure was prepared, ended with **780 tests, 0 failures, 2 errors,
11 skipped; BUILD FAILURE**. Both errors were the migration tests stopping
because their dedicated database environment variables were absent. This is
historical evidence, not the latest suite result; it was resolved by
provisioning and verifying the isolated test infrastructure in Phases 5.2
and 5.3.

The latest complete run in Phase 5.4 used the existing offline Maven wrapper:

```powershell
.\mvnw.cmd -o test
```

Result: **780 tests, 0 failures, 0 errors, 11 skipped; BUILD SUCCESS**.
`FreshMySqlMigrationTest` passed both migration methods (2/2), and
`KnowledgeContributionIntegrationTest` passed 22/22. Both dedicated schemas
were confirmed distinct, local, and TLS identity-verified; migration history
had no failed migrations. No production database was accessed.

The 11 skips were not treated as passes. Phase 5.5 inspected all skip reasons:
two filesystem capability assumptions, two opt-in HTTP E2E tests, five
opt-in MySQL lifecycle tests, one optional Python-response fixture, and one
live local Ollama test. The complete per-test reasons, relevance, and
infrastructure requirements are recorded in
`PHASE_5_5_SKIPPED_TEST_AND_FINAL_GAP_AUDIT.md`. The Ollama skip leaves
model-specific live output compatibility, availability, and reliability
unverified; mocked provider adapter tests do not establish these properties.

An intermediate earlier complete run had one non-reproducible failure in
`SecurityApiIntegrationTest.emailVerificationOutboxEntriesUseTheEncryptedDeliveryPipeline`.
The isolated method passed, the full 90-test class passed, and the latest
Phase 5.4 full run passed all 90 tests. Its source and test are unchanged from
HEAD and are unrelated to RAG changes; retain this as a possible existing
order-sensitive test flake rather than treating it as a verified regression.

## Local provider and cold-start reconciliation

- Phase 5.6: `OllamaGroundedAnswerProviderLocalTest` ran **1 test, 0
  failures, 1 error, 0 skipped**. It failed with `ResourceAccessException`
  caused by `SocketTimeoutException: Read timed out` at the test's 30-second
  read timeout. The mocked Ollama provider and service tests passed **17/17**.
- Phase 5.7: one direct request to local `127.0.0.1` using synthetic evidence
  returned HTTP 200 and a valid `message.content` field in 1.39 seconds. The
  generated string was `The interview was remote. [9001:1]`. This was a warm
  direct HTTP call, not the Java provider or the answer-service path.
- The Java provider requires each claim, after normalization, to be a
  contiguous substring of its cited excerpt. The observed phrase
  `the interview was remote` is not contiguous in the supplied excerpt
  `the synthetic backend interview was remote ...`; therefore the Java
  provider would reject that response. Its JSON shape and citation were
  valid, but this was not a provider-validator success.
- After approval, the provider prompt now requests verbatim contiguous claims
  and provides a runtime-derived list of valid citation tokens. The local
  test now uses a test-only 2-second connect / 90-second read timeout and
  checks the direct provider envelope, citation, and supported `remote` fact.
  The shared timeout helper and production default remain unchanged.
- An earlier combined opt-in command was
  `.\mvnw.cmd '-Dtest=OllamaGroundedAnswerProviderTest,OllamaGroundedAnswerProviderLocalTest' '-Dmentorax.test.ollama=true' test`.
  Surefire ran **6 tests, 0 failures, 1 error, 0 skipped**: all five mocked
  adapter tests passed, while the live local test errored with
  `Grounded provider returned an unsupported claim`. The test does not log
  or return the rejected generated claim.
- An earlier live attempt after aligning the extractive wording errored on
  an unknown source version. Supplying only runtime-derived citation tokens
  resolved that citation error, but the next run still failed the
  extractive-claim check. The final prompt revision retained the same
  fail-closed rules; the final combined run below reproduced the unsupported
  claim result.
- The follow-up selector
  `.\mvnw.cmd '-Dtest=OllamaGroundedAnswerProviderTest,GroundedAnswerValidationTest,GroundedAnswerSufficiencyServiceTest,GroundedKnowledgeAnswerServiceTest' test`
  passed **94/94**, with zero failures, errors, or skips. This confirms the
  mocked adapter, common grounding validation, evidence sufficiency, and
  service fallback tests remain green; it does not convert the live provider
  failure into a pass.
- The final combined selector added `OllamaGroundedAnswerProviderLocalTest`
  with `-Dmentorax.test.ollama=true`: **95 tests, 0 failures, 1 error,
  0 skipped**. The four regression classes passed 94/94; the live synthetic
  test errored with `Grounded provider returned an unsupported claim` in
  1.592 seconds, not a timeout.
- Phase 5.7 suggested a 90-second value for the test. Phase 5.8 verified
  `RestTemplateConfig.knowledgeAnswerRestTemplate` rejects values above
  60,000 ms. That earlier candidate cannot be passed through this helper;
  it was not applied. The production default remains 20,000 ms and the
  approved local test uses a dedicated 90,000 ms read timeout.
- Ollama's local log showed approximately 65.746 seconds from model-load
  event to runner readiness; the later warm request was fast. This supports
  cold initialization as the likely cause of the timed-out call, but one
  measurement does not establish reliability or exclude concurrent local
  activity.

The complete trace, failure-test coverage, strategy comparison, approved
changes, and live-test outcome are recorded in
`PHASE_5_8_COLD_START_RESILIENCE_AND_READINESS_RECONCILIATION.md`.

## Production-path safety review

| Claim | Finding |
|---|---|
| Provider output uses common grounding validation | **VERIFIED IN THE ANSWER SERVICE.** Provider output returned to the service passes `GroundedAnswerValidation.validateAnswer`; Ollama also applies its stricter extractive citation check. The direct Phase 5.7 response was not run through either Java path and would fail the Ollama extractive check. |
| Deterministic fallback uses common grounding validation | **VERIFIED.** Fallback claims use the same validator; invalid output abstains. |
| Cache hits are revalidated | **VERIFIED.** Citation/schema/question/source-set checks are followed by answer grounding and current freshness/eligibility checks. |
| Invalid answers are not cached | **VERIFIED.** Writes require an `ALUMNI_REPORTED_EVIDENCE` response that passes common grounding validation and source rechecks. |
| Current source eligibility is rechecked | **VERIFIED.** Retrieval, post-generation serving, cache hits, and cache writes recheck current versions and eligibility. |
| Approved alumni, published version, and both required consents remain mandatory | **VERIFIED.** Retrieval and recheck queries require published current versions, approved alumni, student visibility consent, and AI retrieval consent. |
| Private 1:1 conversation messages are evidence/retrieval sources | **VERIFIED NOT USED.** Retrieval sources come from eligible knowledge contributions; private conversation history may shape the query but is not retrieved, cited, or treated as evidence. Conversation requests bypass the shared answer cache. |
| Attribution, company/project identity, event association, and polarity are preserved | **PARTIALLY VERIFIED.** The Phase 3 and Phase 4 regression cases pass, including attribution, company/role scope, interviewer/event association, conflicts, and negation. Enforcement is bounded lexical/pattern-based, not a general semantic proof. |

### Provider failure and conversation behavior

- For grounded questions, `GroundedKnowledgeAnswerService.generate` catches
  provider runtime exceptions, logs only provider/error type, and invokes the
  deterministic provider with the same retrieved sources. It rechecks current
  source eligibility and applies common grounding/sufficiency validation.
  Invalid or insufficient fallback output returns a fixed
  `INSUFFICIENT_EVIDENCE` response with no evidence sources; mentor
  recommendations remain a separate field and are not answer evidence.
- Conversation requests pass `allowSharedCache=false`; they do not read or
  write the shared answer cache. Cache tests separately verify provider
  fallback and empty responses are not saved.
- The conversation service is transactional. A provider failure caught and
  converted to a grounded fallback/abstention allows the user and assistant
  messages to be persisted together. If an uncaught failure escapes, the
  transaction is expected to roll back. The tests do not inject a real
  provider timeout into this database transaction, so this state outcome is
  **PARTIALLY VERIFIED** from implementation rather than an end-to-end
  failure test.
- The Flutter send path has 90-second connect and 120-second receive
  timeouts. On an error it keeps the question text and shows
  “Your question could not be sent. Please retry.” It does not automatically
  retry; retry is user initiated. There is no request idempotency key, so an
  ambiguous network loss after a committed response could result in a
  duplicate user turn on manual retry.
- The API exception handler returns a generic `Internal server error` body
  for uncaught general exceptions; its `IllegalArgumentException` handler
  returns the exception message as a 400. Provider failure logs omit the
  exception message. A normal provider timeout is caught before this path
  and does not expose technical details to the student. A separate
  `IllegalArgumentException` escaping fallback processing could expose its
  message; that edge case is not tested, so exception non-exposure is only
  partially verified beyond the handled provider failure path.
- Existing mocked tests cover timeout propagation, malformed/missing
  provider content, invalid citations, common grounding rejection, safe
  fallback, and no-cache behavior. There is no dedicated model-not-found
  HTTP test or conversation-transaction provider-failure test.

## Final safety checks and Git state

- At the original readiness-report capture, `git diff --check` passed; only
  existing LF-to-CRLF notices were emitted for unrelated scripts.
- The original capture recorded branch and HEAD as `fix/render-ca-symlink`
  and `51514c0fc1cd80df515a652e1973dd4c3c1b0488`.
- That historical snapshot recorded 17 modified tracked paths, 55 untracked
  files, and no staged paths. The 17 modified paths were:
  `alumni-connect/pom.xml`,
  `alumni-connect/src/main/java/com/alumni/alumni_connect/service/GroundedAnswerValidation.java`,
  `alumni-connect/src/main/java/com/alumni/alumni_connect/service/GroundedKnowledgeAnswerService.java`,
  `alumni-connect/src/test/java/com/alumni/alumni_connect/KnowledgeContributionIntegrationTest.java`,
  `alumni-connect/src/test/java/com/alumni/alumni_connect/service/GroundedKnowledgeAnswerCacheTest.java`,
  `alumni-connect/src/test/java/com/alumni/alumni_connect/service/GroundedKnowledgeAnswerServiceTest.java`,
  `alumni-connect/src/test/java/com/alumni/alumni_connect/service/KnowledgeAnswerCacheBenchmarkTest.java`,
  `mentorax-ai/README.md`, `mentorax-ai/app.py`, `mentorax-ai/semantic_ranker.py`,
  `mentorax-ai/tests/test_app.py`, `mentorax-ai/tests/test_semantic_ranker.py`,
  `scripts/DATASET_V2_CONTRIBUTION_IMPORT.md`,
  `scripts/import_dataset_v2_contributions.py`,
  `scripts/reconcile_dataset_v2_contributions.py`,
  `scripts/tests/test_import_dataset_v2_contributions.py`, and
  `scripts/tests/test_reconcile_dataset_v2_contributions.py`.
  Existing untracked work was retained; this report is untracked. No commit,
  push, deployment, or cleanup occurred in that continuation.
- The earlier full-suite attempt stopped at missing MySQL test credentials
  and did not access a production database. In Phase 5.4 the migration tests
  ran against the two dedicated local schemas; no production database was
  accessed or modified.
- No credentials or real user secrets were read or printed.

### Later Phase 5.4–5.8 reconciliation

- Branch and HEAD were reconfirmed unchanged.
- The Phase 5.5 final status check recorded 17 modified tracked paths, 25
  untracked status entries, and no staged paths. The 25 are Git status entries;
  the untracked `scripts/evaluation/` directory is collapsed to one entry.
- Phase 5.4 created its regression report and Phase 5.5 created its audit
  report inside that untracked directory. Phases 5.6–5.8 also created reports
  there. After explicit user approval, Phase 5.8 changed only the Ollama
  provider prompt and its opt-in local test, in addition to the two reports.
  No other application source or tests were changed in those phases.
- No timeout configuration, provider selection, deterministic fallback,
  production configuration, model, or database was changed. No commit, push,
  or deployment occurred.
- The Phase 5.8 final `git diff --check` passed; both updated reports were
  checked for trailing whitespace and are clean. The final status matches
  the initial snapshot plus the two approved source/test paths, with no
  staged paths.

## Final status

**BLOCKED / NOT VERIFIED for production readiness.** Phase 5.4 verified the
full offline backend suite, both isolated MySQL migration tests, and the
focused RAG selector. The earlier missing-MySQL errors are resolved and are
not the current blocker. After approval, the local Java provider test no
longer timed out, but the generated claim was rejected by the unchanged
extractive validator. The mocked provider and 94-test grounding/sufficiency/
answer-service selector passed. Local model compliance and cold-start
reliability, production availability/concurrency, and deployment behavior
remain unverified. The grounding validator is bounded lexical/pattern-based,
not general semantic entailment proof. Private 1:1 content remains excluded
from retrieval; only currently eligible, consent-aware alumni contributions
are valid RAG evidence; insufficient evidence must abstain; mentor discovery
remains separate from answer evidence.

The approved prompt and test corrections are applied; no validator,
production-timeout, provider-selection, fallback, database, or API-contract
change was made. This conclusion is not production certification.
