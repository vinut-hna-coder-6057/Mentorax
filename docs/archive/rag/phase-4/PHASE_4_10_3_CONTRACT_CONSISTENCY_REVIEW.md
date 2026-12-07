# Phase 4.10.3 - Contract Consistency Review

## Review scope

This review resolves internal inconsistencies in
`PHASE_4_10_2_QUESTION_SCOPE_AND_ATTRIBUTION_CONTRACT.md`. It is design and test
review only. No Java, Python, tests, prompts, cache, configuration, or API
files were changed. No test suite was run.

## Repository state

State recorded during this review:

- Branch: `fix/render-ca-symlink`
- HEAD: `51514c0fc1cd80df515a652e1973dd4c3c1b0488`
- Staged paths: none
- The Phase 4.10.2 contract and Phase 4.10 implementation report are untracked.
- Existing modified and untracked work was preserved. The contract was
  untracked before this review; this review updates it and adds this report.
- `git diff --check` passed after the review edits.
- Maven and tests were not run.

Pre-existing modified paths:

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

Pre-existing untracked paths:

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
- `docs/archive/rag/phase-4/PHASE_4_10_2_QUESTION_SCOPE_AND_ATTRIBUTION_CONTRACT.md`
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

The new Phase 4.10.3 report is untracked as a deliverable from this review.

## Corrections made

1. **Resolved the anonymous-actor contradiction.** “Someone implemented
   Project A using Java” supports a neutral `PROJECT_FACT` only when the answer
   retains that the actor is unidentified. It does not support a personal
   claim, shared participation, or actor identity. Naming or implying a
   teammate, colleague, or alumnus is `INSUFFICIENT`. Sections 4, 5, 6, 7, 8,
   9, and 10 now use this same rule.
2. **Separated evidence sufficiency from answer safety.** A sufficient source
   does not make every paraphrase safe. Final-answer validation must preserve
   material personal, shared, third-party, and unknown/passive attribution.
   Citations alone do not satisfy that requirement. The same check applies to
   generated, deterministic fallback, and cached answers; failure to verify
   qualification requires abstention.
3. **Made actor granularity explicit and approved the role-level policy.** A
   generic “Who implemented Project A?” may be answered with an explicitly
   supported relationship such as “A teammate,” provided the answer states
   that no name is available and does not imply a specific identity. “Who by
   name?” requires a name; “Who personally?” requires alumnus-personal
   evidence. Passive and anonymous evidence identify no actor.
4. **Added distinct actor and interviewer cases.** The matrix separately
   covers teammate attribution for “Who implemented?”, the corresponding
   personal-actor question, passive evidence, first-person evidence, a partial
   “all interviewers” list, and a named interviewer with an unrelated
   teammate. Interviewer evidence is correctly classified as `THIRD_PARTY`;
   the alumnus being interviewed does not make the interviewer the alumnus.
5. **Added paired positive/negative technology cases.** Explicit negative and
   positive answers to “Did you use Java?” are grounded; a bare negative does
   not answer “Which language did you use?”, and Python use alone does not
   prove Java was not used.
6. **Corrected duplicate acceptance cases.** The Phase 4.10.3 matrix had 39
   rows, but Q34 duplicated Q07 and Q36 duplicated Q11. The final matrix
   replaces those duplicate rows with distinct colleague-attributed
   project-fact and name-specific actor-identity cases. The matrix now has 39
   rows: 36 distinct question/evidence/scope scenarios plus 3 separate
   answer-qualification variants (Q35, Q37, Q39). All rows state the exact
   question and evidence, scope, evidence attribution, expected final status,
   required answer qualification, and reason.

## Final consistent policy

Question scope is determined from the question, independently of evidence:

- `PERSONAL` requires evidence that the alumnus personally performed the
  requested act.
- `PROJECT_FACT` asks for a project/source fact without requiring personal
  ownership. Personal, shared, third-party, and passive/anonymous evidence
  may support it only if the answer preserves material attribution.
- `SHARED_PARTICIPATION` requires evidence of the alumnus's shared/team
  participation; another person's work or a passive fact is insufficient.
- `ACTOR_IDENTITY` requires an actor at the granularity requested. “We” does
  not identify an individual; passive voice and “someone” do not identify
  who. A generic “who” question may be answered at role granularity when the
  relationship is explicit and the answer states no name is available. “Who
  by name?” requires a name; “Who personally?” requires alumnus-personal
  evidence. A role-level answer must not imply a specific identity.
- `UNKNOWN` remains unknown. Do not silently coerce it to personal or
  project-fact intent.

Attribution and polarity remain distinct. Do not infer personal ownership
from project language, team ownership from individual action, a positive
language from negative evidence, or an explicit negative from an unrelated
positive language mention. Keep project identity, company scope, conflicts,
and completeness checks intact.

## Prior-test disposition and protections

The contract retains the Phase 4.10.1 failure analysis and test dispositions
in Section 6 of the Phase 4.10.2 contract. In particular:

- Keep personal-claim abstention for passive, colleague, teammate, shared,
  and anonymous evidence.
- Do not change incomplete “all interviewers” evidence into a complete list.
- Keep Phase 4.8 cases that protect negative-language handling, project and
  company scoping, interviewer association, conflict handling, and
  completeness.
- Where a prior neutral project-language question was mislabeled as requiring
  personal ownership, use a clearly personal question for the abstention
  assertion and a separate, qualified project-fact assertion. Do not weaken
  the personal protection.
- Preserve the Phase 4.2 and Phase 4.5 adversarial protections and the
  previously recorded Phase 4.10.1 outcomes. No test expectations were
  changed in this review.

## Acceptance coverage

The canonical acceptance matrix is Section 7 of the Phase 4.10.2 contract.
The old matrix had 39 rows, 34 distinct question/evidence/scope setups,
3 answer-qualification variants, and 2 duplicate scenario rows (Q34/Q07 and
Q36/Q11). The corrected matrix has 39 rows and no duplicate scenarios: 36
distinct question/evidence/scope setups plus 3 answer-qualification variants
(Q35, Q37, Q39). Coverage includes personal/project/shared questions,
third-party and unknown actors, actor identity and role granularity, positive
and negative language claims, unrelated claims, multiple sentences, similar
project names, company scoping, interviewer identity/completeness, and final
answer qualification. Q10/Q39 distinguish a correctly qualified anonymous
project fact from an answer that invents an actor.

## Recommended implementation sequence

1. Preserve and keep the matrix's question scopes explicit; do not infer scope
   from evidence.
2. Parse actor attribution at claim/clause level, preserving shared,
   third-party, passive, and anonymous distinctions.
3. Keep polarity, project identity, company scope, and conflict validation
   intact while evaluating each supported claim.
4. Separately validate final answer qualification for generated, fallback,
   and cached answers. Abstain if material attribution cannot be verified.
5. Retain actor identity granularity and interviewer-list completeness as
   independent checks; run the focused and prior regression selectors only
   when a later implementation phase authorizes it.

This review does not authorize implementation. It does not begin Phase 4.11.

## Resolved and unresolved decisions

The generic role-level actor policy is approved: when a generic “Who?”
question has explicit relationship-level evidence, a qualified answer such as
“A teammate built Project A using Java. The source does not provide their
name” is grounded. It must preserve third-party attribution and must not imply
a specific person. A personal-actor question or a name-specific question
requires correspondingly stronger evidence.

Qualified anonymous project facts are also resolved: “someone” supports only
a project fact that explicitly leaves the actor unknown; it never supports
personal, shared, or actor-identity claims.

Remaining unresolved:

- Which prior-turn context, if any, may resolve an otherwise `UNKNOWN`
  question.
- Whether the current final-answer API/validator can reliably enforce
  attribution qualification for all generated, fallback, and cached paths.
  If it cannot, the approved policy requires abstention.

## Verification and boundaries

- `git diff --check`: passed.
- Repository status and staged paths: checked read-only; no staged paths.
- Maven/tests: not run, as required for this design review.
- No database operations, imports, external API calls, live providers,
  deployments, staging, commits, or cleanup were performed.

## Phase 4.10.4 finalization

The role-level actor policy was explicitly approved and moved out of the
unresolved list in the contract. Generic “Who?” permits a qualified
relationship-level answer with an explicit statement that no name is
available; personal-actor and name-specific questions remain stricter.

Section 7 was corrected without simply renaming duplicate cases:

- Old: 39 matrix rows, 34 distinct question/evidence/scope setups, 3
  answer-qualification variants, and 2 duplicate scenario rows (Q34=Q07,
  Q36=Q11).
- New: 39 matrix rows, 36 distinct question/evidence/scope setups, and 3
  separate answer-qualification variants (Q35, Q37, Q39), with no exact
  duplicate rows.
- Q34 now tests a colleague-attributed project fact; Q36 now tests a
  name-specific actor question against role-only teammate evidence. Q35, Q37,
  and Q39 remain as final-answer attribution-preservation cases.

Both named Markdown files are untracked in the current worktree. No other
files were changed during Phase 4.10.4. No source or test files were modified;
no tests were run. The current branch remains `fix/render-ca-symlink`, HEAD
remains `51514c0fc1cd80df515a652e1973dd4c3c1b0488`, and no paths are staged.
`git diff --check` passed; both untracked Markdown files were also checked for
trailing whitespace, with none found. Existing worktree modifications and
untracked files remain preserved.
