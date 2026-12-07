# Mentorax Knowledge Companion — Final Live Application Integration Report

## 1. Executive verdict

**LIVE INTEGRATION VERIFIED WITH LIMITATIONS**

The local Spring Boot backend, isolated MySQL database, real HTTP Knowledge Companion workflows, consent revocation, cache revalidation, named-person/project attribution, conflicting evidence, local Ollama fallback, Flutter widgets/static analysis, and Android emulator launch were exercised. The live emulator UI was not fully operated through synthetic sign-in and conversation screens because Android System UI became unstable. No production systems or external paid providers were contacted.

## 2. Backend startup and health

- Profile: `local-test`
- Bind address: `127.0.0.1`
- Port: `18080`
- Database: loopback `127.0.0.1:3309/mentorax_test`
- TLS: `VERIFY_IDENTITY`
- Flyway: migration 27, up to date
- Hibernate: initialized successfully
- `/actuator/health`: `UP`
- `/actuator/readiness`: protected by authentication; not used as a public live readiness claim

The dedicated test account was initially password-mismatched, so it was realigned only in the isolated test container to the pinned local-test credential. No credential value is included in this report.

## 3. Database and migration verification

Migration class:

- `FreshMySqlMigrationTest.freshMySqlSchemaMigratesAndPassesHibernateValidation`: passed
- `FreshMySqlMigrationTest.knownFailedLegacyV2AfterNormalizedV1IsRepairedAndMigrated`: passed
- Complete `FreshMySqlMigrationTest`: 2 tests, 0 failures, 0 errors, 0 skipped

The broad suite also ran both migration tests successfully.

After final verification, both dedicated migration schemas were reset to empty databases.

## 4. Synthetic account setup

Direct synthetic setup was used because the private pinned Dataset V2 identity payload was unavailable.

Created temporarily in the isolated test database:

- Two approved synthetic students:
  - `live-student-one@example.com`
  - `live-student-two@example.com`
- One approved synthetic alumnus:
  - `live-alumni-one@example.com`

The synthetic accounts were removed after testing. The final isolated database query returned:

- Synthetic `live-*@example.com` users: `0`

No real person or personal data was used.

## 5. Actual HTTP workflow results

### Authentication and conversation

- Synthetic student login succeeded.
- Conversation creation succeeded: HTTP flow returned conversation ID `1`.
- Conversation history endpoint worked.

### Grounded answer

Question:

`What technologies did Person A use in Synthetic Project Alpha?`

Result:

- Evidence status: `ALUMNI_REPORTED_EVIDENCE`
- Answer mode: `DETERMINISTIC_GROUNDED`
- Source: contribution `1`, version `1`

### Missing evidence

Question:

`What technologies did Person B use in Synthetic Project Alpha?`

Result:

- Evidence status: `INSUFFICIENT_EVIDENCE`
- Sources: none

Question:

`What outcome did Synthetic Project Z achieve?`

Result:

- Evidence status: `INSUFFICIENT_EVIDENCE`
- Sources: none

### Comparison

Question:

`Compare Synthetic Project Alpha and Synthetic Project Beta by technologies and outcomes.`

Result:

- Evidence status: `ALUMNI_REPORTED_EVIDENCE`
- Sources: contributions `1` and `2`, version `1`

### General guidance

Question:

`How should I prepare for a technical interview?`

Result:

- Evidence status: `INSUFFICIENT_EVIDENCE`
- The deterministic provider in this local run did not produce a labeled general-guidance response. General guidance remains a separate production path and was not confirmed live in this deterministic-only run.

### Human fallback

Question:

`Please connect me with an alumni mentor`

Result:

- Evidence status: `HUMAN_FALLBACK`
- Answer mode: `DISCOVER_ALUMNI`

### Authorization and malformed requests

- Cross-user conversation access: HTTP `404`
- Unauthorized conversation access: HTTP `401`
- Malformed conversation request: HTTP `400`

## 6. Consent revocation and cache invalidation

The synthetic Alpha contribution was published as an eligible source and version `1`.

Observed sequence:

1. Before revocation:
   - Evidence status: `ALUMNI_REPORTED_EVIDENCE`
   - Source: contribution `1`, version `1`
2. AI retrieval consent revoked:
   - Evidence status: `INSUFFICIENT_EVIDENCE`
   - Sources: none
3. Student visibility revoked:
   - Evidence status: `INSUFFICIENT_EVIDENCE`
   - Sources: none
4. Contribution withdrawn:
   - Evidence status: `INSUFFICIENT_EVIDENCE`
   - Sources: none

The identical question was requested after each change. The old cached answer was not returned after AI consent, visibility, or withdrawal revocation.

## 7. Contribution version verification

Synthetic Project Beta was updated and published as version `2`.

Question:

`What technologies did Person B use in Synthetic Project Beta?`

Final result after cache/freshness checks:

- Evidence status: `ALUMNI_REPORTED_EVIDENCE`
- Source: contribution `2`, version `2`

The stale version `1` was not reused in the final live answer.

## 8. Person and project attribution

Live person/project checks:

- Person A + Project Alpha grounded only when evidence named Person A and Project Alpha.
- Person B + Project Alpha returned insufficient evidence.
- Person A project technology evidence was not satisfied by project-only evidence.
- Project comparison retained both named projects and their technologies/outcomes.

### Live conflicting attribution fix

Two synthetic reports for Person A and Project Alpha contradicted each other:

- Contribution `3`: Person A used Python.
- Contribution `4`: Person A used Java.

Final live question:

`What technologies did Person A use in Synthetic Project Alpha?`

Final result:

- Evidence status: `CONFLICTING_REPORTS`
- Answer mode: `EVIDENCE_VALIDATION_CONFLICT`
- Sources: contribution `3` version `1` and contribution `4` version `1`

This confirmed that differently titled evidence is grouped to the named project and conflicting named-person technology claims abstain.

## 9. Implementation fixes

Fixed in `GroundedAnswerValidation.java`:

- Named-person technology questions require named-person-specific evidence.
- Project-only evidence cannot satisfy a named-person technology request.
- Wrong-person evidence cannot satisfy a named-person request.
- Joint Person A/Person B evidence is not promoted to a single person's answer.
- A single source can list multiple technologies without being falsely marked conflicting.
- Named-project conflict grouping prioritizes the project named in the question.
- Differently titled sources now conflict when they report different facts for the same named project.
- Offer/interview fact conflict behavior remains preserved.

Regression tests added or strengthened:

- `namedPersonTechnologyQuestionRequiresPersonSpecificEvidence`
- `oneSourceListingMultipleTechnologiesIsNotAConflict`
- `namedPersonTechnologySourcesWithDifferentLanguagesConflict`
- `differentlyTitledSourcesStillConflictForTheNamedProject`

Existing offer conflict test:

- `positiveAndNegativeOfferSentencesAreConflicting`

was also rerun and passed after the conflict grouping correction.

## 10. Flutter/backend integration

Flutter static analysis:

- `flutter analyze`
- **No issues found**

Relevant Flutter tests:

- 6 tests passed
- Knowledge Companion grounded rendering
- Timeout configuration
- Roadmap repository behavior
- Structured contribution creation/editing
- Explicit publication consent

The app API base URL supports `--dart-define=API_BASE_URL=...`.

The Android app was launched on the Pixel 7 emulator against `http://10.0.2.2:18080`.

The APK built and installed successfully. The emulator began showing unstable Android System UI behavior; synthetic sign-in and app screen navigation were not completed through UI automation.

No live backend/device workflow is claimed as passed beyond successful app launch and install.

## 11. Android emulator/device results

- Pixel 7 emulator available and launched.
- Device: `emulator-5554`, Android 17, API 37.
- Flutter APK built and installed successfully.
- Flutter run process remained attached and the app process started.
- UI automation was blocked by an Android “System UI isn’t responding” state.
- No synthetic credential was entered through the emulator UI.
- The emulator was stopped after testing.

## 12. Provider and fallback verification

Local Ollama was available with:

- `gemma3:1b`
- `gemma3:4b`
- `qwen2.5:3b-instruct`

A local backend was started with `gemma3:1b`.

Live result:

- Ollama provider was invoked.
- Provider timing: approximately 7.3 seconds.
- The provider output did not pass final grounded-answer validation.
- The approved deterministic fallback returned `ALUMNI_REPORTED_EVIDENCE`.
- Answer mode: `DETERMINISTIC_PROVIDER_FALLBACK`
- Source remained contribution `2`, version `2`.

No live Groq or OpenAI call was made.

Mock/provider suites passed:

- Groq: 11 tests
- Ollama: 5 tests
- OpenAI: 4 tests

## 13. Email-outbox suite investigation

The previously failing test:

`SecurityApiIntegrationTest.emailVerificationOutboxEntriesUseTheEncryptedDeliveryPipeline`

was investigated and rerun independently:

- Isolated rerun: 1 test, 0 failures, 0 errors, 0 skipped

The final broad suite rerun:

- `SecurityApiIntegrationTest`: 90 tests, 0 failures, 0 errors, 0 skipped

No email production behavior was changed.

## 14. Exact test totals

### Final focused RAG suite

Final command:

```text
.\mvnw.cmd -o "-Dtest=KnowledgeQuestionRequirementPlannerTest,GroundedAnswerValidationTest,GroundedAnswerSufficiencyServiceTest,GroundedKnowledgeAnswerServiceTest,GroundedKnowledgeAnswerCacheTest" test
```

Result:

- 218 tests
- 0 failures
- 0 errors
- 0 skipped

Breakdown:

- Planner: 81
- Validation: 60
- Sufficiency: 30
- Answer service: 12
- Cache: 35

### Validation and adversarial suites

- `GroundedAnswerValidationTest`: 60
- `Phase4_5ExtendedAdversarialGroundingTest`: 24
- Combined: 84 tests, 0 failures, 0 errors, 0 skipped

### Flutter

- `flutter analyze`: no issues
- Knowledge Companion tests: 6 passed

### Broad backend suite

```text
.\mvnw.cmd -o test
```

Final result:

- 875 tests
- 0 failures
- 0 errors
- 10 skipped
- `BUILD SUCCESS`

Migration suite:

- 2 tests
- 0 failures
- 0 errors
- 0 skipped

## 15. Unavailable dependencies and limitations

Unavailable or not verified:

- Live Groq/OpenAI provider calls were not made.
- A valid Ollama provider response was not obtained; the deterministic fallback was verified.
- Android synthetic sign-in and conversation navigation were not completed through UI automation.
- Live production database and deployment were not accessed.
- The private pinned Dataset V2 identity payload was unavailable, so direct synthetic accounts were created instead.
- No real alumni/contribution data was used.

## 16. Code changes

Modified:

- `alumni-connect/src/main/java/com/alumni/alumni_connect/service/GroundedAnswerValidation.java`

Added tests:

- `alumni-connect/src/test/java/com/alumni/alumni_connect/service/GroundedAnswerValidationTest.java`

No provider settings, production credentials, database configuration, API contract, Flutter production defaults, or email delivery behavior were changed.

## 17. Process and Git preservation

- Spring backend process stopped.
- Flutter run process stopped.
- Pixel emulator stopped.
- Local Ollama service was not stopped because it was pre-existing.
- Synthetic live accounts and records were removed.
- Dedicated migration schemas were reset to empty.
- Git diff check passed.
- No files were staged or committed.
- Existing dirty and untracked work was preserved.
- No production database or paid external provider was accessed.

## 18. Final verdict

**LIVE INTEGRATION VERIFIED WITH LIMITATIONS**

The live local backend, database, real HTTP consent/cache/person/project workflows, Ollama fallback, migration suite, broad backend suite, Flutter widgets/static analysis, and app launch are verified. Full synthetic UI sign-in and conversation navigation on Android, Groq/OpenAI live calls, and production verification remain limited or unexecuted.
