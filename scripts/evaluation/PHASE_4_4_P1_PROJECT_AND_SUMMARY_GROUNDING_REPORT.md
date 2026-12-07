# Phase 4.4 - P1 Project and Interview Summary Grounding

## 1. Initial and final Git state

Initial and final branch: `fix/render-ca-symlink`

Initial and final HEAD: `51514c0fc1cd80df515a652e1973dd4c3c1b0488`

No files were staged. Existing Phase 4.1/4.3 production changes, cache/service tests,
`alumni-connect/pom.xml`, mentorax-ai files, and Python dataset-v2 worktree changes
were preserved.

No Phase 3, 3.1, 3.2, 4.1, or 4.2 report/dataset file was modified.

## 2. Confirmed P1 root causes

### P1-A: Project-specific technology association

The previous `programmingLanguages(text)` collected every implementation-language
pattern in the complete excerpt. It therefore combined Project A's Java with
Project B's Python and reported conflict. It also accepted technology mentions
from interview examples or ambiguous non-project use.

Remediation:

- Extract technology facts sentence by sentence.
- Bind a sentence to the project named in the question.
- Reject interview-example-only, considered-but-unused, never-used, and not-used
  constructions.
- For a source with no requested-project scope, preserve generic project-language
  questions only when the evidence directly implements a project.
- Abstain if a project reference is ambiguous or unnamed.

### P1-B: Same-project conflict grouping

The previous `projectKey` included company, role, and title, so a role metadata
difference separated two reports about the same named project.

Remediation:

- For named titles, use company plus normalized title as project identity.
- This preserves a conflict for same-title/same-project reports with different
  roles.
- Distinct project titles produce distinct identity keys.
- Similar but not identical titles are not automatically grouped.

This remains a bounded deterministic identity check, not an entity-resolution
system. Identity ambiguity remains conservative.

### P1-C: Company-wide interview summary scope

The previous `INTERVIEW_SUMMARY` rule accepted any interview-category excerpt
containing “interview” and a topic relation. It did not distinguish a personal,
partial round experience from a complete company-wide process.

Remediation:

- Questions requesting complete, entire, whole, company-wide, or company process
  scope require evidence explicitly describing a complete/company-wide process.
- Single personal experiences and multiple compatible partial experiences remain
  insufficient for such a complete-process question.
- Normal individual-round and qualified personal-experience questions remain
  supported by the reported interview details.

## 3. Before and after the four remaining P1 failures

| Phase 4.2 case | Before | After |
|---|---|---|
| Project A Java / Project B Python / ask for Project A | `CONFLICTING_REPORTS` | `GROUNDED`, Java only |
| Java mentioned in interview examples, not Project A | `ALUMNI_REPORTED_EVIDENCE` | `INSUFFICIENT_EVIDENCE` |
| Billing service reports Java/Python with different roles | `ALUMNI_REPORTED_EVIDENCE` | `CONFLICTING_REPORTS` |
| Complete ExampleCo process from one partial report | `ALUMNI_REPORTED_EVIDENCE` | `INSUFFICIENT_EVIDENCE` |

## 4. Production and test files changed

Production:

- `alumni-connect/src/main/java/com/alumni/alumni_connect/service/GroundedAnswerValidation.java`
  - Added project-scoped technology extraction.
  - Added project-title conflict grouping independent of role.
  - Added complete-company interview-summary scope checks.

No directly related `GroundedKnowledgeAnswerService` cache/eligibility behavior
required modification in this phase.

Tests:

- `alumni-connect/src/test/java/com/alumni/alumni_connect/service/GroundedAnswerValidationTest.java`
  - Added project A/B association tests.
  - Added interview-example and considered-but-unused technology tests.
  - Added ambiguous project-reference tests.
  - Added same-project/different-role conflict tests.
  - Added distinct/similar project title tests.
  - Added same-project agreement tests.
  - Added complete company-process and individual-round tests.

The existing Phase 4.2 adversarial test class remains unchanged and now passes
all 20 adversarial methods.

## 5. P0 preservation

The final offline suite passed all P0 and P1 regressions, including:

- Sentence-level event date associations.
- Positive and negative offer outcomes.
- Ambiguous interviewer rejection.
- Preparation advice subject/company validation.
- Cache write and cache-hit question-aware validation.
- Existing source eligibility and freshness checks.

No P0 rule or P0 test was weakened or removed.

## 6. Cache and consent/eligibility verification

The cache tests pass in the final suite. Cache write and cache-hit validation
continue to require current question-aware grounded evidence. Existing source
freshness, publication, consent/AI-eligibility rechecks, cache key, schema, TTL,
and invalidation behavior remain unchanged.

No private conversation content or question/evidence text was added to logs.

## 7. Exact Maven command and results

Final offline P0/P1 regression command:

```powershell
.\alumni-connect\mvnw.cmd -o -f .\alumni-connect\pom.xml "-Dtest=Phase4_2AdversarialEvidenceValidationTest,GroundedAnswerValidationTest,GroundedAnswerSufficiencyServiceTest,GroundedKnowledgeAnswerServiceTest,GroundedKnowledgeAnswerCacheTest,KnowledgeAnswerCachePolicyTest,GroqGroundedAnswerProviderTest,OpenAiGroundedAnswerProviderTest,OllamaGroundedAnswerProviderTest,Phase3KnowledgeRagEvaluationTest,Phase3_1KnowledgeRagEvaluationTest,Phase3_2EvidenceSufficiencyAuditTest" test
```

Result:

- **118 tests**
- **0 failures**
- **0 errors**
- **0 skips**
- **BUILD SUCCESS**

The local Ollama-model test was not included because it is environment-dependent.
No live Ollama, Groq, OpenAI, database, or production API was contacted.

## 8. Remaining limitations

- Project identity remains deterministic and title/description cautious; it is not
  general entity resolution.
- Ambiguous project names and descriptions abstain rather than inventing identity.
- Complete company interview-process support requires explicit evidence of a
  complete/company-wide process; the conservative implementation does not infer
  completeness from multiple partial personal reports.
- No second LLM sufficiency call or external dependency was introduced.

## 9. Verification

- `git diff --check`: passed.
- No files were staged or committed.
- Existing unrelated worktree changes remain present and unchanged.
- Phase 3, 3.1, 3.2, 4.1, and 4.2 reports and evaluation datasets show no tracked diff.
- No database, external provider, API, import, deployment, prompt, ranking,
  retrieval, consent, publication, or schema operation was performed.
