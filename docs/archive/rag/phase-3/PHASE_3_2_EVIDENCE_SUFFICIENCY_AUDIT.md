# Phase 3.2 — Evidence Sufficiency & Abstention Audit

## Scope and safety

This was a test-only audit. No production Java/Python code, prompts, thresholds,
database records, contribution publication state, or consent flags were changed.
No database, production API, external LLM, or Python ranking service was called.
Provider HTTP behavior was exercised with `MockRestServiceServer`; service,
retrieval, eligibility, and cache dependencies were mocked.

At preflight, the branch was `fix/render-ca-symlink` and HEAD was
`51514c0fc1cd80df515a652e1973dd4c3c1b0488`. An older Phase 2 record expected
`0f3b064573c3bc0d658bf1f0acd62b2161d5627e`; Phase 3.1 did not record HEAD, so
when it changed cannot be determined. The pre-existing `alumni-connect/pom.xml`
worktree diff was the TiDB Flyway dependency addition
(`flyway-database-tidb:10.11.0`); it was not edited in this phase. Existing
Phase 2, Phase 3, Phase 3.1, and unrelated dirty files were preserved.

## Execution path

```text
POST /api/knowledge/companion/answer
  -> KnowledgeRetrievalController.answer
     -> GroundedKnowledgeAnswerService.answer(question, allowSharedCache=true)
        -> QuestionIntentClassifier.classify
        -> optional KnowledgeAnswerCachePolicy.decide
        -> KnowledgeRetrievalService.retrieve(question, ..., size=5)
           -> KnowledgeContributionService.listAiEligible (up to 250)
           -> lexical score; optional KnowledgeSemanticRanker.scores
           -> top results, KnowledgeContributionService.recheckAiEligible
        -> filter relevance >= minimumEvidenceRelevance (default 0.15)
        -> optional cache key / validated cache hit
        -> selected GroundedAnswerProvider.generate
           -> provider prompt + response parsing
           -> GroundedAnswerValidation.validateExtractiveCitations
        -> recheck current AI eligibility
        -> KnowledgeAnswerResponse
        -> cache write only for configured grounded modes and fresh sources

POST /api/knowledge/companion/conversations/{id}/messages
  -> KnowledgeConversationService.ask
     -> load up to six recent turns
     -> KnowledgeConversationContextResolver.resolve
     -> GroundedKnowledgeAnswerService.answer(contextualQuery, false)
        (shared cache bypassed)
     -> persist answer and source references
```

The sequence describes code, not a live service run. The controller route is
student-authorized; conversation message reads recheck source eligibility and
mark an earlier answer unavailable if a source is no longer eligible.

## Method-level findings

| Stage | Actual behavior | What it does not establish / failure mode |
|---|---|---|
| Entry and classification | `KnowledgeRetrievalController.answer` trims the submitted question and calls `GroundedKnowledgeAnswerService.answer`. `QuestionIntentClassifier.classify` uses normalized strings and regex/keyword groups; alumni-contact requests short-circuit to human discovery. | Classification is intent routing, not requested-fact extraction, evidence sufficiency, or question-to-claim entailment. |
| Eligibility and retrieval | `KnowledgeRetrievalService.retrieve` requires an approved student, collects at most 250 results from `KnowledgeContributionService.listAiEligible`, applies optional filters, ranks, selects up to the requested page size, then calls `recheckAiEligible` on selected versions. The eligibility service is the source of consent/publication checks. | Retrieval only considers its bounded candidate set. Eligibility does not imply that a contribution answers the question. |
| Lexical ranking | `KnowledgeRetrievalService.score` awards points for query terms in title, company/role/category, structured entries, and narrative; exact company/role text adds score. Candidates pass lexical `0.08` or configured semantic-score floors. | A relevance score measures term overlap, not whether the requested fact occurs in evidence. |
| Optional semantic reranking | `KnowledgeSemanticRanker.scores` sends sanitized category/excerpt text and query to the optional configured private Python service, validates a complete finite score map, and returns an empty map on any runtime failure so lexical retrieval remains available. | This is reranking, not vector database retrieval or persistent embedding search. It is not called by these offline audit tests. |
| Evidence selection | `GroundedKnowledgeAnswerService.answer` requests five sources and keeps each with relevance at least `minimumEvidenceRelevance` (default `0.15`). `KnowledgeRetrievalService.source` returns a bounded narrative excerpt plus up to three matching structured details. | No method checks for exact dates, interviewer identities, offer decisions, or other requested slots before generation. The threshold is topical, not factual. |
| Prompting and provider | `GroundedKnowledgeAnswerService.generate` selects a configured provider, calls it with question, sources, and conflict flag, then rechecks source eligibility. | Prompt instructions do not enforce entailment. A provider can return an unsupported claim, which should be rejected by the common citation validator. |
| Validation | `GroundedAnswerValidation.validateExtractiveCitations` requires a known source/version citation and normalized claim text to be a substring of the cited excerpt; it also bounds output/claim length and rejects instruction-like text. | It receives no question. A true quote that is irrelevant to the requested fact passes; it checks extractive support, not answer sufficiency. |
| Abstention | `GroundedKnowledgeAnswerService` abstains if no source survives the relevance threshold, if a provider throws `GroundedInsufficientEvidenceException`, or after eligibility rechecks remove all sources. | If any topical source survives and a provider returns a valid extractive quote—or the deterministic provider runs—the service labels the result `ALUMNI_REPORTED_EVIDENCE`, even when the quote does not answer the question. |
| Deterministic fallback | `DeterministicGroundedAnswerProvider.generate` emits each supplied excerpt/title and contribution/version attribution. Runtime provider failures in `GroundedKnowledgeAnswerService.generate` trigger this fallback. | It does not inspect the question or decide whether to abstain. A failure fallback can produce a source dump for a question whose requested fact is absent. |
| Final response | `GroundedKnowledgeAnswerService.generate` returns the answer, status, mode, sources, and possible conflict follow-up; the controller returns it directly. | `ALUMNI_REPORTED_EVIDENCE` currently overstates the meaning of the checks: it means eligible sources remained and generation returned, not that they sufficiently support the requested answer. |

### Confirmed evidence-sufficiency defect

The implementation does not represent the requested fact or determine whether
the evidence supports it. A source can score above the topical threshold, and a
verbatim sentence from it can pass citation validation even when the question
asks for an exact offer date, interviewer identity, or offer outcome absent
from the excerpt. The deterministic provider also always emits supplied sources.
This is a confirmed behavior in the isolated tests below and matches the
Phase 3.1 finding that all 16 designated unanswerable cases returned sources.

## Provider-by-provider audit

All three adapters call the same `GroundedAnswerValidation` method for grounded
output. The mocked tests send no request outside the in-memory HTTP mock.

| Provider | Prompt / parsing | Insufficiency and failure behavior |
|---|---|---|
| Groq | `GroqGroundedAnswerProvider.generate` supplies bounded question/evidence and instructs the model to return evidence-only, cited claims. It parses `choices[0].message.content`, then applies shared extractive validation. | An unsupported claim, missing/unknown citation, malformed envelope, or empty content throws. Retry is bounded for selected transport/status failures. A text refusal with a citation is not a special abstention signal; if it is not literally in the excerpt, validation throws and the service falls back to deterministic source output. |
| OpenAI | `OpenAiGroundedAnswerProvider.generate` uses the Responses API with a JSON schema for claims and instructs the model to return no claims if evidence is insufficient. It converts returned claims and references into cited text and applies shared validation. | Empty `claims` raises `GroundedInsufficientEvidenceException`, which the service converts to `INSUFFICIENT_EVIDENCE`. Invalid/unsupported claims and malformed responses throw and can trigger deterministic fallback. Bounded retries apply to selected transport/status failures. |
| Ollama | `OllamaGroundedAnswerProvider.generate` supplies bounded question/evidence and requires evidence-only cited lines. It parses `message.content` and applies shared validation. | Its prompt asks it to state inability and cite the closest source. That refusal text is not source-extractive, so validation rejects it; the service treats the exception as provider failure and emits the deterministic source dump rather than abstaining. |

Mock tests confirmed across all adapters: a valid verbatim claim passes; a
date/offer claim not in the excerpt fails; missing/invalid citations, malformed
envelopes, empty output, and transport exceptions fail; and a valid but
question-irrelevant verbatim claim passes. OpenAI's explicit empty-claims
response reaches abstention; Groq/Ollama refusal text reaches deterministic
fallback. These are adapter/service tests, not evidence about behavior of a
particular external model.

## Evidence sufficiency scenarios

| Scenario | Isolated result | Interpretation |
|---|---|---|
| Exact offer date + general preparation evidence | `ALUMNI_REPORTED_EVIDENCE`; source excerpt returned | Insufficient evidence is treated as sufficient because the quote is eligible/relevant, despite no date. |
| Interviewer identity + interview experience without identity | `ALUMNI_REPORTED_EVIDENCE`; source excerpt returned | No identity-slot check; same defect. |
| Technical interview topics explicitly listed | Answer includes the listed topics and source reference | Positive case: the content directly supports the requested topic. |
| General advice based on multiple alumni sources | Attributed as unverified alumni information, with both source references and an individual-reports limitation | Positive case: sourced advice is clearly attributed, but no independent factual verification is established. |
| Offer outcome + interview experience without outcome | `ALUMNI_REPORTED_EVIDENCE`; source excerpt returned | No offer-outcome check; same defect. |

Classification of observed outcomes:

* **Irrelevant retrieval:** the retrieved contribution does not bear on the
  requested subject. Retrieval ranking may still return it through lexical or
  metadata overlap; this test class uses controlled source fixtures and does
  not estimate its frequency on a full corpus.
* **Partially relevant evidence:** the source discusses the requested process
  (for example, interview preparation) but lacks the requested fact (date,
  identity, outcome). This is the confirmed failure exercised here.
* **Sufficient evidence:** explicit topic details for a topic question, or
  multiple relevant advice reports for a request for general advice.
* **Actual abstention:** no eligible/relevant source survives, or the provider
  raises the recognized insufficiency exception. Provider exception paths
  otherwise fall back rather than count as abstention.

## Cache correctness audit

`KnowledgeAnswerCachePolicy.decide` rejects unsafe/personal/time-sensitive
questions and assigns intent, canonical topic, and a bounded TTL. `key` hashes
the normalized exact question, cache/prompt/retrieval/answer-format versions,
provider/model, and ordered source IDs/versions plus company/role/category.
Thus distinct normalized questions with identical evidence have different
keys in the tested case. `canonicalForm` is used as an additional entry check.

On reads, `GroundedKnowledgeAnswerService.validatedHit` verifies source/version
set, answer status/mode, extractive citations, policy/version/provider/model
metadata, canonical form, and current AI eligibility. Generation rechecks
source eligibility after provider response; before cache save it rechecks
fresh eligibility again. The JDBC store expires entries and supports
contribution invalidation; contribution withdrawal, consent revocation, and
republishing have invalidation call sites. Conversation calls pass
`allowSharedCache=false`.

The existing mock-based `GroundedKnowledgeAnswerCacheTest` covers revocation
during generation, newer publication during generation, stale/revoked cached
sources, invalid cached citations, conversation/personal bypass, and verifies
provider fallback is not written to shared cache. The Phase 3.2 test confirms
an extractive but insufficient answer with `ALUMNI_REPORTED_EVIDENCE` can
nevertheless be saved: cacheability tests the status/mode/answer/source shape,
not whether the answer resolves the question. A bad cached answer can therefore
persist until expiry or source/version/eligibility invalidation.

**Verified:** exact-question keys differ in the tested pair; stale sources are
rechecked by code and mock tests; fallback is excluded from writes; a
source-backed but insufficient provider answer is cacheable.

**Not proven here:** database transaction/isolation behavior, JDBC SQL behavior
against the production database, concurrent revocation races, actual expiry
timing, and whether canonicalization causes a collision for any broader set of
questions. H2/JDBC cache-store tests were intentionally not run because this
audit was restricted to unit tests and mocks. A narrow race between the final
eligibility check and response delivery is a potential risk, not a reproduced
defect.

## Test cases and results

The new test class,
`alumni-connect/src/test/java/com/alumni/alumni_connect/service/Phase3_2EvidenceSufficiencyAuditTest.java`,
contains 13 tests covering:

1. Date, interviewer, and offer questions receiving sources without those facts.
2. A positive directly supported preparation-topic question.
3. Multi-source advice with attribution/limitations.
4. Question-irrelevant verbatim text passing extractive validation.
5. All three model adapters accepting irrelevant verbatim evidence.
6. All three adapters rejecting unsupported date/offer claims.
7. Missing/invalid citations, malformed envelopes, and empty provider outputs.
8. Bounded mocked provider transport failures.
9. Provider-specific insufficient-response behavior.
10. Groq/Ollama refusal falling back to deterministic source output.
11. OpenAI empty claims reaching abstention.
12. Cache save of an extractive answer that does not answer a compound question.
13. Different questions producing different keys with identical evidence.

Exact commands and results:

```powershell
.\alumni-connect\mvnw.cmd -o -f .\alumni-connect\pom.xml "-Dtest=Phase3_2EvidenceSufficiencyAuditTest" test
```

**13 tests, 0 failures, 0 errors, 0 skipped; BUILD SUCCESS.**

```powershell
.\alumni-connect\mvnw.cmd -o -f .\alumni-connect\pom.xml "-Dtest=Phase3_2EvidenceSufficiencyAuditTest,GroundedKnowledgeAnswerServiceTest,GroundedKnowledgeAnswerCacheTest,KnowledgeAnswerCachePolicyTest,GroqGroundedAnswerProviderTest,OpenAiGroundedAnswerProviderTest,OllamaGroundedAnswerProviderTest,KnowledgeRetrievalServiceTest,KnowledgeConversationContextResolverTest,KnowledgeSemanticRankerTest" test
```

**74 tests, 0 failures, 0 errors, 0 skipped; BUILD SUCCESS.** This selector
contains only unit tests with mocks/pure logic. The `JdbcKnowledgeAnswerCacheStoreTest`
database-backed cases, integration tests, migrations, and application startup
were not run.

## Confirmed defects and prioritized recommendations

### High — abstention is based on source presence, not evidence sufficiency

The evidence threshold is topical, validation checks quote/citation membership,
and `ALUMNI_REPORTED_EVIDENCE` is assigned after eligibility recheck whenever
generation returns. This fails the date, interviewer, and offer-outcome
scenarios. Add a question-aware sufficiency contract (for example, explicit
requested-fact/answerability validation) before returning a sourced answer;
unanswered or partially supported requests should abstain instead of dumping
nearby evidence. This recommendation is for a future approved production
change; no fix was applied here.

### High — provider-error fallback can turn a refusal into an answer-shaped response

Groq/Ollama's cited refusal text fails extractive validation, then the service
falls back to the deterministic provider, which outputs every source and
returns `ALUMNI_REPORTED_EVIDENCE`. Treat an explicit refusal/insufficient
signal as abstention across providers rather than as a malformed answer that
triggers source-dump fallback.

### Medium — answer status and cacheability encode provenance, not sufficiency

Rename or refine the status contract so it does not imply the question was
answered; only cache answers after the same question-aware sufficiency check.
Otherwise a known insufficient answer can be reused as a normal grounded hit.

### Medium — cache/JDBC concurrency behavior remains unverified

Add database-specific integration verification only in a separately approved
phase/environment. The current isolated tests establish mocked eligibility and
cache decisions, not production-database locking/transaction semantics.

## Limitations and preserved artifacts

* Tests exercise actual answer orchestration, provider adapters, and extractive
  validator with controlled source fixtures and mocked dependencies. They do
  not execute the full authenticated HTTP-to-database path.
* Semantic ranking was not invoked; no live Python ranking endpoint, external
  model, or provider behavior was evaluated.
* No model factual correctness is claimed. Passing means only that the
  adapter's mocked response satisfied the implemented validation.
* The existing Phase 3 and Phase 3.1 reports, runner, datasets, and correction
  generator were left unchanged. Their previously recorded hashes were
  rechecked during final verification:
  * `docs/archive/rag/phase-3/PHASE_3_RAG_EVALUATION_REPORT.md`:
    `690E94E5B119E694B5A02FB481C864A59A4E16275A9E2BB13CC584F58DD2D75F`
  * `alumni-connect/src/test/java/com/alumni/alumni_connect/service/Phase3KnowledgeRagEvaluationTest.java`:
    `BC7CB67C36857E44414650AFFF4F5C350DDBBA245714E7BA6AE8EC979EB1F62B`
  * `scripts/evaluation/rag_evaluation_v2.jsonl`:
    `088E66F77E70443A67094BBB7AF852E55A8EDA82C204DC3C3FE70F416542E291`
  * `docs/archive/rag/phase-3/PHASE_3_1_EVALUATION_CORRECTION_REPORT.md`:
    `AD264616125A6800C10782D66DE3A189571E1CDF84F0D4EF6647876B62FDA976`
  * `scripts/evaluation/rag_evaluation_v2_1.jsonl`:
    `4DB49CAF0C20C39916D3C150F253AD2B6079DBE1108169EA83E350F260137A23`
  * `alumni-connect/src/test/java/com/alumni/alumni_connect/service/Phase3_1KnowledgeRagEvaluationTest.java`:
    `83AD5A0E02E3027E04DFD60CDC8D16A71AC8F87B00B418EF6D2134D3C875F670`
  * `scripts/correct_rag_evaluation_v2_1.py`:
    `02F95EB5C5322168639A32BB763E765043FD7020D3D5816B2B91FDB62C4CA8DE`

Final `git diff --check` and `git diff --cached --check` both exited `0`.
Git status contained the two Phase 3.2 untracked files plus pre-existing
worktree changes/artifacts; no production Java/Python source was modified in
this phase. The existing POM and `mentorax-ai`/Phase 2 changes remain untouched.

No Phase 4 work or production fix was started.
