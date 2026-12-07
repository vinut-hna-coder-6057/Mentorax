package com.alumni.alumni_connect.service;

import com.alumni.alumni_connect.dto.MentorDiscoveryResponse;
import com.alumni.alumni_connect.dto.knowledge.KnowledgeAnswerResponse;
import com.alumni.alumni_connect.dto.knowledge.KnowledgeContributionResponse;
import com.alumni.alumni_connect.dto.knowledge.KnowledgeRetrievalResponse;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class GroundedKnowledgeAnswerCacheTest {
    @Mock KnowledgeRetrievalService retrieval;
    @Mock MentorDiscoveryService mentors;
    @Mock KnowledgeContributionService contributions;
    @Mock GroundedAnswerProvider openai;
    @Mock GroundedAnswerProvider deterministic;
    @Mock KnowledgeAnswerCacheStore cache;

    private KnowledgeAnswerCachePolicy policy;
    private SimpleMeterRegistry meters;
    private GroundedKnowledgeAnswerService service;
    private final KnowledgeRetrievalResponse.Source source = new KnowledgeRetrievalResponse.Source(
            8, 3, "INTERVIEW_PREPARATION", "Intern guide", "Practice interviews and technical topics.",
            0.8, List.of("title"), "Alumni reported", "Microsoft", "Software Engineer Intern");
    private final KnowledgeContributionResponse eligible = new KnowledgeContributionResponse(
            8, 3, 3, "INTERVIEW_PREPARATION", "Intern guide", "Practice interviews and technical topics.",
            "Microsoft", "Software Engineer Intern", 2026, "PUBLISHED", true, true,
            LocalDateTime.now(), LocalDateTime.now(), LocalDateTime.now(), List.of());

    @BeforeEach
    void setUp() {
        policy = new KnowledgeAnswerCachePolicy(30, 14, 7, 3);
        meters = new SimpleMeterRegistry();
        lenient().when(openai.id()).thenReturn("openai");
        lenient().when(openai.isConfigured()).thenReturn(true);
        lenient().when(deterministic.id()).thenReturn("deterministic");
        service = new GroundedKnowledgeAnswerService(retrieval, mentors, contributions,
                List.of(openai, deterministic), cache, policy, meters);
        ReflectionTestUtils.setField(service, "provider", "openai");
        ReflectionTestUtils.setField(service, "openAiModel", "gpt-4.1-mini");
        lenient().when(retrieval.retrieve(anyString(), isNull(), eq(0), eq(5))).thenAnswer(invocation ->
                new KnowledgeRetrievalResponse(invocation.getArgument(0), 0, 5, false, List.of(source)));
        lenient().when(contributions.recheckAiEligible(anyList())).thenReturn(List.of(eligible));
        lenient().when(contributions.recheckFreshAiEligibleKeys(anyList())).thenReturn(Set.of("8:3"));
        lenient().when(openai.generate(anyString(), anyList(), anyBoolean())).thenReturn("Practice interviews and technical topics. [8:3]");
        lenient().when(cache.find(anyString())).thenReturn(Optional.empty());
        lenient().when(cache.tryAcquire(anyString(), anyString(), any())).thenReturn(true);
        lenient().when(cache.save(any(), anyString())).thenReturn(true);
        lenient().when(mentors.discover(anyString())).thenReturn(new MentorDiscoveryResponse(List.of(), "local", true));
    }

    @Test
    void eligibleMissGeneratesOnceAndStoresOnlyValidatedSharedFields() {
        var answer = service.answer("How do I prepare for Microsoft SWE internship interviews?");

        assertEquals("ALUMNI_REPORTED_EVIDENCE", answer.evidenceStatus());
        verify(openai, times(1)).generate(anyString(), anyList(), anyBoolean());
        var saved = org.mockito.ArgumentCaptor.forClass(KnowledgeAnswerCacheStore.Entry.class);
        verify(cache).save(saved.capture(), anyString());
        assertEquals("INTERNSHIP_PREPARATION", saved.getValue().intent());
        assertEquals(policy.canonicalForm(policy.decide("How do I prepare for Microsoft SWE internship interviews?"), List.of(source)),
                saved.getValue().canonicalQuestion());
        assertEquals(List.of(new KnowledgeAnswerCacheStore.SourceRef(8, 3)), saved.getValue().sources());
        assertEquals("OPENAI_GROUNDED", saved.getValue().answerMode());
        assertTrue(saved.getValue().expiresAt().isAfter(LocalDateTime.now().plusDays(6)));
        assertTrue(saved.getValue().expiresAt().isBefore(LocalDateTime.now().plusDays(7).plusSeconds(1)));
        assertEquals(1, meters.get("mentorax.knowledge.answer.cache.writes").tag("outcome", "stored").counter().count());
    }

    @Test
    void leaseCoversTheConfiguredMaximumProviderTimeoutWithMargin() {
        ReflectionTestUtils.setField(service, "lockLeaseSeconds", 5L);
        ReflectionTestUtils.setField(service, "providerTimeoutMs", 60_000L);

        service.answer("How do I prepare for Microsoft SWE internship interviews?");

        verify(cache).tryAcquire(anyString(), anyString(), eq(java.time.Duration.ofSeconds(63)));
    }

    @Test
    void validatedCacheHitSkipsProviderAndPreservesCurrentAttribution() {
        String question = "How do I prepare for Microsoft SWE internship interviews?";
        var cached = entry(question, "Practice interviews and technical topics. [8:3]");
        when(cache.find(anyString())).thenReturn(Optional.of(cached));

        var answer = service.answer(question);

        verify(openai, never()).generate(anyString(), anyList(), anyBoolean());
        verify(cache).recordHit(cached.cacheKey());
        assertEquals(List.of(source), answer.sources());
        assertEquals("OPENAI_GROUNDED", answer.answerMode());
        assertEquals(1, meters.get("mentorax.knowledge.answer.cache.generations_avoided")
                .tag("outcome", "cache_hit").counter().count());
        assertTrue(meters.get("mentorax.knowledge.answer.cache.estimated_completion_tokens_saved")
                .tag("outcome", "estimate").counter().count() > 0);
    }

    @Test
    void personalAndConversationQuestionsAlwaysBypassSharedStorage() {
        var personal = service.answer("What are my chances of getting selected for Microsoft? My profile is private.");
        var conversation = service.answer("How do I prepare for Microsoft SWE internship interviews?", false);

        verify(cache, never()).find(anyString());
        verify(cache, never()).tryAcquire(anyString(), anyString(), any());
        verify(cache, never()).save(any(), anyString());
        verify(openai, times(1)).generate(anyString(), anyList(), anyBoolean());
        assertEquals("INSUFFICIENT_EVIDENCE", personal.evidenceStatus());
        assertEquals("ALUMNI_REPORTED_EVIDENCE", conversation.evidenceStatus());
        assertEquals(2, meters.get("mentorax.knowledge.answer.cache.requests")
                .tag("outcome", "bypass").counter().count());
    }

    @Test
    void offerOutcomeQuestionBypassesSharedAnswerCache() {
        String question = "Did the alumnus not receive an offer?";
        var offer = new KnowledgeRetrievalResponse.Source(
                140, 3, "OFFER_OUTCOME", "Offer", "The offer was extended to the alumnus.",
                0.9, List.of("narrative"), "synthetic fixture", "Company A", "Engineer");
        var eligibleOffer = new KnowledgeContributionResponse(
                140, 3, 3, "OFFER_OUTCOME", "Offer", offer.excerpt(), "Company A", "Engineer",
                null, "PUBLISHED", true, true, LocalDateTime.now(), LocalDateTime.now(),
                LocalDateTime.now(), List.of());
        when(retrieval.retrieve(anyString(), isNull(), eq(0), eq(5)))
                .thenReturn(new KnowledgeRetrievalResponse(question, 0, 5, false, List.of(offer)));
        when(contributions.recheckAiEligible(anyList())).thenReturn(List.of(eligibleOffer));
        when(openai.generate(anyString(), anyList(), anyBoolean())).thenReturn(offer.excerpt() + " [140:3]");

        var answer = service.answer(question);

        assertEquals("ALUMNI_REPORTED_EVIDENCE", answer.evidenceStatus());
        assertTrue(answer.answer().contains("offer was extended"));
        verify(cache, never()).find(anyString());
        verify(cache, never()).tryAcquire(anyString(), anyString(), any());
        verify(cache, never()).save(any(), anyString());
    }

    @Test
    void missingEligibilityClassifierFailsClosed() {
        ReflectionTestUtils.setField(service, "cachePolicy", null);

        service.answer("How do I prepare for Microsoft SWE internship interviews?");

        verify(cache, never()).find(anyString());
        verify(cache, never()).save(any(), anyString());
        assertEquals(1, meters.get("mentorax.knowledge.answer.cache.requests")
                .tag("outcome", "bypass").counter().count());
    }

    @Test
    void malformedOrOldPromptCacheEntryIsInvalidatedBeforeRegeneration() {
        String question = "How do I prepare for Microsoft SWE internship interviews?";
        var good = entry(question, "Practice interviews and technical topics. [8:3]");
        var malformed = new KnowledgeAnswerCacheStore.Entry(good.cacheKey(), good.cacheVersion(), good.intent(),
                good.canonicalQuestion(), good.answer(), good.evidenceStatus(), good.answerMode(),
                good.providerId(), good.modelId(), "old-prompt", good.sources(), good.expiresAt());
        when(cache.find(good.cacheKey())).thenReturn(Optional.of(malformed), Optional.empty());

        var answer = service.answer(question);

        verify(cache).invalidate(good.cacheKey(), "malformed_entry");
        verify(openai, times(1)).generate(anyString(), anyList(), anyBoolean());
        assertEquals("Practice interviews and technical topics. [8:3]", answer.answer());
    }

    @Test
    void invalidCachedCitationIsRejectedBeforeItCanBeReturned() {
        String question = "How do I prepare for Microsoft SWE internship interviews?";
        var malformed = entry(question, "Practice interviews and technical topics. [88:99]");
        when(cache.find(malformed.cacheKey())).thenReturn(Optional.of(malformed), Optional.empty());

        var answer = service.answer(question);

        verify(cache).invalidate(malformed.cacheKey(), "malformed_entry");
        verify(openai).generate(anyString(), anyList(), anyBoolean());
        assertEquals("Practice interviews and technical topics. [8:3]", answer.answer());
    }

    @Test
    void revocationDuringProviderGenerationPreventsReturningOrStoringOldSourceAnswer() {
        doAnswer(invocation -> {
            doReturn(List.of()).when(contributions).recheckAiEligible(anyList());
            return "Practice interviews and technical topics. [8:3]";
        }).when(openai).generate(anyString(), anyList(), anyBoolean());

        var answer = service.answer("How do I prepare for Microsoft SWE internship interviews?");

        assertEquals("INSUFFICIENT_EVIDENCE", answer.evidenceStatus());
        verify(cache, never()).save(any(), anyString());
    }

    @Test
    void publishingANewerVersionDuringGenerationPreventsOldVersionAnswer() {
        doAnswer(invocation -> {
            doReturn(List.of()).when(contributions).recheckAiEligible(anyList());
            return "Practice interviews and technical topics. [8:3]";
        }).when(openai).generate(anyString(), anyList(), anyBoolean());

        var answer = service.answer("How do I prepare for Microsoft SWE internship interviews?");

        assertEquals("INSUFFICIENT_EVIDENCE", answer.evidenceStatus());
        verify(cache, never()).save(any(), anyString());
    }

    @Test
    // Freshness gates shared-cache reuse/writes; published eligible sources may still be regenerated.
    void staleSourceInvalidatesCacheEntryButRemainsEligibleForRegeneration() {
        String question = "How do I prepare for Microsoft SWE internship interviews?";
        String key = policy.key(policy.decide(question), List.of(source), "openai", "gpt-4.1-mini");
        when(cache.find(key)).thenReturn(Optional.of(entry(question, "Practice interviews and technical topics. [8:3]")), Optional.empty());
        when(contributions.recheckFreshAiEligibleKeys(anyList())).thenReturn(Set.of());

        var answer = service.answer(question);

        verify(cache).invalidate(key, "source_ineligible");
        verify(openai, times(1)).generate(anyString(), anyList(), anyBoolean());
        verify(cache, never()).save(any(), anyString());
        assertEquals("ALUMNI_REPORTED_EVIDENCE", answer.evidenceStatus());
        assertEquals("Practice interviews and technical topics. [8:3]", answer.answer());
        verify(contributions, atLeast(2)).recheckFreshAiEligibleKeys(anyList());
    }

    @Test
    void unqualifiedMixedPersonalAndTeammateClaimsAreNotWrittenOrReturned() {
        String question = "Which programming language did I personally implement?";
        var project = source("PROJECT_EXPERIENCE", "Projects",
                "I implemented Project A using Java. My teammate implemented Project B using Python.");
        enableCacheForQuestion(question);
        when(retrieval.retrieve(anyString(), isNull(), eq(0), eq(5)))
                .thenReturn(new KnowledgeRetrievalResponse(question, 0, 5, false, List.of(project)));
        String unsafeAnswer = "I implemented Project A using Java. [8:3] "
                + "Project B using Python. [8:3]";
        when(openai.generate(anyString(), anyList(), anyBoolean())).thenReturn(unsafeAnswer);
        when(deterministic.generate(anyString(), anyList(), anyBoolean()))
                .thenReturn(project.excerpt() + " [8:3]");

        var answer = service.answer(question);

        assertAll(
                () -> assertEquals("ALUMNI_REPORTED_EVIDENCE", answer.evidenceStatus()),
                () -> assertEquals("DETERMINISTIC_PROVIDER_FALLBACK", answer.answerMode()),
                () -> assertNotEquals(unsafeAnswer, answer.answer()),
                () -> assertTrue(answer.answer().contains("My teammate implemented Project B using Python.")),
                () -> verify(cache, never()).save(any(), anyString()));
    }

    @Test
    void cachedMixedPersonalAndTeammateClaimsAreInvalidatedBeforeReturn() {
        String question = "Which programming language did I personally implement?";
        var project = source("PROJECT_EXPERIENCE", "Projects",
                "I implemented Project A using Java. My teammate implemented Project B using Python.");
        enableCacheForQuestion(question);
        when(retrieval.retrieve(anyString(), isNull(), eq(0), eq(5)))
                .thenReturn(new KnowledgeRetrievalResponse(question, 0, 5, false, List.of(project)));
        String unsafeAnswer = "I implemented Project A using Java. [8:3] "
                + "Project B using Python. [8:3]";
        var cached = testEntry(question, project, unsafeAnswer);
        when(cache.find(cached.cacheKey())).thenReturn(Optional.of(cached), Optional.empty());
        when(openai.generate(anyString(), anyList(), anyBoolean()))
                .thenReturn(project.excerpt() + " [8:3]");

        var answer = service.answer(question);

        assertAll(
                () -> verify(cache).invalidate(eq(cached.cacheKey()), anyString()),
                () -> verify(cache, never()).recordHit(cached.cacheKey()),
                () -> assertEquals("ALUMNI_REPORTED_EVIDENCE", answer.evidenceStatus()),
                () -> assertTrue(answer.answer().contains(
                        "My teammate implemented Project B using Python.")),
                () -> assertNotEquals(unsafeAnswer, answer.answer()),
                () -> verify(cache, never()).save(
                        argThat(entry -> unsafeAnswer.equals(entry.answer())), anyString()));
    }

    @Test
    void cacheDatabaseFailureFallsBackWithoutRepeatingGenerationOrLeakingError() {
        when(cache.find(anyString())).thenThrow(new IllegalStateException("database connection secret"));

        var answer = service.answer("How do I prepare for Microsoft SWE internship interviews?");

        assertEquals("Practice interviews and technical topics. [8:3]", answer.answer());
        verify(openai, times(1)).generate(anyString(), anyList(), anyBoolean());
        assertFalse(answer.answer().contains("database connection secret"));
    }

    @Test
    void cacheWriteFailureReturnsAlreadyGeneratedAnswerWithoutCallingProviderTwice() {
        when(cache.save(any(), anyString())).thenThrow(new IllegalStateException("cache write failed"));

        var answer = service.answer("How do I prepare for Microsoft SWE internship interviews?");

        assertEquals("Practice interviews and technical topics. [8:3]", answer.answer());
        verify(openai, times(1)).generate(anyString(), anyList(), anyBoolean());
        verify(cache).release(anyString(), anyString());
    }

    @Test
    void leaseAcquisitionFailureFallsBackToGroundedGeneration() {
        when(cache.tryAcquire(anyString(), anyString(), any()))
                .thenThrow(new IllegalStateException("database unavailable"));

        var answer = service.answer("How do I prepare for Microsoft SWE internship interviews?");

        assertEquals("Practice interviews and technical topics. [8:3]", answer.answer());
        verify(openai, times(1)).generate(anyString(), anyList(), anyBoolean());
        verify(cache, never()).save(any(), anyString());
    }

    @Test
    void leaseReleaseFailureDoesNotDiscardTheGroundedAnswer() {
        doThrow(new IllegalStateException("release unavailable"))
                .when(cache).release(anyString(), anyString());

        var answer = service.answer("How do I prepare for Microsoft SWE internship interviews?");

        assertEquals("Practice interviews and technical topics. [8:3]", answer.answer());
        verify(openai, times(1)).generate(anyString(), anyList(), anyBoolean());
        verify(cache).release(anyString(), anyString());
    }

    @Test
    void providerFallbackIsNeverWrittenToSharedCache() {
        when(openai.generate(anyString(), anyList(), anyBoolean())).thenThrow(new IllegalStateException("provider failed"));
        when(deterministic.generate(anyString(), anyList(), anyBoolean())).thenReturn("Alumni report [8:3]");
        var fallback = service.answer("How do I prepare for Microsoft SWE internship interviews?");
        assertEquals("DETERMINISTIC_PROVIDER_FALLBACK", fallback.answerMode());
        verify(cache, never()).save(any(), anyString());
    }

    @Test
    void emptyProviderResponseIsNeverWrittenToSharedCache() {
        when(openai.generate(anyString(), anyList(), anyBoolean())).thenReturn("   ");

        var answer = service.answer("How do I prepare for Microsoft SWE internship interviews?");

        assertEquals("INSUFFICIENT_EVIDENCE", answer.evidenceStatus());
        assertFalse(answer.answer().isBlank());
        verify(cache, never()).save(any(), anyString());
    }

    @Test
    void unsafeAttributionAnswerIsNotWrittenToCache() {
        String question = "How do I prepare for Microsoft SWE internship interviews?";
        var thirdParty = thirdPartyPreparationSource();
        when(retrieval.retrieve(anyString(), isNull(), eq(0), eq(5)))
                .thenReturn(new KnowledgeRetrievalResponse(question, 0, 5, false, List.of(thirdParty)));
        when(openai.generate(anyString(), anyList(), anyBoolean()))
                .thenReturn("recommends practicing for Microsoft SWE internship interviews [8:3]");

        var answer = service.answer(question);

        assertEquals("INSUFFICIENT_EVIDENCE", answer.evidenceStatus());
        verify(openai).generate(anyString(), anyList(), anyBoolean());
        verify(cache, never()).save(any(), anyString());
    }

    @Test
    void unsafeAttributionCacheHitIsInvalidatedBeforeRegeneration() {
        String question = "How do I prepare for Microsoft SWE internship interviews?";
        var thirdParty = thirdPartyPreparationSource();
        when(retrieval.retrieve(anyString(), isNull(), eq(0), eq(5)))
                .thenReturn(new KnowledgeRetrievalResponse(question, 0, 5, false, List.of(thirdParty)));
        var cached = entry(question,
                "recommends practicing for Microsoft SWE internship interviews [8:3]", thirdParty);
        when(cache.find(cached.cacheKey())).thenReturn(Optional.of(cached), Optional.empty());
        when(openai.generate(anyString(), anyList(), anyBoolean()))
                .thenReturn("recommends practicing for Microsoft SWE internship interviews [8:3]");

        var answer = service.answer(question);

        assertEquals("INSUFFICIENT_EVIDENCE", answer.evidenceStatus());
        verify(cache).invalidate(cached.cacheKey(), "insufficient_evidence");
        verify(openai).generate(anyString(), anyList(), anyBoolean());
        verify(cache, never()).save(any(), anyString());
    }

    @Test
    void unqualifiedTeammateProjectAnswerIsNotWrittenToCache() {
        String question = "Which language was used in Project A?";
        var project = source("PROJECT_EXPERIENCE", "Project A",
                "My teammate built Project A using Java.");
        enableCacheForQuestion(question);
        when(retrieval.retrieve(anyString(), isNull(), eq(0), eq(5)))
                .thenReturn(new KnowledgeRetrievalResponse(question, 0, 5, false, List.of(project)));
        when(openai.generate(anyString(), anyList(), anyBoolean()))
                .thenReturn("Project A using Java. [8:3]");
        when(deterministic.generate(anyString(), anyList(), anyBoolean()))
                .thenReturn("Project A using Java. [8:3]");

        var answer = service.answer(question);

        assertEquals("INSUFFICIENT_EVIDENCE", answer.evidenceStatus());
        assertFalse(answer.answer().contains(project.excerpt()));
        verify(openai).generate(anyString(), anyList(), anyBoolean());
        verify(deterministic).generate(anyString(), anyList(), anyBoolean());
        verify(cache, never()).save(any(), anyString());
    }

    @Test
    void adviceForAnotherCompanyNeverReachesCacheOrProvider() {
        String question = "What interview preparation advice was reported for Company A?";
        var companyB = new KnowledgeRetrievalResponse.Source(
                8, 3, "INTERVIEW_PREPARATION", "Company B preparation",
                "The alumnus reported preparation advice for Company B interviews: review concurrency.",
                0.9, List.of("narrative"), "synthetic fixture", "Company B", "Engineer");
        enableCacheForQuestion(question);
        when(retrieval.retrieve(anyString(), isNull(), eq(0), eq(5)))
                .thenReturn(new KnowledgeRetrievalResponse(question, 0, 5, false, List.of(companyB)));

        var answer = service.answer(question);

        assertEquals("INSUFFICIENT_EVIDENCE", answer.evidenceStatus());
        assertTrue(answer.sources().isEmpty());
        assertFalse(answer.answer().contains(companyB.excerpt()));
        verify(openai, never()).generate(anyString(), anyList(), anyBoolean());
        verify(deterministic, never()).generate(anyString(), anyList(), anyBoolean());
        verify(cache, never()).find(anyString());
        verify(cache, never()).save(any(), anyString());
    }

    @Test
    void unqualifiedTeammateProjectCacheHitIsInvalidatedAndQualifiedAnswerIsGenerated() {
        String question = "Which language was used in Project A?";
        var project = source("PROJECT_EXPERIENCE", "Project A",
                "My teammate built Project A using Java.");
        enableCacheForQuestion(question);
        when(retrieval.retrieve(anyString(), isNull(), eq(0), eq(5)))
                .thenReturn(new KnowledgeRetrievalResponse(question, 0, 5, false, List.of(project)));
        var cached = testEntry(question, project, "Project A using Java. [8:3]");
        when(cache.find(cached.cacheKey())).thenReturn(Optional.of(cached), Optional.empty());
        when(openai.generate(anyString(), anyList(), anyBoolean()))
                .thenReturn(project.excerpt() + " [8:3]");

        var answer = service.answer(question);

        assertEquals("ALUMNI_REPORTED_EVIDENCE", answer.evidenceStatus());
        assertEquals("OPENAI_GROUNDED", answer.answerMode());
        assertTrue(answer.answer().contains("My teammate built Project A using Java."));
        verify(cache).invalidate(cached.cacheKey(), "insufficient_evidence");
        verify(cache, never()).recordHit(cached.cacheKey());
    }

    @Test
    void qualifiedTeammateProjectCacheHitRemainsValid() {
        String question = "Which language was used in Project A?";
        var project = source("PROJECT_EXPERIENCE", "Project A",
                "My teammate built Project A using Java.");
        enableCacheForQuestion(question);
        when(retrieval.retrieve(anyString(), isNull(), eq(0), eq(5)))
                .thenReturn(new KnowledgeRetrievalResponse(question, 0, 5, false, List.of(project)));
        var cached = testEntry(question, project, project.excerpt() + " [8:3]");
        when(cache.find(cached.cacheKey())).thenReturn(Optional.of(cached));

        var answer = service.answer(question);

        assertEquals("ALUMNI_REPORTED_EVIDENCE", answer.evidenceStatus());
        assertTrue(answer.answer().contains("My teammate built Project A using Java."));
        verify(cache).recordHit(cached.cacheKey());
        verify(openai, never()).generate(anyString(), anyList(), anyBoolean());
    }

    @Test
    void sharedAttributionCacheHitIsInvalidatedAndQualifiedRegenerationIsCached() {
        String question = "Which language was used in Project A?";
        var project = source("PROJECT_EXPERIENCE", "Project A",
                "My teammate and I built Project A using Java.");
        enableCacheForQuestion(question);
        when(retrieval.retrieve(anyString(), isNull(), eq(0), eq(5)))
                .thenReturn(new KnowledgeRetrievalResponse(question, 0, 5, false, List.of(project)));
        var cached = testEntry(question, project, "Project A using Java. [8:3]");
        when(cache.find(cached.cacheKey())).thenReturn(Optional.of(cached), Optional.empty());
        when(openai.generate(anyString(), anyList(), anyBoolean()))
                .thenReturn(project.excerpt() + " [8:3]");

        var answer = service.answer(question);

        assertEquals("ALUMNI_REPORTED_EVIDENCE", answer.evidenceStatus());
        assertTrue(answer.answer().contains("My teammate and I built Project A using Java."));
        verify(cache).invalidate(cached.cacheKey(), "insufficient_evidence");
        verify(cache, never()).recordHit(cached.cacheKey());
        verify(cache).save(argThat(entry ->
                entry.answer().contains("My teammate and I built Project A using Java.")), anyString());
    }

    @Test
    void interviewerCacheHitWithoutCompletenessIsInvalidated() {
        String question = "Who were all the interviewers?";
        var interview = source("INTERVIEW_EXPERIENCE", "Interview",
                "Only Rahul and Arjun interviewed me.");
        enableCacheForQuestion(question);
        when(retrieval.retrieve(anyString(), isNull(), eq(0), eq(5)))
                .thenReturn(new KnowledgeRetrievalResponse(question, 0, 5, false, List.of(interview)));
        var cached = testEntry(question, interview, "Rahul and Arjun interviewed me. [8:3]");
        when(cache.find(cached.cacheKey())).thenReturn(Optional.of(cached), Optional.empty());
        when(openai.generate(anyString(), anyList(), anyBoolean()))
                .thenReturn(interview.excerpt() + " [8:3]");

        var answer = service.answer(question);

        assertEquals("ALUMNI_REPORTED_EVIDENCE", answer.evidenceStatus());
        assertTrue(answer.answer().contains("Only Rahul and Arjun interviewed me."));
        verify(cache).invalidate(cached.cacheKey(), "insufficient_evidence");
        verify(cache, never()).recordHit(cached.cacheKey());
    }

    @Test
    void qualifiedInterviewerCompletenessCacheHitRemainsValid() {
        String question = "Who were all the interviewers?";
        var interview = source("INTERVIEW_EXPERIENCE", "Interview",
                "Only Rahul and Arjun interviewed me.");
        enableCacheForQuestion(question);
        when(retrieval.retrieve(anyString(), isNull(), eq(0), eq(5)))
                .thenReturn(new KnowledgeRetrievalResponse(question, 0, 5, false, List.of(interview)));
        var cached = testEntry(question, interview, interview.excerpt() + " [8:3]");
        when(cache.find(cached.cacheKey())).thenReturn(Optional.of(cached));

        var answer = service.answer(question);

        assertEquals("ALUMNI_REPORTED_EVIDENCE", answer.evidenceStatus());
        assertTrue(answer.answer().contains("Only Rahul and Arjun interviewed me."));
        verify(cache).recordHit(cached.cacheKey());
        verify(openai, never()).generate(anyString(), anyList(), anyBoolean());
    }

    @Test
    void personalExperienceCacheHitWithoutAttributionIsInvalidated() {
        String question = "What did the alumnus experience in the interview?";
        var interview = source("INTERVIEW_EXPERIENCE", "Interview",
                "In my experience, the interview included a technical screen.");
        enableCacheForQuestion(question);
        when(retrieval.retrieve(anyString(), isNull(), eq(0), eq(5)))
                .thenReturn(new KnowledgeRetrievalResponse(question, 0, 5, false, List.of(interview)));
        var cached = testEntry(question, interview,
                "The interview included a technical screen. [8:3]");
        when(cache.find(cached.cacheKey())).thenReturn(Optional.of(cached), Optional.empty());
        when(openai.generate(anyString(), anyList(), anyBoolean()))
                .thenReturn(interview.excerpt() + " [8:3]");

        var answer = service.answer(question);

        assertEquals("ALUMNI_REPORTED_EVIDENCE", answer.evidenceStatus());
        assertTrue(answer.answer().contains("In my experience"));
        verify(cache).invalidate(cached.cacheKey(), "insufficient_evidence");
        verify(cache, never()).recordHit(cached.cacheKey());
    }

    @Test
    void qualifiedPersonalExperienceCacheHitRemainsValid() {
        String question = "What did the alumnus experience in the interview?";
        var interview = source("INTERVIEW_EXPERIENCE", "Interview",
                "In my experience, the interview included a technical screen.");
        enableCacheForQuestion(question);
        when(retrieval.retrieve(anyString(), isNull(), eq(0), eq(5)))
                .thenReturn(new KnowledgeRetrievalResponse(question, 0, 5, false, List.of(interview)));
        var cached = testEntry(question, interview, interview.excerpt() + " [8:3]");
        when(cache.find(cached.cacheKey())).thenReturn(Optional.of(cached));

        var answer = service.answer(question);

        assertEquals("ALUMNI_REPORTED_EVIDENCE", answer.evidenceStatus());
        assertTrue(answer.answer().contains("In my experience"));
        verify(cache).recordHit(cached.cacheKey());
        verify(openai, never()).generate(anyString(), anyList(), anyBoolean());
    }

    @Test
    void interviewDateCannotBeCachedAsAnOfferDateAnswer() {
        var interview = new KnowledgeRetrievalResponse.Source(
                9, 1, "INTERVIEW_EXPERIENCE", "Interview", "Interview date: 2025-03-10.",
                0.9, List.of("narrative"), "synthetic fixture", "Microsoft", "Software Engineer Intern");
        when(retrieval.retrieve(anyString(), isNull(), eq(0), eq(5)))
                .thenReturn(new KnowledgeRetrievalResponse(
                        "What date did the alumnus receive the offer?", 0, 5, false, List.of(interview)));

        var answer = service.answer("What date did the alumnus receive the offer?");

        assertEquals("INSUFFICIENT_EVIDENCE", answer.evidenceStatus());
        assertTrue(answer.sources().isEmpty());
        verify(openai, never()).generate(anyString(), anyList(), anyBoolean());
        verify(cache, never()).find(anyString());
        verify(cache, never()).save(any(), anyString());
    }

    @Test
    void unrelatedRecommendationCannotBeReturnedOrCachedAsInterviewPreparation() {
        String question = "How do I prepare for Microsoft SWE internship interviews?";
        var unrelated = new KnowledgeRetrievalResponse.Source(
                8, 3, "INTERVIEW_PREPARATION", "Intern guide",
                "The interviewer recommends Java for a project, not interview preparation.",
                0.8, List.of("narrative"), "synthetic fixture", "Microsoft", "Software Engineer Intern");
        when(retrieval.retrieve(anyString(), isNull(), eq(0), eq(5)))
                .thenReturn(new KnowledgeRetrievalResponse(question, 0, 5, false, List.of(unrelated)));

        var answer = service.answer(question);

        assertAll(
                () -> assertEquals("INSUFFICIENT_EVIDENCE", answer.evidenceStatus()),
                () -> assertTrue(answer.sources().isEmpty()),
                () -> verify(cache, never()).save(any(), anyString()));
    }

    @Test
    void cacheHitForUnrelatedRecommendationIsRevalidatedAndInvalidated() {
        String question = "How do I prepare for Microsoft SWE internship interviews?";
        var unrelated = new KnowledgeRetrievalResponse.Source(
                8, 3, "INTERVIEW_PREPARATION", "Intern guide",
                "The alumnus recommends reviewing concurrency before interviews. Java is useful for a project.",
                0.8, List.of("narrative"), "synthetic fixture", "Microsoft", "Software Engineer Intern");
        when(retrieval.retrieve(anyString(), isNull(), eq(0), eq(5)))
                .thenReturn(new KnowledgeRetrievalResponse(question, 0, 5, false, List.of(unrelated)));
        String key = policy.key(policy.decide(question), List.of(unrelated), "openai", "gpt-4.1-mini");
        var cached = new KnowledgeAnswerCacheStore.Entry(key,
                KnowledgeAnswerCachePolicy.CACHE_SCHEMA_VERSION, "INTERNSHIP_PREPARATION",
                policy.canonicalForm(policy.decide(question), List.of(unrelated)),
                "Java is useful for a project. [8:3]", "ALUMNI_REPORTED_EVIDENCE", "OPENAI_GROUNDED",
                "openai", "gpt-4.1-mini", KnowledgeAnswerCachePolicy.PROMPT_VERSION,
                List.of(new KnowledgeAnswerCacheStore.SourceRef(8, 3)),
                LocalDateTime.now().plusDays(7));
        when(cache.find(key)).thenReturn(Optional.of(cached));

        var answer = service.answer(question);

        assertEquals("INSUFFICIENT_EVIDENCE", answer.evidenceStatus());
        verify(cache, atLeastOnce()).invalidate(key, "insufficient_evidence");
        verify(cache, never()).save(any(), anyString());
        verify(openai, atLeastOnce()).generate(anyString(), anyList(), anyBoolean());
    }

    @Test
    void cacheEntryForOneQuestionDoesNotCrossAnswerADifferentQuestion() {
        String differentQuestion = "What exact date did the alumnus receive the offer?";

        var answer = service.answer(differentQuestion);

        assertEquals("INSUFFICIENT_EVIDENCE", answer.evidenceStatus());
        verify(openai, never()).generate(anyString(), anyList(), anyBoolean());
        verify(cache, never()).save(any(), anyString());
    }

    @Test
    void previouslyGroundedAnswerIsRejectedWhenCurrentEvidenceIsNegated() {
        String question = "Which language was implemented in Project A?";
        var changed = new KnowledgeRetrievalResponse.Source(
                8, 3, "PROJECT_EXPERIENCE", "Project A",
                "Java was considered but never used in Project A.",
                0.9, List.of("narrative"), "synthetic fixture", "ExampleCo", "Software Engineer");
        when(retrieval.retrieve(anyString(), isNull(), eq(0), eq(5)))
                .thenReturn(new KnowledgeRetrievalResponse(question, 0, 5, false, List.of(changed)));

        var answer = service.answer(question);

        assertEquals("INSUFFICIENT_EVIDENCE", answer.evidenceStatus());
        verify(cache, never()).find(anyString());
        verify(cache, never()).save(any(), anyString());
    }

    private KnowledgeAnswerCacheStore.Entry entry(String question, String answer) {
        String key = policy.key(policy.decide(question), List.of(source), "openai", "gpt-4.1-mini");
        return new KnowledgeAnswerCacheStore.Entry(key, KnowledgeAnswerCachePolicy.CACHE_SCHEMA_VERSION,
                "INTERNSHIP_PREPARATION", policy.canonicalForm(policy.decide(question), List.of(source)), answer, "ALUMNI_REPORTED_EVIDENCE",
                "OPENAI_GROUNDED", "openai", "gpt-4.1-mini", KnowledgeAnswerCachePolicy.PROMPT_VERSION,
                List.of(new KnowledgeAnswerCacheStore.SourceRef(8, 3)), LocalDateTime.now().plusDays(7));
    }

    private KnowledgeAnswerCacheStore.Entry entry(String question, String answer,
            KnowledgeRetrievalResponse.Source cacheSource) {
        String key = policy.key(policy.decide(question), List.of(cacheSource), "openai", "gpt-4.1-mini");
        return new KnowledgeAnswerCacheStore.Entry(key, KnowledgeAnswerCachePolicy.CACHE_SCHEMA_VERSION,
                "INTERNSHIP_PREPARATION", policy.canonicalForm(policy.decide(question), List.of(cacheSource)),
                answer, "ALUMNI_REPORTED_EVIDENCE", "OPENAI_GROUNDED",
                "openai", "gpt-4.1-mini", KnowledgeAnswerCachePolicy.PROMPT_VERSION,
                List.of(new KnowledgeAnswerCacheStore.SourceRef(
                        cacheSource.contributionId(), cacheSource.version())), LocalDateTime.now().plusDays(7));
    }

    private KnowledgeAnswerCacheStore.Entry testEntry(String question,
            KnowledgeRetrievalResponse.Source cacheSource, String answer) {
        var decision = policy.decide(question);
        String key = policy.key(decision, List.of(cacheSource), "openai", "gpt-4.1-mini");
        return new KnowledgeAnswerCacheStore.Entry(key, KnowledgeAnswerCachePolicy.CACHE_SCHEMA_VERSION,
                decision.intent(), policy.canonicalForm(decision, List.of(cacheSource)),
                answer, "ALUMNI_REPORTED_EVIDENCE", "OPENAI_GROUNDED",
                "openai", "gpt-4.1-mini", KnowledgeAnswerCachePolicy.PROMPT_VERSION,
                List.of(new KnowledgeAnswerCacheStore.SourceRef(
                        cacheSource.contributionId(), cacheSource.version())), LocalDateTime.now().plusDays(7));
    }

    private void enableCacheForQuestion(String question) {
        policy = new KnowledgeAnswerCachePolicy(30, 14, 7, 3) {
            @Override
            public Decision decide(String candidate) {
                if (!question.equals(candidate)) return super.decide(candidate);
                return new Decision(true, "PHASE_412_CACHE_TEST", "attribution", "", "",
                        7, false, false, null, normalizeQuestion(candidate));
            }
        };
        service = new GroundedKnowledgeAnswerService(retrieval, mentors, contributions,
                List.of(openai, deterministic), cache, policy, meters);
        ReflectionTestUtils.setField(service, "provider", "openai");
        ReflectionTestUtils.setField(service, "openAiModel", "gpt-4.1-mini");
    }

    private KnowledgeRetrievalResponse.Source source(String category, String title, String excerpt) {
        return new KnowledgeRetrievalResponse.Source(8, 3, category, title, excerpt,
                0.9, List.of("narrative"), "synthetic fixture", "ExampleCo", "Software Engineer");
    }

    private KnowledgeRetrievalResponse.Source thirdPartyPreparationSource() {
        return new KnowledgeRetrievalResponse.Source(
                8, 3, "INTERVIEW_PREPARATION", "Intern guide",
                "My teammate recommends practicing for Microsoft SWE internship interviews.",
                0.9, List.of("narrative"), "synthetic fixture", "Microsoft", "Software Engineer Intern");
    }
}
