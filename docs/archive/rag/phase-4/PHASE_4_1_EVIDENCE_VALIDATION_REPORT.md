# Phase 4.1 — Evidence Sufficiency Validation

## 1. Root cause addressed

The prior answer path established that a returned sentence was extractive and
cited an eligible source/version, but never checked whether it answered the
student's question. A generally relevant interview excerpt could therefore
be labeled `ALUMNI_REPORTED_EVIDENCE` in response to a request for an offer
date, an interviewer identity, or an offer decision. A cache hit could also
avoid any later question-to-evidence check.

The change adds a deterministic, question-aware check before provider
generation and after every generated or cached answer. It retains the existing
extractive citation/source-version validation; neither a citation nor a
relevant excerpt alone establishes sufficiency.

## 2. Validation design

`GroundedAnswerValidation` defines the internal results
`GROUNDED`, `PARTIALLY_SUPPORTED`, `INSUFFICIENT`, `CONFLICTING`, and
`NO_EVIDENCE`.

* `assessEvidence(question, sources)` maps recognized questions to typed
  requirements, then checks the retrieved excerpts for direct, typed support.
* `validateAnswer(question, answer, sources)` first requires sufficient
  evidence, then parses the answer's cited claims, checks each citation against
  its source/version and extractive text, and verifies that the claims address
  the question's requirements.
* Question types not recognized by the finite rule set are conservatively
  treated as insufficient.
* Compound requests are represented as multiple requirements. Missing one
  requirement yields `PARTIALLY_SUPPORTED`; the API does not expose a safe
  partial-answer contract, so the service abstains and explains that evidence
  supports only part of the question.
* Contradictory recognized facts for the same company/role/title are reported
  as conflicting rather than silently selecting one.

For recognized patterns, the validator covers offer/interview dates, named
interviewers, offer outcomes, programming languages, interview preparation,
explicit alumni advice, selected topical questions, technology-role
questions, and limited interview/project summaries. Programming-language
claims require a language-use construction; advice requires an advice cue in a
relevant category; topical claims require a configured topic alias and a
relation cue. Interviewer identity now requires an explicitly labeled,
capitalized name rather than a generic role such as “the recruiting panel.”

This is a bounded deterministic safeguard, not a general natural-language
entailment system. Unsupported patterns abstain. See limitations below for
remaining false-positive and false-negative risks.

## 3. Execution path and integration

```text
KnowledgeRetrievalController.answer
  -> GroundedKnowledgeAnswerService.answer(question, allowSharedCache)
     -> QuestionIntentClassifier.classify
     -> KnowledgeRetrievalService.retrieve(question, ..., limit=5)
        -> existing AI-eligibility and consent filtering
        -> existing lexical ranking / optional semantic reranking
        -> existing selected-source eligibility recheck
     -> existing minimum-relevance filter
     -> GroundedAnswerValidation.assessEvidence
        -> insufficient / partial: existing abstention response
        -> conflicting: neutral CONFLICTING_REPORTS response
        -> grounded: continue
     -> existing conflict check
     -> optional cache lookup
        -> existing cache/source checks
        -> GroundedKnowledgeAnswerService.validateCachedAnswer
     -> configured GroundedAnswerProvider.generate
        -> provider's existing extractive citation/source-version validation
     -> existing AI-eligibility recheck
     -> GroundedAnswerValidation.validateAnswer
        -> GROUNDED: ALUMNI_REPORTED_EVIDENCE
        -> CONFLICTING: CONFLICTING_REPORTS
        -> otherwise: INSUFFICIENT_EVIDENCE
        -> invalid provider output: deterministic fallback, then same validation
     -> existing valid-answer-only cache write
     -> KnowledgeAnswerResponse

Conversation:
  KnowledgeConversationService.ask
    -> KnowledgeConversationContextResolver.resolve
    -> GroundedKnowledgeAnswerService.answer(contextualizedQuestion, false)
       (shared cache remains bypassed)
```

In `GroundedKnowledgeAnswerService.generate`, a
`GroundedInsufficientEvidenceException` becomes an abstention. Other provider
runtime failures and invalid/unsupported claims can use the deterministic
provider, but that output passes the same final question-aware check. If it
does not pass, the service abstains; it is not returned as a source dump.
Source eligibility is rechecked after generation as before.

Cache behavior was not redesigned. Cache policy, keys, store, schema, TTL,
eligibility checks, and invalidation were not changed. The narrow
`validateCachedAnswer` call applies the same final answer check to a cache hit,
so a cached citation cannot bypass the new question-aware safeguard.

General guidance with no retrieved alumni sources remains a separate,
explicitly labeled `GENERAL_GUIDANCE` path; it is not represented as
alumni-grounded evidence.

## 4. Provider behavior

Groq, OpenAI, and Ollama continue to use their existing provider-specific
prompt construction and parsing, and each applies the shared
`GroundedAnswerValidation.validateExtractiveCitations` check to grounded
output. The service now applies the common question-aware `validateAnswer`
check after any provider returns and after deterministic fallback.

* Valid, extractive claims with valid source/version references can proceed to
  question-aware validation.
* Unsupported facts, missing/invalid citations, malformed responses, and
  empty responses do not pass as grounded answers.
* A provider's explicit insufficient-evidence signal is returned as an
  abstention. Other provider failures can try deterministic fallback, which
  must independently pass the same validator.
* A refusal is not treated as an answer merely because it has a citation.
  If it is not a valid supported claim, it is rejected or the final response
  abstains.
* Exact offer-date and offer-outcome claims cannot be created from general
  interview advice because the pre-generation evidence requirements fail.

Provider adapters were tested with mocked HTTP responses; service behavior
was tested with mocked providers. No provider endpoint was contacted.

## 5. Evidence-sufficiency scenarios

The focused validator tests exercise:

| Scenario | Result |
|---|---|
| Exact offer-date question; only interview-preparation evidence | `INSUFFICIENT`; no provider generation is needed |
| Programming language explicitly stated as Java | `GROUNDED` with valid citation |
| Paraphrased language question; evidence says backend was implemented in Java | `GROUNDED` |
| General advice request; two excerpts explicitly give advice | `GROUNDED`, with both citations |
| Interview date present but interviewer name absent | `PARTIALLY_SUPPORTED`; service abstains rather than returning a partial fact |
| Same-project Java/Python reports | `CONFLICTING`; service does not silently choose one |
| Offer-outcome question; only resume advice available | `INSUFFICIENT` |
| Empty evidence list | `NO_EVIDENCE` |
| Correct citation to irrelevant evidence | `INSUFFICIENT` |
| Generic interviewer role rather than named identity | `INSUFFICIENT` |
| Missing or invalid source reference | `INSUFFICIENT` |
| Refusal text presented as an answer claim | `INSUFFICIENT` |

`Phase3_2EvidenceSufficiencyAuditTest` also retains regressions for missing
dates, interviewer identities, and offer outcomes; provider refusal/failure
paths; invalid citations; and cache bypass prevention.

## 6. Cache and eligibility safety

`GroundedKnowledgeAnswerService.answer` still uses the existing retrieval
eligibility checks and relevance threshold. The post-generation
`recheckAiEligible` remains in place. The cache path still checks current
source versions and freshness, and writes remain restricted to eligible,
validated grounded answers; deterministic fallback is not stored as a
provider-grounded cache result.

The question-aware check now also guards a valid-looking cached answer against
its current question. Focused cache tests verify safe abstention for a blank
provider response, no cache write for fallback/abstention, and existing
eligibility/invalidation behavior. These are unit tests with mocked cache and
contribution services; no real database was used.

No consent, publication, ownership, or eligibility rule was changed. No
synthetic contribution was imported or published, and no private conversation
was used as evaluation or retrieval data.

## 7. Files changed

Modified:

* `alumni-connect/src/main/java/com/alumni/alumni_connect/service/GroundedAnswerValidation.java`
* `alumni-connect/src/main/java/com/alumni/alumni_connect/service/GroundedKnowledgeAnswerService.java`
* `alumni-connect/src/test/java/com/alumni/alumni_connect/service/GroundedKnowledgeAnswerServiceTest.java`
* `alumni-connect/src/test/java/com/alumni/alumni_connect/service/GroundedKnowledgeAnswerCacheTest.java`
* `alumni-connect/src/test/java/com/alumni/alumni_connect/service/Phase3_2EvidenceSufficiencyAuditTest.java`

Created:

* `alumni-connect/src/test/java/com/alumni/alumni_connect/service/GroundedAnswerValidationTest.java`
* `alumni-connect/src/test/java/com/alumni/alumni_connect/service/GroundedAnswerSufficiencyServiceTest.java`
* `docs/archive/rag/phase-4/PHASE_4_1_EVIDENCE_VALIDATION_REPORT.md` (this report)

The Phase 3, 3.1, and 3.2 reports and evaluation datasets were not modified.
Pre-existing worktree changes, including `alumni-connect/pom.xml` and
unrelated Python/scripts files, were left untouched.

## 8. Verification

Exact command:

```powershell
.\alumni-connect\mvnw.cmd -o -f .\alumni-connect\pom.xml "-Dtest=GroundedAnswerValidationTest,GroundedAnswerSufficiencyServiceTest,GroundedKnowledgeAnswerServiceTest,GroundedKnowledgeAnswerCacheTest,KnowledgeAnswerCachePolicyTest,GroqGroundedAnswerProviderTest,OpenAiGroundedAnswerProviderTest,OllamaGroundedAnswerProviderTest,OllamaGroundedAnswerProviderLocalTest,Phase3KnowledgeRagEvaluationTest,Phase3_1KnowledgeRagEvaluationTest,Phase3_2EvidenceSufficiencyAuditTest" test
```

Result: **84 tests, 0 failures, 0 errors, 1 skipped; BUILD SUCCESS**.
The skipped test is the local Ollama-model test; it was not run against a live
model. Both Phase 3 and Phase 3.1 offline evaluation tests and the Phase 3.2
audit tests passed. The Phase 3/3.1 runners use the existing synthetic
candidate fixture and mocked eligibility boundary; they do not import data.

`git diff --check` passed with no whitespace errors. A separate trailing
whitespace check of this untracked report also returned no matches. Git emitted
only existing line-ending conversion warnings for unrelated dirty files.

## 9. Limitations, risks, and recommendations

**Verified:** the prior extractive-citation-only gap is closed for the tested
question types; unsupported exact facts abstain before provider generation,
and every grounded provider/fallback/cache answer reaching the service
response must satisfy the question-aware check. Eligibility rechecks remain
in place.

**Not proven:** this is not a formal entailment proof and does not guarantee
correctness for every natural-language phrasing. The supported question
patterns and topic aliases are finite; paraphrases outside them may abstain.
Conversely, an overly broad recognized pattern or a coincidental contextual
phrase could still create a false positive, especially for open-ended
summaries and company-topic questions. Capitalization requirements can reject
valid names, and conflict grouping by company/role/title can miss conflicts
when metadata differs or flag reports about distinct projects sharing those
fields. Multi-language contributions are conservatively treated as
conflicting when the same project key contains multiple languages.

Prioritized recommendations (not implemented):

1. **High:** collect adversarial, synthetic tests for near-miss dates,
   similarly named people, negated offer outcomes, and broad company/project
   summaries before expanding any recognized pattern.
2. **High:** consider a reviewed, structured fact-slot representation for
   dates, identities, outcomes, and technology details if the product needs
   reliable coverage beyond this finite deterministic rule set.
3. **Medium:** add curated paraphrase tests for follow-up questions and
   supported topic aliases; keep unknown or ambiguous requests on the
   abstention path.
4. **Medium:** monitor abstention and conflict rates using privacy-safe
   aggregate metrics; do not log question text or evidence to diagnose them.

No second model call, retrieval/ranking/threshold change, schema/migration,
cache-policy change, provider configuration change, external call, deployment,
or Phase 4.2 work was performed.
