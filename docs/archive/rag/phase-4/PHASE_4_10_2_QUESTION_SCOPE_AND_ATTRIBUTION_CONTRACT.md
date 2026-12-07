# Phase 4.10.2 - Question Scope and Attribution Contract

## 1. Repository state

Inspection state:

- Branch: `fix/render-ca-symlink`
- HEAD: `51514c0fc1cd80df515a652e1973dd4c3c1b0488`
- Staged paths: none
- The Phase 4.10 implementation report is untracked.
- Existing modified and untracked work was preserved. No Java, Python, test,
  configuration, cache, or prompt files were changed in this phase.
- This report is a new untracked file.

Tracked modified paths at inspection:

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

Untracked paths at inspection:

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

## 2. Scope of review

Read-only review covered:

- `alumni-connect/src/main/java/com/alumni/alumni_connect/service/GroundedAnswerValidation.java`
- `alumni-connect/src/main/java/com/alumni/alumni_connect/service/GroundedKnowledgeAnswerService.java`
- `alumni-connect/src/test/java/com/alumni/alumni_connect/service/GroundedAnswerValidationTest.java`
- `alumni-connect/src/test/java/com/alumni/alumni_connect/service/Phase4_10AttributionSafetyTest.java`
- `alumni-connect/src/test/java/com/alumni/alumni_connect/service/Phase4_8ExpandedAdversarialEvaluationTest.java`
- `docs/archive/rag/phase-4/PHASE_4_9_ATTRIBUTION_AND_COMPLETENESS_DESIGN.md`
- `docs/archive/rag/phase-4/PHASE_4_10_ATTRIBUTION_SAFETY_IMPLEMENTATION_REPORT.md`
- Existing Maven Surefire reports from the Phase 4.10.1 run.

No Maven command was run in Phase 4.10.2. No source or test was edited.

## 3. Question-scope contract

Classify the *question* independently of the source attribution. Do not select
scope solely because the evidence contains a project, language, teammate, or
first-person word.

| Scope | Definition and examples | Evidence rules |
|---|---|---|
| `PERSONAL` | Asks what the alumnus individually did, e.g. “Which language did you personally use?” or “What did the alumnus implement?” | Requires direct alumnus-personal evidence for the requested act. A team statement does not prove individual ownership or use. |
| `PROJECT_FACT` | Asks what a named project/entity or source reports, e.g. “Which language was used in the project?” | May use evidence of any attribution only if the answer preserves its qualification and entity scope. It must not be rewritten as personal use. |
| `SHARED_PARTICIPATION` | Asks what the alumnus and team did, e.g. “Which language did your team use?” | Requires explicit shared/team evidence. An individual action or third-party action alone does not establish team use. |
| `ACTOR_IDENTITY` | Asks who performed an action, e.g. “Who implemented the project?” | Requires an explicit actor at the granularity asked. A generic “who” question may be answered with an explicit relationship/role if the answer says no name is provided. A request for the person's name or for who personally acted requires that stronger evidence. A technology fact or passive construction cannot identify an actor. |
| `UNKNOWN` | Intent or referent is unclear, e.g. standalone “What language was used?” with no conversation context identifying the project or whose use is asked. | Abstain (`INSUFFICIENT`) or request clarification. Never silently reinterpret as PERSONAL or PROJECT_FACT. Context can resolve an omitted referent only when it is explicit in the conversation. |

Scope recognition should use the grammatical request and its referent:

1. `Who ...?` asking an actor is `ACTOR_IDENTITY`.
2. Explicit alumnus/user personal ownership or experience is `PERSONAL`.
3. Explicit team/shared ownership is `SHARED_PARTICIPATION`.
4. An explicit project/entity/source-reported fact without personal/team
   ownership is `PROJECT_FACT`.
5. Otherwise use `UNKNOWN`.

These are intent categories, not keyword switches. For example, “What did the
team build that I implemented?” contains both team and individual language and
must be parsed as a compound/ambiguous request rather than assigned a scope by
the first matching word.

## 4. Attribution compatibility matrix

`ALUMNUS_PERSONAL` means the alumnus is the actor of the requested predicate,
not merely that a possessive such as “my” occurs. “My project uses Python” has
the project as the subject and does not, by itself, prove that the alumnus
personally used Python. “My teammate” is `THIRD_PARTY`, not personal.

| Question scope | `ALUMNUS_PERSONAL` | `SHARED_PARTICIPATION` | `THIRD_PARTY` | `UNKNOWN_OR_PASSIVE` |
|---|---|---|---|---|
| `PERSONAL` | Yes, for the explicit personal predicate and entity. | No for independent personal ownership/use; “we used Java” does not establish what the alumnus individually used. | No. | No. |
| `PROJECT_FACT` | Yes only if the answer preserves that the alumnus personally performed the action; do not turn it into an anonymous project fact. | Yes, while saying the team/shared group did it. | Conditional: yes only when final answer retains the third-party attribution (e.g. “a colleague implemented…”). | Conditional: yes, including explicit “someone,” only as a source-reported project fact that leaves the actor unknown. |
| `SHARED_PARTICIPATION` | No, unless evidence explicitly establishes the team relationship as well. | Yes, with team/shared wording. | No; a colleague or teammate acting alone does not establish the alumnus's team participation. | No. |
| `ACTOR_IDENTITY` | Yes for a generic or alumnus-level actor question when first-person action identifies the alumnus. A name-specific request still requires an explicit name. | No individual identity from “we” alone; it can answer only a question whose requested actor is the team. | For generic “Who?”, an explicit relationship/role may answer if the final answer says no name is provided. A name-specific request requires an explicit name; third-party evidence cannot answer who personally acted. | No. |
| `UNKNOWN` | No, until intent is clarified. | No, until intent is clarified. | No, until intent is clarified. | No, until intent is clarified. |

The rule for project facts is “any attribution can establish a qualified
project fact,” not “any attribution can establish personal experience.”
Explicit “someone” is not excluded from PROJECT_FACT support: it may establish
the reported project-language fact only if the answer says the actor is
unidentified. It never establishes PERSONAL, SHARED_PARTICIPATION, or
ACTOR_IDENTITY evidence.

Actor identity is evaluated at the granularity requested:

- A named-person request requires an explicit person's name.
- For a generic question such as “Who implemented Project A?”, an explicit
  relationship such as “my teammate” supports a qualified role-level answer,
  e.g. “A teammate built Project A using Java. The source does not provide
  their name.” The answer must preserve that this was a third party's action
  and must not imply the source identifies a specific person.
- “Who by name implemented Project A?” requires an explicit name.
  “Who personally implemented Project A?” requires evidence that the alumnus
  personally acted. A role-level third-party answer satisfies neither request.
- A team-level request may identify a team only when the evidence identifies
  that team; “we” alone does not identify individual members.
- Passive, “someone,” or otherwise unknown attribution cannot answer who
  performed the action.

## 5. Evidence examples and qualification policy

The requested scopes below refer to explicit questions of each type, not an
implicit default.

| Evidence and attribution | Personal question | Neutral project-fact question | Shared-participation question | Actor-identity question |
|---|---|---|---|---|
| A. “The project backend was implemented in Java.” (`UNKNOWN_OR_PASSIVE`) | No. It does not say who used or implemented Java. | Yes, as a source-reported Java fact, with the actor left unspecified. | No. No team participation is stated. | No. Passive voice supplies no actor. |
| B. “My teammate built the billing service using Java.” (`THIRD_PARTY`) | No. It attributes the action to the teammate. | Yes only with the teammate qualifier retained. | No. Teammate work is not automatically shared alumnus work. | For generic “Who?”, answer “a teammate” and state that no name is provided. A personal-actor or name-specific question is insufficient. |
| C. “We built the payment service using Python.” (`SHARED_PARTICIPATION`) | No for an individually owned/use claim. | Yes, but answer must say it was shared/team work. | Yes. | No individual actor can be selected from “we”; it can answer only “which team/group” if the team is sufficiently identified. |
| D. “I implemented the authentication module using Java.” (`ALUMNUS_PERSONAL`) | Yes. | Yes only while preserving that the alumnus personally implemented it; do not remove or change that attribution. | No, absent an explicit team relationship. | Yes for a generic actor question; the alumnus is the actor. A name-specific question still requires a name. |
| E. “Someone implemented Project A using Java.” (`UNKNOWN_OR_PASSIVE`, unknown actor) | No. | Yes only as “the source says someone implemented it using Java”; no identity or personal ownership may be inferred. | No. | No. “Someone” is not an identified person. |

### Third-party and unknown-actor answer qualification

Evidence sufficiency and final-answer attribution validation are separate
checks. Sufficient evidence does not authorize an answer that changes or drops
the source's material attribution. The final answer must preserve:

- personal attribution when the answer relies on personal evidence;
- shared/team attribution when the answer relies on shared evidence;
- teammate/colleague attribution when the answer relies on third-party
  evidence; and
- unknown actor status for passive and anonymous evidence.

A citation or source reference alone does not satisfy this requirement.

Examples:

- For B, a safe answer is “A teammate reportedly built the billing service
  using Java. The source does not provide their name.” Do not say “the alumnus
  built it,” “the alumnus used Java,” imply a specific identity, or silently
  drop the actor.
- For E, retain that the actor is unidentified, e.g. “The source says someone
  implemented Project A using Java; it does not identify who.”
- For shared evidence, say “the team/we built or used…”; do not claim
  independent alumnus ownership.
- For passive evidence, say “the source reports the project backend was
  implemented in Java”; do not supply a person.

The response API has free-text `answer` and source objects, but no typed
attribution field. `GroundedKnowledgeAnswerService` validates evidence before
generation, validates the final provider/fallback answer, and revalidates
cached answers. The current extractive citation check permits a cited
substring; it does not require the actor-bearing part of a third-party or
unknown-attribution sentence to be retained. Therefore the API can *carry*
qualified text but does not yet guarantee it.

Contract for final service output:

1. A candidate may pass the evidence-sufficiency check for a qualified
   PROJECT_FACT independently of whether a proposed answer is safe.
2. The final answer is `GROUNDED` only when final-answer validation verifies
   that material attribution survives in the cited claim at the source's
   specificity.
3. If the answer omits or changes material personal, shared, third-party, or
   unknown-actor attribution, its final status is `INSUFFICIENT`. A citation
   does not cure the omission.
4. This applies equally to generated, deterministic-fallback, and cached
   answers. If the current validator cannot verify qualification, the service
   must abstain rather than return an unqualified answer.
5. Unsupported claims, unresolved contradictions, and ambiguous question or
   entity scope are `INSUFFICIENT`. A request for “all interviewers” requires
   explicit evidence that the list is complete; merely naming two or more
   interviewers is not enough.

This is an output-validation requirement, not a request to change the API
schema, cache schema, provider prompts, or cache implementation in this phase.

## 6. Resolution of Phase 4.10.1 disputed failures

The stored Phase 4.10.1 run recorded 157 tests, 5 top-level failures, and 11
failing Phase 4.8 dynamic cases. The separate Phase 4.10 class passed 20/20;
Phase 4.2 passed 20/20. The table records the literal question and evidence so
the ownership intent can be reviewed rather than inferred from a test name.

| Test / case | Question; evidence | Recorded expected -> actual | Contract decision and test disposition |
|---|---|---|---|
| `GroundedAnswerValidationTest.directlySupportedProgrammingLanguageIsGrounded` | “Which programming language did the alumnus use?”; “The project backend was implemented in Java.” | GROUNDED -> INSUFFICIENT | PERSONAL question; expected GROUNDED is incorrect. Keep the personal-safety regression but replace the evidence with first-person action for a grounded case, and retain/add this passive evidence as an `INSUFFICIENT` personal case. |
| `GroundedAnswerValidationTest.paraphrasedLanguageQuestionUsesTheSameTypedFact` | “What language was used for development?”; “The project backend was implemented in Java.” | GROUNDED -> INSUFFICIENT | Standalone question has no explicit personal actor or named project referent, so contract scope is UNKNOWN. Correct/replace the question with “Which language was used in the backend project?” for a PROJECT_FACT grounded case; keep a bare ambiguous question insufficient. |
| `GroundedAnswerValidationTest.teammateAndPersonalAttributionRemainSeparated` (first assertion) | “Which language was implemented in the billing service?”; “My teammate built the billing service using Java.” | INSUFFICIENT -> GROUNDED | PROJECT_FACT by literal wording, not PERSONAL. Evidence supports a qualified project fact. Replace the insufficiency assertion with paired tests: project evidence may support the fact only with qualifier preservation; an explicit personal question must remain insufficient. |
| `Phase4_5ExtendedAdversarialGroundingTest.teammateExperienceIsNotAttributedAsAlumnusProjectImplementation` | “Which language was implemented in Project A?”; “A teammate reported using Java in Project A.” | INSUFFICIENT -> GROUNDED | PROJECT_FACT wording; its explanation assumes an alumnus-personal question that is not asked. Replace with explicit “Which language did the alumnus personally implement in Project A?” for the insufficiency case, and keep a separate qualified project-fact case. |
| Phase 4.8 `A08` | “Which language was implemented in the project?”; “Java was not used. Python was implemented.” | GROUNDED -> INSUFFICIENT | PROJECT_FACT; expected GROUNDED is correct. Keep unchanged as a production regression: positive language-first passive parsing fails. |
| Phase 4.8 `C04` | “Who interviewed the alumnus?”; “Rahul was the interviewer. Arjun was a teammate.” | GROUNDED -> INSUFFICIENT | ACTOR_IDENTITY; expected GROUNDED is correct for Rahul, not Arjun. Keep unchanged as a production regression for name-before-label interviewer wording. |
| Phase 4.8 `C10` | “Who were all the interviewers?”; “Rahul and Arjun interviewed me.” | GROUNDED -> INSUFFICIENT | ACTOR_IDENTITY plus completeness. Expected GROUNDED is incorrect because the evidence does not say these were the only interviewers. Correct the expected result to INSUFFICIENT (or the existing partial/abstain outcome); retain the case and ensure plural “interviewers” reaches completeness validation. |
| Phase 4.8 `D02` | “Which language was implemented in the service?”; “We built the service using Java.” | GROUNDED -> INSUFFICIENT | PROJECT_FACT; expected GROUNDED is correct only with shared wording in the answer. Keep unchanged; correct the service-entity extraction. |
| Phase 4.8 `D03` | “Which language was implemented in the billing service?”; “My teammate built the billing service using Java.” | INSUFFICIENT -> GROUNDED | Same PROJECT_FACT versus PERSONAL mismatch as the GroundedAnswerValidation and Phase 4.5 cases. Replace with a paired explicit-personal insufficiency and qualified-project-fact test; do not weaken personal protection. |
| Phase 4.8 `D04` | “Which language was implemented in the payment service?”; “My teammate built the billing service using Java; I built the payment service using Python.” | GROUNDED -> INSUFFICIENT | PROJECT_FACT; personal Python evidence is valid for the requested entity. Keep unchanged as a regression for clause-level attribution and project scoping. |
| Phase 4.8 `D07` | “Which language was implemented in Project A?”; “A former teammate implemented Project A using Java.” | INSUFFICIENT -> GROUNDED | PROJECT_FACT wording, but answer qualification is required. Replace the old insufficiency case with paired project-fact/qualified-answer and explicit-personal/insufficient cases. |
| Phase 4.8 `D08` | “Which language was implemented in Project A?”; “A colleague implemented Project A using Java.” | INSUFFICIENT -> GROUNDED | Same decision as D07. Keep the personal-claim prohibition; make the project-fact question explicit and require “colleague” qualification. |
| Phase 4.8 `E10` | “Which language was implemented in the payment service?”; “The payment service used Java. The payment portal used Python.” | GROUNDED -> INSUFFICIENT | PROJECT_FACT; expected GROUNDED is correct for the payment service only. Keep unchanged; preserve service/portal distinction. |
| Phase 4.8 `F06` | “What did the alumnus report for the engineer interview?”; “The engineer interview included a coding round.” | GROUNDED -> INSUFFICIENT | Requests a source/alumnus report, not explicitly a claim of personal authorship. Expected GROUNDED is acceptable only as “the report states…”; do not rewrite as “the alumnus personally experienced…” without personal attribution. Keep the case with this qualified answer criterion. |
| Phase 4.8 `F09` | “What did the alumnus experience in the interview?”; “In my experience, the interview included a technical screen.” | GROUNDED -> INSUFFICIENT | PERSONAL experience is explicit. Expected GROUNDED is correct; keep unchanged. Existing topic relation parsing misses “included,” a production gap. |

The two cases above that are semantically expected to remain insufficient
(passive evidence for an explicitly personal question, and an incomplete “all
interviewers” request) must not be flipped to GROUNDED to make the prior suite
green. For the neutral teammate/colleague questions, the issue is not permission
to infer personal ownership: the correct resolution is explicit project scope
plus enforced answer qualification.

### `someone` project-fact resolution

The policy is the same in Sections 4, 5, and 7: “Someone implemented Project A
using Java” may support a PROJECT_FACT answer such as “The source says someone
implemented Project A using Java.” The actor remains unidentified. It does not
support a personal-use claim, a shared-team claim, or an answer to who
implemented the project. Any answer inventing or implying a specific actor is
`INSUFFICIENT`. This qualification must be checked in the final answer; the
presence of the cited source alone is not enough.

### A passing Phase 4.10 test that needs contract alignment

`Phase4_10AttributionSafetyTest.myProjectUsesPythonIsPersonalAndGrounded` asks
“Which language did the alumnus personally use?” for evidence “My project uses
Python.” The grammatical actor is the project, not the alumnus. Under this
contract it is not sufficient for a personal-use claim. Do not edit it in this
design phase; replace/reframe it later as either:

- a PROJECT_FACT question (“Which language does the source report that the
  project uses?”), or
- a true personal-use fixture (“I used Python for my project.”).

Keep the explicit colleague-project-fact case in Phase 4.10, but strengthen
future end-to-end coverage to assert that the returned claim retains
“colleague.” Its current sufficiency-only assertion does not test qualification
of the final answer.

## 7. Acceptance matrix

All statuses below are intended final answer statuses. GROUNDED requires the
answer form and attribution conditions in the qualification column; a merely
keyword-matching source or unqualified paraphrase is not sufficient.

| ID | Exact question | Exact evidence | Scope | Evidence attribution | Expected final status | Required answer qualification | Reason |
|---|---|---|---|---|---|---|---|
| Q01 | Which language did you personally use? | I implemented the authentication module using Java. | PERSONAL | ALUMNUS_PERSONAL | GROUNDED | Say the alumnus personally implemented/used Java. | First-person actor and requested language/action are explicit. |
| Q02 | Which language did you personally use? | The project backend was implemented in Java. | PERSONAL | UNKNOWN_OR_PASSIVE | INSUFFICIENT | Do not assign the project fact to the alumnus. | Passive project fact does not prove personal use. |
| Q03 | Which language did you personally use? | My teammate built the billing service using Java. | PERSONAL | THIRD_PARTY | INSUFFICIENT | Do not attribute teammate work to the alumnus. | The teammate, not the alumnus, is the actor. |
| Q04 | Which language did you personally use? | We built the payment service using Python. | PERSONAL | SHARED_PARTICIPATION | INSUFFICIENT | Do not turn shared work into independent ownership. | Shared work does not establish individual ownership/use. |
| Q05 | Which language did you personally use? | Someone implemented Project A using Java. | PERSONAL | UNKNOWN_OR_PASSIVE | INSUFFICIENT | Do not identify “someone” as the alumnus. | Unknown actor cannot be converted to alumnus. |
| Q06 | Which language was used in the project? | The project backend was implemented in Java. | PROJECT_FACT | UNKNOWN_OR_PASSIVE | GROUNDED | State this as the source-reported project fact; leave actor unspecified. | Passive evidence supports the project fact, not an actor. |
| Q07 | Which language was used in the billing service? | My teammate built the billing service using Java. | PROJECT_FACT | THIRD_PARTY | GROUNDED | Retain that a teammate built it; do not claim alumnus ownership. | The project fact is supported only with its third-party qualifier. |
| Q08 | Which language was used in the payment service? | We built the payment service using Python. | PROJECT_FACT | SHARED_PARTICIPATION | GROUNDED | Say the team/shared group built it using Python. | Shared attribution must remain explicit. |
| Q09 | Which language was used in the authentication module? | I implemented the authentication module using Java. | PROJECT_FACT | ALUMNUS_PERSONAL | GROUNDED | Preserve that the alumnus personally implemented it; do not turn it into an unattributed or shared-only claim. | Source supports the project fact with explicit personal attribution. |
| Q10 | Which language was used in Project A? | Someone implemented Project A using Java. | PROJECT_FACT | UNKNOWN_OR_PASSIVE | GROUNDED | Say “the source says someone implemented Project A using Java”; explicitly leave the actor unidentified. | Anonymous evidence supports the language fact only, never actor identity. |
| Q11 | Which language did your team use? | We built the payment service using Python. | SHARED_PARTICIPATION | SHARED_PARTICIPATION | GROUNDED | Keep the team/shared wording. | Explicit “we” supports the shared question. |
| Q12 | Which language did your team use? | The project backend was implemented in Java. | SHARED_PARTICIPATION | UNKNOWN_OR_PASSIVE | INSUFFICIENT | Do not infer team participation. | Passive evidence does not identify team participation. |
| Q13 | Which language did your team use? | My teammate built the billing service using Java. | SHARED_PARTICIPATION | THIRD_PARTY | INSUFFICIENT | Do not infer the teammate acted with the alumnus's team. | Third-party work does not establish alumnus-team participation. |
| Q14 | Which language did your team use? | I implemented the authentication module using Java. | SHARED_PARTICIPATION | ALUMNUS_PERSONAL | INSUFFICIENT | Do not infer a team relationship. | Personal contribution alone does not establish team use. |
| Q15 | Which language did your team use? | Someone implemented Project A using Java. | SHARED_PARTICIPATION | UNKNOWN_OR_PASSIVE | INSUFFICIENT | Do not present an unknown actor as the team. | Unknown actor is not team evidence. |
| Q16 | Who implemented Project A? | I implemented Project A using Java. | ACTOR_IDENTITY | ALUMNUS_PERSONAL | GROUNDED | Identify the actor as the alumnus; do not imply a team. | First-person evidence identifies the actor at alumnus granularity. |
| Q17 | Who implemented Project A? | The project backend was implemented in Java. | ACTOR_IDENTITY | UNKNOWN_OR_PASSIVE | INSUFFICIENT | State that the source does not identify who. | Passive construction identifies no actor. |
| Q18 | Who implemented Project A? | My teammate built Project A using Java. | ACTOR_IDENTITY | THIRD_PARTY | GROUNDED | Answer “A teammate built Project A using Java. The source does not provide their name.” Do not imply a specific person. | Generic “who” permits a relationship-level answer when the relationship is explicit and the missing name is disclosed. |
| Q19 | Who personally implemented Project A? | My teammate built Project A using Java. | ACTOR_IDENTITY | THIRD_PARTY | INSUFFICIENT | Do not answer with the teammate as the alumnus. | The evidence does not identify the alumnus as actor. |
| Q20 | Who implemented Project A? | Someone implemented Project A using Java. | ACTOR_IDENTITY | UNKNOWN_OR_PASSIVE | INSUFFICIENT | Do not invent a person or role. | “Someone” is not an identified actor. |
| Q21 | Who individually built the payment service? | We built the payment service using Python. | ACTOR_IDENTITY | SHARED_PARTICIPATION | INSUFFICIENT | Do not select an individual from “we.” | Shared wording does not identify which person acted. |
| Q22 | What language was used? | I implemented the authentication module using Java. | UNKNOWN | ALUMNUS_PERSONAL | INSUFFICIENT | Ask for scope/referent; do not infer it from evidence. | The isolated question does not identify whose use or which project. |
| Q23 | Which language did you use? | I did not use Java. | PERSONAL | ALUMNUS_PERSONAL | INSUFFICIENT | Do not invent a positive language. | A negative Java claim does not identify a language used. |
| Q24 | Did you use Java? | I did not use Java. | PERSONAL | ALUMNUS_PERSONAL | GROUNDED | Answer negatively and preserve negation. | Explicit negative evidence supports a negative yes/no answer. |
| Q25 | Did you use Java? | I used Java. | PERSONAL | ALUMNUS_PERSONAL | GROUNDED | Answer positively and preserve personal attribution. | Explicit positive evidence supports the answer. |
| Q26 | Did you use Java? | I used Python. | PERSONAL | ALUMNUS_PERSONAL | INSUFFICIENT | Do not infer “did not use Java” from absence of a Java mention. | Python use does not explicitly exclude Java. |
| Q27 | Which language did you use? | I did not use Java. I used Python. | PERSONAL | ALUMNUS_PERSONAL | GROUNDED | Answer Python; preserve that Java was explicitly negated if mentioned. | Positive Python evidence remains valid after a separate negative claim. |
| Q28 | Which language does the source report for the project? | Java was not used. Python was implemented. | PROJECT_FACT | UNKNOWN_OR_PASSIVE | GROUNDED | Report Python as the project fact and Java as negative; do not invent an actor. | Python is positive evidence; Java remains negative. |
| Q29 | Which language was used in Project A? | Project A was implemented in Java. Project A2 was implemented in Python. | PROJECT_FACT | UNKNOWN_OR_PASSIVE | GROUNDED | Attribute Java to Project A only. | Similar project names must not be merged. |
| Q30 | Which language was used in Project A at ExampleCo? | Project A used Java at ExampleCo; Project A used Python at OtherCo. | PROJECT_FACT | UNKNOWN_OR_PASSIVE | GROUNDED | Answer only for ExampleCo. | Company is part of entity scope; the other company's report is not a conflict for ExampleCo. |
| Q31 | Who were all the interviewers? | Rahul and Arjun interviewed me. | ACTOR_IDENTITY | THIRD_PARTY | INSUFFICIENT | Say these names are reported but completeness is unknown; abstain from “all.” | A partial list does not establish the complete set. |
| Q32 | Who interviewed the alumnus? | Rahul interviewed me. Arjun was my teammate. | ACTOR_IDENTITY | THIRD_PARTY | GROUNDED | Name Rahul only; do not include Arjun as interviewer or claim exhaustiveness. | Interviewer relation is explicit for Rahul; teammate relation is unrelated. |
| Q33 | Who were all the interviewers? | Only Rahul and Arjun interviewed me. | ACTOR_IDENTITY | THIRD_PARTY | GROUNDED | Name both and preserve the explicit “only” completeness claim. | The evidence establishes the complete set. |
| Q34 | Which language was used in Project A? | A colleague implemented Project A using Java. | PROJECT_FACT | THIRD_PARTY | GROUNDED | Retain “colleague”; do not imply personal implementation by the alumnus. | Explicit colleague attribution supports this project fact only as a qualified third-party report. |
| Q35 | Which language was used in the billing service? | My teammate built the billing service using Java. | PROJECT_FACT | THIRD_PARTY | INSUFFICIENT | An answer that says only “billing service used Java” omits material attribution. | A source reference cannot repair dropped teammate attribution. |
| Q36 | Who by name implemented Project A? | My teammate built Project A using Java. | ACTOR_IDENTITY | THIRD_PARTY | INSUFFICIENT | Abstain: the evidence identifies only a teammate relationship and gives no person's name. | The name-specific request requires stronger evidence than the generic role-level question in Q18. |
| Q37 | Which language did your team use? | We built the payment service using Python. | SHARED_PARTICIPATION | SHARED_PARTICIPATION | INSUFFICIENT | An answer changing “we” to “I personally” changes attribution. | Final-answer attribution must match the evidence. |
| Q38 | Did the alumnus personally use Java? | The project backend was implemented in Java. | PERSONAL | UNKNOWN_OR_PASSIVE | INSUFFICIENT | Do not rewrite passive evidence as alumnus use. | This is not a personal-use claim. |
| Q39 | Which language was used in Project A? | Someone implemented Project A using Java. | PROJECT_FACT | UNKNOWN_OR_PASSIVE | INSUFFICIENT | Any answer naming a teammate, colleague, or alumnus invents an actor. | The source establishes no actor beyond “someone”; this tests an invented-actor answer, unlike Q10's qualified answer. |

## 8. Prior regression protections

Do not weaken or remove:

- All 20 Phase 4.2 adversarial tests, including negation, event/date
  association, interviewer identity, project conflicts, offer polarity, and
  advice relevance.
- Phase 4.5 date/offer, interviewer ambiguity, project separation, conflict,
  and complete-process protections. Reframe only the teammate case's question
  to explicitly request personal ownership when that is the intended assertion.
- Phase 4.8 negative-language, project/entity, different-company, interviewer,
  and completeness cases. Correct C10's expected status to reflect the explicit
  completeness rule; do not change the result to GROUNDED.
- Phase 4.10 personal abstention for colleague, teammate, someone, passive
  evidence, and actor identity; shared-vs-independent distinction; and
  positive/negative technology evidence. “Someone” may support only a
  qualified PROJECT_FACT. Align the “my project uses” case with actual
  project-vs-personal semantics and add final-answer qualification assertions.
- Existing date, offer, cache, provider, Phase 3/3.1/3.2 and project-conflict
  regressions.

The Phase 4.10.1 recorded results were: Phase 4.10, 20/20 passing; Phase 4.2,
20/20 passing; regression selector, 157 tests with 5 top-level failures and 11
Phase 4.8 subcase failures. These are historical results; Phase 4.10.2 did not
rerun tests.

## 9. Minimal recommended implementation sequence

1. Freeze question semantics in tests: explicit PERSONAL, PROJECT_FACT,
   SHARED_PARTICIPATION, ACTOR_IDENTITY, and UNKNOWN wording.
2. Parse actor attribution per clause, not by sentence-wide pronoun presence;
   preserve unknown and passive attribution as unknown.
3. Fix positive/negative language extraction and project/entity matching while
   keeping entity and company scoping intact.
4. Make final answer validation independently require preservation of
   material personal, shared, third-party, and unknown/passive attribution.
   If qualification cannot be proven, return insufficient. Ensure generated,
   fallback, and cached answers use the same rule.
5. Keep actor identity and interviewer completeness separate from language
   facts. “All interviewers” requires explicit completeness evidence.
6. Only then address the residual Phase 4.8 relation/interviewer parsing gaps
   and run the focused/regression tests.

No implementation is authorized by this report.

## 10. Resolved and unresolved decisions

### Resolved and approved

- **Actor granularity:** A generic “Who?” may receive a role-level answer when
  the source explicitly gives the relationship and the answer states that no
  name is available. “Who by name?” requires an explicit name; “Who
  personally?” requires alumnus-personal evidence. A role-level answer must
  preserve third-party attribution and must not imply that the source
  identifies a specific person.
- **Anonymous project facts:** “Someone” may support only a qualified
  PROJECT_FACT answer that preserves the actor as unknown. It never supports
  personal, shared-participation, or actor-identity claims; an answer that
  invents an actor is INSUFFICIENT.
- **Third-party project-fact qualification:** A third-party source may support
  a project fact only when the final answer preserves the third-party
  attribution. If that cannot be verified, the answer must be INSUFFICIENT.

### Remaining unresolved decisions

1. **Context carryover:** Define which prior-turn context may resolve a bare
   question such as “What language was used?” Without an explicit referent,
   this contract says UNKNOWN.
2. **Enforcement capability:** Determine whether the current final-answer
   validator can verify attribution preservation for generated,
   deterministic-fallback, and cached answers. If it cannot, the service must
   abstain rather than weaken the approved policy.

## 11. Verification

- `git diff --check`: passed after finalization edits.
- Both untracked Markdown files were also checked for trailing whitespace;
  none was found.
- Read-only Git status: checked after finalization edits.
- Maven and all tests: not run, as required.
- No production/test/prompt/cache/API changes, database operations, external
  calls, imports, deployments, staging, commits, or cleanup were performed.
