# Phase 5.7 — Ollama Timeout Root-Cause Report

## Result

**Classification: `MODEL_COLD_START`** — best supported by the available
local evidence. Ollama's log recorded a model load/runner startup sequence
that took about 65.7 seconds from the load event to runner readiness, while
the Java integration test's read timeout is 30 seconds. Once the model was
loaded, one equivalent synthetic inference completed in 1.39 seconds and
returned the expected Ollama response shape and citation.

The read timeout is therefore a contributing limit, but the observed
steady-state inference and response format do not indicate an inference-speed
or request/response incompatibility defect. The evidence does not establish
that no concurrent local Ollama activity contributed to startup timing.

## Repository state

- Branch: `fix/render-ca-symlink`
- HEAD: `51514c0fc1cd80df515a652e1973dd4c3c1b0488`
- Initial status: 17 modified tracked paths, 25 untracked status entries, no
  staged paths. Git collapses the untracked `scripts/evaluation/` directory to
  one entry.
- Existing changes were preserved.

## Timeout and request configuration

- `RestTemplateConfig.knowledgeAnswerRestTemplate` uses a **2-second connect
  timeout** and a configurable read timeout. The timeout is shared by
  Knowledge Companion providers, not specific to Ollama.
- `app.knowledge.provider.timeout-ms` defaults to **20,000 ms** in
  `application.properties` and is bounded to 1,000–60,000 ms.
- `OllamaGroundedAnswerProviderLocalTest` calls the same RestTemplate
  configuration method but passes a test-specific **30,000 ms** read timeout.
  It does not use the runtime default value.
- The provider sends a non-streaming `POST /api/chat` request (`stream:
  false`) with the model, system/user messages, and options
  `temperature: 0`, `num_predict: 384`, and `num_ctx: 4096`.
- The provider reads the complete response as JSON, then parses
  `message.content` and validates extractive citations. There is no separate
  streaming parser. A malformed or empty content field is rejected after the
  HTTP response is received.
- The opt-in test hardcodes the loopback endpoint and `gemma3:1b`; it cannot
  accidentally use a configured remote provider endpoint.

## Local diagnostics

- Ollama executable and process were present and running.
- `ollama ps` showed `gemma3:1b` loaded, 879 MB, using 100% GPU, with a
  4096-token context.
- Hardware reported by Windows:
  - Intel Core Ultra 7 155H, 16 cores / 22 logical processors.
  - 15,567,255,040 bytes of physical RAM (about 15.4 GiB).
  - Intel Arc graphics (WMI adapter memory about 2 GiB) and NVIDIA GeForce
    RTX 4060 Laptop GPU (WMI adapter memory about 4 GiB). These are reported
    adapter capacities, not measurements of currently free GPU memory.
- The local `Ollama/server.log` was inspected without displaying prompt or
  unrelated log contents. It recorded a model-load event at
  `14:36:43.229+05:30` and runner readiness at
  `14:37:48.975+05:30`, a difference of approximately **65.746 seconds**.
  These events correlate with the prior timed-out local test. The test itself
  returned a read timeout after 30.711 seconds.
- The subsequent `ollama ps` showed the model loaded before the direct
  diagnostic request.

## One controlled local inference

Before the request, the provider source and test payload were inspected. One
non-streaming request was sent only to `http://127.0.0.1:11434/api/chat` with
`gemma3:1b`, the same message structure and options as the provider, and
synthetic evidence only:

> The synthetic backend interview was remote and included a Java API task.

Question: `Was the interview remote?` Source citation: `[9001:1]`.

- HTTP status: **200**
- Elapsed time: **1.39 seconds**
- JSON response: valid
- Expected `message.content` field: present
- Expected citation `[9001:1]`: present
- Returned text: `The interview was remote. [9001:1]`

The returned claim is supported by the supplied synthetic excerpt. Its JSON
shape and content field match what the Java provider expects, and the claim
uses the supplied source/version citation. This diagnostic was a direct local
HTTP request, not execution through the Java provider or the shared
service-level grounding validator.

## Root-cause assessment

- **Model cold start — best supported.** The log's model-load-to-runner-ready
  interval exceeded the Java test timeout; a warm inference then completed
  quickly.
- **Local inference too slow — not supported for warm inference.** One warm
  request completed in 1.39 seconds. This is a single measurement, not a
  reliability or latency guarantee.
- **HTTP timeout configuration — contributing.** The test's 30-second
  timeout is shorter than the observed cold initialization interval. The
  runtime default is 20 seconds, also shorter.
- **Request/response incompatibility — not indicated.** The direct request
  used the provider's non-streaming schema and received valid JSON with the
  expected content and citation.
- **Provider integration defect — not indicated by this diagnostic.** The
  Java provider did not complete during the cold-start test, so end-to-end
  Java adapter behavior with a successful local response remains unverified.

## Recommended next step

The 1B model appears suitable for warm inference on this machine: Ollama
reported GPU use, and the warm synthetic request completed quickly. Before
changing a timeout, obtain several measured cold-start timings in an
authorized, controlled run; this phase made only one inference request and
did not deliberately unload or stop the user's service.

The measured 65.746-second initialization suggests a **90-second
test-only timeout candidate** for a future cold-start integration run. The
test-specific value is set in `OllamaGroundedAnswerProviderLocalTest`; the
runtime-wide value is `app.knowledge.provider.timeout-ms` (default
20,000 ms). Do not apply either change based only on this one cold-start
observation. Consider model pre-warming separately from changing the
runtime-wide provider timeout.

## Limitations and safety

- No repeated cold-start benchmark, cold-start distribution, or availability
  measurement was performed.
- The direct request does not verify Java `RestTemplate` behavior end to end
  or pass the generated answer through the shared answer service.
- Grounding validation remains bounded lexical/pattern-based validation, not
  general semantic entailment proof.
- No source, test, production configuration, database, or model installation
  was modified. No model was pulled or downloaded.
- No remote endpoint or external LLM provider was contacted. No real alumni
  data or private conversation content was used.
- No commit, push, or deployment occurred.
