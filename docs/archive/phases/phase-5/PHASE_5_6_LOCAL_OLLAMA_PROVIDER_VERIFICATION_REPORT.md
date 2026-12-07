# Phase 5.6 — Local Ollama Provider Verification Report

## Outcome

**BLOCKED — the local provider integration test reached Ollama, but did not
complete within its configured read timeout.** The expected local model was
already installed and listed, and the endpoint was responsive before the
test. No answer was returned, so actual generated content and its semantic
grounding could not be inspected. This is not a production-readiness
certification or a proven application defect.

## Repository state

- Branch: `fix/render-ca-symlink`
- HEAD: `51514c0fc1cd80df515a652e1973dd4c3c1b0488`
- Initial status: 17 modified tracked paths, 25 untracked status entries, no
  staged paths. Git collapses the existing untracked `scripts/evaluation/`
  directory to one entry.

## Local Ollama preflight

- Ollama executable: found in the current user's local Programs installation.
- The loopback API at `http://127.0.0.1:11434/api/tags` responded before the
  test.
- Installed models included `gemma3:1b`, the exact model used by the test.
- The local integration test constructs
  `http://127.0.0.1:11434` and `gemma3:1b` directly. It does not read
  application endpoint/model environment variables or require credentials.
- The provider rejects non-loopback hosts and non-HTTP endpoints. The tested
  request target was local; no remote endpoint was contacted.
- The test source supplies only synthetic evidence:
  - Source/version: `9001:1`
  - Title: `Synthetic backend interview`
  - Evidence: `The synthetic backend interview was remote and included a Java API task.`
  - Question: `Was the interview remote?`
- No alumni, student, or private conversation data was used.

## Live integration test

Command, run from `alumni-connect`:

```powershell
.\mvnw.cmd -o "-Dtest=OllamaGroundedAnswerProviderLocalTest" "-Dmentorax.test.ollama=true" test
```

- Maven exit code: `1` (`BUILD FAILURE`)
- Surefire: **1 test, 0 failures, 1 error, 0 skipped**
- Test method: `generatesLocallyFromSyntheticEligibleEvidence`
- Surefire test time: **30.711 seconds**
- Maven reported total time: **36.036 seconds**
- Error: `org.springframework.web.client.ResourceAccessException`
- Root-cause evidence: `java.net.SocketTimeoutException: Read timed out`
  while posting to `http://127.0.0.1:11434/api/chat`.
- The test creates its RestTemplate with a 30,000 ms read timeout. No response
  body was returned to the test. The exact cause of the delay was not
  established; it may not be inferred to be an application defect from this
  single result.

Because the test errored, its assertions for the `model-assisted` label and
citation `[9001:1]` did not complete. There is no observed answer to inspect
for attribution, qualifications, unsupported claims, or common service-level
grounding acceptance. The provider implementation performs extractive citation
validation; the answer service additionally applies the shared grounding
validator. The live test invokes the provider directly and does not exercise
that service boundary.

No retry was attempted, the local Ollama service was not stopped or modified,
and no model was installed, pulled, or changed.

## Failure handling and mocked regression tests

The implementation and existing tests were inspected for failure handling:

- Provider requests use a two-second connect timeout and a configured read
  timeout; the local test sets the read timeout to 30 seconds. Application
  configuration defaults to 20 seconds and bounds the setting to 1–60 seconds.
- `OllamaGroundedAnswerProviderTest` exercises valid source/version citations,
  fabricated or missing citations, malformed response shapes, remote endpoint
  rejection, request bounds, and a surfaced timeout exception.
- `GroundedKnowledgeAnswerService.generate` catches provider runtime failures,
  logs only provider/error type, and attempts deterministic fallback. The
  fallback answer is still checked by the common grounding validator.
- Empty or oversized responses, unknown citations, uncited claims, and
  unsupported extractive claims are rejected by the extractive citation
  validator. The mocked provider tests cover malformed/missing content and
  unsupported or invalid citations.
- A model-not-found HTTP response is not a separate test case; the general
  provider runtime-failure path is present, but that exact response remains
  unverified.

After the live timeout, only mocked regression tests were run:

```powershell
.\mvnw.cmd -o "-Dtest=OllamaGroundedAnswerProviderTest,GroundedKnowledgeAnswerServiceTest" test
```

- Maven exit code: `0` (`BUILD SUCCESS`)
- `OllamaGroundedAnswerProviderTest`: **5 tests, 0 failures, 0 errors, 0 skipped**
- `GroundedKnowledgeAnswerServiceTest`: **12 tests, 0 failures, 0 errors, 0 skipped**
- Combined: **17 tests, 0 failures, 0 errors, 0 skipped**

These mock-based tests do not contact Ollama and do not resolve the live
integration timeout. The remaining Phase 5.6 tests listed for rerun after a
successful local integration were not run because the local test did not
succeed.

## Limitations

- Actual model output, latency under repeated use, availability, and
  end-to-end semantic correctness remain unverified.
- A passing local integration test would not prove semantic entailment; the
  grounding checks remain bounded lexical/pattern-based validation.
- This phase did not test production provider configuration, production
  deployment behavior, or provider availability guarantees.
- The local test did not exercise service-level fallback or shared grounding
  validation; those paths have separate mocked regression coverage.

## Final safety checks

- Branch and HEAD remained the expected values above.
- No application source, provider configuration, or test assertions were
  modified.
- No database was accessed or modified.
- No external LLM provider was contacted; the live request targeted only
  `127.0.0.1`.
- No secret values were read or printed.
- No files were staged, committed, pushed, or deployed.
- Maven logs were saved outside the repository in the session-state files
  directory.
