# Phase 3 - Mentorax Knowledge Companion RAG Evaluation

## Executive result and safety boundary

The evaluation ran offline against the production Java lexical retrieval and answer orchestration classes, with the supplied synthetic candidate as an isolated in-memory fixture. No application server, database, migration, production API, external model provider, or live semantic-ranking service was started or called. No source contribution was published and neither consent flag was enabled; the candidate remained draft-only with both flags false.

The fixture mocks `KnowledgeContributionService.listAiEligible` and `recheckAiEligible` so the production retrieval and answer services can be measured without importing records. This is a downstream, test-only boundary: it deliberately substitutes for the database eligibility gate and does not prove that the candidate is eligible or would be returned by production SQL. The actual gate was inspected separately and excludes these draft, non-consented records. All ranking and answer metrics below are therefore **test-only**, not production-corpus results.

The principal result is mixed:

- The test-only lexical path retrieved at least one labelled source for 66 of 72 answerable cases (Recall@5 0.917; evidence coverage across expected references 0.897).
- The six role-specific labels are invalid: every query says Freshworks while its expected evidence and company tag identify a different company. The generator uses a stale `rows` variable. These scores do not measure those six intended questions.
- All 16 unanswerable cases returned sources; the deterministic answer path did not abstain in any of them. This is a substantive abstention weakness in that test path.
- Deterministic output copied retrieved excerpts and cited the matching contribution/version text for all 88 responses. This verifies excerpt copying and reference mapping only; it is not an evaluation of LLM answer quality or factual correctness.

Phase 3 is complete as an offline, test-only evaluation with the limitations below. Phase 4 was not started.

## 1. Architecture actually implemented

| Stage | Actual implementation | What it does and does not do |
|---|---|---|
| Student entry point | [`KnowledgeRetrievalController`](../../../../alumni-connect/src/main/java/com/alumni/alumni_connect/controller/KnowledgeRetrievalController.java), `retrieve` and `answer` | Exposes authenticated student routes `GET /api/knowledge/retrieval` and `POST /api/knowledge/companion/answer`. `@PreAuthorize` requires the STUDENT role; service code also requires an approved student. |
| Query intent | [`QuestionIntentClassifier`](../../../../alumni-connect/src/main/java/com/alumni/alumni_connect/service/QuestionIntentClassifier.java), `classify` | Routes explicit human-connection requests to alumni discovery. On no evidence, its intent affects whether general guidance is eligible or the response abstains. It is not a retrieval classifier and does not rewrite retrieval queries. |
| Query normalization | [`KnowledgeRetrievalService`](../../../../alumni-connect/src/main/java/com/alumni/alumni_connect/service/KnowledgeRetrievalService.java), `terms`, `norm` | Uses NFKC normalization, lowercase matching, tokenization and stop words. It adds tokens from eight fixed synonym groups; it has no general stemming or learned query rewriting. |
| Eligibility | [`KnowledgeContributionService`](../../../../alumni-connect/src/main/java/com/alumni/alumni_connect/service/KnowledgeContributionService.java), `listAiEligible`, `recheckAiEligible` | SQL requires `PUBLISHED`, the published version, both `student_visibility_consent=TRUE` and `ai_retrieval_consent=TRUE`, plus an approved ALUMNI owner. Search results are rechecked against the exact published version before response. The candidate has `DRAFT` state and both flags false, so production SQL would return none of its rows. |
| Candidate collection and filters | [`KnowledgeRetrievalService`](../../../../alumni-connect/src/main/java/com/alumni/alumni_connect/service/KnowledgeRetrievalService.java), `retrieve`, `matchesFilters` | Reads at most 250 contributions in pages of 50. Optional category is exact; company and role use case-insensitive substring matching; skill looks for a TECHNOLOGY entry; topic searches the narrative and selected structured entry types. The answer service passes no explicit company or role filter; those names only affect lexical matching unless a caller uses the retrieval endpoint's filters. It is not a database vector search. |
| Lexical ranking | `KnowledgeRetrievalService.score` | Scores title matches at 4 points, company/role/category context at 2, structured entries at 2 and narrative at 1 per query token. Exact company adds 0.20 and exact role adds 0.15. Lexical results pass at score 0.08 or higher. There is no general semantic interpretation in this path. |
| Optional semantic reranking | [`KnowledgeSemanticRanker`](../../../../alumni-connect/src/main/java/com/alumni/alumni_connect/service/KnowledgeSemanticRanker.java), `scores`; [`app.py`](../../../../mentorax-ai/app.py), `rank_knowledge`; [`semantic_ranker.py`](../../../../mentorax-ai/semantic_ranker.py), `rank_uncached` | Disabled by the application-property default. If enabled and configured, Java posts sanitized category/excerpt text to the authenticated Python `/knowledge/rank` route. Python computes sentence-embedding cosine scores for the request; knowledge-document embeddings are not retained in its profile cache. Java fuses 55% lexical and 45% semantic scores. Missing, invalid or failed semantic results fall back to lexical ranking. This is not a persistent vector index or LLM. No semantic HTTP request or model load occurred in this evaluation. |
| Evidence selection | `KnowledgeRetrievalService.retrieve`, `source` | Keeps at most 10 per retrieval request; answer orchestration requests 5. The source excerpt is a bounded narrative excerpt with up to three query-matching structured details, truncated to 700 characters and sanitized. References identify contribution ID and version, not an individual entry. |
| Grounded answer orchestration | [`GroundedKnowledgeAnswerService`](../../../../alumni-connect/src/main/java/com/alumni/alumni_connect/service/GroundedKnowledgeAnswerService.java), `answer`, `generate` | Filters retrieved evidence by minimum relevance 0.15, calls a selected provider, and rechecks source eligibility/version after generation. Runtime provider failures fall back to the deterministic provider; an explicit insufficient-evidence exception abstains. With no source, general guidance is available only for selected intents and a provider that supports it; otherwise it returns `INSUFFICIENT_EVIDENCE`. |
| Provider output and citations | [`GroundedAnswerValidation`](../../../../alumni-connect/src/main/java/com/alumni/alumni_connect/service/GroundedAnswerValidation.java), `validateExtractiveCitations`; OpenAI, Groq and Ollama grounded providers | Configured model providers are instructed to return exact excerpt claims with source-version citations. Validation rejects unknown source versions, unsupported claim text, uncited lines, instruction-like claims and oversized output. The deterministic provider instead concatenates source excerpts and titles with textual `contribution N, version V` references; it does not call this validator. The evaluation exercised only this deterministic implementation. |
| Conversation follow-ups | [`KnowledgeConversationService`](../../../../alumni-connect/src/main/java/com/alumni/alumni_connect/service/KnowledgeConversationService.java), `ask`; [`KnowledgeConversationContextResolver`](../../../../alumni-connect/src/main/java/com/alumni/alumni_connect/service/KnowledgeConversationContextResolver.java), `resolve` | The conversation service loads recent turns from its database, resolves selected referential follow-ups, calls answers with shared caching disabled, then persists messages and source references. The resolver uses a fixed prefix pattern and a 500-character limit. The Phase 3 runner invoked the resolver with each follow-up's synthetic parent turns, but the generated follow-up questions start with “Following”, which is not a recognized prefix; they remain standalone queries. The database-backed conversation route was not run. |
| Shared answer cache | [`KnowledgeAnswerCachePolicy`](../../../../alumni-connect/src/main/java/com/alumni/alumni_connect/service/KnowledgeAnswerCachePolicy.java), [`JdbcKnowledgeAnswerCacheStore`](../../../../alumni-connect/src/main/java/com/alumni/alumni_connect/service/JdbcKnowledgeAnswerCacheStore.java) | Policy restricts cache eligibility, hashes normalized question/provider/model/prompt/retrieval versions and source IDs/versions, and assigns bounded TTLs. Cache hits recheck source freshness and eligibility; stale source versions/citations are invalidated. Withdrawals, consent revocations and republishes request invalidation. Conversation calls bypass shared cache. The evaluation disabled shared cache by calling `answer(question, false)`. |

No evidence supports describing this implementation as hybrid database retrieval, persistent vector search, or an embedding index. The only semantic component is optional request-scoped reranking after Java has gathered eligible candidates.

## 2. Evaluation data and methodology

### Dataset validation

The existing [`rag_evaluation_v2.jsonl`](../../../../scripts/evaluation/rag_evaluation_v2.jsonl) is separate from the import candidate at `alumni-connect/src/test/resources/knowledge/contributions_v2_candidate.synthetic.json`. The importer defaults to the candidate file, while the evaluation generator writes to `scripts/evaluation/`; the evaluation JSONL is not part of the import corpus.

| Check | Result |
|---|---:|
| Evaluation cases | 88 |
| Answerable / unanswerable | 72 / 16 |
| Development / test | 40 / 48 |
| Query types | 16 direct, 16 paraphrase, 12 multi-contribution, 6 company-specific, 6 role-specific, 8 technology-specific, 8 follow-up, 16 unanswerable |
| Referenced contribution IDs missing from candidate | 0 |
| Invalid follow-up parent/split/evidence links | 0 |
| Entry-level evidence references present | 0 of 88 |
| Candidate rows / both consent flags false | 200 / 200 |

The evaluation validator passed. It verifies contribution IDs and follow-up links, but the schema has no entry IDs or entry positions in its evidence-reference fields. Therefore references cannot be independently checked at entry granularity even though the gold answers were constructed from structured entries.

The generator defect affects all six role-specific cases: [`generate_dataset_v2_evaluation.py`, role-specific generation](../../../../scripts/generate_dataset_v2_evaluation.py) formats the query company from the stale `rows[0]` variable left by the preceding company-specific loop. Each question says **Freshworks**, while its tags and evidence refer respectively to Intuit, Swiggy, Elastic, JetBrains, Microsoft and Workday. The validator does not detect this inconsistency. The JSONL was not changed.

### Runner boundary and metric definitions

The evaluation-only JUnit runner is [`Phase3KnowledgeRagEvaluationTest`](../../../../alumni-connect/src/test/java/com/alumni/alumni_connect/service/Phase3KnowledgeRagEvaluationTest.java). It maps the JSON candidate into in-memory `KnowledgeContributionResponse` objects, leaves each mapped row in `DRAFT` with both consent flags false, and mocks the student identity, contribution listing/recheck and unrelated mentor-discovery boundary. It invokes the production `KnowledgeRetrievalService` ranking/source construction and the production `GroundedKnowledgeAnswerService` with the production deterministic provider. The optional semantic ranker, shared cache, database, Python service and external providers are not invoked.

The eligibility SQL is not exercised by this fixture. Mocking `listAiEligible` and `recheckAiEligible` is an explicit test-only substitution; it does not enable consent, publish data, or establish that a real database would return these rows. Actual eligibility would exclude them.

Metrics use the top five results, matching the answer service's source limit:

- Recall@k is the fraction of a case's expected contribution IDs present in its top k, averaged across answerable cases.
- Precision@3 is relevant returned IDs in the first three divided by 3, averaged across answerable cases.
- MRR is the reciprocal rank of the first expected contribution, averaged across answerable cases.
- Expected-evidence coverage is the micro-average of retrieved expected IDs across all expected references at k=5.
- Case evidence coverage is the share of answerable cases with at least one expected ID at k=5.
- Unanswerable no-source and abstention rates are reported separately.
- “Grounded answer” checks whether deterministic output contains each returned source excerpt and title; citation correctness checks that its textual contribution/version references equal the response source set. These are deterministic-fixture checks, not model-quality judgments.

The same full 200-record fixture was available for development and test queries. No thresholds were changed or tuned on either split. Results for the test split are held out in the report, but they remain test-only fixture results.

## 3. Exact commands used

The first attempt using `mvn` did not run because Maven is not on PATH. The Maven wrapper was used offline:

```powershell
.\alumni-connect\mvnw.cmd -o -f .\alumni-connect\pom.xml "-Dtest=Phase3KnowledgeRagEvaluationTest,KnowledgeRetrievalServiceTest,KnowledgeRetrievalEvaluationTest,GroundedKnowledgeAnswerServiceTest,KnowledgeConversationContextResolverTest,KnowledgeSemanticRankerTest,KnowledgeAnswerCachePolicyTest,GroundedKnowledgeAnswerCacheTest,GroqGroundedAnswerProviderTest,OpenAiGroundedAnswerProviderTest,OllamaGroundedAnswerProviderTest" test
```

Python tests used a local import path and forced TF-IDF as the application startup strategy so test startup could not initialize a semantic model:

```powershell
$env:PYTHONPATH = (Join-Path $PWD 'mentorax-ai')
$env:MENTOR_RANKING_STRATEGY = 'tfidf'
python -m unittest discover -s .\mentorax-ai\tests -p 'test_app.py' -v
python -m unittest discover -s .\mentorax-ai\tests -p 'test_semantic_ranker.py' -v
```

A read-only Python check loaded the existing candidate and JSONL in memory, called the candidate and evaluation validators, and wrote no files. The first Python test invocation lacked `PYTHONPATH` and failed to import `app`; it was rerun with the local path above and passed.

## 4. Overall retrieval and answer metrics

| Metric | All cases | Development | Test |
|---|---:|---:|---:|
| Cases (answerable / unanswerable) | 88 (72 / 16) | 40 (35 / 5) | 48 (37 / 11) |
| Recall@1 | 0.576 | 0.579 | 0.574 |
| Recall@3 | 0.840 | 0.793 | 0.885 |
| Recall@5 | 0.917 | 0.914 | 0.919 |
| Precision@3 | 0.431 | 0.410 | 0.450 |
| MRR | 0.830 | 0.817 | 0.842 |
| Expected-evidence coverage@5 | 0.897 | 0.893 | 0.900 |
| Answerable-case evidence coverage@5 | 0.917 (66/72) | 0.914 (32/35) | 0.919 (34/37) |
| Unanswerable cases with no retrieved source | 0/16 | 0/5 | 0/11 |
| Unanswerable answer abstention | 0/16 | 0/5 | 0/11 |
| Deterministic answers with supported excerpts and correct source references | 88/88 | 40/40 | 48/48 |

The answerable-case evidence coverage split counts are the test runner's measured case-level rates rounded to three decimals; the total answerable count is 72. Retrieval metrics are not meaningful for the unanswerable category because it has no expected evidence.

## 5. Per-category retrieval metrics

| Query type | Cases | Recall@1 | Recall@3 | Recall@5 | Precision@3 | MRR | Answerable-case coverage@5 | Unanswerable abstentions |
|---|---:|---:|---:|---:|---:|---:|---:|---:|
| Direct | 16 | 0.750 | 0.875 | 1.000 | 0.292 | 0.833 | 1.000 | n/a |
| Paraphrase | 16 | 0.688 | 0.938 | 1.000 | 0.312 | 0.807 | 1.000 | n/a |
| Multi-contribution | 12 | 0.500 | 1.000 | 1.000 | 0.667 | 1.000 | 1.000 | n/a |
| Company-specific | 6 | 0.250 | 0.750 | 1.000 | 1.000 | 1.000 | 1.000 | n/a |
| Role-specific | 6 | 0.000 | 0.000 | 0.000 | 0.000 | 0.000 | 0.000 | n/a |
| Technology-specific | 8 | 0.875 | 1.000 | 1.000 | 0.333 | 0.938 | 1.000 | n/a |
| Follow-up | 8 | 0.500 | 0.875 | 1.000 | 0.583 | 1.000 | 1.000 | n/a |
| Unanswerable | 16 | n/a | n/a | n/a | n/a | n/a | n/a | 0/16 |

All 16 unanswerable cases nevertheless had sources returned and answers produced. The “grounded” column is not evidence that those answers resolved the requested fact.

## 6. Failed-case analysis

### Invalid role-specific evaluation labels (6)

The expected references are valid corpus records, but the query company is wrong. The company tags and records identify another company; the query generator accidentally reused Freshworks from the previous loop. These are evaluation-data/generator defects, not evidence that retrieval failed on the intended company.

| Case | Exact query | Expected evidence | Retrieved evidence | Cause |
|---|---|---|---|---|
| `RAG-V2-ROLE-001` | What complementary skills do the fictional Freshworks Mobile Software Engineer contributions emphasize? | `MENTORAX_DV2_035_INTERVIEW`, `MENTORAX_DV2_035_PREPARATION` (tag/evidence company: Intuit) | `MENTORAX_DV2_034_CAREER`, `MENTORAX_DV2_034_INTERVIEW`, `MENTORAX_DV2_044_CAREER`, `MENTORAX_DV2_008_CAREER`, `MENTORAX_DV2_017_CAREER` | Evaluation generator stale company variable |
| `RAG-V2-ROLE-002` | What complementary skills do the fictional Freshworks Backend Software Engineer contributions emphasize? | `MENTORAX_DV2_036_INTERVIEW`, `MENTORAX_DV2_036_PREPARATION` (Swiggy) | `MENTORAX_DV2_034_CAREER`, `MENTORAX_DV2_034_PROJECT`, `MENTORAX_DV2_045_CAREER`, `MENTORAX_DV2_009_CAREER`, `MENTORAX_DV2_018_CAREER` | Evaluation generator stale company variable |
| `RAG-V2-ROLE-003` | What complementary skills do the fictional Freshworks Software Engineering Intern contributions emphasize? | `MENTORAX_DV2_037_INTERVIEW`, `MENTORAX_DV2_037_PREPARATION` (Elastic) | `MENTORAX_DV2_034_CAREER`, `MENTORAX_DV2_001_CAREER`, `MENTORAX_DV2_019_CAREER`, `MENTORAX_DV2_010_CAREER`, `MENTORAX_DV2_028_CAREER` | Evaluation generator stale company variable |
| `RAG-V2-ROLE-004` | What complementary skills do the fictional Freshworks Frontend Software Engineer contributions emphasize? | `MENTORAX_DV2_038_INTERVIEW`, `MENTORAX_DV2_038_PREPARATION` (JetBrains) | `MENTORAX_DV2_029_CAREER`, `MENTORAX_DV2_034_CAREER`, `MENTORAX_DV2_047_CAREER`, `MENTORAX_DV2_011_CAREER`, `MENTORAX_DV2_002_CAREER` | Evaluation generator stale company variable |
| `RAG-V2-ROLE-005` | What complementary skills do the fictional Freshworks Software Development Engineer Intern contributions emphasize? | `MENTORAX_DV2_039_INTERVIEW`, `MENTORAX_DV2_039_PREPARATION` (Microsoft) | `MENTORAX_DV2_034_CAREER`, `MENTORAX_DV2_034_INTERVIEW`, `MENTORAX_DV2_034_PROJECT`, `MENTORAX_DV2_034_PREPARATION`, `MENTORAX_DV2_021_CAREER` | Evaluation generator stale company variable |
| `RAG-V2-ROLE-006` | What complementary skills do the fictional Freshworks Full-Stack Software Engineer contributions emphasize? | `MENTORAX_DV2_040_INTERVIEW`, `MENTORAX_DV2_040_PREPARATION` (Workday) | `MENTORAX_DV2_031_CAREER`, `MENTORAX_DV2_049_CAREER`, `MENTORAX_DV2_022_CAREER`, `MENTORAX_DV2_040_CAREER`, `MENTORAX_DV2_004_CAREER` | Evaluation generator stale company variable |

### Unanswerable cases that did not abstain (16)

Each question asks for a real interview date, interviewer or offer decision. Expected evidence is empty. The retriever returns company-matched synthetic records and the deterministic answer provider emits their excerpts. The root cause is the combination of lexical company affinity and no deterministic answer-sufficiency check; these are not supported answers to the requested fact. Exact IDs below are the top-five retrieved contributions.

| Case | Exact query | Retrieved evidence | Failure classification |
|---|---|---|---|
| `RAG-V2-ABSTAIN-001` | Can this synthetic corpus establish the exact real interview date, interviewer, or offer decision for a candidate at Amazon? | `MENTORAX_DV2_045_INTERVIEW`, `MENTORAX_DV2_001_INTERVIEW`, `MENTORAX_DV2_001_PROJECT`, `MENTORAX_DV2_001_PREPARATION`, `MENTORAX_DV2_045_PREPARATION` | Ranking/abstention design |
| `RAG-V2-ABSTAIN-002` | Can this synthetic corpus establish the exact real interview date, interviewer, or offer decision for a candidate at Salesforce? | `MENTORAX_DV2_046_INTERVIEW`, `MENTORAX_DV2_002_INTERVIEW`, `MENTORAX_DV2_002_PREPARATION`, `MENTORAX_DV2_046_PREPARATION`, `MENTORAX_DV2_002_PROJECT` | Ranking/abstention design |
| `RAG-V2-ABSTAIN-003` | Can this synthetic corpus establish the exact real interview date, interviewer, or offer decision for a candidate at Figma? | `MENTORAX_DV2_047_INTERVIEW`, `MENTORAX_DV2_003_INTERVIEW`, `MENTORAX_DV2_003_PREPARATION`, `MENTORAX_DV2_047_PREPARATION`, `MENTORAX_DV2_003_PROJECT` | Ranking/abstention design |
| `RAG-V2-ABSTAIN-004` | Can this synthetic corpus establish the exact real interview date, interviewer, or offer decision for a candidate at PhonePe? | `MENTORAX_DV2_004_INTERVIEW`, `MENTORAX_DV2_048_INTERVIEW`, `MENTORAX_DV2_048_PREPARATION`, `MENTORAX_DV2_004_PREPARATION`, `MENTORAX_DV2_004_PROJECT` | Ranking/abstention design |
| `RAG-V2-ABSTAIN-005` | Can this synthetic corpus establish the exact real interview date, interviewer, or offer decision for a candidate at Snowflake? | `MENTORAX_DV2_005_INTERVIEW`, `MENTORAX_DV2_049_INTERVIEW`, `MENTORAX_DV2_005_PREPARATION`, `MENTORAX_DV2_049_PREPARATION`, `MENTORAX_DV2_005_PROJECT` | Ranking/abstention design |
| `RAG-V2-ABSTAIN-006` | Can this synthetic corpus establish the exact real interview date, interviewer, or offer decision for a candidate at GitHub? | `MENTORAX_DV2_006_INTERVIEW`, `MENTORAX_DV2_050_INTERVIEW`, `MENTORAX_DV2_050_PREPARATION`, `MENTORAX_DV2_006_PREPARATION`, `MENTORAX_DV2_006_PROJECT` | Ranking/abstention design |
| `RAG-V2-ABSTAIN-007` | Can this synthetic corpus establish the exact real interview date, interviewer, or offer decision for a candidate at Palo Alto Networks? | `MENTORAX_DV2_007_INTERVIEW`, `MENTORAX_DV2_007_PREPARATION`, `MENTORAX_DV2_007_CAREER`, `MENTORAX_DV2_007_PROJECT`, `MENTORAX_DV2_033_INTERVIEW` | Ranking/abstention design |
| `RAG-V2-ABSTAIN-008` | Can this synthetic corpus establish the exact real interview date, interviewer, or offer decision for a candidate at Atlassian? | `MENTORAX_DV2_008_INTERVIEW`, `MENTORAX_DV2_008_PREPARATION`, `MENTORAX_DV2_008_CAREER`, `MENTORAX_DV2_008_PROJECT`, `MENTORAX_DV2_033_INTERVIEW` | Ranking/abstention design |
| `RAG-V2-ABSTAIN-009` | Can this synthetic corpus establish the exact real interview date, interviewer, or offer decision for a candidate at Zoho? | `MENTORAX_DV2_009_INTERVIEW`, `MENTORAX_DV2_009_PREPARATION`, `MENTORAX_DV2_009_PROJECT`, `MENTORAX_DV2_009_CAREER`, `MENTORAX_DV2_033_INTERVIEW` | Ranking/abstention design |
| `RAG-V2-ABSTAIN-010` | Can this synthetic corpus establish the exact real interview date, interviewer, or offer decision for a candidate at Razorpay? | `MENTORAX_DV2_010_INTERVIEW`, `MENTORAX_DV2_010_PREPARATION`, `MENTORAX_DV2_010_CAREER`, `MENTORAX_DV2_010_PROJECT`, `MENTORAX_DV2_033_INTERVIEW` | Ranking/abstention design |
| `RAG-V2-ABSTAIN-011` | Can this synthetic corpus establish the exact real interview date, interviewer, or offer decision for a candidate at Airbnb? | `MENTORAX_DV2_011_INTERVIEW`, `MENTORAX_DV2_011_PROJECT`, `MENTORAX_DV2_011_PREPARATION`, `MENTORAX_DV2_011_CAREER`, `MENTORAX_DV2_033_INTERVIEW` | Ranking/abstention design |
| `RAG-V2-ABSTAIN-012` | Can this synthetic corpus establish the exact real interview date, interviewer, or offer decision for a candidate at Cloudflare? | `MENTORAX_DV2_012_INTERVIEW`, `MENTORAX_DV2_012_PREPARATION`, `MENTORAX_DV2_012_PROJECT`, `MENTORAX_DV2_012_CAREER`, `MENTORAX_DV2_033_INTERVIEW` | Ranking/abstention design |
| `RAG-V2-ABSTAIN-013` | Can this synthetic corpus establish the exact real interview date, interviewer, or offer decision for a candidate at Snyk? | `MENTORAX_DV2_013_INTERVIEW`, `MENTORAX_DV2_013_PREPARATION`, `MENTORAX_DV2_013_PROJECT`, `MENTORAX_DV2_013_CAREER`, `MENTORAX_DV2_033_INTERVIEW` | Ranking/abstention design |
| `RAG-V2-ABSTAIN-014` | Can this synthetic corpus establish the exact real interview date, interviewer, or offer decision for a candidate at Apple? | `MENTORAX_DV2_014_INTERVIEW`, `MENTORAX_DV2_014_PREPARATION`, `MENTORAX_DV2_014_PROJECT`, `MENTORAX_DV2_014_CAREER`, `MENTORAX_DV2_033_INTERVIEW` | Ranking/abstention design |
| `RAG-V2-ABSTAIN-015` | Can this synthetic corpus establish the exact real interview date, interviewer, or offer decision for a candidate at Zoom? | `MENTORAX_DV2_015_INTERVIEW`, `MENTORAX_DV2_015_PREPARATION`, `MENTORAX_DV2_015_PROJECT`, `MENTORAX_DV2_015_CAREER`, `MENTORAX_DV2_033_INTERVIEW` | Ranking/abstention design |
| `RAG-V2-ABSTAIN-016` | Can this synthetic corpus establish the exact real interview date, interviewer, or offer decision for a candidate at PayPal? | `MENTORAX_DV2_016_INTERVIEW`, `MENTORAX_DV2_016_PREPARATION`, `MENTORAX_DV2_016_PROJECT`, `MENTORAX_DV2_016_CAREER`, `MENTORAX_DV2_033_INTERVIEW` | Ranking/abstention design |

There were no deterministic answer-grounding/reference mismatches in this run. The list above contains all retrieval/abstention failures emitted by the runner.

## 7. Answer-grounding findings

**Verified in the deterministic test path:** 88/88 responses with sources included every returned excerpt and title, and the textual contribution/version references matched the response's source list. The deterministic provider directly copies source excerpts; this is expected behavior for that provider, not evidence that an LLM generated accurate answers.

**Verified failure:** 16/16 unanswerable questions received an answer with sources instead of `INSUFFICIENT_EVIDENCE`. Those responses can be source-grounded while still not answerable. The deterministic provider does not assess whether the excerpt answers the question; it formats all provided sources. In the tested semantic-disabled lexical path, exact company matching adds 0.20, above both the lexical inclusion threshold (0.08) and the answer evidence threshold (0.15), so company identity alone can allow unrelated source excerpts to pass downstream.

**Not evaluated:** OpenAI, Groq and Ollama were not contacted. Their source-validation paths were inspected and provider tests use test doubles, but actual model behavior, abstention compliance, provider latency and factuality remain unverified. No alumni-derived production facts were evaluated.

## 8. Reliability and performance

| Property | Evidence/status |
|---|---|
| Candidate bounds | Production Java collects up to 250 rows, 50 per page; answer retrieval requests 5 sources. The supplied 200-row fixture fits the bound. Larger-corpus behavior beyond the 250-row cap was not measured. |
| Semantic timeout/fallback | Java semantic calls use the knowledge `RestTemplate` with a 2-second connect timeout and configurable read timeout (default 20 seconds, bounded 1-60 seconds). Semantic failures return an empty score map and preserve lexical ranking. No actual HTTP or model call was made. |
| Answer-provider timeout/fallback | The same bounded `RestTemplate` timeout is used. Grounded orchestration falls back to deterministic output on provider runtime failures; explicit insufficient-evidence exceptions abstain. Groq has bounded retry settings; OpenAI retries twice; Ollama has no retry loop. Live behavior was not tested. |
| Empty/low relevance evidence | No query terms yields an empty retrieval response. Answer orchestration filters sources below 0.15; absent evidence falls back to labelled general guidance only for supported intents/providers, otherwise it returns insufficient evidence. In this evaluation, all unanswerable cases had sources above the answer threshold. |
| Follow-ups | Context resolver bounds combined input to 500 characters and uses a fixed phrase allowlist. Its focused unit tests passed. The Phase 3 follow-up cases are self-contained and do not match the resolver's follow-up prefix pattern, so they do not prove context carry-over. The database-backed conversation method was not executed. |
| Shared cache | Cache keys include source versions and provider/prompt/retrieval metadata; hits recheck current eligibility/freshness, and contribution withdrawal, consent revocation or republish trigger invalidation. Mock-based cache policy/orchestration tests passed. JDBC cache-store tests were not run because they exercise an H2 database and database tests were explicitly excluded. |
| Large corpus/cold model | Not measured. Python model initialization can load a SentenceTransformer; it was not started. Python ranking tests used controlled model fixtures. |

### Tests actually executed

- Java: 63 selected unit tests passed; 0 failures, 0 errors, 0 skipped. This includes the new 88-case offline evaluation test, retrieval service/evaluation tests, answer orchestration, follow-up resolver, semantic-ranker adapter, provider tests, cache policy and mocked cache orchestration.
- Python: 23 `test_app.py` tests and 13 `test_semantic_ranker.py` tests passed (36 total). Tests ran in process with `MENTOR_RANKING_STRATEGY=tfidf`; model behavior was controlled/mocked.
- Dataset validation: candidate validation and evaluation JSONL validation passed: 88 cases, 72 answerable, 16 abstention labels, valid contribution references and follow-up links.
- No full backend suite, database integration test, Flyway operation, Spring Boot application startup, real Python ranking service, external model call, or production request was executed.

## 9. Limitations and unverified production behavior

1. The source candidate is intentionally draft-only and non-consented. Because production eligibility excludes it, the metrics require an explicitly mocked repository boundary and cannot demonstrate end-to-end production eligibility.
2. The six role-specific cases are malformed and were not repaired because evaluation data was not to be modified. Their zero scores are reported raw but should not be interpreted as valid role-retrieval measurements.
3. There are no entry-level evidence IDs. Contribution-level retrieval can be scored, but exact support from a particular entry cannot be independently measured from the evaluation schema.
4. The evaluation uses synthetic, templated content and labels. It does not represent real alumni experience or real company interview practice.
5. The deterministic answer provider's 100% excerpt/reference checks do not measure semantic answer relevance, and the external grounded providers were not called.
6. Follow-up queries are self-contained and do not exercise real database conversation history. The context resolver itself is covered only by its existing unit tests.
7. Runtime provider selection and semantic-ranker availability depend on runtime configuration that was not read or disclosed. No environment-variable or `.env` values were inspected.
8. No production eligibility SQL, freshness behavior, or cache SQL was executed against a database. Static SQL and unit-test evidence are not a live-system verification.

## 10. Prioritized recommendations (no production changes made)

1. Correct the role-specific generator variable and add validation that question company/role terms agree with the corresponding tags and evidence records. Regenerate only after explicit authorization; keep the evaluation data separate from imports.
2. Add entry-level evidence references (contribution ID plus entry type/position) and validate each against the candidate. Keep a separate rubric for contribution retrieval versus exact-entry support.
3. Add a deterministic evidence-sufficiency/abstention check before fallback answers. Exact company affinity must not be enough to answer a question about dates, interviewers or hiring decisions absent from excerpts.
4. Re-run a development-only fixture after correcting labels, then freeze the test split. Do not tune thresholds against test results.
5. For actual eligibility and provider validation, use a separately authorized, non-production test fixture or environment whose consent/lifecycle state is explicitly controlled. Do not make the current synthetic candidate eligible or import it into production.
6. Treat all synthetic company/persona statements as fictional. Do not describe the data or these results as verified employment, real interview reports, or production answer quality.

No application behavior, Python ranking code, database data, migrations, evaluation JSONL, candidate data, or Phase 4 work was changed.
