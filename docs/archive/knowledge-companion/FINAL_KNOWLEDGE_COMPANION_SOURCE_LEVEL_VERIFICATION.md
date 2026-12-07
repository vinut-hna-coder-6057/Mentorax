# Final Knowledge Companion Source-Level Verification

## Scope and method

This review independently traced the source and tests for the Knowledge Companion RAG implementation. It did not rely on the earlier completion report as proof. No external AI provider, production database, credential, or personal database was accessed.

Review scope included:

- `KnowledgeQuestionRequirementPlanner.java`
- `GroundedAnswerValidation.java`
- `GroundedKnowledgeAnswerService.java`
- `KnowledgeRetrievalService.java`
- `KnowledgeAnswerCachePolicy.java`
- `KnowledgeContributionService.java`
- `KnowledgeConversationService.java`
- `KnowledgeConversationContextResolver.java`
- Groq, OpenAI, Ollama, and deterministic providers
- cache, retrieval, provider, planner, attribution, privacy, and conversation tests

## Verified implementation matrix

| Requirement | Implementation | Tests | Result |
|---|---|---|---|
| Mandatory multi-part requirements are retained | `KnowledgeQuestionRequirementPlanner.splitRequestClauses`, `parseClause`, `combineRequestClauses`, and `build` preserve ordered clauses and requirement IDs. `GroundedAnswerValidation.parseQuestion` maps the planner output and `validateAnswer` requires every requirement to have a supporting cited answer claim. | `evidenceAndAnswerCoverageRequireEachRequestedInterviewFact`, `recognizesTwoPartQuestionsInRequestOrder`, `recognizesThreePartQuestions`, planner multi-part tests | **Verified** |
| Alternatives do not silently lose independent requirements | `parseAlternative` records unparsed prefixes/remainders and `combineRequestClauses` returns `UNRESOLVED` for unrepresentable combinations. `parseClause` also records unsupported OR relationships. `parseQuestion` fails closed when the plan is unresolved. | `alternativeRequestsRemainUnresolvedInsteadOfDroppingRequests`, `comparisonAndAlternativeDimensionsAreUnresolved`, alternative and mixed relationship planner tests | **Verified** |
| Comparison project attribution is retained | `projectScope` extracts named projects. `parseQuestion` expands comparison requirements into separate project-scoped technology and outcome requirements. `supportsProjectDimension` requires the evidence sentence to match the named project and rejects other explicitly named projects. | `projectComparisonCoverageKeepsEachDimensionBoundToItsProject`, `comparisonScopeContainsOnlyNamedProjects`, project-comparison and project-mismatch validation tests | **Verified with limitation** |
| Evidence for one requirement cannot satisfy another | `assessCoverage` assesses each `Requirement` separately. `validateAnswer` separately matches answer claims to the requirement and source version. The extractive validator accepts only source-version tokens present in the provided evidence. | `answerCannotUseOneRequirementSourceToClaimAnotherRequirement`, `evidenceCoverageSeparatesRequirementsAndReportsIrrelevantSourcesAndConflicts`, attribution-safety tests | **Verified** |
| Missing or conflicting evidence abstains safely | `assessEvidence` returns `PARTIALLY_SUPPORTED`, `NO_EVIDENCE`, `INSUFFICIENT`, or `CONFLICTING`. `GroundedKnowledgeAnswerService.answer` returns insufficient/conflicting responses and never generates a grounded answer for incomplete evidence. | `evidenceAndAnswerCoverageRequireEachRequestedInterviewFact`, conflict tests, eligibility-recheck tests | **Verified** |
| Answer claims and citations are evidence-bound | `validateExtractiveCitations` permits only known source versions and requires claims to occur in cited source text. `validateAnswer` additionally maps claims to planned requirements and rejects missing or misattributed requirements. | `GroundedAnswerValidationTest`, `GroundedAnswerSufficiencyServiceTest`, provider tests, adversarial grounding suites | **Verified** |
| Unsupported extra claims and incomplete answers are rejected | Provider output is extractively validated; each answer claim must be copied from a cited source. Final requirement coverage requires every planned requirement to be answered. | `assertMixedClaimAnswerIsRejected`, omitted-clause tests, wrong-citation tests, cache invalidation tests | **Verified** |
| Groq, OpenAI, Ollama, and deterministic fallback use final validation | Groq, OpenAI, and Ollama validate extractive citations in their provider implementations. `GroundedKnowledgeAnswerService.generate` calls `GroundedAnswerValidation.validateAnswer` for configured providers and deterministic fallback. Provider exceptions fall back to deterministic and the fallback is validated again. | Groq/OpenAI/Ollama provider tests, `eligibilityRecheckStillRemovesEvidenceBeforeAResponseIsReturned`, provider fallback and cache tests | **Verified** |
| Cache entries are revalidated | `validatedHit` checks source set, answer, citations, evidence status, cache schema/prompt/provider/model, answer completeness, and fresh consent eligibility. Cache writes call `cacheable` and `recheckFreshAiEligibleKeys`. | `GroundedKnowledgeAnswerCacheTest` and `KnowledgeAnswerCachePolicyTest`, especially cached eligibility, freshness, malformed-entry, and incomplete-answer tests | **Verified** |
| Private 1:1 messages are not evidence | `KnowledgeRetrievalService` retrieves only `KnowledgeContributionService.listAiEligible` records and exact-version rechecks. `KnowledgeConversationService` stores companion conversation messages separately and passes only the resolved question to `GroundedKnowledgeAnswerService(..., false)` for retrieval. Private 1:1 chat services were not found in the Knowledge Companion retrieval path. | `KnowledgeConversationContextResolverTest`, retrieval tests, service privacy/error tests | **Verified** |
| Discover Alumni and MentorDiscovery fallback remain separate | `QuestionIntentClassifier` routes explicit alumni/human requests to `humanFallback`, which calls `MentorDiscoveryService`. Knowledge evidence retrieval is separate and only reached for eligible RAG intents. | `QuestionIntentClassifierTest`, `GroundedKnowledgeAnswerServiceTest` human fallback tests | **Verified** |
| Existing API and Flutter contracts remain compatible | Existing `/api/knowledge/companion/conversations` and `/api/knowledge/companion/answer` methods remain in use. Flutter calls the same endpoints and consumes the existing `content`, `sources`, `evidenceStatus`, `answerMode`, and `mentors` fields. | Backend controller/service tests and Flutter source-level integration checks | **Verified with limitation** |

## Exact source references

### Planner

- `KnowledgeQuestionRequirementPlanner.plan`: class lines 112-136.
- `KnowledgeQuestionRequirementPlanner.splitRequestClauses`: class lines 420-437.
- `KnowledgeQuestionRequirementPlanner.parseClause`: class lines 317-350.
- `KnowledgeQuestionRequirementPlanner.parseAlternative`: class lines 181-230.
- `KnowledgeQuestionRequirementPlanner.parseCoordinatedAttributes`: class lines 352-407.
- `KnowledgeQuestionRequirementPlanner.projectScope`: class lines 715-724.
- `KnowledgeQuestionRequirementPlanner.QuestionPlan.uncertain`: class lines 755-757.

The implementation conservatively marks mixed or unrepresentable relationships unresolved. It retains recognized requirements where possible and records unsupported text. Requirement IDs and ordering are deterministic.

### Evidence sufficiency and answer completeness

- `GroundedAnswerValidation.validateExtractiveCitations`: lines 126-162.
- `GroundedAnswerValidation.assessEvidence`: lines 164-211.
- `GroundedAnswerValidation.validateAnswer`: lines 215-256.
- `GroundedAnswerValidation.assessCoverage`: lines 269-292.
- `GroundedAnswerValidation.parseQuestion`: lines 327-418.
- `GroundedAnswerValidation.supports`: lines 603-637.
- `GroundedAnswerValidation.supportsProjectDimension`: lines approximately 746-763.
- `GroundedAnswerValidation.claimSupports`: lines 843-852.

The coverage model contains requirement ID/type/scope, evidence status, answer status, exact contribution/version evidence references, answer references, conflict references, irrelevant references, and unsupported text.

### Live request and cache flow

- `GroundedKnowledgeAnswerService.answer`: lines 71-217.
- `GroundedKnowledgeAnswerService.validatedHit`: lines 220-276.
- `GroundedKnowledgeAnswerService.generate`: lines 279-355.
- `GroundedKnowledgeAnswerService.retrieveForRequirements`: lines 357-386.
- `GroundedKnowledgeAnswerService.validateCachedAnswer`: lines 388-402.
- `GroundedKnowledgeAnswerService.cacheable`: lines 405-416.
- `GroundedKnowledgeAnswerService.humanFallback`: lines 545-553.

The live flow retrieves, sufficiency-checks, conflict-checks, generates, validates, and rechecks eligibility. Cached answers are invalidated instead of bypassed.

### Consent and retrieval

- `KnowledgeContributionService.listAiEligible`: lines 398-414.
- `KnowledgeContributionService.recheckAiEligible`: lines 417-440.
- `KnowledgeContributionService.recheckFreshAiEligibleKeys`: lines 443-470.
- `KnowledgeRetrievalService.retrieve`: lines 57-119.
- `KnowledgeRetrievalService.source`: lines 166-181.

The SQL eligibility boundary requires published status, both student visibility and AI retrieval consent, an approved alumni owner, and an exact published version.

### Conversation privacy and API

- `KnowledgeConversationService.ask`: lines 107-165.
- `KnowledgeConversationContextResolver.resolve`: lines 16-43.
- `KnowledgeConversationController`: companion conversation and message endpoints.
- `KnowledgeRetrievalController.answer`, retrieval and companion answer endpoints.
- Flutter `app_repository.dart`: methods at lines 41-74.

## Test names and exact counts

### Final focused rerun

Command:

```text
.\mvnw.cmd -o "-Dtest=KnowledgeQuestionRequirementPlannerTest,GroundedAnswerValidationTest,GroundedAnswerSufficiencyServiceTest,GroundedKnowledgeAnswerServiceTest,GroundedKnowledgeAnswerCacheTest" test
```

| Suite | Tests | Failures | Errors | Skipped |
|---|---:|---:|---:|---:|
| `KnowledgeQuestionRequirementPlannerTest` | 81 | 0 | 0 | 0 |
| `GroundedAnswerValidationTest` | 56 | 0 | 0 | 0 |
| `GroundedAnswerSufficiencyServiceTest` | 30 | 0 | 0 | 0 |
| `GroundedKnowledgeAnswerServiceTest` | 12 | 0 | 0 | 0 |
| `GroundedKnowledgeAnswerCacheTest` | 35 | 0 | 0 | 0 |
| **Combined** | **214** | **0** | **0** | **0** |

Relevant test names include:

- `evidenceAndAnswerCoverageRequireEachRequestedInterviewFact`
- `evidenceCoverageSeparatesRequirementsAndReportsIrrelevantSourcesAndConflicts`
- `answerCannotUseOneRequirementSourceToClaimAnotherRequirement`
- `projectComparisonCoverageKeepsEachDimensionBoundToItsProject`
- `eligibilityRecheckStillRemovesEvidenceBeforeAResponseIsReturned`
- `cachedMixedPersonalAndTeammateClaimsAreInvalidatedBeforeReturn`
- `cacheHitForUnrelatedRecommendationIsRevalidatedAndInvalidated`
- `providerExceptionFallsBackWithoutLeakingDetails`
- `recognizesTwoPartQuestionsInRequestOrder`
- `recognizesThreePartQuestions`
- `comparisonAndAlternativeDimensionsAreUnresolved`
- `comparisonScopeContainsOnlyNamedProjects`

Additional focused adversarial suites passed in the broad run:

- `GroqGroundedAnswerProviderTest`: 11
- `OllamaGroundedAnswerProviderTest`: 5
- `OpenAiGroundedAnswerProviderTest`: 4
- `Phase3_2EvidenceSufficiencyAuditTest`: 13
- `Phase4_10AttributionSafetyTest`: 20
- `Phase4_11TypedAttributionValidationTest`: 22
- `Phase4_2AdversarialEvidenceValidationTest`: 26
- `Phase4_5ExtendedAdversarialGroundingTest`: 24
- `Phase4_8ExpandedAdversarialEvaluationTest`: 65

### Broad offline backend rerun

Command:

```text
.\mvnw.cmd -o test
```

Result:

- Tests: 871
- Failures: 0
- Errors: 2
- Skipped: 11

The two errors were:

- `FreshMySqlMigrationTest.knownFailedLegacyV2AfterNormalizedV1IsRepairedAndMigrated`
- `FreshMySqlMigrationTest.freshMySqlSchemaMigratesAndPassesHibernateValidation`

Both errored on MySQL `Communications link failure`; they were not assertion failures.

Other skipped tests included MySQL lifecycle and external/local service guards, including `OllamaGroundedAnswerProviderLocalTest`.

## Defects found and fixes

No concrete reproducible source defect was found in the requested implementation surfaces that could safely be fixed without weakening validation or changing unresolved behavior.

No implementation, test, or provider setting was changed during this review.

This result does not claim that every possible natural-language question is handled semantically. The planner is bounded and intentionally fail-closes unknown constructions.

## Prior report accuracy

The prior completion report is substantially accurate for the implementation, test counts, privacy boundary, and infrastructure limitation.

Corrections or clarifications:

- `GroundedKnowledgeAnswerService` contains a clearly labeled `GENERAL_GUIDANCE` path for general knowledge and career-search intents. That path is intentionally not an alumni-grounded RAG answer and can use general provider output without source citations. It should not be counted as evidence-grounded output.
- The comparison implementation retains project names and per-project dimensions, but it does not model named-person project associations beyond the existing project evidence and attribution checks. Questions that mention persons or project ownership ambiguously should remain unresolved or insufficient rather than be inferred.
- The Flutter API integration is source-level compatible, but no live Flutter device or live backend run was performed.
- The broad suite count is accurate: 871 tests, 0 failures, 2 infrastructure errors, 11 skipped.

## Consent and privacy findings

Verified:

- Retrieval only enumerates and rechecks AI-eligible alumni contributions.
- Eligibility requires published status, approved alumni owner, student visibility consent, and AI retrieval consent.
- Cache hits and writes recheck exact contribution versions and freshness.
- Revoked or stale sources are not returned or reused.
- Private 1:1 chat/message repositories are separate from Knowledge Companion contribution retrieval.
- `KnowledgeConversationContextResolver` only resolves a bounded follow-up query and does not return private conversation records as evidence.
- The Knowledge Companion stores conversation source references, but its evidence remains exact eligible contribution versions.
- The human fallback calls `MentorDiscoveryService` only and is labeled `DISCOVER_ALUMNI` or human follow-up; it does not feed private chats into the knowledge retrieval evidence set.

No evidence was found of private 1:1 message text being used as RAG evidence, embedding source, training source, analytics, or fallback evidence.

## Remaining limitations

- General guidance is a separate, explicitly labeled non-alumni-guidance path.
- Named-person ownership of projects is not represented as a dedicated structured requirement; ambiguity is fail-closed rather than inferred.
- The deterministic planner is not general natural-language semantic verification.
- Retrieval is bounded to the existing candidate cap and five sources per requirement query.
- Full semantic entailment and “answer addressed all implicit meaning” are not mathematically proven.
- Live Groq, OpenAI, and Ollama calls were not made.
- The Ollama local test was skipped.
- Isolated MySQL migration verification was unavailable.
- Production database, cache, provider, and deployment behavior were not verified.
- Flutter live integration was not executed.

## Final status

**VERIFIED WITH LIMITATIONS**

The implementation is internally consistent and the focused RAG suite passes. Evidence eligibility, requirement coverage, final answer completeness, provider/fallback consistency, cache revalidation, API compatibility, and privacy boundaries are source-level verified. Live MySQL migration, external providers, production infrastructure, and production behavior remain unverified.
