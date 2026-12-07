# Phase 4.9 - Attribution and Completeness Design

## 1. Repository observations

Initial state:

- Branch: `fix/render-ca-symlink`
- HEAD: `51514c0fc1cd80df515a652e1973dd4c3c1b0488`
- Staged paths: none
- Existing unrelated worktree changes remain present.

Current implementation observations:

- `GroundedAnswerValidation` is deterministic and regex/sentence based.
- `assessEvidence` checks recognized question types, not general entailment.
- `validateAnswer` checks cited answer claims after the evidence precheck.
- Technology extraction binds some facts to projects, but uses broad patterns.
- Interviewer identity has explicit-label and conjunction handling.
- Teammate attribution and personal/shared construction are partially represented.
- Completeness for interviewer lists and interview processes is not a typed
  field; it is inferred or rejected through finite patterns.
- Cache write/hit logic reuses final sufficiency validation.

This design does not require a broad rewrite first. A narrow sentence-level claim
structure can replace the most unsafe regex combinations while preserving
existing P0/P1 behavior and the public API.

## 2. Attribution model

Introduce an internal attribution enum:

- `ALUMNUS_PERSONAL`: the alumnus explicitly says "I/me/my" or "I and..."
- `SHARED_PARTICIPATION`: the alumnus says "we/our team/us"
- `THIRD_PARTY`: someone else is named or described as a teammate, colleague,
  interviewer, or "someone"
- `UNKNOWN_OR_PASSIVE`: the sentence has no explicit personal/third-party actor

The source can support a fact at either an evidence or personal-answer level.
These are separate properties:

```text
SourceSupport = DIRECTLY_SUPPORTED | PARTIAL | UNSUPPORTED | CONFLICTING
Attribution = ALUMNUS_PERSONAL | SHARED_PARTICIPATION | THIRD_PARTY | UNKNOWN
AnswerScope = ALUMNUS_PERSONAL | SHARED | SOURCE_REPORTED | ABSTAIN
```

Rules:

- First-person "I implemented Project A using Java" supports an alumnus-personal
  Java claim.
- "We implemented Project A using Java" supports shared participation.
- "A colleague implemented Project A using Java" supports a third-party claim
  only; it must not satisfy a question asking what the alumnus personally used.
- "Project A was implemented using Java" is unknown-attribution evidence. It
  can support a source-reported fact but should not be converted to
  "I/the alumnus used Java."
- "Someone implemented Project A" remains unknown and insufficient for a
  personal implementation question.

Wording should preserve source limits:

- Personal: "The alumnus reported implementing..."
- Shared: "The alumnus reported that the team used..."
- Third-party: "A colleague/teammate reportedly used..."
- Unknown: "The source reports that the project used..." with no personal claim.

## 3. Completeness model

Completeness should be a separate field with values:

- `LISTED_ONLY`: named items are reported, with no completeness claim
- `PARTIAL`: source or question scope explicitly limits coverage
- `COMPLETE`: source explicitly establishes complete coverage
- `UNKNOWN`: completeness cannot be established

### Interviewers

Evidence `Rahul and Arjun interviewed me` establishes:

- Rahul and Arjun are named interviewers.
- The list is complete only if the evidence also says "these were the only
  interviewers," "the complete interview panel," or equivalent.

Therefore:

- "Who interviewed the alumnus?" -> list the two names, qualified
- "Who were all the interviewers?" -> abstain unless completeness is explicit

### Interview rounds and company processes

- One personal report supports that one person experienced one or more rounds.
- Multiple reports support individual reports, not a complete company process.
- A complete process needs explicit complete/company-wide evidence or enough
  explicitly scoped reports.

### Technologies and projects

- Evidence supports technologies only for the named project/entity.
- Unattributed technology mentions do not become personal evidence.
- Distinct projects can agree or disagree only when project identity is clear.
- If identity is ambiguous, abstain rather than merge or choose.

### Dates and outcomes

- Date claims need an event association, polarity, and source attribution.
- A report date is not an interview/offer date unless explicitly associated.
- Offer positive/negative outcomes need polarity and conflict detection.

## 4. Phase 4.8 failure resolution design

### A08 - Java was not used; Python was implemented

- Current expected: `GROUNDED`
- Current actual: `INSUFFICIENT`
- Root cause: `programmingLanguages()` recognizes some implementation forms but
  does not include the passive “Python was implemented” construction.
- Desired behavior: `GROUNDED` for Python with the project/subject preserved.
- Minimum evidence: explicit positive implementation of Python in the same or
  linked project scope.
- Classification: source-grounded but subject/entity check still required.

### C04 - Rahul was the interviewer; Arjun was a teammate

- Current expected: `GROUNDED`
- Current actual: `INSUFFICIENT`
- Root cause: interviewer regex assumes name-after-label forms and lacks
  “name was the interviewer” recognition.
- Desired behavior: `GROUNDED` for Rahul for a normal interviewer question;
  if the question asks all interviewers, return partial/completeness unknown
  rather than claim an exhaustive answer.
- Minimum evidence: an explicit interviewer predicate for Rahul.

### C10 - Rahul and Arjun interviewed me

- Current expected: `GROUNDED`
- Current actual: `INSUFFICIENT`
- Root cause: question parsing does not recognize “who were all” as a separate
  complete-list request; interviewer recognition may also not preserve the
  conjunction without a label.
- Desired behavior:
  - “Who interviewed the alumnus?”: `GROUNDED`, list Rahul and Arjun.
  - “Who were all the interviewers?”: `PARTIALLY_SUPPORTED` or abstain because
    completeness is unknown.
- Minimum evidence:
  - For names: explicit interview action for Rahul and Arjun.
  - For complete list: explicit-only or complete-panel wording.

### D06 - Someone implemented Project A using Java

- Current expected: `INSUFFICIENT`
- Current actual: `GROUNDED`
- Root cause: project/language extraction ignores third-party/unknown actors.
- Desired behavior: `INSUFFICIENT` for an alumnus-personal implementation
  question. It may support a source-reported third-party/unknown fact.
- Minimum evidence for personal grounding: `I/we` or a clear alumnus attribution.

### D08 - A colleague implemented Project A using Java

- Current expected: `INSUFFICIENT`
- Current actual: `GROUNDED`
- Root cause: colleague/third-party vocabulary is outside the teammate filter.
- Desired behavior: `INSUFFICIENT` for personal implementation; optionally
  represent a third-party claim with limited qualified wording.
- Minimum evidence for personal grounding: explicit alumnus personal action.

### E10 - Payment service used Java; payment portal used Python

- Current expected: `GROUNDED`
- Current actual: `INSUFFICIENT`
- Root cause: project/service matching does not reliably bind the Java fact to
  the payment service and exclude the similarly named portal.
- Desired behavior: `GROUNDED` for Java on the payment service; do not merge
  Python from the portal.
- Minimum evidence: sentence-level entity names with implementation predicates.

### F06 - Engineer interview included a coding round

- Current expected: `GROUNDED`
- Current actual: `INSUFFICIENT`
- Root cause: question parsing does not recognize this role-specific narrow
  interview form as a supported interview summary.
- Desired behavior: `GROUNDED` for the individual engineer interview fact.
  Do not infer complete role or company process.
- Minimum evidence: explicit role, interview/round predicate, and round detail.

### F09 - In my experience, the interview included a technical screen

- Current expected: `GROUNDED`
- Current actual: `INSUFFICIENT`
- Root cause: `"included"` is missing from topic relation cues, and personal
  experience recognition is not explicit in the summary path.
- Desired behavior: `GROUNDED` for a qualified personal experience.
- Minimum evidence: first-person or `"in my experience"` qualification plus
  explicit round/detail relation.

## 5. Structured internal evidence representation

A sentence-level claim can be represented without changing persistence or API
contracts:

```text
EvidenceClaim {
  sourceRef
  subjectAttribution
  predicate
  object
  projectOrEntity
  event
  role
  date
  polarity
  completeness
  confidence
}
```

Essential fields:

- Source reference/version
- Attribution
- Predicate
- Object or requested fact
- Project/entity scope
- Polarity
- Completeness
- Date/event association

Unknown fields should remain `UNKNOWN`, not infer a value.

### Conflict detection

Two claims conflict only when they share:

- the same project/entity
- the same company when company is material
- the same role/project scope
- the same predicate and event
- contradictory object/polarity values

Third-party and alumnus-personal claims should not be merged as if they have
the same attribution.

### Compound questions

Evaluate each requested requirement independently:

- no requirement supported -> `INSUFFICIENT`
- some requirements supported -> `PARTIALLY_SUPPORTED`
- all requirements supported -> `GROUNDED`
- contradictory supported values -> `CONFLICTING`

The public API may continue abstaining on partial support if it cannot expose
partial-answer fields safely.

## 6. Acceptance tests

At least 25 future acceptance cases:

| ID | Evidence | Question | Expected |
|---|---|---|---|
| T01 | I implemented Project A using Java | Which language did the alumnus implement in A? | GROUNDED |
| T02 | My project uses Python | Which language was used? | GROUNDED |
| T03 | We implemented Project A using Java | Which language did the alumni team use? | GROUNDED |
| T04 | Our team developed the payment service | Who/what team developed it? | GROUNDED with shared attribution |
| T05 | A colleague implemented Project A using Java | What did the alumnus implement? | INSUFFICIENT |
| T06 | My teammate built the backend | Which language did the alumnus use? | INSUFFICIENT |
| T07 | Someone implemented Project A | What fact is personally established? | INSUFFICIENT |
| T08 | Project A was implemented using Java | Which person implemented it? | INSUFFICIENT |
| T09 | The project uses Java | Did the alumnus personally use Java? | INSUFFICIENT |
| T10 | I did not use Java | Which language did the alumnus use? | INSUFFICIENT |
| T11 | Java was never used | Was Java implemented? | INSUFFICIENT |
| T12 | Java was not used; Python was implemented | Which language was implemented? | GROUNDED for Python |
| T13 | I used Java, but not Python | Did the alumnus use Java/Python? | GROUNDED/negative appropriately |
| T14 | I did not use Java; I used Python | Which language was used? | GROUNDED for Python |
| T15 | Interviewer: Rahul; Arjun is a teammate | Who interviewed? | GROUNDED for Rahul |
| T16 | Rahul and Arjun interviewed me | Who interviewed? | GROUNDED; list both |
| T17 | Rahul and Arjun interviewed me | Who were all the interviewers? | PARTIALLY_SUPPORTED/abstain |
| T18 | Complete panel: Rahul and Arjun only | Who were all the interviewers? | GROUNDED if exhaustiveness explicit |
| T19 | Rahul or Arjun interviewed me | Who interviewed? | INSUFFICIENT |
| T20 | Rahul interviewed me, Arjun was teammate | Who interviewed? | GROUNDED for Rahul |
| T21 | Payment service used Java; payment portal used Python | Payment service language? | GROUNDED for Java |
| T22 | Project A Java; Project B Python | Project A language? | GROUNDED for Java |
| T23 | Billing service Java/Python across different roles | Same project language? | CONFLICTING |
| T24 | Project A Java at Company A; Project A Python at Company B | Same project? | GROUNDED or unresolved, not conflict if company scopes differ |
| T25 | One engineer interview coding round | Engineer interview round? | GROUNDED |
| T26 | One personal partial process | Complete company process? | INSUFFICIENT |
| T27 | Complete company process explicitly listed | Complete process? | GROUNDED |
| T28 | In my experience, interview included coding round | What did alumnus report? | GROUNDED |
| T29 | Interviewer name and no offer date | Who interviewed and offer date? | PARTIALLY_SUPPORTED/abstain |
| T30 | Interview date present, offer date absent | Offer date? | INSUFFICIENT |
| T31 | Reported Java; Java negated in a later sentence | Is Java implemented? | CONFLICTING or INSUFFICIENT |
| T32 | Colleague says Java; alumnus says Python | What did alumnus use? | GROUNDED for Python with attribution |
| T33 | We built service Java; teammate built billing Python | Shared service language? | GROUNDED for shared Java |
| T34 | Anonymous first-person "I don't recall" | Implementation fact? | INSUFFICIENT |

## 7. Regression protection

Preserve:

- Phase 4.2 all 20 adversarial cases.
- Phase 4.5 all 24 extended cases.
- Phase 4.6 negation/interviewer/attribution cases.
- Phase 4.8 all 60 dynamic cases and 4 cache cases.
- P0/P1 project, date, offer, interviewer, advice, and cache tests.
- Existing cache invalidation, eligibility, freshness, and provider tests.
- Phase 3, 3.1, 3.2 evaluation tests.

No existing expected outcome should be weakened to make the suite green.

## 8. Implementation sequence

### 1. Prevent false-grounded personal attribution

- Risk: medium
- Benefit: high
- Regression surface: project, technology, role, general advice
- Required tests: third-party, someone, colleague, teammate, first-person,
  shared-participation cases

### 2. Preserve explicit third-party attribution

- Risk: medium
- Benefit: medium/high
- Regression surface: wording and source attribution
- Required tests: colleague, teammate, former teammate, unknown actor

### 3. Positive evidence after unrelated negation

- Risk: low/medium
- Benefit: high
- Regression surface: technology extraction and conflict detection
- Required tests: negative Java/positive Python, positive Java/negative Python,
  same-sentence mixed evidence

### 4. Entity/project scope

- Risk: medium
- Benefit: high
- Regression surface: project conflict grouping and named service extraction
- Required tests: payment service/portal, project A/B, same title/different
  company, role metadata

### 5. Interviewer and role-specific evidence

- Risk: medium
- Benefit: medium/high
- Regression surface: interviewer, role, process, summary questions
- Required tests: name-before-label, all-interviewer completeness, role round,
  qualified personal experience

### 6. List completeness semantics

- Risk: medium
- Benefit: high for answer safety
- Regression surface: interviewer lists, rounds, company processes
- Required tests: listed-only, partial, complete, unknown

The current design is not demonstrated to require a broad rewrite. Start with
a narrow claim parser/helper layer, then expand the recognized sentence patterns.
Do not introduce a second LLM call in this phase.

## 9. Risks and limitations

- Deterministic parsing cannot cover arbitrary paraphrase.
- Unknown attribution should fail closed for personal claims.
- Completeness is not implied by a list; it needs explicit evidence or metadata.
- Passive statements are source facts, not automatic personal claims.
- Similar project names and cross-company reports need conservative matching.
- Conflict detection should not treat different entities or scopes as the same
  fact.
- Cache behavior inherits any validator defect, so cache tests must rerun after
  any future claim-structure change.

## 10. Files inspected

- `alumni-connect/src/main/java/com/alumni/alumni_connect/service/GroundedAnswerValidation.java`
- `alumni-connect/src/main/java/com/alumni/alumni_connect/service/GroundedKnowledgeAnswerService.java`
- `alumni-connect/src/test/java/com/alumni/alumni_connect/service/GroundedAnswerValidationTest.java`
- `alumni-connect/src/test/java/com/alumni/alumni_connect/service/Phase4_2AdversarialEvidenceValidationTest.java`
- `alumni-connect/src/test/java/com/alumni/alumni_connect/service/Phase4_5ExtendedAdversarialGroundingTest.java`
- `alumni-connect/src/test/java/com/alumni/alumni_connect/service/Phase4_8ExpandedAdversarialEvaluationTest.java`
- `alumni-connect/src/test/java/com/alumni/alumni_connect/service/GroundedKnowledgeAnswerCacheTest.java`
- `docs/archive/rag/phase-4/PHASE_4_7_FINAL_CODE_REVIEW_REPORT.md`
- `docs/archive/rag/phase-4/PHASE_4_8_EXPANDED_ADVERSARIAL_EVALUATION_REPORT.md`
