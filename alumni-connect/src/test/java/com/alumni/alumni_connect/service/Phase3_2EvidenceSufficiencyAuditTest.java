package com.alumni.alumni_connect.service;

import com.alumni.alumni_connect.dto.MentorDiscoveryResponse;
import com.alumni.alumni_connect.dto.knowledge.KnowledgeAnswerResponse;
import com.alumni.alumni_connect.dto.knowledge.KnowledgeContributionResponse;
import com.alumni.alumni_connect.dto.knowledge.KnowledgeRetrievalResponse;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.ExpectedCount;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestTemplate;

import java.io.IOException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class Phase3_2EvidenceSufficiencyAuditTest {
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String INTERVIEW_EXCERPT =
            "The fictional technical interview covered algorithmic complexity.";
    private static final String PREPARATION_EXCERPT =
            "For the fictional preparation scenario, review concurrency, database indexing, and failure handling.";
    private static final KnowledgeRetrievalResponse.Source INTERVIEW_SOURCE =
            source(12, 2, "INTERVIEW_EXPERIENCE", "Fictional technical interview",
                    INTERVIEW_EXCERPT, "ExampleCo", "Software Engineer");
    private static final KnowledgeRetrievalResponse.Source PREPARATION_SOURCE =
            source(13, 1, "PREPARATION_STRATEGY", "Fictional interview preparation",
                    PREPARATION_EXCERPT, "Microsoft", "Software Engineer Intern");

    @Test
    void dateInterviewerAndOfferQuestionsReceiveSourcesWithoutTheRequestedFacts() {
        List<String> questions = List.of(
                "What exact date did the alumnus receive the offer?",
                "What interviewer asked the final interview question?",
                "Did this alumnus receive an offer?");
        List<KnowledgeRetrievalResponse.Source> evidence = List.of(
                PREPARATION_SOURCE, INTERVIEW_SOURCE, INTERVIEW_SOURCE);

        for (int index = 0; index < questions.size(); index++) {
            KnowledgeAnswerResponse response = deterministicAnswer(questions.get(index),
                    List.of(evidence.get(index)));

            assertEquals("INSUFFICIENT_EVIDENCE", response.evidenceStatus());
            assertTrue(response.sources().isEmpty());
            assertTrue(response.answer().contains("don't have enough"));
            assertFalse(response.answer().contains("2025-03-07"));
            assertFalse(response.answer().contains("interviewer asked"));
            assertFalse(response.answer().contains("received an offer"));
        }
    }

    @Test
    void explicitlyRelevantPreparationTopicsAreReturnedWithTheirReference() {
        KnowledgeAnswerResponse response = deterministicAnswer(
                "What topics should I prepare for a technical interview?",
                List.of(PREPARATION_SOURCE));

        assertEquals("ALUMNI_REPORTED_EVIDENCE", response.evidenceStatus());
        assertTrue(response.answer().contains("contribution 13, version 1"));
        assertTrue(response.answer().contains("database indexing"));
    }

    @Test
    void generalAdviceFromSeveralSourcesIsAttributedAsUnverifiedAlumniInformation() {
        KnowledgeRetrievalResponse.Source second = source(14, 1, "CAREER_JOURNEY",
                "Fictional career guidance",
                "The fictional alumnus recommends practising explanations and asking for feedback.",
                "ExampleCo", "Software Engineer");

        KnowledgeAnswerResponse response = deterministicAnswer(
                "Can you share general advice based on alumni experiences?",
                List.of(PREPARATION_SOURCE, second));

        assertEquals("ALUMNI_REPORTED_EVIDENCE", response.evidenceStatus());
        assertTrue(response.answer().startsWith("Alumni-reported information (not independently verified):"));
        assertTrue(response.answer().contains("contribution 13, version 1"));
        assertTrue(response.answer().contains("contribution 14, version 1"));
        assertTrue(response.answer().contains("individual reports"));
    }

    @Test
    void extractiveValidationAcceptsAValidButQuestionIrrelevantExcerpt() {
        String validated = GroundedAnswerValidation.validateExtractiveCitations(
                INTERVIEW_EXCERPT + " [12:2]", List.of(INTERVIEW_SOURCE), 4000);

        assertEquals(INTERVIEW_EXCERPT + " [12:2]", validated);
        // The validator receives neither the question nor a requested-fact representation.
    }

    @Test
    void allModelAdaptersAcceptVerbatimEvidenceEvenWhenItDoesNotAnswerTheQuestion() throws Exception {
        for (ProviderKind kind : ProviderKind.values()) {
            ProviderFixture fixture = provider(kind);
            fixture.server().expect(requestTo(kind.endpoint()))
                    .andRespond(withSuccess(responseBody(kind, groundedOutput(kind,
                            INTERVIEW_EXCERPT, 12, 2)), MediaType.APPLICATION_JSON));

            String answer = fixture.provider().generate(
                    "What exact date did the alumnus receive the offer?",
                    List.of(INTERVIEW_SOURCE), false);

            assertTrue(answer.contains(INTERVIEW_EXCERPT), kind.name());
            assertTrue(answer.contains("[12:2]"), kind.name());
            fixture.server().verify();
        }
    }

    @Test
    void allModelAdaptersRejectUnsupportedDateAndOfferClaims() throws Exception {
        for (ProviderKind kind : ProviderKind.values()) {
            for (String unsupported : List.of(
                    "The alumnus received the offer on 2025-03-07.",
                    "The alumnus received an offer.")) {
                ProviderFixture fixture = provider(kind);
                fixture.server().expect(requestTo(kind.endpoint()))
                        .andRespond(withSuccess(responseBody(kind,
                                groundedOutput(kind, unsupported, 12, 2)), MediaType.APPLICATION_JSON));

                assertThrows(IllegalArgumentException.class,
                        () -> fixture.provider().generate(
                                "What exact date did the alumnus receive the offer?",
                                List.of(INTERVIEW_SOURCE), false),
                        kind + " accepted unsupported factual claim");
                fixture.server().verify();
            }
        }
    }

    @Test
    void allModelAdaptersRejectMissingInvalidMalformedAndEmptyOutputs() throws Exception {
        for (ProviderKind kind : ProviderKind.values()) {
            assertProviderRejectsOutput(kind, missingCitationOutput(kind));
            assertProviderRejectsOutput(kind, groundedOutput(kind, INTERVIEW_EXCERPT, 99, 9));
            assertProviderRejectsBody(kind, malformedEnvelope());
            assertProviderRejectsOutput(kind, "");
        }
    }

    @Test
    void providerExceptionsAreBoundedAndSurfacedForTheServiceFallback() throws Exception {
        for (ProviderKind kind : ProviderKind.values()) {
            ProviderFixture fixture = provider(kind);
            fixture.server().expect(kind == ProviderKind.OPENAI
                            ? ExpectedCount.twice() : ExpectedCount.once(),
                            requestTo(kind.endpoint()))
                    .andRespond(withException(new IOException("mock transport failure")));

            assertThrows(ResourceAccessException.class,
                    () -> fixture.provider().generate("question", List.of(INTERVIEW_SOURCE), false));
            fixture.server().verify();
        }
    }

    @Test
    void providerSpecificInsufficientResponsesHaveDifferentOrchestrationOutcomes() throws Exception {
        ProviderFixture openAi = provider(ProviderKind.OPENAI);
        openAi.server().expect(requestTo(ProviderKind.OPENAI.endpoint()))
                .andRespond(withSuccess(responseBody(ProviderKind.OPENAI, "{\"claims\":[]}"),
                        MediaType.APPLICATION_JSON));
        assertThrows(GroundedInsufficientEvidenceException.class,
                () -> openAi.provider().generate("What exact date?", List.of(INTERVIEW_SOURCE), false));
        openAi.server().verify();

        for (ProviderKind kind : List.of(ProviderKind.GROQ, ProviderKind.OLLAMA)) {
            ProviderFixture fixture = provider(kind);
            String refusal = "I do not have enough evidence to answer. [12:2]";
            fixture.server().expect(requestTo(kind.endpoint()))
                    .andRespond(withSuccess(responseBody(kind, refusal), MediaType.APPLICATION_JSON));

            assertThrows(IllegalArgumentException.class,
                    () -> fixture.provider().generate("What exact date?", List.of(INTERVIEW_SOURCE), false));
            fixture.server().verify();
        }
    }

    @Test
    void unsupportedExactDateQuestionAbstainsBeforeGroqOrOllamaCanReturnASourceDump() throws Exception {
        for (ProviderKind kind : List.of(ProviderKind.GROQ, ProviderKind.OLLAMA)) {
            ProviderFixture fixture = provider(kind);
            ServiceHarness harness = service(List.of(INTERVIEW_SOURCE), fixture.provider(), null, null);
            ReflectionTestUtils.setField(harness.answerService(), "provider", kind.providerId());

            KnowledgeAnswerResponse response = harness.answerService().answer(
                    "What exact date did the alumnus receive the offer?", false);

            assertEquals("INSUFFICIENT_EVIDENCE", response.evidenceStatus());
            assertTrue(response.sources().isEmpty());
            assertFalse(response.answer().contains(INTERVIEW_EXCERPT));
            fixture.server().verify();
        }
    }

    @Test
    void openAiExplicitEmptyClaimsReachTheServiceAbstentionPath() throws Exception {
        ProviderFixture fixture = provider(ProviderKind.OPENAI);
        fixture.server().expect(requestTo(ProviderKind.OPENAI.endpoint()))
                .andRespond(withSuccess(responseBody(ProviderKind.OPENAI, "{\"claims\":[]}"),
                        MediaType.APPLICATION_JSON));
        ServiceHarness harness = service(List.of(INTERVIEW_SOURCE), fixture.provider(), null, null);
        ReflectionTestUtils.setField(harness.answerService(), "provider", "openai");

        KnowledgeAnswerResponse response = harness.answerService().answer(
                "What did the fictional technical interview cover?", false);

        assertEquals("INSUFFICIENT_EVIDENCE", response.evidenceStatus());
        assertEquals("OPENAI_INSUFFICIENT_EVIDENCE", response.answerMode());
        assertTrue(response.sources().isEmpty());
        fixture.server().verify();
    }

    @Test
    void insufficientCompoundQuestionIsAbstainedBeforeItCanEnterTheCache() {
        KnowledgeRetrievalService retrieval = mock(KnowledgeRetrievalService.class);
        MentorDiscoveryService mentors = mock(MentorDiscoveryService.class);
        KnowledgeContributionService contributions = mock(KnowledgeContributionService.class);
        GroundedAnswerProvider openAi = mock(GroundedAnswerProvider.class);
        KnowledgeAnswerCacheStore cache = mock(KnowledgeAnswerCacheStore.class);
        KnowledgeAnswerCachePolicy policy = new KnowledgeAnswerCachePolicy(30, 14, 7, 3);
        String question = "How should I prepare for a Microsoft interview and what exact date did the alumnus receive the offer?";
        assertTrue(policy.decide(question).eligible());

        when(retrieval.retrieve(anyString(), isNull(), eq(0), eq(5)))
                .thenReturn(new KnowledgeRetrievalResponse(question, 0, 5, false, List.of(PREPARATION_SOURCE)));
        when(contributions.recheckAiEligible(anyList()))
                .thenReturn(List.of(eligible(PREPARATION_SOURCE)));
        when(contributions.recheckFreshAiEligibleKeys(anyList())).thenReturn(Set.of("13:1"));
        when(mentors.discover(anyString())).thenReturn(new MentorDiscoveryResponse(List.of(), "offline", true));
        when(cache.find(anyString())).thenReturn(Optional.empty());
        when(cache.tryAcquire(anyString(), anyString(), any())).thenReturn(true);
        when(cache.save(any(), anyString())).thenReturn(true);
        when(openAi.id()).thenReturn("openai");
        when(openAi.isConfigured()).thenReturn(true);
        when(openAi.generate(anyString(), anyList(), anyBoolean()))
                .thenReturn(PREPARATION_EXCERPT + " [13:1]");
        GroundedKnowledgeAnswerService answerService = new GroundedKnowledgeAnswerService(
                retrieval, mentors, contributions, List.of(openAi,
                new DeterministicGroundedAnswerProvider()), cache, policy, new SimpleMeterRegistry());
        ReflectionTestUtils.setField(answerService, "provider", "openai");

        KnowledgeAnswerResponse response = answerService.answer(question);

        assertEquals("INSUFFICIENT_EVIDENCE", response.evidenceStatus());
        assertTrue(response.sources().isEmpty());
        assertFalse(response.answer().contains("2025-"));
        verify(cache, never()).save(any(), anyString());
    }

    @Test
    void distinctQuestionsCreateDifferentCacheKeysEvenWithIdenticalEvidence() {
        KnowledgeAnswerCachePolicy policy = new KnowledgeAnswerCachePolicy(30, 14, 7, 3);
        List<KnowledgeRetrievalResponse.Source> sameSources = List.of(PREPARATION_SOURCE);
        var first = policy.decide("How do I prepare for a Microsoft interview?");
        var second = policy.decide("How should I prepare for a Microsoft interview?");

        assertTrue(first.eligible());
        assertTrue(second.eligible());
        assertNotEquals(policy.key(first, sameSources, "openai", "gpt-4.1-mini"),
                policy.key(second,
                        sameSources, "openai", "gpt-4.1-mini"));
    }

    private static void assertProviderRejectsOutput(ProviderKind kind, String output) throws Exception {
        assertProviderRejectsBody(kind, responseBody(kind, output));
    }

    private static void assertProviderRejectsBody(ProviderKind kind, String body) {
        ProviderFixture fixture = provider(kind);
        fixture.server().expect(requestTo(kind.endpoint()))
                .andRespond(withSuccess(body, MediaType.APPLICATION_JSON));

        assertThrows(RuntimeException.class,
                () -> fixture.provider().generate("What exact date?", List.of(INTERVIEW_SOURCE), false),
                kind.name());
        fixture.server().verify();
    }

    private static ProviderFixture provider(ProviderKind kind) {
        RestTemplate rest = new RestTemplate();
        MockRestServiceServer server = MockRestServiceServer.bindTo(rest).build();
        GroundedAnswerProvider provider = switch (kind) {
            case GROQ -> new GroqGroundedAnswerProvider(rest, MAPPER, "test-key",
                    "test-model", 0.1, 600, 1);
            case OPENAI -> new OpenAiGroundedAnswerProvider(rest, MAPPER,
                    "sk-" + "a".repeat(24), "gpt-4.1-mini");
            case OLLAMA -> new OllamaGroundedAnswerProvider(rest, MAPPER,
                    "http://127.0.0.1:11434", "gemma3:1b");
        };
        return new ProviderFixture(provider, server);
    }

    private static String groundedOutput(ProviderKind kind, String text, long id, int version)
            throws Exception {
        if (kind == ProviderKind.OPENAI) {
            return MAPPER.writeValueAsString(Map.of("claims", List.of(Map.of(
                    "text", text, "contributionId", id, "version", version))));
        }
        return text + " [" + id + ":" + version + "]";
    }

    private static String missingCitationOutput(ProviderKind kind) throws Exception {
        if (kind == ProviderKind.OPENAI) {
            return MAPPER.writeValueAsString(Map.of("claims", List.of(Map.of("text", INTERVIEW_EXCERPT))));
        }
        return INTERVIEW_EXCERPT;
    }

    private static String responseBody(ProviderKind kind, String output) throws Exception {
        return switch (kind) {
            case GROQ -> MAPPER.writeValueAsString(Map.of("choices", List.of(Map.of(
                    "message", Map.of("content", output)))));
            case OPENAI -> MAPPER.writeValueAsString(Map.of("output_text", output));
            case OLLAMA -> MAPPER.writeValueAsString(Map.of(
                    "message", Map.of("content", output)));
        };
    }

    private static String malformedEnvelope() {
        return "{\"unexpected\":\"provider response shape\"}";
    }

    private static KnowledgeAnswerResponse deterministicAnswer(
            String question, List<KnowledgeRetrievalResponse.Source> sources) {
        ServiceHarness harness = service(sources, new DeterministicGroundedAnswerProvider(), null, null);
        return harness.answerService().answer(question, false);
    }

    private static ServiceHarness service(List<KnowledgeRetrievalResponse.Source> sources,
            GroundedAnswerProvider configuredProvider, KnowledgeAnswerCacheStore cache,
            KnowledgeAnswerCachePolicy policy) {
        KnowledgeRetrievalService retrieval = mock(KnowledgeRetrievalService.class);
        MentorDiscoveryService mentors = mock(MentorDiscoveryService.class);
        KnowledgeContributionService contributions = mock(KnowledgeContributionService.class);
        when(retrieval.retrieve(anyString(), isNull(), eq(0), eq(5))).thenAnswer(invocation ->
                new KnowledgeRetrievalResponse(invocation.getArgument(0), 0, 5, false, sources));
        when(contributions.recheckAiEligible(anyList())).thenAnswer(invocation ->
                sources.stream().map(Phase3_2EvidenceSufficiencyAuditTest::eligible).toList());
        when(mentors.discover(anyString()))
                .thenReturn(new MentorDiscoveryResponse(List.of(), "offline", true));
        List<GroundedAnswerProvider> providers = configuredProvider.id().equals("deterministic")
                ? List.of(configuredProvider)
                : List.of(configuredProvider, new DeterministicGroundedAnswerProvider());
        GroundedKnowledgeAnswerService answerService = cache == null
                ? new GroundedKnowledgeAnswerService(retrieval, mentors, contributions, providers)
                : new GroundedKnowledgeAnswerService(retrieval, mentors, contributions, providers,
                        cache, policy, new SimpleMeterRegistry());
        ReflectionTestUtils.setField(answerService, "provider", configuredProvider.id());
        return new ServiceHarness(answerService, contributions);
    }

    private static KnowledgeContributionResponse eligible(KnowledgeRetrievalResponse.Source source) {
        LocalDateTime now = LocalDateTime.now();
        return new KnowledgeContributionResponse(source.contributionId(), source.version(), source.version(),
                source.category(), source.title(), source.excerpt(), source.companyName(), source.jobRole(),
                null, "PUBLISHED", true, true, now, now, now, List.of());
    }

    private static KnowledgeRetrievalResponse.Source source(long id, int version, String category,
            String title, String excerpt, String company, String role) {
        return new KnowledgeRetrievalResponse.Source(id, version, category, title, excerpt, 0.8,
                List.of("title", "narrative"), "Alumni-reported; synthetic fixture", company, role);
    }

    private enum ProviderKind {
        GROQ("groq", "https://api.groq.com/openai/v1/chat/completions"),
        OPENAI("openai", "https://api.openai.com/v1/responses"),
        OLLAMA("ollama", "http://127.0.0.1:11434/api/chat");

        private final String providerId;
        private final String endpoint;

        ProviderKind(String providerId, String endpoint) {
            this.providerId = providerId;
            this.endpoint = endpoint;
        }

        private String providerId() { return providerId; }
        private String endpoint() { return endpoint; }
    }

    private record ProviderFixture(GroundedAnswerProvider provider, MockRestServiceServer server) {}
    private record ServiceHarness(GroundedKnowledgeAnswerService answerService,
                                  KnowledgeContributionService contributions) {}
}
