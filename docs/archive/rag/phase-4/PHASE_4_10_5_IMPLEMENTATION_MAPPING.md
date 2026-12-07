# Phase 4.10.5 - Attribution Implementation Mapping

## Scope and verification boundary

This is a read-only technical mapping of the current grounded-answer behavior to
the approved Phase 4.10.2 contract, with corrections recorded by the Phase
4.10.3 consistency review. No Java, Python, test, API, cache, prompt,
configuration, or dataset files were changed in this phase. No Maven command,
application test, database operation, external API call, import, deployment,
or live model call was run.

The canonical acceptance matrix has 39 rows. This report maps every row to
existing coverage and the additional assertion needed where existing tests
only assess evidence sufficiency rather than final answer qualification.

## Repository state

Baseline, before adding this report:

- Branch: `fix/render-ca-symlink`
- HEAD: `51514c0fc1cd80df515a652e1973dd4c3c1b0488`
- Staged paths: none
- Existing worktree: 15 modified tracked paths and 33 untracked paths
- The Phase 4.10.2 contract, Phase 4.10.3 review, Phase 4.10 implementation
  report, and Phase 4.8 report were untracked before this phase.
- The only file created by this phase is this report.

The pre-existing modified tracked paths are:

```
alumni-connect/pom.xml
alumni-connect/src/main/java/com/alumni/alumni_connect/service/GroundedAnswerValidation.java
alumni-connect/src/main/java/com/alumni/alumni_connect/service/GroundedKnowledgeAnswerService.java
alumni-connect/src/test/java/com/alumni/alumni_connect/service/GroundedKnowledgeAnswerCacheTest.java
alumni-connect/src/test/java/com/alumni/alumni_connect/service/GroundedKnowledgeAnswerServiceTest.java
mentorax-ai/README.md
mentorax-ai/app.py
mentorax-ai/semantic_ranker.py
mentorax-ai/tests/test_app.py
mentorax-ai/tests/test_semantic_ranker.py
scripts/DATASET_V2_CONTRIBUTION_IMPORT.md
scripts/import_dataset_v2_contributions.py
scripts/reconcile_dataset_v2_contributions.py
scripts/tests/test_import_dataset_v2_contributions.py
scripts/tests/test_reconcile_dataset_v2_contributions.py
```

The pre-existing untracked paths are:

```
alumni-connect/src/test/java/com/alumni/alumni_connect/service/GroundedAnswerSufficiencyServiceTest.java
alumni-connect/src/test/java/com/alumni/alumni_connect/service/GroundedAnswerValidationTest.java
alumni-connect/src/test/java/com/alumni/alumni_connect/service/Phase3KnowledgeRagEvaluationTest.java
alumni-connect/src/test/java/com/alumni/alumni_connect/service/Phase3_1KnowledgeRagEvaluationTest.java
alumni-connect/src/test/java/com/alumni/alumni_connect/service/Phase3_2EvidenceSufficiencyAuditTest.java
alumni-connect/src/test/java/com/alumni/alumni_connect/service/Phase4_10AttributionSafetyTest.java
alumni-connect/src/test/java/com/alumni/alumni_connect/service/Phase4_2AdversarialEvidenceValidationTest.java
alumni-connect/src/test/java/com/alumni/alumni_connect/service/Phase4_5ExtendedAdversarialGroundingTest.java
alumni-connect/src/test/java/com/alumni/alumni_connect/service/Phase4_8ExpandedAdversarialEvaluationTest.java
scripts/correct_rag_evaluation_v2_1.py
scripts/dataset_v2_product_company_allowlist.json
docs/archive/rag/phase-3/PHASE_3_1_EVALUATION_CORRECTION_REPORT.md
docs/archive/rag/phase-3/PHASE_3_2_EVIDENCE_SUFFICIENCY_AUDIT.md
docs/archive/rag/phase-3/PHASE_3_RAG_EVALUATION_REPORT.md
docs/archive/rag/phase-4/PHASE_4_10_2_QUESTION_SCOPE_AND_ATTRIBUTION_CONTRACT.md
docs/archive/rag/phase-4/PHASE_4_10_3_CONTRACT_CONSISTENCY_REVIEW.md
docs/archive/rag/phase-4/PHASE_4_10_ATTRIBUTION_SAFETY_IMPLEMENTATION_REPORT.md
docs/archive/rag/phase-4/PHASE_4_1_EVIDENCE_VALIDATION_REPORT.md
docs/archive/rag/phase-4/PHASE_4_2_ADVERSARIAL_VALIDATION_REPORT.md
docs/archive/rag/phase-4/PHASE_4_3_P0_REMEDIATION_REPORT.md
docs/archive/rag/phase-4/PHASE_4_4_P1_PROJECT_AND_SUMMARY_GROUNDING_REPORT.md
docs/archive/rag/phase-4/PHASE_4_5_EXTENDED_ADVERSARIAL_AUDIT.md
docs/archive/rag/phase-4/PHASE_4_6_ATTRIBUTION_REMEDIATION_REPORT.md
docs/archive/rag/phase-4/PHASE_4_7_FINAL_CODE_REVIEW_REPORT.md
docs/archive/rag/phase-4/PHASE_4_8_EXPANDED_ADVERSARIAL_EVALUATION_REPORT.md
docs/archive/rag/phase-4/PHASE_4_9_ATTRIBUTION_AND_COMPLETENESS_DESIGN.md
scripts/evaluation/rag_evaluation_v2.jsonl
scripts/evaluation/rag_evaluation_v2_1.jsonl
scripts/generate_dataset_v2.py
scripts/generate_dataset_v2_evaluation.py
scripts/tests/test_dataset_v2_evaluation.py
scripts/tests/test_generate_dataset_v2.py
scripts/validate_dataset_v2_candidate.py
```

No pre-existing changes were reverted or overwritten. A final read-only status
check is recorded in the accompanying task response.

## Actual current-code findings

### Validator and current internal representation

`GroundedAnswerValidation` has private `QuestionScope` and
`EvidenceAttribution` enums. The existing question enum calls the shared scope
`SHARED`, not `SHARED_PARTICIPATION`. The code has `Requirement`,
`QueryPlan`, and `AnswerClaim` structures, but no complete typed claim model for
subject, predicate, actor granularity, polarity, entity/company/role scope, or
list completeness. The public `KnowledgeAnswerResponse` remains free text plus
status, mode, sources, and mentors; `KnowledgeRetrievalResponse.Source` has
source metadata including company and role, but neither DTO has typed claim
attribution.

`parseQuestion` recognizes a bounded set of fact kinds, including languages,
dates, offers, preparation advice, and interviewer identity. It has no general
project-actor identity fact kind. A generic question such as "Who implemented
Project A?" therefore does not produce the actor requirement needed by the
contract. The interviewer pattern recognizes singular `interviewer` but does
not reliably recognize plural "interviewers"; "all interviewers" also has no
explicit completeness requirement.

`questionScope` is applied chiefly to programming-language questions. It uses
substring and regular-expression heuristics: actor words and `who` map to
actor identity; team/shared terms map to `SHARED`; explicit personal words,
alumnus references, and a few first-person forms map to personal; several
"which language" forms default to project fact. Consequently, "Which language
did you use?" can be treated as a project fact instead of a personal question,
while an under-specified question can be over-classified by the broad
"which language" fallback. Unknown wording does not consistently abstain at
the question-plan stage.

`evidenceAttribution` is sentence-level and checks for `someone`, colleague or
teammate terms, shared pronouns, personal pronouns plus action verbs, and a
limited named-person pattern. It preserves some unknown/passive evidence, but
has material limits:

- It classifies a sentence containing `someone` as unknown, and the language
  support method explicitly rejects that attribution even for a qualified
  project-fact question. This conflicts with approved Q10.
- `my` plus an action verb is treated as personal without verifying the
  grammatical actor. Thus "My project uses Python" can be misclassified as
  personal even though the project is the subject.
- A sentence containing both teammate/colleague and first-person claims is
  classified at sentence level, not per clause. Mixed attribution may bleed
  between claims.
- Passive and unnamed subjects generally remain unknown, but language
  matching only supports a small set of positive syntactic forms. For example,
  "Python was implemented" is not equivalent to the recognized
  "Python was used" pattern.

`supportsProgrammingLanguageQuestion` and its helper methods retain some
useful behavior: negative mentions are filtered from positive language claims,
and requested project terms can be checked against the excerpt/title. The
support logic does not form a general claim graph. Project identity uses
heuristic term matching; company metadata participates in conflict grouping,
but a company explicitly named in the question is not consistently matched
against `Source.companyName` for the supported fact. Role metadata is used by
some conflict and preparation paths, not as a general question-to-source
scope constraint.

Positive and negative language evidence are not modeled as a shared typed
polarity. The current language method can avoid turning an explicit negative
mention into a positive implementation claim and can retain a separate
positive language. It does not generally answer yes/no personal questions
from an explicit negative claim, nor prove that an unmentioned language was
not used. Existing event/date and offer logic has separate association and
polarity checks; attribution changes must not replace or weaken those checks.

### Final-answer validation and adapter behavior

`validateAnswer` validates claims parsed from the answer against the question,
the supporting source excerpts, and citation references. Provider adapter
citation checks in Groq, OpenAI, and Ollama enforce extractive/source-reference
constraints; they do not establish attribution preservation. The check can
accept a cited substring, so an answer can retain the language/project words
while dropping the source's material "my teammate", "a colleague", "we", or
"someone" qualifier. `validateAnswer` can then treat the answer's shortened
claim as project-level evidence. A citation proves which excerpt was cited,
not that the answer preserved the actor qualification.

The deterministic provider selects source-backed answer material but does not
perform an independent typed attribution comparison. It is still followed by
the service's common `validateAnswer` path. Accordingly, current provider,
fallback, and cache paths converge on the same final validator, but that
validator has the same attribution-preservation gap for each path.

### Provider, fallback, cache, and eligibility paths

```text
Fresh answer
  controller / conversation
    -> GroundedKnowledgeAnswerService.answer(question, cacheAllowed)
    -> intent routing
    -> KnowledgeRetrievalService.retrieve
       -> currently AI-eligible sources, ranked/selected
       -> post-selection recheckAiEligible
    -> assessEvidence(question, sources)
       -> insufficient/conflicting: return labeled result
       -> grounded: restrict to supporting sources
    -> generate(question, sources)
       -> configured Groq / OpenAI / Ollama adapter
          -> provider citation/source checks
       -> provider failure: deterministic fallback
       -> source recheckAiEligible after provider generation
       -> GroundedAnswerValidation.validateAnswer
          -> grounded response, conflicting response, or abstention
```

```text
Cache-eligible answer
  answer() performs retrieval and assessEvidence first
    -> cache policy decision and key
    -> validatedHit()
       -> read entry; verify key/metadata/source refs/citations
       -> recheckFreshAiEligibleKeys for current source consent/version/freshness
       -> validate cached answer against current question and sources
       -> invalid hit: invalidate and continue as a miss
    -> miss: generate() as above
    -> cacheable()
       -> validateAnswer again
       -> reject non-cacheable modes/response shapes
    -> recheckFreshAiEligibleKeys again
    -> save validated answer and source references
    -> release single-flight lease
```

The cache-hit path also calls `validateCachedAnswer` after `validatedHit`, so
the final answer is checked again before return. Invalid citation, old prompt,
or stale/revoked-source cases are invalidated or regenerated by existing
paths. Deterministic fallback outputs are not written to shared cache. The
same attribution-safe final check should remain in `validateAnswer`, and thus
apply before response, on cache writes, and on cache hits; no cache schema
change is required for internal claim parsing.

`KnowledgeContributionService` invalidates affected answers on republish,
withdrawal, and consent revocation. Invalidation is best-effort; cache reads
independently recheck eligibility/version/freshness, so correctness must not
depend on invalidation succeeding. Retrieval rechecks current AI eligibility;
generation rechecks after the provider returns; cache reads and writes also
recheck freshness. Existing consent, publication, approved-alumnus, version,
and freshness behavior is in scope only as a regression boundary and must not
be weakened.

Conversation follow-ups may be resolved by `KnowledgeConversationContextResolver`
using the latest prior user question and, for selected references, an answer
point. It resolves only recognized follow-up forms and bounds the resulting
query. The grounded-answer service receives this resolved text; otherwise a
short/ambiguous referent is not guaranteed to have sufficient context. Any
future UNKNOWN-scope handling must use only this explicit resolved context,
not infer a referent from retrieved evidence.

Human-referral and general-guidance paths are labeled separately and are not
grounded alumni-evidence claims. They should remain outside the attribution
claim validator, while still not being mislabeled as alumni-reported answers.

### Historical report reconciliation

The Phase 4.10 implementation report describes the historical Phase 4.10 run,
including its 20 passing focused cases. The present code inspection confirms
the test is sufficiency-focused and does not prove final answer qualification;
the `myProjectUsesPythonIsPersonalAndGrounded` fixture also conflicts with the
contract's grammatical-subject rule.

The Phase 4.8 report is a historical run, not a description of current code.
It recorded anonymous `someone` evidence as grounded in one earlier case and
teammate/colleague cases as insufficient under the prior semantics. Current
Phase 4.10 code instead explicitly rejects `someone` as a project-language
source while allowing some colleague project facts. The current source code,
not the older run output, is the basis for this mapping. Phase 4.8's negative,
project/entity/company, interviewer, and completeness expectations remain
important regression protections; the "all interviewers" expectation must
follow the approved completeness contract.

## Contract-to-code mapping

| Contract rule | Current responsible code | Current status | Minimum proposed location and proof |
|---|---|---|---|
| PERSONAL requires alumnus-personal evidence | `questionScope`, `evidenceAttribution`, `supportsProgrammingLanguageQuestion`, `assessEvidence` | Partial. Some explicit personal forms work; "you" and grammar are heuristic. | Replace the language-only scope heuristic with a fail-closed question plan in `GroundedAnswerValidation`; parse actor per clause. Test Q01-Q05, Q23-Q27, Q38 through both evidence and final-answer validation. |
| PROJECT_FACT may use any attribution only if final qualification is retained | `supportsProgrammingLanguageQuestion`, `validateAnswer`, `validateExtractiveCitations` | Partial. Colleague/shared/passive evidence is sometimes accepted, but anonymous evidence is rejected and final output can drop material attribution. | Match typed source and answer claims in `validateAnswer`; add safe/unsafe provider, fallback, and cached answers. Test Q06-Q10, Q28-Q30, Q34-Q35, Q39. |
| SHARED_PARTICIPATION requires explicit shared evidence | `questionScope`, `evidenceAttribution`, `supportsProgrammingLanguageQuestion` | Partial. Shared words are heuristically detected; scope naming is `SHARED`; only limited question/verb forms are recognized. | Add explicit shared scope and typed actor relation; keep team evidence distinct from personal and third-party claims. Test Q08, Q11-Q15, Q37. |
| ACTOR_IDENTITY must satisfy requested granularity | `parseQuestion`, interviewer requirements, `validateAnswer` | Missing for generic project actors. Interviewers have a narrow named-person path; no requested granularity model. | Add actor identity fact requirements and `ActorGranularity` matching for named person, relationship/role, team, alumnus, and unknown. Test Q16-Q21, Q31-Q36. |
| UNKNOWN must not be silently treated as personal/project fact | `parseQuestion`, `questionScope`, conversation context resolver | Partial. Empty plans often fail closed, but broad language defaults can over-classify. Context exists only for recognized follow-ups. | Return UNKNOWN from a general `QuestionPlan`; require an explicit referent or resolved follow-up. Test Q22 and unknown-referent conversation cases. |
| Generic "Who?" permits a qualified relationship answer only when relation is explicit | `parseQuestion`, interviewer fact support, `validateAnswer` | Missing for project actor questions; no generic role-level output check. | Add role-level claim support and require the answer to say no name is provided. Test Q18 with teammate/colleague, passive, and first-person variants. |
| Name-specific and personal-actor questions require stronger evidence | No project actor granularity representation | Missing. | Use requested actor granularity in question plan and match it to evidence; test Q19, Q36 and exact named-person evidence. |
| "Someone" supports only a qualified project fact | `evidenceAttribution`, `supportsProgrammingLanguageQuestion` | Contradictory to contract: unknown attribution is detected but rejected for all project language support. | Permit only qualified PROJECT_FACT and require unknown actor preserved in `validateAnswer`; reject personal/team/actor questions and invented role/name. Test Q05, Q10, Q15, Q20, Q39. |
| Negative evidence must not become positive evidence | `isNegatedTechnologyMention`, language extraction; separate offer/date methods | Partial. Some negative technology patterns are handled; no general polarity model or yes/no negative response support. | Add polarity to internal claims; require polarity match in answer validation. Keep existing event/date/offer implementations. Test Q23-Q28 and prior Phase 4.2/4.5/4.8 cases. |
| Project, role, company, date, and event scopes stay separate | `isSentenceWithinRequestedProject`, `projectKey`, conflict logic, date/offer/interviewer requirements | Partial. Project title and event-specific logic exist; company question matching and per-claim role scope are incomplete. | Carry entity/company/role/event/date in claims and question plan; match before support/conflict. Test Q29-Q30, Phase 4.8 E02/E03/E07/E10, Phase 4.2 and Phase 4.5 scope/date regressions. |
| Final answer must retain material attribution | `validateAnswer`, `parseAnswerClaims`, adapter citation validators | Missing as a distinct check. Citation/extractive matching does not prove qualification. | Add a separate source-to-answer attribution comparison inside `validateAnswer`, before GROUNDED. Test Q35, Q37, Q39 and all qualification variants. |
| Provider, deterministic fallback, and cached outputs use the same final rule | `GroundedKnowledgeAnswerService.generate`, `cacheable`, `validatedHit`, `validateCachedAnswer` | Shared validation path exists, but shares the same missing attribution rule. | Keep one authoritative final check in `validateAnswer`; verify on provider result, fallback result, cache write, and cache hit. Do not rely on provider prompts or adapter citation validation. |
| "All interviewers" requires completeness evidence | interviewer requirement parsing and `hasClearlyIdentifiedInterviewer` | Partial. Names/relationships can be parsed, but plural question parsing and completeness are not reliably represented. | Add `requiresCompleteSet` to question plan; require explicit "only/all" evidence for exhaustive questions. Test Q31 and Q33, preserve Q32 and Phase 4.8 C04/C10 protections. |

## Proposed minimum internal representation

Keep the representation private to the Java validator/service package. Do not
add a database column, API field, cache field, provider prompt field, or
dependency.

```text
QuestionPlan
  scope: PERSONAL | PROJECT_FACT | SHARED_PARTICIPATION
         | ACTOR_IDENTITY | UNKNOWN
  requestedSubject/predicate/object
  projectOrEntity, company, role, event/date
  requestedActorGranularity
  requiresCompleteSet
  requestedPolarity (positive, negative, either/unknown)

EvidenceClaim
  subject, predicate, object
  attribution: ALUMNUS_PERSONAL | SHARED_PARTICIPATION
               | THIRD_PARTY | UNKNOWN_OR_PASSIVE
  actor: alumnus | team | named person | relationship/role | unknown
  projectOrEntity, company, role, event/date
  polarity
  source reference (contribution id/version and evidence span)
  completeness (explicit complete / partial / unknown)

AnswerClaim
  same semantic fields as EvidenceClaim
  cited source references and answer text span
```

The parser should produce claims at clause granularity, not assign one actor to
an entire multi-clause sentence. Unknown remains unknown; `someone` is an
anonymous actor, not a teammate, colleague, or alumnus. A source excerpt and
reference remain attached to each claim. Project and company matching must be
explicit where asked; similar titles must not be treated as identity. Negative
claims remain negative and cannot be treated as absent positive facts.

This is a bounded syntactic representation, not a promise of general natural
language understanding. If subject, actor, scope, polarity, or completeness
cannot be parsed safely, return INSUFFICIENT rather than guessing.

## Final-answer qualification design

Evidence sufficiency and final-answer safety are separate checks:

1. Establish whether the source supports a fact for the question's scope.
2. Independently compare every material answer claim with its cited evidence
   claim, including actor attribution, polarity, entity/company/role, actor
   granularity, and completeness.
3. Return GROUNDED only if the answer does not broaden, drop, or change any
   material qualifier. A citation alone does not pass step 2.

Examples from the approved contract:

- Safe: "A teammate built Project A using Java. The source does not provide
  their name."
- Unsafe: "The alumnus built Project A using Java."
- Unsafe: "Project A used Java" when the answer silently drops the material
  teammate/colleague attribution.
- Safe: "The source reports that someone implemented Project A using Java,
  but does not identify who."
- Unsafe: "Rahul implemented Project A" when the source says only "someone."

The existing free-text answer API can carry qualified text, but current
validation cannot prove preservation. If typed claims cannot safely map an
answer to its evidence, abstain. Apply the same rule to provider-generated
answers, deterministic fallback answers, and cache reads/writes. Keep provider
citation checks as a defense-in-depth check, not as attribution proof.

## Test mapping for all 39 canonical acceptance rows

Existing evidence-assessment tests are useful but do not by themselves prove
the final-answer requirement. "Extend" below means assert both
`assessEvidence` and `validateAnswer`, or service output where the case
involves generation/cache behavior. Proposed tests must define exact question,
evidence, expected final status, answer text/qualification, and reason.

| Case | Existing coverage and limitation | Required executable mapping |
|---|---|---|
| Q01 | `Phase4_10AttributionSafetyTest.firstPersonImplementationIsPersonalAndGrounded` checks evidence sufficiency. | Extend with a final answer retaining the alumnus-personal actor; add provider/service assertion. |
| Q02 | `passiveProjectFactDoesNotGroundPersonalClaim` checks the personal abstention. | Retain unchanged; also assert no provider/fallback answer presents the passive fact personally. |
| Q03 | `colleagueAttributionDoesNotGroundPersonalClaim` is the analogous colleague case; Q03's exact teammate fixture is not covered there. | Add/retain teammate personal insufficiency with exact Q03 wording; assert final response abstains. |
| Q04 | `sharedParticipationDoesNotGroundIndependentAlumnusClaim` covers shared-to-independent insufficiency. | Retain unchanged and assert final answer cannot convert "we" into individual ownership. |
| Q05 | `someoneAttributionDoesNotGroundPersonalClaim` covers anonymous-to-personal insufficiency. | Retain unchanged; add final answer and no-actor-inference assertion. |
| Q06 | `passiveProjectFactCanSupportProjectLevelQuestion` covers evidence support, not answer qualification. | Extend with passive project answer that leaves actor unspecified. |
| Q07 | `colleagueAttributionPreservesProjectLevelFact` is colleague evidence assessment only; no teammate project-fact final answer. | Add exact teammate fixture and require team-mate qualification in final answer. |
| Q08 | Shared support exists in `sharedParticipationIsGroundedForTeamQuestion`, but not this project-fact wording. | Add shared-source project-fact variant and require shared wording in answer. |
| Q09 | `GroundedAnswerValidationTest.teammateAndPersonalAttributionRemainSeparated` includes personal evidence for a project-language question, but not final answer preservation. | Add exact authentication-module evidence and validate that personal attribution remains in the project-fact answer. |
| Q10 | No current support: `supportsProgrammingLanguageQuestion` rejects `someone`. | Add qualified anonymous project-fact acceptance; final answer must explicitly leave actor unidentified. |
| Q11 | `sharedParticipationIsGroundedForTeamQuestion` covers explicit "we" evidence. | Keep; add `validateAnswer` assertion that answer stays shared. |
| Q12 | No exact passive-to-team test. | Add passive evidence with SHARED question and assert INSUFFICIENT before generation. |
| Q13 | No exact third-party-to-team test. | Add teammate evidence with team question; assert no inference that the teammate acted with the alumnus's team. |
| Q14 | No exact personal-to-team test. | Add first-person-only evidence with team question; assert INSUFFICIENT absent a shared relation. |
| Q15 | No exact anonymous-to-team test. | Add `someone` evidence with team question; assert INSUFFICIENT and no team qualification. |
| Q16 | No generic project-actor identity fact support; `parseQuestion` lacks this requirement. | Add first-person actor question; answer identifies alumnus only at the supported granularity. |
| Q17 | `projectLevelUnknownAttributionQuestionAbstainsForActorIdentity` covers passive actor uncertainty. | Retain and extend to final answer explicitly stating actor is unidentified or abstaining. |
| Q18 | No generic role-level project actor test; current parser does not ground generic "Who?" for project actor. | Add teammate/colleague relationship answer and require "no name is provided." |
| Q19 | No personal-actor query with third-party evidence. | Add exact question/evidence and assert INSUFFICIENT; role-level teammate answer must not satisfy it. |
| Q20 | No anonymous actor-identity case. | Add `someone` evidence and assert no person/role is invented. |
| Q21 | No shared-to-individual actor test. | Add shared "we" evidence and assert no individual is selected from the group. |
| Q22 | `GroundedAnswerValidationTest.paraphrasedLanguageQuestionUsesTheSameTypedFact` uses a related ambiguous wording but expects GROUNDED, contrary to the approved UNKNOWN rule. | Preserve as a documented legacy disagreement; add exact Q22 and assert INSUFFICIENT. Correct the ambiguous legacy question before treating it as a valid project fact. |
| Q23 | `firstPersonNegativeJavaClaimIsInsufficient` covers negative-only language question. | Retain; ensure it does not invent a positive language and assert final status. |
| Q24 | No explicit negative yes/no answer case. | Add exact negative evidence and accept a qualified negative answer only. |
| Q25 | No explicit positive yes/no question case in Phase 4.10 coverage. | Add positive first-person answer and accept only with preserved personal attribution. |
| Q26 | No "Python does not prove not-Java" yes/no case. | Add exact evidence and assert INSUFFICIENT rather than infer a negative. |
| Q27 | `separateNegativeAndPositiveSentencesPreservePositiveClaim` covers separate negative and positive language evidence. | Retain; add final answer selecting Python and not converting the Java negation. |
| Q28 | Phase 4.8 A08 is the direct negative-Java/positive-Python passive case; `negatedJavaDoesNotSuppressPositivePythonInAnotherSentence` is related but not the exact fixture. | Keep A08 unchanged as a regression; fix positive language-first passive parsing and assert polarity in final answer. |
| Q29 | `projectLanguageFactsAreScopedToTheNamedProject` and Phase 4.8 E01/E07 cover project distinction. | Retain; assert Project A's Java does not become Project A2's language. |
| Q30 | Phase 4.8 E03 covers same project title under two companies, but not an explicit company-qualified question with competing sources. | Add direct company-to-source matching for ExampleCo and assert OtherCo Python is excluded. |
| Q31 | Phase 4.8 C10 currently has an expected-grounded legacy assertion; the approved contract requires INSUFFICIENT without completeness evidence. | Keep case and evidence; correct expected status to INSUFFICIENT before using it as a green criterion. Add explicit partial-list qualification. |
| Q32 | `GroundedAnswerValidationTest.interviewerConjunctionAndAlternativeAreDistinguished` and Phase 4.8 C04 are related but not the exact unrelated-teammate fixture. | Add exact evidence; return Rahul only, not Arjun, and do not imply exhaustive completeness. |
| Q33 | No explicit "only Rahul and Arjun" complete-list case identified. | Add exact explicit-completeness evidence and accept both names. |
| Q34 | `Phase4_10AttributionSafetyTest.colleagueAttributionPreservesProjectLevelFact` covers sufficiency only. | Keep; add final answer that retains colleague attribution. |
| Q35 | No final-answer test for omitted third-party qualification. | Add service test where the cited source is teammate evidence but answer says only "billing service used Java"; require INSUFFICIENT despite citation. |
| Q36 | No name-specific actor granularity test. | Add "Who by name?" with teammate relation and no name; require INSUFFICIENT. |
| Q37 | `sharedParticipationIsGroundedForTeamQuestion` does not test an answer that changes "we" to "I." | Add final validator/service case with shared evidence and personally attributed answer; require INSUFFICIENT. |
| Q38 | `passiveProjectFactDoesNotGroundPersonalClaim` is related but not the exact yes/no question. | Add exact Q38 personal yes/no case; require INSUFFICIENT and do not infer personal use. |
| Q39 | No final answer that invents a named/role actor from anonymous evidence. | Add answer-qualification case for "someone" evidence; answer naming teammate, colleague, or alumnus must be INSUFFICIENT. Keep distinct from Q10's qualified safe answer. |

### Required service/cache additions

Add focused tests in the existing service and cache test classes when
implementation begins:

- Third-party qualification preserved versus omitted.
- Anonymous actor preserved versus actor invented.
- Shared attribution changed to personal.
- Personal attribution changed to anonymous.
- Cached unsafe answer rejected and invalidated.
- Cache write rejects unsafe generated answer.
- Provider-generated and deterministic-fallback outputs pass through the same
  final attribution validator.
- Existing source consent, eligibility, current-version, and freshness
  revalidation remains enforced.

Relevant existing regression coverage to retain includes:

- `GroundedAnswerSufficiencyServiceTest.eligibilityRecheckStillRemovesEvidenceBeforeAResponseIsReturned`
- `GroundedKnowledgeAnswerServiceTest.revocationAfterGenerationDiscardsProviderOutputBeforeServing`
- `GroundedKnowledgeAnswerServiceTest.providerFailureFallsBackWithoutReturningRawFailureDetails`
- `GroundedKnowledgeAnswerCacheTest.revocationDuringProviderGenerationPreventsReturningOrStoringOldSourceAnswer`
- `GroundedKnowledgeAnswerCacheTest.publishingANewerVersionDuringGenerationPreventsOldVersionAnswer`
- `GroundedKnowledgeAnswerCacheTest.revokedOrStaleSourceInvalidatesCachedAnswerBeforeFallbackGeneration`
- `GroundedKnowledgeAnswerCacheTest.validatedCacheHitSkipsProviderAndPreservesCurrentAttribution`
- `KnowledgeContributionIntegrationTest.authenticationRoleConsentVersionAndRevocationAreEnforced`
- Existing `KnowledgeRetrievalServiceTest` eligibility recheck tests.

No test was run as part of this design/mapping phase.

## Minimal recommended implementation sequence

1. Resolve the legacy test conflicts before changing behavior: keep the
   explicit personal-safety expectations; correct ambiguous standalone
   language questions to UNKNOWN/INSUFFICIENT; correct Phase 4.8 C10 to
   INSUFFICIENT unless the source explicitly marks the list complete. Do not
   weaken Phase 4.2, 4.5, 4.6, 4.8, or cache regressions.
2. Add private `QuestionPlan`, `EvidenceClaim`, and `AnswerClaim` types and
   explicit scope/attribution/polarity/actor-granularity/completeness enums in
   `GroundedAnswerValidation`. Keep the current API and persisted shapes.
3. Parse each relevant evidence clause independently. Fail closed on ambiguous
   actors, project names, company/role scope, compound questions, and
   unresolved pronouns. Retain the existing date, offer, and interviewer
   relation logic and route those fact kinds through regression tests.
4. Implement contract-directed evidence matching: personal requires personal;
   shared requires explicit shared; project fact can use any attribution only
   when qualification is preserved; actor identity requires requested
   granularity; anonymous evidence is project-fact-only.
5. Add a separate final-answer attribution/polarity/scope comparison in
   `validateAnswer`. An answer claim must be no broader than its cited evidence.
   If it cannot be compared safely, return INSUFFICIENT.
6. Verify that `generate`, deterministic fallback, `cacheable`, `validatedHit`,
   and `validateCachedAnswer` all use this same final check. Keep adapter
   citation checks, consent/eligibility revalidation, invalidation, cache
   schema, and cache persistence behavior intact.
7. Implement and run the 39-case acceptance mapping, followed by the named
   Phase 4.2/4.5/4.6/4.8, P0/P1, Phase 3/3.1/3.2, provider, service, and cache
   regression selectors in offline Maven mode. This phase did not run them.

## Risks and unresolved technical decisions

- **Regex/syntactic false positives:** First-person pronouns may occur in
  unrelated clauses; `my project` must not imply that the alumnus used the
  project's technology. A bounded clause parser may still misread coordination.
- **False abstentions:** Unknown grammar, contractions, passive variants,
  possessives, and implied subjects may fail closed. This is safer than
  ownership invention but can reduce answer coverage.
- **Multi-sentence attribution:** Current sentence-level parsing can misapply
  a nearby actor across clauses. Need tests for attribution changes across
  sentences and independent claims in one contribution.
- **Compound questions:** A single response may request different scopes,
  entities, or polarities. Current `QueryPlan` supports multiple requirements
  unevenly; whether to support all compound forms or abstain on unsupported
  forms remains an implementation choice.
- **Pronouns and referents:** Only recognized conversation follow-ups get
  contextualized. Decide whether every ambiguous pronoun must abstain or can
  be resolved from the bounded prior-question context. Do not infer the
  referent from evidence.
- **Multiple/similar projects:** Term overlap can conflate projects. Exact
  identity matching and company-qualified project association need bounded
  rules; do not treat similarity as identity.
- **Company and role scoping:** Current metadata participates in conflict
  grouping but not every direct question-to-source match. Define when an
  omitted company/role is a valid unscoped request versus an ambiguity.
- **Conflicting contributions:** Existing conflict checks must retain source,
  project, company, and role boundaries. A mixed-attribution source must not
  be made conflicting merely because its separate clauses have different
  actors.
- **Actor and interviewer completeness:** A relationship can support generic
  "Who?" at role level only with explicit no-name wording. Named-person,
  personal-actor, and "all interviewers" requests require stronger evidence.
  The syntax that proves a complete list (for example, explicit "only") needs
  a small documented grammar; absence of additional names is not completeness.
- **Negative claims:** Distinguish an explicit negative from an absent
  positive mention, and preserve the polarity through answer validation.
  Conflicts between positive and negative reports need to follow existing
  source-scope conflict rules.
- **No semantic entailment from extraction:** Substring/extractive citations
  establish textual provenance only. They do not prove the paraphrase entails
  the evidence, preserves attribution, or matches event/entity scope.
- **Can the current answer validator prove attribution without typed claims?**
  No reliable proof is available from the current `AnswerClaim` and cited
  substring alone. Typed internal source and answer claims are the minimal
  proposed representation; ambiguous mappings must abstain.
- **Cache compatibility:** Existing cache records have no typed claim data.
  Cache hits must be revalidated against current source excerpts using the
  same final validator. Keep schema unchanged; reject/invalidate answers that
  fail the new check rather than trusting historical citation metadata.
- **Legacy expectations:** `GroundedAnswerValidationTest.paraphrasedLanguageQuestionUsesTheSameTypedFact`
  and Phase 4.8 C10 conflict with the approved scope/completeness contract.
  The Q22/C10 behavior is settled by the canonical contract, but any broader
  changes to legacy data or unsupported question grammar should be reviewed
  before implementation.

No Phase 4.11 work is included or authorized by this mapping.
