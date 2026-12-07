package com.alumni.alumni_connect.service;

import com.alumni.alumni_connect.dto.MentorDiscoveryResponse;
import com.alumni.alumni_connect.dto.knowledge.KnowledgeContributionResponse;
import com.alumni.alumni_connect.dto.knowledge.KnowledgeRetrievalResponse;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class GroundedAnswerSufficiencyServiceTest {
    private static final KnowledgeRetrievalResponse.Source SOURCE = new KnowledgeRetrievalResponse.Source(
            31, 2, "PROJECT_EXPERIENCE", "Backend project",
            "The project backend was implemented in Java. The team reviewed concurrency.",
            0.8, List.of("narrative"), "synthetic fixture", "ExampleCo", "Software Engineer");

    @Test
    void finalValidationRejectsAnExtractiveButQuestionIrrelevantProviderClaim() {
        for (String providerId : List.of("groq", "openai", "ollama")) {
            GroundedAnswerProvider provider = mock(GroundedAnswerProvider.class);
            when(provider.id()).thenReturn(providerId);
            when(provider.isConfigured()).thenReturn(true);
            when(provider.generate(anyString(), anyList(), anyBoolean()))
                    .thenReturn("The team reviewed concurrency. [31:2]");
            GroundedAnswerProvider deterministic = new DeterministicGroundedAnswerProvider();
            GroundedKnowledgeAnswerService service = service(SOURCE, provider, deterministic, providerId);

            var response = service.answer("Which programming language did the project use?", false);

            assertEquals("ALUMNI_REPORTED_EVIDENCE", response.evidenceStatus(), providerId);
            assertEquals("DETERMINISTIC_PROVIDER_FALLBACK", response.answerMode(), providerId);
            assertTrue(response.answer().contains("implemented in Java"), providerId);
            assertFalse(response.answer().contains("The team reviewed concurrency. [31:2]"), providerId);
            verify(provider).generate(anyString(), anyList(), anyBoolean());
        }
    }

    @Test
    void providerAnswerThatDropsTeammateAttributionFallsBackToQualifiedSourceText() {
        var source = new KnowledgeRetrievalResponse.Source(
                33, 1, "PROJECT_EXPERIENCE", "Project A",
                "My teammate built Project A using Java.", 0.9, List.of("narrative"),
                "synthetic fixture", "ExampleCo", "Software Engineer");
        GroundedAnswerProvider provider = mock(GroundedAnswerProvider.class);
        when(provider.id()).thenReturn("groq");
        when(provider.isConfigured()).thenReturn(true);
        when(provider.generate(anyString(), anyList(), anyBoolean()))
                .thenReturn("Project A using Java. [33:1]");
        GroundedAnswerProvider deterministic = new DeterministicGroundedAnswerProvider();
        GroundedKnowledgeAnswerService service = service(source, provider, deterministic, "groq");

        var response = service.answer("Which language was used in Project A?", false);

        assertEquals("ALUMNI_REPORTED_EVIDENCE", response.evidenceStatus());
        assertEquals("DETERMINISTIC_PROVIDER_FALLBACK", response.answerMode());
        assertTrue(response.answer().contains("My teammate built Project A using Java."));
        verify(provider).generate(anyString(), anyList(), anyBoolean());
    }

    @Test
    void providerAnswerThatDropsExplicitInterviewerCompletenessFallsBack() {
        var source = new KnowledgeRetrievalResponse.Source(
                34, 1, "INTERVIEW_EXPERIENCE", "Interview",
                "Only Rahul and Arjun interviewed me.", 0.9, List.of("narrative"),
                "synthetic fixture", "ExampleCo", "Engineer");
        GroundedAnswerProvider provider = mock(GroundedAnswerProvider.class);
        when(provider.id()).thenReturn("groq");
        when(provider.isConfigured()).thenReturn(true);
        when(provider.generate(anyString(), anyList(), anyBoolean()))
                .thenReturn("Rahul and Arjun interviewed me. [34:1]");
        GroundedAnswerProvider deterministic = new DeterministicGroundedAnswerProvider();
        GroundedKnowledgeAnswerService service = service(source, provider, deterministic, "groq");

        var response = service.answer("Who were all the interviewers?", false);

        assertEquals("ALUMNI_REPORTED_EVIDENCE", response.evidenceStatus());
        assertEquals("DETERMINISTIC_PROVIDER_FALLBACK", response.answerMode());
        assertTrue(response.answer().contains("Only Rahul and Arjun interviewed me."));
        verify(provider).generate(anyString(), anyList(), anyBoolean());
    }

    @Test
    void providerAnswerThatDropsPersonalExperienceQualifierFallsBack() {
        var source = new KnowledgeRetrievalResponse.Source(
                35, 1, "INTERVIEW_EXPERIENCE", "Interview",
                "In my experience, the interview included a technical screen.",
                0.9, List.of("narrative"), "synthetic fixture", "ExampleCo", "Engineer");
        GroundedAnswerProvider provider = mock(GroundedAnswerProvider.class);
        when(provider.id()).thenReturn("groq");
        when(provider.isConfigured()).thenReturn(true);
        when(provider.generate(anyString(), anyList(), anyBoolean()))
                .thenReturn("The interview included a technical screen. [35:1]");
        GroundedAnswerProvider deterministic = new DeterministicGroundedAnswerProvider();
        GroundedKnowledgeAnswerService service = service(source, provider, deterministic, "groq");

        var response = service.answer("What did the alumnus experience in the interview?", false);

        assertEquals("ALUMNI_REPORTED_EVIDENCE", response.evidenceStatus());
        assertEquals("DETERMINISTIC_PROVIDER_FALLBACK", response.answerMode());
        assertTrue(response.answer().contains("In my experience"));
        verify(provider).generate(anyString(), anyList(), anyBoolean());
    }

    @Test
    void unsupportedOfferDateAbstainsBeforeAnyProviderCanReturnASourceDump() {
        KnowledgeRetrievalResponse.Source interview = new KnowledgeRetrievalResponse.Source(
                32, 1, "INTERVIEW_EXPERIENCE", "Technical interview",
                "The fictional technical interview covered algorithmic complexity.",
                0.8, List.of("narrative"), "synthetic fixture", "ExampleCo", "Software Engineer");
        GroundedAnswerProvider provider = mock(GroundedAnswerProvider.class);
        when(provider.id()).thenReturn("groq");
        when(provider.isConfigured()).thenReturn(true);
        GroundedAnswerProvider deterministic = mock(GroundedAnswerProvider.class);
        when(deterministic.id()).thenReturn("deterministic");
        GroundedKnowledgeAnswerService service = service(interview, provider, deterministic, "groq");

        var response = service.answer("What exact date did the alumnus receive the offer?", false);

        assertEquals("INSUFFICIENT_EVIDENCE", response.evidenceStatus());
        assertTrue(response.sources().isEmpty());
        assertFalse(response.answer().contains(interview.excerpt()));
        verify(provider, never()).generate(anyString(), anyList(), anyBoolean());
        verify(deterministic, never()).generate(anyString(), anyList(), anyBoolean());
    }

    @Test
    void eligibilityRecheckStillRemovesEvidenceBeforeAResponseIsReturned() {
        KnowledgeRetrievalService retrieval = mock(KnowledgeRetrievalService.class);
        MentorDiscoveryService mentors = mock(MentorDiscoveryService.class);
        KnowledgeContributionService contributions = mock(KnowledgeContributionService.class);
        GroundedAnswerProvider provider = mock(GroundedAnswerProvider.class);
        when(provider.id()).thenReturn("groq");
        when(provider.isConfigured()).thenReturn(true);
        when(provider.generate(anyString(), anyList(), anyBoolean())).thenReturn(SOURCE.excerpt() + " [31:2]");
        when(retrieval.retrieve(anyString(), isNull(), eq(0), eq(5)))
                .thenReturn(new KnowledgeRetrievalResponse("Which programming language did the project use?",
                        0, 5, false, List.of(SOURCE)));
        when(contributions.recheckAiEligible(anyList())).thenReturn(List.of());
        when(mentors.discover(anyString())).thenReturn(new MentorDiscoveryResponse(List.of(), "offline", true));
        GroundedKnowledgeAnswerService service = new GroundedKnowledgeAnswerService(
                retrieval, mentors, contributions, List.of(provider, new DeterministicGroundedAnswerProvider()));
        ReflectionTestUtils.setField(service, "provider", "groq");

        var response = service.answer("Which programming language did the project use?", false);

        assertEquals("INSUFFICIENT_EVIDENCE", response.evidenceStatus());
        assertTrue(response.sources().isEmpty());
        assertFalse(response.answer().contains("implemented in Java"));
    }

    private static GroundedKnowledgeAnswerService service(
            KnowledgeRetrievalResponse.Source source,
            GroundedAnswerProvider provider,
            GroundedAnswerProvider deterministic,
            String selectedProvider) {
        KnowledgeRetrievalService retrieval = mock(KnowledgeRetrievalService.class);
        MentorDiscoveryService mentors = mock(MentorDiscoveryService.class);
        KnowledgeContributionService contributions = mock(KnowledgeContributionService.class);
        when(retrieval.retrieve(anyString(), isNull(), eq(0), eq(5)))
                .thenAnswer(invocation -> new KnowledgeRetrievalResponse(
                        invocation.getArgument(0), 0, 5, false, List.of(source)));
        when(contributions.recheckAiEligible(anyList()))
                .thenReturn(List.of(eligible(source)));
        when(mentors.discover(anyString())).thenReturn(new MentorDiscoveryResponse(List.of(), "offline", true));
        GroundedKnowledgeAnswerService service = new GroundedKnowledgeAnswerService(
                retrieval, mentors, contributions, List.of(provider, deterministic));
        ReflectionTestUtils.setField(service, "provider", selectedProvider);
        return service;
    }

    private static KnowledgeContributionResponse eligible(KnowledgeRetrievalResponse.Source source) {
        LocalDateTime now = LocalDateTime.now();
        return new KnowledgeContributionResponse(source.contributionId(), source.version(), source.version(),
                source.category(), source.title(), source.excerpt(), source.companyName(), source.jobRole(),
                null, "PUBLISHED", true, true, now, now, now, List.of());
    }
}
