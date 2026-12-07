# Phase 4.10 - Attribution-Safe Claim Parsing

## 1. Repository state

- Branch: `fix/render-ca-symlink`
- HEAD: `51514c0fc1cd80df515a652e1973dd4c3c1b0488`
- Staged paths: none
- The validator changes, Phase 4.10 test, and this report were already present
  in the worktree when this task began. No production or test source was
  changed during this task.
- Existing worktree changes were preserved.

Tracked unstaged paths at task start:

- `alumni-connect/pom.xml`
- `alumni-connect/src/main/java/com/alumni/alumni_connect/service/GroundedAnswerValidation.java`
- `alumni-connect/src/main/java/com/alumni/alumni_connect/service/GroundedKnowledgeAnswerService.java`
- `alumni-connect/src/test/java/com/alumni/alumni_connect/service/GroundedKnowledgeAnswerCacheTest.java`
- `alumni-connect/src/test/java/com/alumni/alumni_connect/service/GroundedKnowledgeAnswerServiceTest.java`
- `mentorax-ai/README.md`
- `mentorax-ai/app.py`
- `mentorax-ai/semantic_ranker.py`
- `mentorax-ai/tests/test_app.py`
- `mentorax-ai/tests/test_semantic_ranker.py`
- `scripts/DATASET_V2_CONTRIBUTION_IMPORT.md`
- `scripts/import_dataset_v2_contributions.py`
- `scripts/reconcile_dataset_v2_contributions.py`
- `scripts/tests/test_import_dataset_v2_contributions.py`
- `scripts/tests/test_reconcile_dataset_v2_contributions.py`

Untracked paths at task start:

- `alumni-connect/src/test/java/com/alumni/alumni_connect/service/GroundedAnswerSufficiencyServiceTest.java`
- `alumni-connect/src/test/java/com/alumni/alumni_connect/service/GroundedAnswerValidationTest.java`
- `alumni-connect/src/test/java/com/alumni/alumni_connect/service/Phase3KnowledgeRagEvaluationTest.java`
- `alumni-connect/src/test/java/com/alumni/alumni_connect/service/Phase3_1KnowledgeRagEvaluationTest.java`
- `alumni-connect/src/test/java/com/alumni/alumni_connect/service/Phase3_2EvidenceSufficiencyAuditTest.java`
- `alumni-connect/src/test/java/com/alumni/alumni_connect/service/Phase4_10AttributionSafetyTest.java`
- `alumni-connect/src/test/java/com/alumni/alumni_connect/service/Phase4_2AdversarialEvidenceValidationTest.java`
- `alumni-connect/src/test/java/com/alumni/alumni_connect/service/Phase4_5ExtendedAdversarialGroundingTest.java`
- `alumni-connect/src/test/java/com/alumni/alumni_connect/service/Phase4_8ExpandedAdversarialEvaluationTest.java`
- `scripts/correct_rag_evaluation_v2_1.py`
- `scripts/dataset_v2_product_company_allowlist.json`
- `docs/archive/rag/phase-3/PHASE_3_1_EVALUATION_CORRECTION_REPORT.md`
- `docs/archive/rag/phase-3/PHASE_3_2_EVIDENCE_SUFFICIENCY_AUDIT.md`
- `docs/archive/rag/phase-3/PHASE_3_RAG_EVALUATION_REPORT.md`
- `docs/archive/rag/phase-4/PHASE_4_10_ATTRIBUTION_SAFETY_IMPLEMENTATION_REPORT.md`
- `docs/archive/rag/phase-4/PHASE_4_1_EVIDENCE_VALIDATION_REPORT.md`
- `docs/archive/rag/phase-4/PHASE_4_2_ADVERSARIAL_VALIDATION_REPORT.md`
- `docs/archive/rag/phase-4/PHASE_4_3_P0_REMEDIATION_REPORT.md`
- `docs/archive/rag/phase-4/PHASE_4_4_P1_PROJECT_AND_SUMMARY_GROUNDING_REPORT.md`
- `docs/archive/rag/phase-4/PHASE_4_5_EXTENDED_ADVERSARIAL_AUDIT.md`
- `docs/archive/rag/phase-4/PHASE_4_6_ATTRIBUTION_REMEDIATION_REPORT.md`
- `docs/archive/rag/phase-4/PHASE_4_7_FINAL_CODE_REVIEW_REPORT.md`
- `docs/archive/rag/phase-4/PHASE_4_8_EXPANDED_ADVERSARIAL_EVALUATION_REPORT.md`
- `docs/archive/rag/phase-4/PHASE_4_9_ATTRIBUTION_AND_COMPLETENESS_DESIGN.md`
- `scripts/evaluation/rag_evaluation_v2.jsonl`
- `scripts/evaluation/rag_evaluation_v2_1.jsonl`
- `scripts/generate_dataset_v2.py`
- `scripts/generate_dataset_v2_evaluation.py`
- `scripts/tests/test_dataset_v2_evaluation.py`
- `scripts/tests/test_generate_dataset_v2.py`
- `scripts/validate_dataset_v2_candidate.py`

No paths were staged or committed.

## 2. Question-scope model

The implementation introduces an internal question-scope classification:

- `PERSONAL`: asks what the alumnus personally used, built, implemented, or experienced.
- `SHARED`: asks what the alumnus and team implemented or used.
- `PROJECT_FACT`: asks what a source reports about a project.
- `ACTOR_IDENTITY`: asks who performed an action.
- `UNKNOWN`: no safe scope can be established.

The scope is separate from evidence attribution and is used for programming-
language requirements.

## 3. Attribution model

The validator now distinguishes:

- `ALUMNUS_PERSONAL`
- `SHARED_PARTICIPATION`
- `THIRD_PARTY`
- `UNKNOWN_OR_PASSIVE`

Detection rules include:

- `I`, `my`, `mine` with an implementation/use predicate -> personal.
- `we`, `us`, `our team` -> shared participation.
- `colleague`, `teammate`, `former teammate`, or `third party` -> third party.
- `someone` -> unknown attribution.
- Passive/project-only descriptions -> unknown/passive.

The implementation filters personal questions to personal attribution and shared
questions to shared attribution. Project-fact questions can accept source-
reported personal, shared, or third-party evidence, except explicit `"someone"`
attribution.

## 4. Production changes

The pre-existing production diff is confined to:

- `alumni-connect/src/main/java/com/alumni/alumni_connect/service/GroundedAnswerValidation.java`

Changes include:

- Added internal attribution and question-scope enums.
- Added per-sentence attribution detection.
- Added `supportsProgrammingLanguageQuestion`.
- Added first-person and shared attribution checks.
- Added project-fact handling for explicit third-party evidence.
- Added actor-identity short-circuit for `who ... implemented/built/used`.
- Added `uses` support to passive/current programming-language extraction.

No cache implementation, provider, prompt, retrieval, eligibility, API,
database, consent, publication, or dataset code was changed.

## 5. Focused tests added

The pre-existing focused test file is:

- `alumni-connect/src/test/java/com/alumni/alumni_connect/service/Phase4_10AttributionSafetyTest.java`

The 20-case class currently covers:

- First-person implementation.
- First-person negative claims.
- Shared participation.
- Independent versus shared ownership.
- Colleague and teammate attribution.
- Anonymous `someone` attribution.
- Passive/unknown attribution.
- Project-level facts.
- Explicit personal questions.
- Ambiguous actor identity.
- Mixed positive/negative technology claims.
- Multi-sentence and semicolon-separated attribution.

Phase 4.10 test result:

- **20 tests**
- **0 failures**
- **0 errors**
- **0 skipped**
- **BUILD SUCCESS**

## 6. Existing regression conflict

The existing tests contain a semantic conflict that requires review before
proceeding:

1. `GroundedAnswerValidationTest.directlySupportedProgrammingLanguageIsGrounded`
   - Question: `Which programming language did the alumnus use?`
   - Evidence: `The project backend was implemented in Java.`
   - Previous expectation: grounded.
   - The clarified Phase 4.10 rule treats passive/project-only evidence as
     unknown attribution, not proof of personal use.

2. `GroundedAnswerValidationTest.paraphrasedLanguageQuestionUsesTheSameTypedFact`
   - Question: `What language was used for development?`
   - Evidence: `The project backend was implemented in Java.`
   - Previous expectation: grounded.
   - This question does not explicitly establish whether personal or
     project-level scope is intended.

The regression run also found unresolved behavior failures, including teammate
and colleague evidence being accepted for personal claims, failure to keep
separate personal and teammate clauses distinct, and unrelated Phase 4.8
interviewer/project-language cases. Existing expected outcomes were not changed.
No implementation work continued after identifying the specified conflict.

There is no dedicated Phase 4.6 Java test class in the current test tree; the
existing attribution checks are in `GroundedAnswerValidationTest` and the
Phase 4.5/4.8 classes.

## 7. Full regression result

The Phase 4.10 test class was run first, offline:

```powershell
.\alumni-connect\mvnw.cmd -o -f .\alumni-connect\pom.xml "-Dtest=Phase4_10AttributionSafetyTest" test
```

- **20 tests**
- **0 failures, 0 errors, 0 skipped**
- **BUILD SUCCESS**

Then the existing regressions, offline:

```powershell
.\alumni-connect\mvnw.cmd -o -f .\alumni-connect\pom.xml "-Dtest=Phase4_2AdversarialEvidenceValidationTest,Phase4_5ExtendedAdversarialGroundingTest,Phase4_8ExpandedAdversarialEvaluationTest,GroundedAnswerValidationTest,GroundedAnswerSufficiencyServiceTest,GroundedKnowledgeAnswerServiceTest,GroundedKnowledgeAnswerCacheTest,KnowledgeAnswerCachePolicyTest,JdbcKnowledgeAnswerCacheStoreTest,GroqGroundedAnswerProviderTest,OpenAiGroundedAnswerProviderTest,OllamaGroundedAnswerProviderTest,Phase3KnowledgeRagEvaluationTest,Phase3_1KnowledgeRagEvaluationTest,Phase3_2EvidenceSufficiencyAuditTest" test
```

Exact result:

- **157 tests, 5 top-level failures, 0 errors, 0 skipped; BUILD FAILURE.**
- Failures: 3 in `GroundedAnswerValidationTest`, 1 in
  `Phase4_5ExtendedAdversarialGroundingTest`, and the Phase 4.8 dynamic test
  container with 11 failing subcases.
- Failed Phase 4.8 cases include Java-negative/Python-positive parsing,
  interviewer attribution, shared language questions, colleague/teammate
  attribution, project separation, and role-specific/personal interview
  questions.
- The 20 Phase 4.10 cases passed in the separate first run.

The regression selectors included the available validator/sufficiency and
cache tests, Phase 4.2/4.5/4.8, Phase 3/3.1/3.2, and Groq/OpenAI/Ollama
provider adapter unit tests. No live provider was invoked.

## 8. Remaining limitations

- The pre-existing validator implementation does not pass the full requested
  regression set; the failures above remain unresolved pending review of the
  personal-versus-project-level question expectation.
- The current Phase 4.10 test helper reports question/evidence in assertion
  messages, but does not provide a separate explicit reason value for every
  case.
- The offline regression suite was run; live provider behavior was not tested.

## 9. Final verification

- Final required Git checks are recorded in the task response.
- No staging, commits, deployment, external API access, database access,
  imports, publication, or live provider calls were performed.
- Existing worktree changes remain preserved.
