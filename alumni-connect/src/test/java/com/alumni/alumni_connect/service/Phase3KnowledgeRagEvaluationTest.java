package com.alumni.alumni_connect.service;

import com.alumni.alumni_connect.dto.MentorDiscoveryResponse;
import com.alumni.alumni_connect.dto.knowledge.KnowledgeAnswerResponse;
import com.alumni.alumni_connect.dto.knowledge.KnowledgeContributionResponse;
import com.alumni.alumni_connect.dto.knowledge.KnowledgeRetrievalResponse;
import com.alumni.alumni_connect.entity.User;
import com.alumni.alumni_connect.security.CurrentUserService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Offline evaluation of the production lexical retrieval and answer orchestration.
 * The mocked eligibility boundary is test-only; the supplied candidate remains draft
 * with both consent flags false and is never represented as production-eligible.
 */
class Phase3KnowledgeRagEvaluationTest {
    private static final long FIXTURE_ID_BASE = 900_000L;
    private static final Pattern DETERMINISTIC_REFERENCE =
            Pattern.compile("contribution (\\d+), version (\\d+)");
    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Test
    void evaluatesProductionRetrievalAndDeterministicAnswerPipelineOffline() throws Exception {
        Path candidatePath = Path.of(System.getProperty("phase3.candidate.path",
                Path.of(System.getProperty("user.home"), "Downloads",
                        "contributions_v2_candidate.json").toString())).toAbsolutePath().normalize();
        Path evaluationPath = Path.of("..", "scripts", "evaluation",
                "rag_evaluation_v2.jsonl").toAbsolutePath().normalize();
        assertTrue(Files.isRegularFile(candidatePath), "Synthetic candidate file is required");
        assertTrue(Files.isRegularFile(evaluationPath), "Evaluation JSONL file is required");

        JsonNode candidate = MAPPER.readTree(candidatePath.toFile());
        assertTrue(candidate.path("synthetic").asBoolean());
        JsonNode contributionNodes = candidate.path("contributions");
        assertEquals(200, contributionNodes.size());

        List<KnowledgeContributionResponse> corpus = new ArrayList<>();
        Map<Long, String> syntheticIds = new HashMap<>();
        for (int index = 0; index < contributionNodes.size(); index++) {
            JsonNode row = contributionNodes.get(index);
            assertTrue(row.path("is_synthetic").asBoolean());
            assertFalse(row.path("student_visibility_consent").asBoolean());
            assertFalse(row.path("ai_retrieval_consent").asBoolean());
            long fixtureId = FIXTURE_ID_BASE + index;
            corpus.add(toContribution(fixtureId, row));
            syntheticIds.put(fixtureId, row.path("synthetic_contribution_id").asText());
        }

        List<EvaluationCase> cases = Files.readAllLines(evaluationPath).stream()
                .filter(line -> !line.isBlank())
                .map(Phase3KnowledgeRagEvaluationTest::parseCase)
                .toList();
        assertEquals(88, cases.size());

        Map<String, EvaluationCase> casesById = new HashMap<>();
        cases.forEach(testCase -> casesById.put(testCase.caseId(), testCase));
        KnowledgeContributionService contributions = mock(KnowledgeContributionService.class);
        CurrentUserService currentUser = mock(CurrentUserService.class);
        when(currentUser.requireUser()).thenReturn(new User("Phase 3 Evaluation Student",
                "phase3@student.invalid", "fixture-only", "STUDENT", "APPROVED"));
        when(contributions.listAiEligible(anyInt(), anyInt())).thenAnswer(invocation -> {
            int start = invocation.<Integer>getArgument(0) * invocation.<Integer>getArgument(1);
            int end = Math.min(start + invocation.<Integer>getArgument(1), corpus.size());
            return start >= end ? List.of() : corpus.subList(start, end);
        });
        when(contributions.recheckAiEligible(anyList())).thenAnswer(invocation -> {
            List<KnowledgeContributionService.ContributionVersionRef> refs = invocation.getArgument(0);
            Set<String> keys = new HashSet<>();
            refs.forEach(ref -> keys.add(ref.contributionId() + ":" + ref.version()));
            return corpus.stream().filter(row -> keys.contains(row.id() + ":" + row.version())).toList();
        });

        KnowledgeRetrievalService retrieval = new KnowledgeRetrievalService(contributions, currentUser);
        MentorDiscoveryService mentorDiscovery = mock(MentorDiscoveryService.class);
        when(mentorDiscovery.discover(anyString()))
                .thenReturn(new MentorDiscoveryResponse(List.of(), "offline fixture", true));
        GroundedKnowledgeAnswerService answers = new GroundedKnowledgeAnswerService(retrieval,
                mentorDiscovery, contributions, List.of(new DeterministicGroundedAnswerProvider()));

        Map<String, Metrics> byType = new TreeMap<>();
        Map<String, Metrics> bySplit = new TreeMap<>();
        Metrics overall = new Metrics();
        List<Map<String, Object>> retrievalFailures = new ArrayList<>();
        List<Map<String, Object>> answerFailures = new ArrayList<>();

        for (EvaluationCase testCase : cases) {
            String query = testCase.question();
            if ("follow_up".equals(testCase.queryType())) {
                EvaluationCase parent = casesById.get(testCase.followUpTo());
                assertTrue(parent != null, "Follow-up parent must exist");
                query = new KnowledgeConversationContextResolver().resolve(query, List.of(
                        new KnowledgeConversationContextResolver.Turn("ASSISTANT", parent.goldAnswer()),
                        new KnowledgeConversationContextResolver.Turn("USER", parent.question())));
            }

            KnowledgeRetrievalResponse retrievalResponse = retrieval.retrieve(query, null, 0, 5);
            List<Long> retrievedIds = retrievalResponse.sources().stream()
                    .map(KnowledgeRetrievalResponse.Source::contributionId).toList();
            Set<String> expectedIds = testCase.expectedEvidenceIds();
            List<String> retrievedSyntheticIds = retrievedIds.stream().map(syntheticIds::get).toList();

            KnowledgeAnswerResponse answer = answers.answer(query, false);
            Set<String> answerSourceRefs = new HashSet<>();
            answer.sources().forEach(source ->
                    answerSourceRefs.add(source.contributionId() + ":" + source.version()));
            Set<String> answerCitationRefs = deterministicReferences(answer.answer());
            boolean answerClaimsSupported = answer.sources().stream().allMatch(source ->
                    answer.answer().contains(source.excerpt())
                            && answer.answer().contains(source.title()));
            boolean citationsCorrect = answer.sources().isEmpty()
                    ? answerCitationRefs.isEmpty()
                    : answerCitationRefs.equals(answerSourceRefs);
            if (!answerClaimsSupported || !citationsCorrect) {
                answerFailures.add(failure(testCase, expectedIds, retrievedSyntheticIds,
                        "answerClaimsSupported", answerClaimsSupported,
                        "citationsCorrect", citationsCorrect,
                        "answerEvidenceStatus", answer.evidenceStatus()));
            }

            Metrics typeMetrics = byType.computeIfAbsent(testCase.queryType(), ignored -> new Metrics());
            Metrics splitMetrics = bySplit.computeIfAbsent(testCase.split(), ignored -> new Metrics());
            overall.add(testCase, retrievedSyntheticIds, answer, answerClaimsSupported, citationsCorrect);
            typeMetrics.add(testCase, retrievedSyntheticIds, answer, answerClaimsSupported, citationsCorrect);
            splitMetrics.add(testCase, retrievedSyntheticIds, answer, answerClaimsSupported, citationsCorrect);

            boolean missedEvidence = testCase.answerable()
                    && !new HashSet<>(retrievedSyntheticIds).containsAll(expectedIds);
            boolean falseEvidence = !testCase.answerable() && !retrievedSyntheticIds.isEmpty();
            if (missedEvidence || falseEvidence) {
                retrievalFailures.add(failure(testCase, expectedIds, retrievedSyntheticIds,
                        "failure", missedEvidence ? "expected_evidence_missed" : "unanswerable_has_sources"));
            }
        }

        Map<String, Object> output = new LinkedHashMap<>();
        output.put("evaluationCases", cases.size());
        output.put("corpusContributions", corpus.size());
        output.put("retrievalMode", "production KnowledgeRetrievalService; semantic ranker disabled");
        output.put("answerMode", "production GroundedKnowledgeAnswerService and deterministic provider");
        output.put("testOnlyBoundary", "mocked listAiEligible/recheckAiEligible; fixture records remain draft with both consent flags false");
        output.put("overall", overall.asMap());
        output.put("byQueryType", metricMaps(byType));
        output.put("bySplit", metricMaps(bySplit));
        output.put("retrievalFailures", retrievalFailures);
        output.put("answerGroundingFailures", answerFailures);
        System.out.println("PHASE3_EVALUATION=" + MAPPER.writeValueAsString(output));

        assertEquals(88, overall.caseCount);
        assertEquals(72, overall.answerableCount);
        assertEquals(16, overall.unanswerableCount);
    }

    private static KnowledgeContributionResponse toContribution(long fixtureId, JsonNode row) {
        JsonNode request = row.path("request");
        List<KnowledgeContributionResponse.Entry> entries = new ArrayList<>();
        for (JsonNode entry : request.path("entries")) {
            entries.add(new KnowledgeContributionResponse.Entry(
                    entry.path("type").asText(),
                    entry.path("position").asInt(),
                    nullableInt(entry, "parentPosition"),
                    nullableText(entry, "value"),
                    nullableText(entry, "detail"),
                    nullableText(entry, "url"),
                    nullableText(entry, "fromRole"),
                    nullableText(entry, "toRole"),
                    nullableInt(entry, "year")));
        }
        LocalDateTime fixtureTime = LocalDateTime.of(2026, 1, 1, 0, 0);
        return new KnowledgeContributionResponse(fixtureId, 1, null,
                request.path("category").asText(), request.path("title").asText(),
                request.path("narrative").asText(), request.path("companyName").asText(),
                request.path("jobRole").asText(), nullableInt(request, "experienceYear"),
                "DRAFT", false, false, fixtureTime, fixtureTime, null, entries);
    }

    private static EvaluationCase parseCase(String line) {
        try {
            JsonNode row = MAPPER.readTree(line);
            Set<String> evidence = new HashSet<>();
            row.path("expected_evidence_contribution_ids").forEach(value -> evidence.add(value.asText()));
            return new EvaluationCase(row.path("case_id").asText(), row.path("split").asText(),
                    row.path("query_type").asText(), row.path("answerable").asBoolean(),
                    row.path("question").asText(), evidence,
                    nullableText(row, "follow_up_to"), row.path("gold_answer").asText());
        } catch (Exception failure) {
            throw new IllegalArgumentException("Invalid Phase 3 evaluation case", failure);
        }
    }

    private static Integer nullableInt(JsonNode row, String name) {
        JsonNode value = row.get(name);
        return value == null || value.isNull() ? null : value.asInt();
    }

    private static String nullableText(JsonNode row, String name) {
        JsonNode value = row.get(name);
        return value == null || value.isNull() ? null : value.asText();
    }

    private static Set<String> deterministicReferences(String answer) {
        Set<String> references = new HashSet<>();
        Matcher matcher = DETERMINISTIC_REFERENCE.matcher(answer);
        while (matcher.find()) references.add(matcher.group(1) + ":" + matcher.group(2));
        return references;
    }

    private static Map<String, Object> failure(EvaluationCase testCase, Set<String> expected,
                                               List<String> retrieved, Object... details) {
        Map<String, Object> value = new LinkedHashMap<>();
        value.put("caseId", testCase.caseId());
        value.put("queryType", testCase.queryType());
        value.put("split", testCase.split());
        value.put("query", testCase.question());
        value.put("expectedEvidence", expected.stream().sorted().toList());
        value.put("retrievedEvidence", retrieved);
        for (int index = 0; index + 1 < details.length; index += 2)
            value.put(details[index].toString(), details[index + 1]);
        return value;
    }

    private static Map<String, Object> metricMaps(Map<String, Metrics> metrics) {
        Map<String, Object> result = new TreeMap<>();
        metrics.forEach((name, value) -> result.put(name, value.asMap()));
        return result;
    }

    private record EvaluationCase(String caseId, String split, String queryType,
                                  boolean answerable, String question,
                                  Set<String> expectedEvidenceIds, String followUpTo,
                                  String goldAnswer) {}

    private static final class Metrics {
        private int caseCount;
        private int answerableCount;
        private int unanswerableCount;
        private int expectedEvidenceCount;
        private int expectedEvidenceRetrieved;
        private int answerableCasesWithEvidence;
        private int unanswerableCasesWithNoSources;
        private int abstainedAnswers;
        private int answersWithSources;
        private int groundedAnswers;
        private int correctlyCitedAnswers;
        private double precisionAt3;
        private double recallAt1;
        private double recallAt3;
        private double recallAt5;
        private double reciprocalRank;

        private void add(EvaluationCase testCase, List<String> retrieved,
                         KnowledgeAnswerResponse answer, boolean claimsSupported,
                         boolean citationsCorrect) {
            caseCount++;
            if (testCase.answerable()) {
                answerableCount++;
                expectedEvidenceCount += testCase.expectedEvidenceIds().size();
                int relevantAt1 = relevantAt(retrieved, testCase.expectedEvidenceIds(), 1);
                int relevantAt3 = relevantAt(retrieved, testCase.expectedEvidenceIds(), 3);
                int relevantAt5 = relevantAt(retrieved, testCase.expectedEvidenceIds(), 5);
                precisionAt3 += relevantAt3 / 3.0;
                recallAt1 += (double) relevantAt1 / testCase.expectedEvidenceIds().size();
                recallAt3 += (double) relevantAt3 / testCase.expectedEvidenceIds().size();
                recallAt5 += (double) relevantAt5 / testCase.expectedEvidenceIds().size();
                expectedEvidenceRetrieved += relevantAt5;
                if (relevantAt5 > 0) answerableCasesWithEvidence++;
                reciprocalRank += reciprocalRank(retrieved, testCase.expectedEvidenceIds());
            } else {
                unanswerableCount++;
                if (retrieved.isEmpty()) unanswerableCasesWithNoSources++;
                if ("INSUFFICIENT_EVIDENCE".equals(answer.evidenceStatus())) abstainedAnswers++;
            }
            if (!answer.sources().isEmpty()) {
                answersWithSources++;
                if (claimsSupported) groundedAnswers++;
                if (citationsCorrect) correctlyCitedAnswers++;
            }
        }

        private Map<String, Object> asMap() {
            Map<String, Object> value = new LinkedHashMap<>();
            value.put("caseCount", caseCount);
            value.put("answerableCount", answerableCount);
            value.put("unanswerableCount", unanswerableCount);
            value.put("recallAt1", mean(recallAt1, answerableCount));
            value.put("recallAt3", mean(recallAt3, answerableCount));
            value.put("recallAt5", mean(recallAt5, answerableCount));
            value.put("precisionAt3", mean(precisionAt3, answerableCount));
            value.put("mrr", mean(reciprocalRank, answerableCount));
            value.put("expectedEvidenceCoverageAt5", ratio(expectedEvidenceRetrieved, expectedEvidenceCount));
            value.put("answerableCaseEvidenceCoverageAt5",
                    ratio(answerableCasesWithEvidence, answerableCount));
            value.put("unanswerableNoSourceRate",
                    ratio(unanswerableCasesWithNoSources, unanswerableCount));
            value.put("unanswerableAbstentionRate", ratio(abstainedAnswers, unanswerableCount));
            value.put("answersWithSources", answersWithSources);
            value.put("groundedAnswerRate", ratio(groundedAnswers, answersWithSources));
            value.put("correctCitationReferenceRate", ratio(correctlyCitedAnswers, answersWithSources));
            return value;
        }

        private static int relevantAt(List<String> ranked, Set<String> expected, int limit) {
            int count = 0;
            for (int index = 0; index < Math.min(limit, ranked.size()); index++)
                if (expected.contains(ranked.get(index))) count++;
            return count;
        }

        private static double reciprocalRank(List<String> ranked, Set<String> expected) {
            for (int index = 0; index < ranked.size(); index++)
                if (expected.contains(ranked.get(index))) return 1.0 / (index + 1);
            return 0;
        }

        private static double mean(double value, int count) {
            return count == 0 ? 0 : round(value / count);
        }

        private static double ratio(int numerator, int denominator) {
            return denominator == 0 ? 0 : round((double) numerator / denominator);
        }

        private static double round(double value) {
            return Math.round(value * 1000.0) / 1000.0;
        }
    }
}
