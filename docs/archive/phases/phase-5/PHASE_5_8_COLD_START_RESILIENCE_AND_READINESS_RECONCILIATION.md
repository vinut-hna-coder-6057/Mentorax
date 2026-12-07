# Phase 5.8 — Cold-Start Resilience and Readiness Reconciliation

## Outcome

At the audit checkpoint, the outcome was **IMPLEMENTATION APPROVAL
REQUIRED**. Approval was subsequently granted for the narrow Ollama prompt
and opt-in test changes below, and they were applied. The final Phase 5.8
outcome is **BLOCKED**: the live local model still generated a claim rejected
by the unchanged extractive validator.

The answer service's failure path is supported by mocked tests: provider
runtime failures fall back to deterministic answers built from the same
eligible evidence, and the common validator either accepts a grounded result
or returns an abstention. The updated prompt did not make this local model
produce a claim accepted by the extractive validator. This does not certify
local provider reliability, conversation persistence under a real provider
failure, or production availability. Overall production readiness remains
**BLOCKED / NOT VERIFIED**.

## Repository state

- Branch: `fix/render-ca-symlink`
- HEAD: `51514c0fc1cd80df515a652e1973dd4c3c1b0488`
- Initial status: 17 modified tracked paths, 25 untracked status entries, no
  staged paths. Git collapses the existing untracked `scripts/evaluation/`
  directory to one entry.
- Existing changes were preserved.

## Complete provider request path

1. An approved student submits
   `POST /api/knowledge/companion/conversations/{id}/messages`. The controller
   delegates to `KnowledgeConversationService.ask`.
2. `ask` is `@Transactional`. It verifies ownership, reads up to six prior
   turns, inserts the current user message, and uses
   `KnowledgeConversationContextResolver` to resolve a referential follow-up.
   The prior private messages may shape the query; they are not evidence
   sources.
3. The service calls `GroundedKnowledgeAnswerService.answer(contextualQuery,
   false)`. The `false` explicitly bypasses the shared answer cache for
   conversation context.
4. `GroundedKnowledgeAnswerService` calls `KnowledgeRetrievalService`, which
   obtains candidates from `KnowledgeContributionService.listAiEligible`,
   ranks them, rechecks selected source versions, and returns currently
   eligible contribution sources. Conversation message rows are not passed as
   source evidence.
5. Evidence sufficiency and conflict checks run before grounded generation.
   If there is no sufficient eligible evidence, the service returns
   insufficiency/conflict without a grounded provider answer. For supported
   questions, provider selection is applied:
   - `app.knowledge.answer-provider` defaults to `auto`.
   - `auto` selects configured Groq, otherwise deterministic; it does **not**
     select Ollama.
   - Ollama is selected only when explicitly configured as the provider.
6. The Ollama adapter uses the loopback-only `base-url`, sends a
   non-streaming `POST /api/chat`, and parses `message.content`. The shared
   `RestTemplateConfig` has a 2-second connect timeout and a read timeout
   configured by `app.knowledge.provider.timeout-ms` (default 20 seconds,
   allowed range 1–60 seconds). The Phase 5.6 local test passed a test-specific
   30-second timeout through that same configuration method.
7. Ollama first applies `validateExtractiveCitations`: each non-empty answer
   line must cite an allowed source/version, and its normalized claim must
   be a contiguous substring of the cited excerpt. Returned provider output
   then passes `GroundedAnswerValidation.validateAnswer` in the answer
   service, followed by current source-eligibility rechecking.
8. A provider `RuntimeException`, including a read timeout or malformed
   provider output, is caught by the answer service. It invokes the
   deterministic provider on the same sources. That answer is also checked
   by the common validator. If it is not grounded, the service returns a
   fixed `INSUFFICIENT_EVIDENCE` response with no evidence sources. Conflicts
   return a separate conflict response. Mentor recommendations remain a
   separate field, not evidence or citations.
9. `KnowledgeConversationService` records unanswered/conflicting questions,
   persists the assistant response and its source references, and returns
   `CompanionMessageResponse` fields including `evidenceStatus`, `answerMode`,
   `sources`, and separately structured `mentors`.
10. The Flutter client gives this request 90 seconds to connect and 120
    seconds to receive. On a request error, the screen preserves the typed
    question and shows “Your question could not be sent. Please retry.” It
    does not automatically retry. Successful deterministic fallbacks are
    displayed with a provider-unavailable label.

### Failure propagation and conversation state

- The Phase 5.6 cold-start timeout occurred inside the Ollama
  `RestTemplate.postForObject` call. It surfaced as
  `ResourceAccessException` caused by `SocketTimeoutException`.
- With Ollama explicitly selected, this unchecked provider exception is
  caught by `GroundedKnowledgeAnswerService.generate`; it is not returned as
  the student answer or logged with its message. A grounded deterministic
  fallback is returned with `DETERMINISTIC_PROVIDER_FALLBACK`; a fallback
  that fails sufficiency/grounding becomes a fixed abstention.
- The normal caught-failure path returns an answer object, so the surrounding
  transaction can commit the user and assistant messages together. If a
  later unchecked failure escapes (for example, if the deterministic
  generator itself throws), Spring's transaction is expected to roll back.
  No test injects a real provider timeout into this conversation transaction,
  so database state under that exact failure is **PARTIALLY VERIFIED** from
  transactional implementation, not end-to-end fault injection.
- `ApiExceptionHandler` returns `Internal server error` for uncaught general
  exceptions, and Flutter displays its generic retry message. There is an
  important exception: its `IllegalArgumentException` handler returns the
  exception message in a 400 response. The Ollama provider exception itself
  is caught by `GroundedKnowledgeAnswerService`, so its technical message
  does not take this path. However, an `IllegalArgumentException` escaping
  later fallback processing could expose its message; that exact failure is
  not tested. Thus, non-exposure is **VERIFIED for the handled provider
  failure path, PARTIALLY VERIFIED for all exceptional paths**.
- A user-triggered retry after an ambiguous network loss could duplicate a
  turn if the server committed before the response was lost. The endpoint
  has no request idempotency key. This is separate from the handled provider
  timeout path.

## Phase 5.6–5.8 diagnostic findings

### Java local test timeout

Phase 5.6 ran the opt-in `OllamaGroundedAnswerProviderLocalTest` with
synthetic evidence and `gemma3:1b`:

- Surefire: **1 test, 0 failures, 1 error, 0 skipped**
- Test duration: **30.711 seconds**
- Error: `ResourceAccessException`, caused by
  `SocketTimeoutException: Read timed out`.
- The 17 mocked Ollama provider/service regression tests passed.

Phase 5.7 found local Ollama logs with approximately 65.746 seconds from a
model-load event to runner readiness. After the model was loaded, one direct
synthetic loopback inference returned HTTP 200 and valid JSON in 1.39
seconds. This supports cold model initialization as the likely timeout
cause; it is one observation and does not establish a cold-start distribution
or exclude concurrent local activity.

### Direct response versus Java provider validation

The direct HTTP response was:

```text
The interview was remote. [9001:1]
```

Its JSON shape and citation were valid, and the statement is semantically
supported by the synthetic excerpt. It was **not** submitted to the Java
provider's `validateExtractiveCitations`. That validator normalizes both
strings and requires the answer claim to be a contiguous substring:

- Excerpt: `The synthetic backend interview was remote and included a Java API task.`
- Claim: `The interview was remote.`

After normalization, `the interview was remote` is not a contiguous
substring of `the synthetic backend interview was remote ...`; the Java
adapter would reject this answer and the answer service would take its
deterministic fallback. This is a conservative extractor/LLM phrasing
mismatch, not evidence that the unsupported claim would be returned.

At the original audit checkpoint, the local Java test had a separate
assertion-contract mismatch:

- It directly invokes `OllamaGroundedAnswerProvider.generate` and asserts
  that the returned string contains `model-assisted`.
- The provider's fixed return prefix is `Ollama model; not independently
  verified`. The `model-assisted` wording belongs to the Flutter label
  derived from `answerMode`, which this direct provider test does not receive.
- The synthetic excerpt does not contain `model-assisted`, and the extractive
  validator would reject such a generated claim. Therefore the direct
  provider test cannot satisfy that marker assertion while also obeying the
  then-current test assertion and extractive contract. The assertion was
  corrected after approval as described below.

The Phase 5.7 report's “90-second test-only timeout candidate” also needs
qualification: `RestTemplateConfig.knowledgeAnswerRestTemplate` rejects
values above 60 seconds. That 90-second value cannot be passed through this
helper and was not applied. The production default remains 20 seconds.

## Failure-test coverage and evidence status

| Area | Evidence | Status / gap |
|---|---|---|
| Provider timeout/transport error | `OllamaGroundedAnswerProviderTest` uses a mocked `IOException` and confirms `ResourceAccessException`; `GroundedKnowledgeAnswerServiceTest.providerFailureFallsBackWithoutReturningRawFailureDetails` verifies deterministic fallback without provider details in the answer. | **VERIFIED** at provider/service unit boundaries; no actual conversation-timeout database integration test. |
| Model unavailable / HTTP not found | Provider exceptions are caught as `RuntimeException` by the grounded answer service. | **PARTIALLY VERIFIED** by generic exception handling; no explicit model-not-found HTTP response test. |
| Malformed/missing content, invalid or unknown citations, unsupported claims | Ollama adapter tests cover malformed shape, missing/invalid citations, unsupported claims, oversized output, and remote endpoint rejection. `validateExtractiveCitations` rejects null/empty or unsupported claims. | **VERIFIED** for the listed mocked cases; not a general semantic-entailment proof. |
| Common grounding rejection and deterministic fallback | `GroundedAnswerSufficiencyServiceTest` covers irrelevant extractive claims and attribution loss; provider failure tests cover deterministic fallback. | **VERIFIED** in service tests for covered cases. |
| Empty provider answer and cache behavior | `GroundedKnowledgeAnswerCacheTest` verifies empty responses abstain and provider-fallback answers are not written to shared cache. Conversation calls bypass that cache entirely. | **VERIFIED** for tested cache cases. |
| Conversation persistence under provider failure | `KnowledgeContributionIntegrationTest` covers normal conversation, insufficiency, conflict, and revocation behavior. `ask` is transactional. | **PARTIALLY VERIFIED**; no test forces an Ollama timeout inside the conversation transaction. |
| Student-facing exception details | The provider runtime exception is caught before the controller; general uncaught exceptions are mapped to a generic 500. The `IllegalArgumentException` handler returns its message as a 400. | **PARTIALLY VERIFIED**; no test proves every downstream fallback exception is sanitized. |
| Client retry | Flutter source catches request errors, keeps the question for manual retry, and has no automatic retry. No idempotency key is present. | **VERIFIED** from implementation; duplicate-turn behavior after an ambiguous response loss is not integration-tested. |
| Live Java provider call | Phase 5.6 timed out before the adapter returned. Phase 5.7 direct HTTP succeeded but its paraphrase would fail the adapter's extractive check. | **NOT VERIFIED** as a successful Java-provider-and-validator path. |

The Phase 5.4 backend suite remains **780 tests, 0 failures, 0 errors, 11
skipped**. Its focused RAG selector remains **354/354**, including
`KnowledgeContributionIntegrationTest` **22/22**; both isolated MySQL
migration tests passed. These results are not changed by Phase 5.8; no tests
were run in this audit phase.

## Cold-start strategy comparison

| Strategy | Advantages | Risks and UX | Startup / infrastructure | Assessment |
|---|---|---|---|---|
| **A. Increase Ollama read timeout** | Can allow a slow cold load to finish instead of falling back. | Longer request occupancy and database transaction; spinner lasts longer; shared provider timeout affects non-Ollama providers too. Raising the shared default is not justified by one sample. | No startup cost or added service. Existing helper caps timeout at 60 seconds; a 90-second value requires a test-specific client or a code change to the shared bound. | Do not change the production-wide timeout now. |
| **B. Warm model at application startup** | Moves initialization away from the first student request. | Delays application startup and couples app readiness to Ollama; model startup failure can affect deployment. | Requires startup lifecycle logic and a running local model. | Not recommended unless Ollama is an explicitly required production dependency. |
| **C. Provider readiness check** | Can avoid sending a user request to an obviously unavailable model. | A loaded-model probe does not guarantee inference success or acceptable latency; can still race with unload/resource pressure. | Requires readiness state/probe and policy for unready requests. | Not sufficient by itself; unnecessary for the default provider selection. |
| **D. Controlled temporary-unavailable response and retry** | Makes provider outage explicit rather than returning an answer. | Changes API/client contract; a retry after an ambiguous response can duplicate a turn without idempotency. More disruptive than existing fallback. | No new service, but requires coordinated Spring/Flutter behavior and likely request idempotency. | Not recommended as the first change. |
| **E. Deterministic evidence-bounded fallback** | Preserves availability; uses the same sources; common grounding/eligibility checks remain; unsafe fallback becomes abstention; no raw provider details are shown. | It does not provide model-generated style and remains bounded by lexical/pattern-based validation. | Already implemented; no startup cost or extra infrastructure. | **Recommended as the smallest safe production strategy.** |

## Approved follow-up and resulting verification

The user approved the proposed prompt/test correction. Only these two source
files were changed:

1. `alumni-connect/src/main/java/com/alumni/alumni_connect/service/OllamaGroundedAnswerProvider.java`
   - The system and user prompts now require verbatim contiguous claims and
     direct the model to return empty output when the evidence cannot answer.
   - The prompt supplies the exact allowed citation tokens dynamically from
     the selected source IDs and versions; it no longer gives a copyable
     placeholder citation. `validateExtractiveCitations` was not weakened or
     changed.
2. `alumni-connect/src/test/java/com/alumni/alumni_connect/service/OllamaGroundedAnswerProviderLocalTest.java`
   - Uses a test-only `RestTemplate` with a 2-second connect timeout and
     90-second read timeout. The shared production timeout helper and its
     60-second limit remain unchanged.
   - Asserts the provider envelope (`Ollama model`), citation `[9001:1]`,
     and that the answer addresses the synthetic `remote` fact; it no longer
     asserts the unrelated UI label `model-assisted`.

### Test results after approval

- `.\mvnw.cmd '-Dtest=OllamaGroundedAnswerProviderTest' test`:
  **5 tests, 0 failures, 0 errors, 0 skipped; BUILD SUCCESS**.
- `.\mvnw.cmd '-Dtest=OllamaGroundedAnswerProviderTest,OllamaGroundedAnswerProviderLocalTest' '-Dmentorax.test.ollama=true' test`:
  **6 tests, 0 failures, 1 error, 0 skipped; BUILD FAILURE**. All five mocked
  adapter tests passed. The one live synthetic local test errored with
  `IllegalArgumentException: Grounded provider returned an unsupported
  claim`. An earlier live attempt before explicit runtime-derived citation
  tokens errored on an unknown source version; after adding the allowlist,
  citation validation progressed and the claim was still rejected. The
  generated claim text was not logged or captured by the test.
- `.\mvnw.cmd '-Dtest=OllamaGroundedAnswerProviderTest,GroundedAnswerValidationTest,GroundedAnswerSufficiencyServiceTest,GroundedKnowledgeAnswerServiceTest' test`:
  **94 tests, 0 failures, 0 errors, 0 skipped; BUILD SUCCESS**. Class totals:
  provider adapter 5, grounding validation 56, sufficiency 21, answer service
  12.
- The final combined selector against the final prompt revision was
  `.\mvnw.cmd '-Dtest=OllamaGroundedAnswerProviderTest,GroundedAnswerValidationTest,GroundedAnswerSufficiencyServiceTest,GroundedKnowledgeAnswerServiceTest,OllamaGroundedAnswerProviderLocalTest' '-Dmentorax.test.ollama=true' test`:
  **95 tests, 0 failures, 1 error, 0 skipped; BUILD FAILURE**. The four
  mocked/regression classes passed all 94 tests; the one live local test
  errored with `Grounded provider returned an unsupported claim` in 1.592
  seconds. The failure was not a read timeout.

The live test used only the already-installed `gemma3:1b` model at
`127.0.0.1:11434` and synthetic evidence. It did not time out; the model
response was rejected by the existing fail-closed validator. The test does
not return or persist the rejected answer. No repeated prompt tuning or
validator relaxation was made after the final combined run.

Keep strategy **E** as the production safety behavior. No production timeout,
provider-selection, warm-up, retry, API-contract, or deterministic fallback
change was made. The default `auto` provider does not select Ollama. The
prompt change applies only when Ollama is explicitly selected; the extractor
and deterministic fallback remain authoritative. A future local integration
attempt should investigate a model/output strategy capable of satisfying the
exact extractive contract using synthetic evidence, rather than weakening
grounding checks.

The handled Ollama timeout does not require an exception-handler change. If
the requirement is expanded to guarantee that *all* unexpected internal
errors are sanitized, the separate candidate file is
`alumni-connect/src/main/java/com/alumni/alumni_connect/exception/ApiExceptionHandler.java`.
Its `IllegalArgumentException` behavior should not be changed without
reviewing existing client expectations for user-input 400 errors; that broader
contract change is not proposed or included in the provider-test approval
request.

## Reconciled report history

- Phase 5.1's two missing-MySQL errors were accurate for that earlier run.
  Phases 5.2–5.3 prepared isolated TLS-verified schemas and passed both
  migration tests.
- Phase 5.4 supersedes the earlier full-suite result with 780 tests,
  zero failures/errors, and 11 skips; its focused selector passed 354/354.
- Phase 5.5's skipped-test audit predates the local inference attempts. Its
  “no live provider call” finding was accurate at that time.
- Phase 5.6 records the Java local-test timeout and 17 passing mocked tests.
- Phase 5.7 records one successful direct warm local request and the
  cold-start timing. Its direct response was JSON-valid and semantically
  supported, but Phase 5.8's inspection shows it does not satisfy the Java
  adapter's stricter contiguous-substring check. Its 90-second test timeout
  suggestion is superseded because the shared RestTemplate helper rejects
  values above 60 seconds.
- After approval, Phase 5.8 updated the two provider/test files described
  above. Mocked provider, validator, sufficiency, and answer-service
  regressions passed 94/94; the opt-in local test still errored because the
  model's generated claim failed extractive validation. No validator or
  fallback was weakened.
- The earlier reports were not rewritten; the main readiness report was
  reconciled to distinguish historical test results from the current local
  provider limitation and approved follow-up.

## Updated readiness decision and remaining limits

**BLOCKED** for live Java Ollama verification. Approval was granted and the
prompt/test alignment was implemented, but the live response still failed
the provider's extractive claim check. The mocked safety regression selector
passed 94/94; no successful end-to-end Java Ollama response has been accepted
through the provider validator and answer service. This is not production
certification.

Production readiness remains **BLOCKED / NOT VERIFIED**. Retain these limits:

- Grounding validation is bounded lexical/pattern-based validation, not
  general semantic entailment proof.
- One successful warm local inference does not establish provider
  reliability.
- No production availability or concurrency certification has been
  performed.
- Local cold-start behavior remains a concern.
- Private 1:1 chat content remains excluded from RAG retrieval and evidence.
- Only currently eligible, consent-aware alumni-authored contributions are
  valid RAG evidence.
- Insufficient evidence must not produce unsupported answers.
- Mentor discovery remains separate from Knowledge Companion evidence and
  citations.
- No production deployment behavior is certified.

## Safety checks

- Final branch and HEAD match the initial values; the final status matches
  the initial 17 modified tracked paths plus the two approved source/test
  paths, and 25 untracked status entries, with no staged paths.
- `git diff --check` passed. Both this report and the readiness report have
  no trailing whitespace. Git emitted only its existing LF-to-CRLF notices
  for unrelated modified scripts.
- Phase 5.8 changed only the two approved provider/test files and the
  readiness-report update plus this reconciliation report. The reports are
  inside the pre-existing untracked `scripts/evaluation/` directory.
- No timeout configuration, provider selection, deterministic fallback,
  database, or model installation was changed.
- No external provider was contacted; local calls used only
  `127.0.0.1:11434` with synthetic evidence.
- No credentials or private user content were read or printed.
- No files were staged, committed, pushed, or deployed.
