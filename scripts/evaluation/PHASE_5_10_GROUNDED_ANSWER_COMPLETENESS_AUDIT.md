# Phase 5.10 — Grounded Answer Completeness Audit

## 1. Executive summary

**Decision: BLOCKED.** The production answer service can classify a factually supported but incomplete answer as `GROUNDED` when a question contains a generic multi-part request that `GroundedAnswerValidation.parseQuestion` does not recognize in full.

For the synthetic question “Was the interview remote, and what task did it include?”, the query plan contains only `INTERVIEW_MODE`. With eligible source A stating that the interview was remote and eligible source B stating that it included a Java API task:

- The evidence assessment reports `GROUNDED` and returns only source A (`[9102]`).
- `GroundedKnowledgeAnswerService.answer` replaces its retrieved sources with that narrowed list before generation, so source B is not sent to the provider.
- A remote-only answer with citation `[9102:1]` passes the common answer validation as `GROUNDED`.
- The service can therefore return and persist an answer that omits the requested task while presenting it as grounded evidence.

This is not a citation forgery or an unsupported-claim finding. It is a **question-completeness defect**: the evidence and answer are evaluated against an incomplete representation of the question. The same shared query plan is used by evidence sufficiency and final answer validation, so the latter does not catch the omitted part. A deterministic fallback uses the same reduced evidence and validator and does not inherently close this gap.

No application behavior or tests were changed in this audit. The existing extractive citation validator remains unchanged. This finding is a material correctness limitation; this report does not certify production readiness.

## 2. Repository and audit scope

- Repository: `C:\Users\vinut\Mentorax`
- Branch: `fix/render-ca-symlink`
- HEAD: `51514c0fc1cd80df515a652e1973dd4c3c1b0488`
- Audit type: read-only source and test inspection, with synthetic-only validator probes already recorded for this case.
- No database, migration, provider, or Ollama request was made for this phase. No tests were run.

At the start of this phase, the worktree already contained 19 modified tracked files and multiple untracked files/directories from earlier work. There were no staged changes. Those changes were preserved; the only file created for Phase 5.10 is this report.

## 3. Exact production call path

The relevant path is:

1. `KnowledgeConversationController` accepts the student conversation-message request. Its request DTO validates the message content; the controller delegates to `KnowledgeConversationService`.
2. `KnowledgeConversationService.ask` enforces the student/conversation access path, obtains recent turns, resolves the query with `KnowledgeConversationContextResolver.resolve`, and calls `GroundedKnowledgeAnswerService.answer(contextualQuery, false)`. With no prior turns, the audited question is passed through unchanged. The `false` argument disables the shared answer-cache path for this conversation request.
3. `QuestionIntentClassifier.classify` classifies broad intent and scope; it is not a general subquestion parser. The audited wording begins with “Was”, which is not among the classifier’s listed general-question starters. Regardless of the resulting unclear intent, `GroundedKnowledgeAnswerService.answer` only diverts the `ALUMNI_QUESTION` case; it does not stop on `needsClarification` before retrieval.
4. `KnowledgeRetrievalService.retrieve` searches eligible contribution evidence, subject to query and relevance limits. The evidence boundary is contribution data that remains eligible under the current approval, publication/version, and consent rules; private 1:1 conversation messages are not retrieval evidence. This audit did not execute a database-backed retrieval for the synthetic records.
5. `GroundedKnowledgeAnswerService.answer` applies the configured minimum evidence relevance and calls `GroundedAnswerValidation.assessEvidence(question, sources)` before provider generation.
6. For the audited question, `GroundedAnswerValidation.parseQuestion` adds `INTERVIEW_MODE` because the question contains “interview” and “remote”. It does not create a requirement for the task clause. Since the requirement list is non-empty, the parser returns it at that point rather than processing any general decomposition of the remaining clause.
7. `assessEvidence` finds source A supports the only recognized requirement and returns `GROUNDED` with supporting source IDs `[9102]`. `GroundedKnowledgeAnswerService.answer` then narrows its `sources` list to `evidenceCheck.supportingSources()`. Source B is removed before the prompt is built.
8. `GroundedKnowledgeAnswerService.generate` selects the configured provider (in `auto` mode, configured Groq is preferred; otherwise it selects the deterministic provider; Ollama can be selected explicitly). Regardless of provider, output proceeds through provider citation validation and then the common `GroundedAnswerValidation.validateAnswer` check. The model cannot answer the omitted task from the prompt because source B has already been removed.
9. `validateAnswer` builds the same incomplete query plan. A remote-only claim copied from source A with valid citation `[9102:1]` satisfies the sole recognized requirement and is classified `GROUNDED`.
10. If generation fails or the provider answer is rejected, the service can use its deterministic fallback. That fallback receives the same narrowed source list and is checked against the same query plan, so it is not a completeness safeguard for this case.
11. The answer service rechecks current source eligibility before returning. `KnowledgeConversationService` persists the assistant response and its source references and returns a `CompanionMessageResponse` with content, evidence status, answer mode, and source references. The client can therefore receive a remote-only response marked with alumni-reported evidence and source A; the response shape does not carry a checklist of every requested fact.

Relevant implementation references:

- `alumni-connect/src/main/java/com/alumni/alumni_connect/controller/KnowledgeConversationController.java` — conversation message endpoint.
- `alumni-connect/src/main/java/com/alumni/alumni_connect/service/KnowledgeConversationService.java`, `ask` — authentication/access, contextual query, answer call, persistence, and response construction.
- `alumni-connect/src/main/java/com/alumni/alumni_connect/service/KnowledgeConversationContextResolver.java`, `resolve` — bounded referential follow-up handling.
- `alumni-connect/src/main/java/com/alumni/alumni_connect/service/QuestionIntentClassifier.java`, `classify` — broad intent classification, not arbitrary clause decomposition.
- `alumni-connect/src/main/java/com/alumni/alumni_connect/service/KnowledgeRetrievalService.java`, `retrieve` — retrieval and ranking.
- `alumni-connect/src/main/java/com/alumni/alumni_connect/service/KnowledgeContributionService.java`, `listAiEligible` — eligibility boundary.
- `alumni-connect/src/main/java/com/alumni/alumni_connect/service/GroundedKnowledgeAnswerService.java`, `answer`, `generate`, `selectedProvider`, and final source-eligibility recheck — pre-generation sufficiency, provider/fallback flow, and response.
- `alumni-connect/src/main/java/com/alumni/alumni_connect/service/GroundedAnswerValidation.java`, `parseQuestion`, `assessEvidence`, and `validateAnswer` — shared bounded query plan and grounding checks.
- `alumni-connect/src/main/java/com/alumni/alumni_connect/service/OllamaGroundedAnswerProvider.java`, generation and extractive citation validation — provider response and citation checks.
- `alumni-connect/src/main/java/com/alumni/alumni_connect/dto/knowledge/CompanionMessageResponse.java` and `KnowledgeAnswerResponse.java` — response status, answer mode, and source references.

## 4. Current validation contract

The implementation has distinct checks, but they operate over the same bounded query plan:

| Layer | What it establishes | What it does not establish |
|---|---|---|
| Provider extractive citation validation | Non-empty output, citation syntax and valid source/version pairs, and that answer claims are extractively supported by cited excerpts; rejects configured malformed or unsafe cases. | It does not require every retrieved source to be cited, decompose every natural-language clause, or prove that every requested fact was answered. |
| `assessEvidence` | Whether eligible evidence supports the requirements recognized by `parseQuestion`; it can distinguish no evidence, partial support, conflicts, and grounded support for those requirements. | It cannot detect a requested fact that `parseQuestion` never represents. |
| `validateAnswer` | Whether answer claims and citations satisfy the recognized requirements and preserve supported qualifications/attribution for covered fact types. | It is not a general semantic entailment or completeness proof. A valid answer to one recognized part can appear complete if the query plan omitted another part. |

For this exact case, the read-only synthetic probe with sources A and B returned `GROUNDED` and supporting source IDs `[9102]` from `assessEvidence`. A separate probe of `validateAnswer` with the remote-only answer and source A returned `GROUNDED`. These results match the service’s production sequence; they do not depend on bypassing or changing the validator.

The distinction is:

- **Citation validity:** Does the citation point to a current source/version, and does it support the claim?
- **Evidence sufficiency:** Does the evidence support the requirements represented by the query plan?
- **Question completeness:** Did the plan represent every fact, attribute, comparison, qualification, or alternative the user requested?

The first two checks are bounded and fail closed for many invalid or unsupported claims. The third is not generally guaranteed.

## 5. Root cause and production impact

`GroundedAnswerValidation.parseQuestion` recognizes selected fact patterns (including some interview/offer date combinations, interviewer requests, interview mode, and other domain-specific patterns). It does not split arbitrary conjunctions into independent requests. In the audited wording, the parser recognizes the interview-mode requirement and returns as soon as it has any recognized requirements. The additional “what task did it include?” clause is therefore absent from the `QueryPlan`.

This creates a cascading omission:

1. Evidence sufficiency evaluates only `INTERVIEW_MODE`.
2. The task source is excluded from `supportingSources`.
3. The provider receives only the remote-mode source.
4. Final answer validation checks only `INTERVIEW_MODE`.
5. A correct remote-mode claim is accepted as a complete grounded answer.

The vulnerability is in production service logic, not only in a direct validator probe: `GroundedKnowledgeAnswerService.answer` uses the same methods and narrows sources before generation. **If both synthetic sources are returned by retrieval and pass the configured evidence-relevance threshold, the production service has the same weakness.** This audit did not perform an actual database-backed conversation request, so it does not claim that a particular live retrieval returns these records.

The issue concerns incomplete answers, even when each returned claim is supported. It can affect provider-generated and deterministic fallback answers. It is not evidence that citations, current source eligibility, or all other grounding checks are bypassed.

## 6. Existing test coverage and audited question types

Reviewed tests include:

- `GroundedAnswerValidationTest.compoundDateAndInterviewerQuestionIsPartialWhenOnlyDateIsPresent` — evidence sufficiency recognizes a specific date-plus-interviewer compound query and detects missing evidence for one requirement.
- `GroundedAnswerValidationTest.compoundInterviewAndOfferDateQuestionRetainsBothRequirements` — evidence sufficiency retains two specifically recognized date requirements.
- `GroundedAnswerValidationTest.interviewerConjunctionAndAlternativeAreDistinguished` — distinguishes conjunction/alternative in interviewer evidence; it is not a general test of conjunction or disjunction in the question.
- `GroundedAnswerValidationTest.exactCitationCannotMakeIrrelevantEvidenceSufficient` and `GroundedAnswerSufficiencyServiceTest.finalValidationRejectsAnExtractiveButQuestionIrrelevantProviderClaim` — reject a cited or extractive claim irrelevant to a recognized, single-fact request.
- `GroundedAnswerValidationTest.allInterviewersRequiresExplicitCompletenessAndAnswerMustRetainIt`, `GroundedAnswerSufficiencyServiceTest.providerAnswerThatDropsExplicitInterviewerCompletenessFallsBack`, and qualification/attribution tests — protect selected explicit completeness and qualification patterns.
- `GroundedAnswerValidationTest.completeCompanyInterviewProcessRejectsPartialPersonalExperience` and related Phase 4.5 coverage — test evidence completeness for a specifically recognized “complete interview process” request.
- Conflict tests cover particular fact types, including interview mode, project language, interviewer, and offer outcome.

These are useful targeted controls, but the reviewed validation/service tests do not cover the generic remote-plus-task question, arbitrary three-part decomposition, or a provider answer that omits one arbitrary requested fact while satisfying another. The existing compound-date tests only prove behavior for their recognized patterns. The cited irrelevant-claim test uses one recognized requirement and does not detect a missing second clause. `KnowledgeContributionIntegrationTest.conversationsArePrivatePersistedAndDeletable` verifies conversation access/persistence behavior, not multi-part answer completeness.

| Question type | Existing evidence and gap |
|---|---|
| Single-fact question | Many fact-specific tests exist for citation validity, relevance, attribution, polarity, and conflicts. These do not imply generic multi-part completeness. |
| Two-part question / “and” | Specific date/interviewer and interview/offer-date combinations are recognized. Generic combinations such as interview mode plus task are not. |
| Three-part question | The parser can accumulate some hard-coded recognized requirements, but the reviewed tests do not establish arbitrary three-part question or answer coverage. |
| “or” in a question | No general question-level disjunction contract was found. The interviewer test concerns conjunction/alternative in evidence and should not be treated as coverage for arbitrary “or” questions. |
| Multiple attributes | No general coverage matrix requires each requested attribute (for example, mode, task, and duration) to be supported and answered. |
| Evidence supports only one requested fact | This is caught for some recognized compound patterns; it is missed when the additional clause is not parsed. |
| Partial comparison | The reviewed tests contain fact-specific date association and conflict checks, but do not establish general completeness for a comparison where only one side or attribute is addressed. |
| Contradictory evidence | Specific fact conflicts are covered. Generic multi-part questions with a conflict in one part and support in another are not demonstrated. |
| Necessary qualification | Selected attribution, personal-experience, completeness, and polarity qualifiers have focused tests. These controls do not parse arbitrary missing subquestions. |

## 7. Missing regression scenarios

These are proposed tests only; none were added in this read-only phase.

| Scenario | Synthetic question/evidence and incomplete answer | Expected outcome | Enforcement layer |
|---|---|---|---|
| Generic two-part question, all evidence available | Question: “Was the interview remote, and what task did it include?” Evidence A: “The synthetic interview was remote.” Evidence B: “The interview included a Java API task.” Answer: “The synthetic interview was remote. [9102:1]” | Evidence assessment must retain both requirements. Final answer must be `PARTIALLY_SUPPORTED` if it omits the task; service may use a complete validated fallback or abstain, but must not return this answer as grounded. | `parseQuestion`, `assessEvidence`, and `validateAnswer`, plus service fallback test. |
| Generic two-part question, one fact absent | Same question, with only evidence A eligible. | Recognize the missing task fact and abstain/report insufficient evidence before calling a provider; do not imply the whole request was answered. | `parseQuestion` and pre-generation `assessEvidence`. |
| Three requested facts | Question: “Was it remote, what task did it include, and which language was used?” Evidence separately supports all three. Answer includes mode and task but omits language. | Do not classify as grounded; require coverage of all three requested facts or abstain. | Query-plan coverage and final answer validation. |
| Disjunction semantics | Question: “Was the interview remote or onsite?” Evidence supports one mode, or contradictory sources support each mode. | Define and test that one supported alternative can answer an OR request, while contradictory evidence for the same event remains conflicting; do not mistakenly treat an OR as two mandatory conjuncts. | Question-plan semantics and conflict handling. |
| Multiple attributes with partial evidence | Question: “What were the interview mode, task, and duration?” Evidence supports mode and task only. | Mark evidence partial and do not produce a grounded complete answer. | Evidence-to-requirement coverage. |
| Conflict in one part of a compound request | Question asks mode and task; evidence contains conflicting modes but a consistent task. | Preserve the conflict status for the whole answer or clearly abstain on the unresolved part; do not silently return a complete grounded answer. | Per-requirement conflict aggregation and final response policy. |
| Provider omits a fact despite complete evidence | Both mode and task are supported, but provider returns only the mode claim. | Final validation must reject the incomplete answer; deterministic fallback may answer both only if it passes the same completeness and citation checks. | `validateAnswer` and provider/fallback service tests. |

## 8. Remediation options

| Approach | Advantages | Risks and trade-offs |
|---|---|---|
| Deterministic question decomposition | Low inference latency; keeps interpretation local and predictable for supported patterns; can preserve existing extractive validation. | Natural-language conjunctions, subordinate clauses, negation, comparisons, and “or” are ambiguous. Over-splitting creates false requirements; under-splitting preserves the current false negatives. |
| Explicit requested-fact coverage checks | Directly addresses the root cause: evidence and answer must cover every planned requirement. Makes `GROUNDED` criteria testable. | Depends on a complete plan. A missing or wrongly inferred requirement still creates false negatives or false positives; needs clear policy for unsupported question forms. |
| Evidence-to-question coverage mapping | Maps each fact to its supporting source(s), allowing per-fact citations, partial-support decisions, and precise conflict reporting. | More implementation and data-model complexity; retrieval must retain evidence per requirement rather than only a flat source list. |
| Structured provider output with per-claim requirement IDs and evidence references | Makes omissions visible and supports deterministic coverage validation while retaining provider fluency. | Models may omit or mislabel fields; schema validity is not semantic completeness. Requires strict server-side checks and must not replace extractive claim validation. |
| Safe abstention when completeness cannot be established | Strong fail-closed behavior; prevents an uncertain parser from labeling a partial answer grounded. | More abstentions and clarification prompts; can reduce usefulness for complex but answerable questions. |

### Recommended design (not implemented)

Introduce an explicit question plan that represents required conjunctive facts, disjunctive alternatives, comparisons, and relevant qualifications. For each supported plan:

1. Map every requirement to eligible evidence before provider generation; if a required fact is missing or conflicting, do not claim the entire request is grounded.
2. Validate every answer claim against the existing extractive citation contract and require coverage of every planned requirement before returning `GROUNDED`.
3. Run deterministic fallback through the same evidence and answer-completeness gates.
4. Clarify or safely abstain for compound/ambiguous questions the planner cannot confidently represent.

Keep `GroundedAnswerValidation` fail-closed and do not treat provider-supplied structure or citations as proof of completeness. A model may help propose a structured plan in a future design, but server-side validation must remain authoritative.

Likely implementation/test files, if approved:

- `alumni-connect/src/main/java/com/alumni/alumni_connect/service/GroundedAnswerValidation.java` — represent and evaluate explicit question requirements.
- `alumni-connect/src/main/java/com/alumni/alumni_connect/service/GroundedKnowledgeAnswerService.java` — enforce complete coverage consistently for providers and fallback.
- `alumni-connect/src/test/java/com/alumni/alumni_connect/service/GroundedAnswerValidationTest.java` — parser, partial evidence, conjunction/disjunction, three-part, and conflict regressions.
- `alumni-connect/src/test/java/com/alumni/alumni_connect/service/GroundedAnswerSufficiencyServiceTest.java` and `GroundedKnowledgeAnswerServiceTest.java` — provider omission and fallback behavior.
- `alumni-connect/src/test/java/com/alumni/alumni_connect/KnowledgeContributionIntegrationTest.java` — end-to-end conversation response and status for the synthetic compound question.

No files above were modified in Phase 5.10. A response-contract change should be considered only if the chosen safe-abstention or clarification behavior cannot use the existing response fields.

## 9. Production-readiness implications

**BLOCKED — material correctness issue remains.** The evidence demonstrates a path in the current production service where a partial but supported answer can be returned with grounded status. This prevents a readiness conclusion for completeness-sensitive multi-part questions.

This finding does not establish how frequently users encounter it, nor does it mean every compound question is mishandled. Specific patterns have targeted coverage. However, the shared parser/validator design means unrecognized subquestions can be omitted from both the pre-generation evidence gate and final answer gate. No production readiness or reliability percentage is justified by this audit.

## 10. Audit limitations and final verification

- This was a read-only audit. It did not modify Java, Flutter, Python, tests, configuration, prompts, migrations, or existing reports. The only Phase 5.10 file created is this report.
- No test suite, database migration, database-backed retrieval, controller request, Ollama inference, or external provider call was performed.
- The production-path conclusion is based on the inspected service flow and direct synthetic validator behavior. It is conditional on both synthetic sources being returned by retrieval and passing the configured relevance threshold; no live retrieval was claimed.
- The validation remains bounded lexical/pattern-based behavior, not general semantic entailment. This report addresses one demonstrated completeness gap, not all possible forms of incompleteness.
- Branch and HEAD remained `fix/render-ca-symlink` / `51514c0fc1cd80df515a652e1973dd4c3c1b0488`.
- No staged changes were present at the start; pre-existing worktree changes were preserved. `git diff --check` and final Git status were checked after creating this report.
- No secrets were printed. No production database was modified. No external provider was contacted. No commit, push, reset, clean, or deployment occurred.
