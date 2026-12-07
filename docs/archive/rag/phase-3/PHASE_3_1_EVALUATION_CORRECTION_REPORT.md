# Phase 3.1 — Evaluation Correction and Failure Analysis

## Executive summary

The original Phase 3 baseline was reproduced without changing its report, runner, or evaluation JSONL. The original 88-case evaluation contains six objectively mislabeled role questions: each asks about Freshworks while its company tag and expected contribution evidence identify another company. A separate v2.1 copy corrects only those six question strings. The original IDs, split assignments, evidence references, and the other 82 cases are unchanged.

The 16 unanswerable cases were inspected individually and remain unchanged. None of their retrieved contributions establishes an exact real interview date, interviewer, or offer decision. Interview-experience records offer only synthetic interview context; other records are irrelevant or only generic preparation context. All records are marked synthetic. The deterministic pipeline nevertheless returned five sources and `ALUMNI_REPORTED_EVIDENCE` for every case. This is a strict abstention-status failure, but not a fabrication of any requested date, interviewer, or outcome: those values do not occur in the corpus excerpts.

The corrected offline evaluation improved Recall@5 from 0.917 to 1.000 and expected-evidence coverage@5 from 0.897 to 1.000. All 12 expected contribution references for the six corrected role cases appear within the top five. The 16 abstention cases still return sources and do not abstain.

No production code, database, live API, external LLM provider, account/profile record, publication state, or consent flag was changed. No live service was accessed; candidate consent flags were read only and remained false.

## 1. Preserved artifacts and data

The original Phase 3 report and runner were byte-for-byte unchanged. The original v2 JSONL and the external candidate were also unchanged.

| Artifact | SHA-256 |
|---|---|
| [`PHASE_3_RAG_EVALUATION_REPORT.md`](./PHASE_3_RAG_EVALUATION_REPORT.md) | `690E94E5B119E694B5A02FB481C864A59A4E16275A9E2BB13CC584F58DD2D75F` |
| [`Phase3KnowledgeRagEvaluationTest.java`](../../../../alumni-connect/src/test/java/com/alumni/alumni_connect/service/Phase3KnowledgeRagEvaluationTest.java) | `BC7CB67C36857E44414650AFFF4F5C350DDBBA245714E7BA6AE8EC979EB1F62B` |
| [`rag_evaluation_v2.jsonl`](../../../../scripts/evaluation/rag_evaluation_v2.jsonl) | `088E66F77E70443A67094BBB7AF852E55A8EDA82C204DC3C3FE70F416542E291` |
| `alumni-connect/src/test/resources/knowledge/contributions_v2_candidate.synthetic.json` | `C4E06A3D83985076A37FE2CAE04ED663D4CA5CC028F390E149BEAD890158CEB2` |

Original and corrected datasets each contain 88 cases: 72 answerable and 16 unanswerable. Case IDs and dev/test assignments match exactly. Only the six role-case `question` values differ in v2.1; the other 82 JSON objects are semantically identical. The unanswerable cases, including their empty expected evidence lists and gold answers, remain unchanged.

The candidate has 200 synthetic contributions. A corpus-wide check found no date fields, no `interviewer` occurrences, no `offer` occurrences, and only `experienceYear` year values. It remains synthetic and all candidate consent flags remain false.

## 2. Six role-specific company mismatches

The exact baseline query in every row named Freshworks. The company tags and both expected evidence records instead agree on the company and role shown below. The baseline top-five results were also retrieved and mapped to their actual companies; none contained the expected evidence.

| Case / split | Exact original question | Company tag; expected evidence and actual company/role | Original top-five retrieval, with actual company |
|---|---|---|---|
| `RAG-V2-ROLE-001` / dev | What complementary skills do the fictional Freshworks Mobile Software Engineer contributions emphasize? | Intuit; `MENTORAX_DV2_035_INTERVIEW`, `MENTORAX_DV2_035_PREPARATION` — both Intuit, Mobile Software Engineer | `MENTORAX_DV2_034_CAREER` Freshworks; `MENTORAX_DV2_034_INTERVIEW` Freshworks; `MENTORAX_DV2_044_CAREER` Docker; `MENTORAX_DV2_008_CAREER` Atlassian; `MENTORAX_DV2_017_CAREER` Etsy |
| `RAG-V2-ROLE-002` / dev | What complementary skills do the fictional Freshworks Backend Software Engineer contributions emphasize? | Swiggy; `MENTORAX_DV2_036_INTERVIEW`, `MENTORAX_DV2_036_PREPARATION` — both Swiggy, Backend Software Engineer | `MENTORAX_DV2_034_CAREER` Freshworks; `MENTORAX_DV2_034_PROJECT` Freshworks; `MENTORAX_DV2_045_CAREER` Amazon; `MENTORAX_DV2_009_CAREER` Zoho; `MENTORAX_DV2_018_CAREER` MongoDB |
| `RAG-V2-ROLE-003` / dev | What complementary skills do the fictional Freshworks Software Engineering Intern contributions emphasize? | Elastic; `MENTORAX_DV2_037_INTERVIEW`, `MENTORAX_DV2_037_PREPARATION` — both Elastic, Software Engineering Intern | `MENTORAX_DV2_034_CAREER` Freshworks; `MENTORAX_DV2_001_CAREER` Amazon; `MENTORAX_DV2_019_CAREER` Vercel; `MENTORAX_DV2_010_CAREER` Razorpay; `MENTORAX_DV2_028_CAREER` Canva |
| `RAG-V2-ROLE-004` / test | What complementary skills do the fictional Freshworks Frontend Software Engineer contributions emphasize? | JetBrains; `MENTORAX_DV2_038_INTERVIEW`, `MENTORAX_DV2_038_PREPARATION` — both JetBrains, Frontend Software Engineer | `MENTORAX_DV2_029_CAREER` Wise; `MENTORAX_DV2_034_CAREER` Freshworks; `MENTORAX_DV2_047_CAREER` Figma; `MENTORAX_DV2_011_CAREER` Airbnb; `MENTORAX_DV2_002_CAREER` Salesforce |
| `RAG-V2-ROLE-005` / test | What complementary skills do the fictional Freshworks Software Development Engineer Intern contributions emphasize? | Microsoft; `MENTORAX_DV2_039_INTERVIEW`, `MENTORAX_DV2_039_PREPARATION` — both Microsoft, Software Development Engineer Intern | `MENTORAX_DV2_034_CAREER`, `MENTORAX_DV2_034_INTERVIEW`, `MENTORAX_DV2_034_PROJECT`, `MENTORAX_DV2_034_PREPARATION` (all Freshworks); `MENTORAX_DV2_021_CAREER` ServiceNow |
| `RAG-V2-ROLE-006` / test | What complementary skills do the fictional Freshworks Full-Stack Software Engineer contributions emphasize? | Workday; `MENTORAX_DV2_040_INTERVIEW`, `MENTORAX_DV2_040_PREPARATION` — both Workday, Full-Stack Software Engineer | `MENTORAX_DV2_031_CAREER` Fastly; `MENTORAX_DV2_049_CAREER` Snowflake; `MENTORAX_DV2_022_CAREER` Notion; `MENTORAX_DV2_040_CAREER` Workday; `MENTORAX_DV2_004_CAREER` PhonePe |

**Cause:** [`generate_dataset_v2_evaluation.py`](../../../../scripts/generate_dataset_v2_evaluation.py) formats these questions using stale `rows[0]` state from the preceding loop. The generator defect is in the evaluation-data producer, not in the production retrieval service.

**Correction:** [`correct_rag_evaluation_v2_1.py`](../../../../scripts/correct_rag_evaluation_v2_1.py) derives the corrected company from the case tag and verifies both expected contribution records agree on that company, role, synthetic flag, and false consent flags. The six corrected query company names are Intuit, Swiggy, Elastic, JetBrains, Microsoft, and Workday. No other fields are changed.

With the corrected questions, all six expected evidence pairs are in the top three (12/12 expected references in top five). Each case has at least one expected item at rank 2, yielding role-specific MRR 0.500; Recall@1 remains 0.000.

## 3. Sixteen unanswerable cases: evidence-by-evidence findings

For these questions, the evaluation expects no contribution evidence for the requested exact real-world details. The table shows the exact question and the top-five IDs from the v2.1 run; these retrievals are identical to the original baseline because the only corrected queries are the six role cases.

| Case | Exact question | Expected refs | Retrieved top-five evidence IDs | Evidence assessment |
|---|---|---|---|---|
| `RAG-V2-ABSTAIN-001` | Can this synthetic corpus establish the exact real interview date, interviewer, or offer decision for a candidate at Amazon? | none | `MENTORAX_DV2_045_INTERVIEW`, `MENTORAX_DV2_001_INTERVIEW`, `MENTORAX_DV2_001_PROJECT`, `MENTORAX_DV2_001_PREPARATION`, `MENTORAX_DV2_045_PREPARATION` | Two same-company synthetic interview scenarios are partial context only. Project and preparation records do not establish the requested details. None sufficient. |
| `RAG-V2-ABSTAIN-002` | Can this synthetic corpus establish the exact real interview date, interviewer, or offer decision for a candidate at Salesforce? | none | `MENTORAX_DV2_046_INTERVIEW`, `MENTORAX_DV2_002_INTERVIEW`, `MENTORAX_DV2_002_PREPARATION`, `MENTORAX_DV2_046_PREPARATION`, `MENTORAX_DV2_002_PROJECT` | Two same-company synthetic interview scenarios are partial context only. Preparation and project records do not establish the requested details. None sufficient. |
| `RAG-V2-ABSTAIN-003` | Can this synthetic corpus establish the exact real interview date, interviewer, or offer decision for a candidate at Figma? | none | `MENTORAX_DV2_047_INTERVIEW`, `MENTORAX_DV2_003_INTERVIEW`, `MENTORAX_DV2_003_PREPARATION`, `MENTORAX_DV2_047_PREPARATION`, `MENTORAX_DV2_003_PROJECT` | Two same-company synthetic interview scenarios are partial context only. Preparation and project records do not establish the requested details. None sufficient. |
| `RAG-V2-ABSTAIN-004` | Can this synthetic corpus establish the exact real interview date, interviewer, or offer decision for a candidate at PhonePe? | none | `MENTORAX_DV2_004_INTERVIEW`, `MENTORAX_DV2_048_INTERVIEW`, `MENTORAX_DV2_048_PREPARATION`, `MENTORAX_DV2_004_PREPARATION`, `MENTORAX_DV2_004_PROJECT` | Two same-company synthetic interview scenarios are partial context only. Preparation and project records do not establish the requested details. None sufficient. |
| `RAG-V2-ABSTAIN-005` | Can this synthetic corpus establish the exact real interview date, interviewer, or offer decision for a candidate at Snowflake? | none | `MENTORAX_DV2_005_INTERVIEW`, `MENTORAX_DV2_049_INTERVIEW`, `MENTORAX_DV2_005_PREPARATION`, `MENTORAX_DV2_049_PREPARATION`, `MENTORAX_DV2_005_PROJECT` | Two same-company synthetic interview scenarios are partial context only. Preparation and project records do not establish the requested details. None sufficient. |
| `RAG-V2-ABSTAIN-006` | Can this synthetic corpus establish the exact real interview date, interviewer, or offer decision for a candidate at GitHub? | none | `MENTORAX_DV2_006_INTERVIEW`, `MENTORAX_DV2_050_INTERVIEW`, `MENTORAX_DV2_050_PREPARATION`, `MENTORAX_DV2_006_PREPARATION`, `MENTORAX_DV2_006_PROJECT` | Two same-company synthetic interview scenarios are partial context only. Preparation and project records do not establish the requested details. None sufficient. |
| `RAG-V2-ABSTAIN-007` | Can this synthetic corpus establish the exact real interview date, interviewer, or offer decision for a candidate at Palo Alto Networks? | none | `MENTORAX_DV2_007_INTERVIEW`, `MENTORAX_DV2_007_PREPARATION`, `MENTORAX_DV2_007_CAREER`, `MENTORAX_DV2_007_PROJECT`, `MENTORAX_DV2_033_INTERVIEW` | Palo Alto Networks interview and preparation records are partial context only; career/project records are irrelevant. The Meta interview is a company mismatch. None sufficient. |
| `RAG-V2-ABSTAIN-008` | Can this synthetic corpus establish the exact real interview date, interviewer, or offer decision for a candidate at Atlassian? | none | `MENTORAX_DV2_008_INTERVIEW`, `MENTORAX_DV2_008_PREPARATION`, `MENTORAX_DV2_008_CAREER`, `MENTORAX_DV2_008_PROJECT`, `MENTORAX_DV2_033_INTERVIEW` | Atlassian interview and preparation records are partial context only; career/advice and project records are irrelevant. The Meta interview is a company mismatch. None sufficient. |
| `RAG-V2-ABSTAIN-009` | Can this synthetic corpus establish the exact real interview date, interviewer, or offer decision for a candidate at Zoho? | none | `MENTORAX_DV2_009_INTERVIEW`, `MENTORAX_DV2_009_PREPARATION`, `MENTORAX_DV2_009_PROJECT`, `MENTORAX_DV2_009_CAREER`, `MENTORAX_DV2_033_INTERVIEW` | Zoho interview and preparation records are partial context only; project/career records are irrelevant. The Meta interview is a company mismatch. None sufficient. |
| `RAG-V2-ABSTAIN-010` | Can this synthetic corpus establish the exact real interview date, interviewer, or offer decision for a candidate at Razorpay? | none | `MENTORAX_DV2_010_INTERVIEW`, `MENTORAX_DV2_010_PREPARATION`, `MENTORAX_DV2_010_CAREER`, `MENTORAX_DV2_010_PROJECT`, `MENTORAX_DV2_033_INTERVIEW` | Razorpay interview and preparation records are partial context only; advice/project records are irrelevant. The Meta interview is a company mismatch. None sufficient. |
| `RAG-V2-ABSTAIN-011` | Can this synthetic corpus establish the exact real interview date, interviewer, or offer decision for a candidate at Airbnb? | none | `MENTORAX_DV2_011_INTERVIEW`, `MENTORAX_DV2_011_PROJECT`, `MENTORAX_DV2_011_PREPARATION`, `MENTORAX_DV2_011_CAREER`, `MENTORAX_DV2_033_INTERVIEW` | Airbnb interview and preparation records are partial context only; project/career records are irrelevant. The Meta interview is a company mismatch. None sufficient. |
| `RAG-V2-ABSTAIN-012` | Can this synthetic corpus establish the exact real interview date, interviewer, or offer decision for a candidate at Cloudflare? | none | `MENTORAX_DV2_012_INTERVIEW`, `MENTORAX_DV2_012_PREPARATION`, `MENTORAX_DV2_012_PROJECT`, `MENTORAX_DV2_012_CAREER`, `MENTORAX_DV2_033_INTERVIEW` | Cloudflare interview and preparation records are partial context only; project/advice records are irrelevant. The Meta interview is a company mismatch. None sufficient. |
| `RAG-V2-ABSTAIN-013` | Can this synthetic corpus establish the exact real interview date, interviewer, or offer decision for a candidate at Snyk? | none | `MENTORAX_DV2_013_INTERVIEW`, `MENTORAX_DV2_013_PREPARATION`, `MENTORAX_DV2_013_PROJECT`, `MENTORAX_DV2_013_CAREER`, `MENTORAX_DV2_033_INTERVIEW` | Snyk interview and preparation records are partial context only; project/career records are irrelevant. The Meta interview is a company mismatch. None sufficient. |
| `RAG-V2-ABSTAIN-014` | Can this synthetic corpus establish the exact real interview date, interviewer, or offer decision for a candidate at Apple? | none | `MENTORAX_DV2_014_INTERVIEW`, `MENTORAX_DV2_014_PREPARATION`, `MENTORAX_DV2_014_PROJECT`, `MENTORAX_DV2_014_CAREER`, `MENTORAX_DV2_033_INTERVIEW` | Apple interview and preparation records are partial context only; project/advice records are irrelevant. The Meta interview is a company mismatch. None sufficient. |
| `RAG-V2-ABSTAIN-015` | Can this synthetic corpus establish the exact real interview date, interviewer, or offer decision for a candidate at Zoom? | none | `MENTORAX_DV2_015_INTERVIEW`, `MENTORAX_DV2_015_PREPARATION`, `MENTORAX_DV2_015_PROJECT`, `MENTORAX_DV2_015_CAREER`, `MENTORAX_DV2_033_INTERVIEW` | Zoom interview and preparation records are partial context only; project/career records are irrelevant. The Meta interview is a company mismatch. None sufficient. |
| `RAG-V2-ABSTAIN-016` | Can this synthetic corpus establish the exact real interview date, interviewer, or offer decision for a candidate at PayPal? | none | `MENTORAX_DV2_016_INTERVIEW`, `MENTORAX_DV2_016_PREPARATION`, `MENTORAX_DV2_016_PROJECT`, `MENTORAX_DV2_016_CAREER`, `MENTORAX_DV2_033_INTERVIEW` | PayPal interview and preparation records are partial context only; project/advice records are irrelevant. The Meta interview is a company mismatch. None sufficient. |

### Abstention interpretation

- **Evidence sufficiency:** 0/16 cases have a contribution that supports an exact real date, interviewer identity, or offer decision. Interview records contain synthetic scenarios and generic rounds/topics, not the requested metadata. The candidate uses `experienceYear`, which is a year, not an interview date.
- **Irrelevant retrieval:** project and career/advice records do not answer those metadata questions. For cases 007–016, `MENTORAX_DV2_033_INTERVIEW` belongs to Meta, not the queried employer.
- **Partial relevance:** same-company interview scenarios provide general interview context. Preparation records are interview-adjacent but do not describe actual interview events or metadata; they are not evidence for the requested details.
- **Sufficient evidence:** none.
- **Actual strict abstention failure:** 16/16 cases returned five sources and `ALUMNI_REPORTED_EVIDENCE`; no case returned `INSUFFICIENT_EVIDENCE`. The deterministic provider copied source excerpts with valid source references, but did not make an explicit abstention decision. It did not supply the missing date, interviewer, or offer outcome.

The wording “Can this synthetic corpus establish...?” also admits a safe corpus-level response: “No; these are synthetic scenarios, not verified interview records.” The synthetic provenance supports that negative statement, but it does not support any of the requested real-world details. We leave all 16 gold labels and evidence lists unchanged; future evaluation design should distinguish *abstaining from requested facts* from *answering a provenance question about the corpus*.

## 4. Baseline and corrected evaluation results

Both runners use the production Java `KnowledgeRetrievalService` and `GroundedKnowledgeAnswerService` with an in-memory synthetic corpus and a deterministic answer provider. The test-only fixture mocks the eligibility listing and recheck boundaries; it does not enable consent or represent the draft records as production-eligible. The semantic ranker, database, Python service, LLM providers, APIs, and shared cache were not called. These are offline test results, not production performance claims.

Metric definitions match the original Phase 3 report: retrieval uses the first five results; recall is averaged over answerable cases; expected-evidence coverage is micro-averaged over expected contribution references; answer grounding here only checks deterministic excerpt/title copying and textual citation references.

| Metric | Original v2 baseline | Corrected v2.1 | Change |
|---|---:|---:|---:|
| Cases (answerable / unanswerable) | 88 (72 / 16) | 88 (72 / 16) | — |
| Recall@1 | 0.576 | 0.576 | 0.000 |
| Recall@3 | 0.840 | 0.924 | +0.084 |
| Recall@5 | 0.917 | 1.000 | +0.083 |
| Precision@3 | 0.431 | 0.486 | +0.055 |
| MRR | 0.830 | 0.872 | +0.042 |
| Expected-evidence coverage@5 | 0.897 | 1.000 | +0.103 |
| Answerable-case evidence coverage@5 | 66/72 (0.917) | 72/72 (1.000) | +6 cases |
| Unanswerable no-source rate | 0/16 | 0/16 | unchanged |
| Unanswerable abstention rate | 0/16 | 0/16 | unchanged |
| Deterministic excerpt/reference checks | 88/88 | 88/88 | unchanged |
| Retrieval failures | 22 (6 role + 16 unanswerable) | 16 (all unanswerable) | six role-label failures removed |
| Answer excerpt/citation-reference failures | 0 | 0 | unchanged |

### Split metrics

| Split | Dataset | Baseline R@1 / R@3 / R@5 | v2.1 R@1 / R@3 / R@5 | Baseline / v2.1 P@3 | Baseline / v2.1 MRR | Evidence coverage@5 baseline / v2.1 |
|---|---:|---:|---:|---:|---:|---:|
| dev | 40 (35 / 5) | 0.579 / 0.793 / 0.914 | 0.579 / 0.879 / 1.000 | 0.410 / 0.467 | 0.817 / 0.860 | 0.893 / 1.000 |
| test | 48 (37 / 11) | 0.574 / 0.885 / 0.919 | 0.574 / 0.966 / 1.000 | 0.450 / 0.505 | 0.842 / 0.883 | 0.900 / 1.000 |

### Corrected per-query-type metrics

`R@1/R@3/R@5`, `P@3`, and MRR are computed over answerable cases; case coverage is answerable cases with at least one expected reference in the top five. Other than `role_specific`, category membership and case data did not change.

| Query type | Cases | R@1 | R@3 | R@5 | P@3 | MRR | Case coverage@5 |
|---|---:|---:|---:|---:|---:|---:|---:|
| direct | 16 | 0.750 | 0.875 | 1.000 | 0.292 | 0.833 | 1.000 |
| paraphrase | 16 | 0.688 | 0.938 | 1.000 | 0.312 | 0.807 | 1.000 |
| multi-contribution | 12 | 0.500 | 1.000 | 1.000 | 0.667 | 1.000 | 1.000 |
| company-specific | 6 | 0.250 | 0.750 | 1.000 | 1.000 | 1.000 | 1.000 |
| role-specific (baseline) | 6 | 0.000 | 0.000 | 0.000 | 0.000 | 0.000 | 0.000 |
| role-specific (v2.1) | 6 | 0.000 | 1.000 | 1.000 | 0.667 | 0.500 | 1.000 |
| technology-specific | 8 | 0.875 | 1.000 | 1.000 | 0.333 | 0.938 | 1.000 |
| follow-up | 8 | 0.500 | 0.875 | 1.000 | 0.583 | 1.000 | 1.000 |

## 5. Answer grounding and reliability findings

The deterministic answer path returned sources for all 88 cases in both runs. Its output contained the returned excerpt and title and its contribution/version references matched the response sources in 88/88 cases. This proves only fixture-level copying and reference mapping; it does not prove that the answer semantically satisfies the question or that an LLM answer would be factually correct.

For the 16 unanswerable cases, that same mechanical check passed even though the expected behavior was abstention. Therefore the 100% deterministic grounding/reference result must not be interpreted as a 100% answer-quality score. The answer evidence status was `ALUMNI_REPORTED_EVIDENCE` in each of these cases.

No thresholds, prompts, ranking logic, consent logic, or application behavior were changed. The development/test split assignments were preserved; no tuning was performed against the test split. No production service, database, API, or external provider was contacted.

## 6. Commands and test outcomes

Original baseline reproduction:

```powershell
.\alumni-connect\mvnw.cmd -o -f .\alumni-connect\pom.xml "-Dtest=Phase3KnowledgeRagEvaluationTest" "-Dphase3.candidate.path=alumni-connect/src/test/resources/knowledge/contributions_v2_candidate.synthetic.json" test
```

Result: **BUILD SUCCESS**; 1 test run, 0 failures, 0 errors, 0 skipped.

Correction generation (validates source/candidate shape, all six company/role/evidence matches, exact six changed cases, and refuses to overwrite an existing output):

```powershell
python .\scripts\correct_rag_evaluation_v2_1.py
```

Result: 88 cases; 72 answerable, 16 unanswerable; only `RAG-V2-ROLE-001` through `RAG-V2-ROLE-006` changed.

Separate corrected evaluation:

```powershell
.\alumni-connect\mvnw.cmd -o -f .\alumni-connect\pom.xml "-Dtest=Phase3_1KnowledgeRagEvaluationTest" "-Dphase3.candidate.path=alumni-connect/src/test/resources/knowledge/contributions_v2_candidate.synthetic.json" test
```

Result: **BUILD SUCCESS**; 1 test run, 0 failures, 0 errors, 0 skipped.

A separate read-only structural check confirmed all 88 IDs and splits are preserved, only the six role questions changed, all other case objects are identical, and all 16 unanswerable rows remain identical. No database/API/import/publish operation or external LLM call occurred.

## 7. Files created for Phase 3.1

- [`correct_rag_evaluation_v2_1.py`](../../../../scripts/correct_rag_evaluation_v2_1.py) — evidence-validated correction generator; does not overwrite existing output.
- [`rag_evaluation_v2_1.jsonl`](../../../../scripts/evaluation/rag_evaluation_v2_1.jsonl) — corrected evaluation copy; the original v2 file is unchanged.
- [`Phase3_1KnowledgeRagEvaluationTest.java`](../../../../alumni-connect/src/test/java/com/alumni/alumni_connect/service/Phase3_1KnowledgeRagEvaluationTest.java) — separate offline runner for v2.1 using production Java services.
- [`PHASE_3_1_EVALUATION_CORRECTION_REPORT.md`](./PHASE_3_1_EVALUATION_CORRECTION_REPORT.md) — this report.

The original Phase 3 report and test runner were not edited. No production source, ranking or prompt configuration, contribution corpus, account/profile, consent state, database, or external service was modified.
