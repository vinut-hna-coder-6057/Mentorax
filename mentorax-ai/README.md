# Optional Mentorax ranking service

This service runs only after Spring has classified an authenticated student question as career mentorship and `AI_MENTOR_ENABLED=true`. Spring reads approved alumni in stable keyset batches of at most 500, backed by the `(role, status, id)` MySQL index. For semantic and hybrid strategies, it sends each approved page's professional fields to Python before applying the Java evidence and abstention gate; TF-IDF remains gated before ranking. Names and contact details stay in Spring. Java validates each returned ranked ID and score against the submitted candidate universe. Semantic cosine scores are comparable across pages and can be merged globally. TF-IDF cosine and hybrid rank percentiles are page-relative; when a search spans multiple pages, Java uses its global evidence ordering and marks the result as fallback because those batch scores cannot be compared safely. Similarity and rank-fusion scores are not calibrated probabilities. Keep the service on a private network reachable only by Spring; do not expose it to Flutter.

The production Python support service is `https://mentorax.onrender.com`; the
Spring Boot application is a separate service at
`https://mentorax-backend.onrender.com`. The Python service is not the mobile
app's API base URL and remains a supporting ranker/analysis service, not an
authority for user identity, consent, or verification decisions.

Set `MENTOR_RANKING_API_TOKEN` on Python and the same value as
`AI_MENTOR_API_TOKEN` in Spring to authenticate `/rank` and `/rank/batch`.
The token is mandatory: missing or blank configuration fails closed with HTTP
503, and a missing/incorrect bearer token is rejected. Use a high-entropy value
in environment/secret-manager configuration only. Set
`MENTOR_ENVIRONMENT=production` and leave `MENTOR_API_DOCS_ENABLED=false` on
Render. OpenAPI, Swagger and ReDoc are disabled by default; local developers may
set both `MENTOR_ENVIRONMENT=development` and `MENTOR_API_DOCS_ENABLED=true`
before process startup. Production always keeps these routes disabled.

## Experience evidence analysis

The same private FastAPI service also extracts experience evidence. PDF text is extracted first; pages with insufficient text and supported JPG/JPEG/PNG uploads are processed by local RapidOCR. OCR does not require an external credential. The backend evaluates all versions attached to a claim together, compares supported employee/employer/role/date/employment details, and reports identical normalized extracted text with its document versions. The backend applies its evidence policy and persists the decision; neither the Python service nor an LLM confirms employment with an employer.

The authenticated extraction route runs document parsing in a killable worker with a 90-second total deadline. It limits uploads to 5 MiB, PDFs to 20 pages, page renders to 25 million pixels, and extracted text to 100,000 characters. These limits do not provide an operating-system-enforced memory ceiling for PDF parser internals; deploy behind a process/container memory limit before accepting untrusted public traffic.

Use Python 3.10–3.12 for the pinned project dependencies. From the repository root in Windows PowerShell:

```powershell
cd mentorax-ai
py -3.12 -m venv .venv
.\.venv\Scripts\Activate.ps1
python -m pip install -r requirements.txt
$env:EXPERIENCE_ANALYSIS_API_TOKEN = "<same-long-random-secret-configured-on-Spring>"
uvicorn app:app --host 127.0.0.1 --port 8090
```

Configure the backend with the same `EXPERIENCE_ANALYSIS_API_TOKEN` and `app.ai.service-url=http://127.0.0.1:8090`. Configure a separately generated `EXPERIENCE_EVIDENCE_ENCRYPTION_KEY` for Spring evidence storage. Keep both secrets out of source control and use a private network for the Python service.

Generate the encryption key once, store it in your secret manager, and reuse it across backend restarts so previously uploaded evidence remains decryptable:

```powershell
$bytes = New-Object byte[] 32
[System.Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($bytes)
[Convert]::ToBase64String($bytes)
```

In a second PowerShell window, set the same internal token and the persistent encryption key before starting Spring:

```powershell
cd alumni-connect
$env:EXPERIENCE_ANALYSIS_API_TOKEN = "<same-long-random-secret>"
$env:EXPERIENCE_EVIDENCE_ENCRYPTION_KEY = "<stored-base64-key>"
.\mvnw.cmd spring-boot:run
```

Experience extraction currently uses the canonical, source-grounded local rules and bounded local OCR pipeline. It does not call an LLM. The legacy `EXPERIENCE_ANALYSIS_LLM_*` settings are not an active provider interface; setting a non-local provider currently returns HTTP 503. Do not configure or document an external provider as active. A local or OpenAI-compatible provider adapter requires a separately reviewed implementation, source-grounding validation, and explicit privacy authorization before use. Spring remains the final decision authority, and issuer authentication is not inferred.

After both services are running, upload or add evidence to a claim. The enabled backend scheduler processes queued claims automatically, persists analysis status/method and findings, then notifies the claimant. Use **Retry analysis** when a terminal processing failure is shown. To run focused verification tests:

```powershell
python -m unittest discover -s tests -p "test_experience_analysis.py" -v
cd ..\alumni-connect
.\mvnw.cmd "-Dtest=ExperienceClaimControllerTest,ExperienceVerificationDecisionEngineTest,ExperienceClaimProcessingServiceTest,ExperienceClaimProcessingSchedulerTest" test
```

The automated provider request/timeout tests use mocks. A real LLM request requires valid provider configuration and credentials; the provider is not called by tests unless explicitly configured.

## Optional alumni ranking service

Python 3.10+ is required. Windows PowerShell setup from the repository root:

```powershell
cd mentorax-ai
py -3.12 -m venv .venv
.\.venv\Scripts\Activate.ps1
python -m pip install -r requirements.txt
uvicorn app:app --host 127.0.0.1 --port 8090
```

The default remains `tfidf`; the base `requirements.txt` does not install a model runtime. To enable the optional CPU embedding path, install `python -m pip install -r requirements-semantic.txt`. Use Python 3.10–3.12 for the pinned semantic dependencies (NumPy 1.26.4 and PyTorch 2.5.1 do not support every newer Python release). The semantic extra pins Sentence Transformers 3.3.1, Transformers 4.46.3, and PyTorch 2.5.1. When Python is configured with `MENTOR_RANKING_STRATEGY=semantic` or `hybrid`, initialization starts on a background thread during application startup. Otherwise, the first semantic request or `GET /ready?strategy=semantic` starts the same single-flight warmup. `/health` reports process liveness; `/ready` reports readiness for Python's configured strategy, and accepts `?strategy=semantic` or `?strategy=hybrid` to check and start readiness for that strategy. Semantic ranking returns safe HTTP 503 while the model is loading or unavailable, so Spring uses its existing Java profile-evidence-gated fallback instead of waiting for model loading inside its five-second timeout. Readiness becomes true only after model loading and a finite, nonzero embedding probe. Initialization failures are memoized for that process; after fixing model/package availability, restart the service.

The initial model is `sentence-transformers/all-MiniLM-L6-v2`, pinned to revision `1110a243fdf4706b3f48f1d95db1a4f5529b4d41`. It has 22.7M float parameters and returns 384-dimensional vectors. Its principal `model.safetensors` file is about 90.9 MB; the Hugging Face repository contains several alternative runtime exports and is about 977 MB in total, so reserve up to that amount for a full snapshot/cache. The PyTorch runtime and Python process need additional RAM; reserve at least 2 GB for the ranker process and measure actual RSS on the deployment host before enabling it. First use needs network access to the model repository; alternatively pre-populate the Hugging Face cache and set `HF_HUB_OFFLINE=1`. Model downloads are never attempted for TF-IDF requests. The process-local LRU caches at most 512 profile vectors by a SHA-256 digest of exact professional text. Same-key concurrent requests share one in-flight embedding; unrelated profile encodes happen outside the cache lock. Profile edits produce a new key, and cache entries are not persisted. Restart the service to release old entries or load a changed model revision. `/rank/batch` accepts up to five independent ranking pages in one HTTP request, preserves each page's existing ranking universe and score semantics, and isolates individual page failures; `/rank` remains supported. Spring groups at most two keyset pages and keeps each serialized request under 7 MiB, below the service's 8 MiB body limit.

Choose a strategy without source edits using Spring's `AI_MENTOR_RANKING_STRATEGY=tfidf|semantic|hybrid` (requires `AI_MENTOR_ENABLED=true`), or `MENTOR_RANKING_STRATEGY` for direct Python requests that omit `strategy`. `MENTOR_EMBEDDING_MODEL` and `MENTOR_EMBEDDING_MODEL_REVISION` select the local model; the revision should remain pinned. Hybrid mode converts both score lists to within-request rank percentiles before combining them, avoiding the addition of incomparable raw scores. `MENTOR_HYBRID_TFIDF_WEIGHT` sets the TF-IDF percentile weight from 0 to 1; the conservative default is 0.5. There is not yet an independent validation corpus large enough to calibrate this weight, so it is not tuned against the fixed evaluation test set and should be treated as an unvalidated default.

For a separately hosted service, bind to the platform's private interface and restrict ingress to the backend. Set `AI_MENTOR_ENABLED=true` and `AI_SERVICE_URL` on Spring. Set Python's `MENTOR_RANKING_STRATEGY` to the same semantic/hybrid strategy used by Spring to begin background warmup at service startup. If only Spring is configured for semantic ranking, the first request starts warmup and receives a safe 503 until `/ready?strategy=semantic` reports ready. `AI_MENTOR_MIN_RELEVANCE` sets the minimum normalized profile-token overlap (0 to 1); zero still excludes profiles with no matching evidence. Semantic/hybrid mode also requires a raw cosine score at or above `AI_MENTOR_MIN_SEMANTIC_RELEVANCE` (default 0.72) and substantive role, skill, interest, or bio fields. This is a conservative uncalibrated gate, not a probability; calibrate it only on separately labeled validation data. The app continues with transparent Java keyword-overlap ranking if the service is disabled or unavailable. This alumni profile-ranking subsystem does not call an LLM, paid API, or vector database.

## Intent routing and general questions

Spring's Knowledge Companion has a separate question flow from Python alumni profile ranking. Career mentorship and explicit requests for an alumnus can use existing discovery; greetings and general-knowledge requests do not call the Python `/rank` profile endpoint. The Knowledge Companion's optional grounded Groq and local Ollama answer providers and its optional authenticated `/knowledge/rank` semantic endpoint are documented in [`alumni-connect/KNOWLEDGE_COMPANION_AI.md`](../alumni-connect/KNOWLEDGE_COMPANION_AI.md). General factual answers remain labeled as general guidance and are distinct from alumni-reported evidence. `/ai/career-assistant` is the current career route; `/ai/mentor-discovery` remains as a compatible alias.

The deterministic classifier is intentionally modest. It normalizes several common student typos and handles career switches, placement preparation, resume review, and common role wording, but it may ask for clarification on unfamiliar questions. TF-IDF remains the default lightweight strategy for alumni profile ranking; optional semantic mode adds CPU and memory costs and may not improve real-world profile recommendations. Java's evidence gate still controls whether a profile can be recommended; profile ranking does not create contribution evidence.

## Tests

From this directory, install the test client dependency and run the API and ranking tests:

```powershell
python -m pip install -r requirements-test.txt
python -m unittest discover -s tests -v
```

The suite uses FastAPI's in-process test client and controlled synthetic profiles; it does not need a running service or external database. Controlled-vector semantic tests verify cosine math, validation, and cache behavior, not real semantic quality. The fixed-dataset evaluator runs TF-IDF, semantic, and hybrid over the same profiles/questions when the model is installed; otherwise semantic/hybrid are explicitly reported `NOT_EVALUATED`. Its Python metrics are isolated ranker results, not end-to-end Java-gated recommendations. It also reports measured model initialization, request latency, and process RSS when those can be read in the environment.
