package com.alumni.alumni_connect.service;

import com.alumni.alumni_connect.dto.MentorDiscoveryResponse;
import com.alumni.alumni_connect.dto.knowledge.KnowledgeContributionResponse;
import com.alumni.alumni_connect.dto.knowledge.KnowledgeRetrievalResponse;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class GroundedAnswerSufficiencyServiceTest {
    private static final KnowledgeRetrievalResponse.Source SOURCE = new KnowledgeRetrievalResponse.Source(
            31, 2, "PROJECT_EXPERIENCE", "Backend project",
            "The project backend was implemented in Java. The team reviewed concurrency.",
            0.8, List.of("narrative"), "synthetic fixture", "ExampleCo", "Software Engineer");

    @Test
    void evidenceAndAnswerCoverageRequireEachRequestedInterviewFact() {
        String question = "Was the interview remote, and what task did it include?";
        var modality = new KnowledgeRetrievalResponse.Source(
                901, 1, "INTERVIEW_EXPERIENCE", "Interview",
                "The interview was conducted remotely.", 0.9, List.of("narrative"),
                "synthetic fixture", "ExampleCo", "Engineer");
        var task = new KnowledgeRetrievalResponse.Source(
                902, 1, "INTERVIEW_EXPERIENCE", "Interview",
                "The interview included a Java API task.", 0.9, List.of("narrative"),
                "synthetic fixture", "ExampleCo", "Engineer");

        var missingTask = GroundedAnswerValidation.assessEvidence(question, List.of(modality));
        var bothSupported = GroundedAnswerValidation.assessEvidence(question, List.of(modality, task));
        var omittedTaskAnswer = GroundedAnswerValidation.validateAnswer(
                question, "The interview was conducted remotely. [901:1]", List.of(modality, task));
        var completeAnswer = GroundedAnswerValidation.validateAnswer(question,
                "The interview was conducted remotely. [901:1]\n"
                        + "The interview included a Java API task. [902:1]", List.of(modality, task));

        assertAll(
                () -> assertEquals(GroundedAnswerValidation.SufficiencyStatus.PARTIALLY_SUPPORTED,
                        missingTask.status()),
                () -> assertEquals(GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                        bothSupported.status()),
                () -> assertEquals(Set.of("901:1", "902:1"), bothSupported.supportingSources().stream()
                        .map(source -> source.contributionId() + ":" + source.version())
                        .collect(java.util.stream.Collectors.toSet())),
                () -> assertEquals(List.of("INTERVIEW_MODALITY", "INTERVIEW_TASK"),
                bothSupported.coverage().requirements().stream()
                        .map(GroundedAnswerValidation.RequirementCoverage::requirementType).toList()),
                () -> assertEquals(List.of(GroundedAnswerValidation.EvidenceStatus.SUPPORTED,
                        GroundedAnswerValidation.EvidenceStatus.MISSING),
                missingTask.coverage().requirements().stream()
                        .map(GroundedAnswerValidation.RequirementCoverage::evidenceStatus).toList()),
                () -> assertEquals(List.of(List.of(new GroundedAnswerValidation.SourceReference(901, 1)), List.of()),
                missingTask.coverage().requirements().stream()
                        .map(GroundedAnswerValidation.RequirementCoverage::evidenceSourceVersions).toList()),
                () -> assertEquals(GroundedAnswerValidation.SufficiencyStatus.PARTIALLY_SUPPORTED,
                omittedTaskAnswer.status()),
                () -> assertEquals(List.of(GroundedAnswerValidation.AnswerStatus.ANSWERED,
                        GroundedAnswerValidation.AnswerStatus.MISSING),
                omittedTaskAnswer.coverage().requirements().stream()
                        .map(GroundedAnswerValidation.RequirementCoverage::answerStatus).toList()),
                () -> assertEquals(List.of(List.of(new GroundedAnswerValidation.SourceReference(901, 1)),
                        List.of(new GroundedAnswerValidation.SourceReference(902, 1))),
                completeAnswer.coverage().requirements().stream()
                        .map(GroundedAnswerValidation.RequirementCoverage::answerSourceVersions).toList()),
                () -> assertEquals(GroundedAnswerValidation.SufficiencyStatus.GROUNDED, completeAnswer.status()));
    }

    @Test
    void evidenceCoverageSeparatesRequirementsAndReportsIrrelevantSourcesAndConflicts() {
        String question = "Was the interview remote, and what task did it include?";
        var modality = new KnowledgeRetrievalResponse.Source(
                911, 1, "INTERVIEW_EXPERIENCE", "Interview",
                "The interview was conducted remotely.", 0.9, List.of("narrative"),
                "synthetic fixture", "ExampleCo", "Engineer");
        var task = new KnowledgeRetrievalResponse.Source(
                912, 1, "INTERVIEW_EXPERIENCE", "Interview",
                "The interview included a Java API task.", 0.9, List.of("narrative"),
                "synthetic fixture", "ExampleCo", "Engineer");
        var unrelated = new KnowledgeRetrievalResponse.Source(
                913, 1, "PROJECT_EXPERIENCE", "Project",
                "The project used PostgreSQL.", 0.9, List.of("narrative"),
                "synthetic fixture", "ExampleCo", "Engineer");
        var contradictoryModality = new KnowledgeRetrievalResponse.Source(
                914, 1, "INTERVIEW_EXPERIENCE", "Interview",
                "The interview was conducted onsite.", 0.9, List.of("narrative"),
                "synthetic fixture", "ExampleCo", "Engineer");

        var complete = GroundedAnswerValidation.assessEvidence(
                question, List.of(modality, task, unrelated));
        var conflict = GroundedAnswerValidation.assessEvidence(
                question, List.of(modality, contradictoryModality, task));

        assertAll(
                () -> assertEquals(List.of(new GroundedAnswerValidation.SourceReference(913, 1)),
                complete.coverage().irrelevantSourceVersions()),
                () -> assertEquals(List.of(List.of(new GroundedAnswerValidation.SourceReference(911, 1)),
                        List.of(new GroundedAnswerValidation.SourceReference(912, 1))),
                complete.coverage().requirements().stream()
                        .map(GroundedAnswerValidation.RequirementCoverage::evidenceSourceVersions).toList()),
                () -> assertEquals(GroundedAnswerValidation.SufficiencyStatus.CONFLICTING, conflict.status()),
                () -> assertEquals(GroundedAnswerValidation.EvidenceStatus.CONFLICTING,
                conflict.coverage().requirements().get(0).evidenceStatus()),
                () -> assertEquals(Set.of(new GroundedAnswerValidation.SourceReference(911, 1),
                        new GroundedAnswerValidation.SourceReference(914, 1)),
                Set.copyOf(conflict.coverage().requirements().get(0).conflictingSourceVersions())));
    }

    @Test
    void answerCannotUseOneRequirementSourceToClaimAnotherRequirement() {
        String question = "Was the interview remote, and what task did it include?";
        var modality = new KnowledgeRetrievalResponse.Source(
                921, 1, "INTERVIEW_EXPERIENCE", "Interview",
                "The interview was conducted remotely.", 0.9, List.of("narrative"),
                "synthetic fixture", "ExampleCo", "Engineer");
        var task = new KnowledgeRetrievalResponse.Source(
                922, 1, "INTERVIEW_EXPERIENCE", "Interview",
                "The interview included a Java API task.", 0.9, List.of("narrative"),
                "synthetic fixture", "ExampleCo", "Engineer");

        var wrongCitation = GroundedAnswerValidation.validateAnswer(question,
                "The interview was conducted remotely. [921:1]\n"
                + "The interview included a Java API task. [921:1]", List.of(modality, task));

        assertAll(
                () -> assertEquals(GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT,
                wrongCitation.status()),
                () -> assertEquals(List.of(GroundedAnswerValidation.AnswerStatus.MISSING,
                        GroundedAnswerValidation.AnswerStatus.MISSING),
                wrongCitation.coverage().requirements().stream()
                        .map(GroundedAnswerValidation.RequirementCoverage::answerStatus).toList()));
    }

    @Test
    void modalityEvidenceMustMatchTheRequestedValueAndItsAlternativeAliases() {
        var remoteRequest = "Was the interview remote?";
        var onsite = new KnowledgeRetrievalResponse.Source(
                925, 1, "INTERVIEW_EXPERIENCE", "Interview",
                "The interview was conducted onsite.", 0.9, List.of("narrative"),
                "synthetic fixture", "ExampleCo", "Engineer");
        var virtual = new KnowledgeRetrievalResponse.Source(
                926, 1, "INTERVIEW_EXPERIENCE", "Interview",
                "The interview was conducted virtually.", 0.9, List.of("narrative"),
                "synthetic fixture", "ExampleCo", "Engineer");
        var inPerson = new KnowledgeRetrievalResponse.Source(
                927, 1, "INTERVIEW_EXPERIENCE", "Interview",
                "The interview was conducted in person.", 0.9, List.of("narrative"),
                "synthetic fixture", "ExampleCo", "Engineer");

        assertAll(
                () -> assertEquals(GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT,
                GroundedAnswerValidation.assessEvidence(remoteRequest, List.of(onsite)).status()),
                () -> assertEquals(GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                GroundedAnswerValidation.assessEvidence(remoteRequest, List.of(virtual)).status()),
                () -> assertEquals(GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                GroundedAnswerValidation.assessEvidence(
                        "Was the interview remote or in person?", List.of(inPerson)).status()),
                () -> assertEquals(GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT,
                GroundedAnswerValidation.assessEvidence(
                        remoteRequest, List.of(new KnowledgeRetrievalResponse.Source(
                                928, 1, "INTERVIEW_EXPERIENCE", "Interview",
                                "The interview was not remote.", 0.9, List.of("narrative"),
                                "synthetic fixture", "ExampleCo", "Engineer"))).status()));
    }

    @Test
    void roundAlternativesOnlyAcceptEvidenceForOneOfTheRequestedCounts() {
        var twoRounds = new KnowledgeRetrievalResponse.Source(
                929, 1, "INTERVIEW_EXPERIENCE", "Interview",
                "The interview consisted of two rounds.", 0.9, List.of("narrative"),
                "synthetic fixture", "ExampleCo", "Engineer");
        var threeRounds = new KnowledgeRetrievalResponse.Source(
                930, 1, "INTERVIEW_EXPERIENCE", "Interview",
                "The interview consisted of three rounds.", 0.9, List.of("narrative"),
                "synthetic fixture", "ExampleCo", "Engineer");

        assertAll(
                () -> assertEquals(GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                GroundedAnswerValidation.assessEvidence(
                        "Was the interview one or two rounds?", List.of(twoRounds)).status()),
                () -> assertEquals(GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT,
                GroundedAnswerValidation.assessEvidence(
                        "Was the interview one or two rounds?", List.of(threeRounds)).status()));
    }

    @Test
    void projectComparisonCoverageKeepsEachDimensionBoundToItsProject() {
        String question = "Compare Project Alpha and Project Beta by technologies and outcomes.";
        var alphaTech = new KnowledgeRetrievalResponse.Source(
                931, 1, "PROJECT_EXPERIENCE", "Project Alpha",
                "Project Alpha used Java.", 0.9, List.of("narrative"),
                "synthetic fixture", "ExampleCo", "Engineer");
        var alphaOutcome = new KnowledgeRetrievalResponse.Source(
                932, 1, "PROJECT_EXPERIENCE", "Project Alpha",
                "Project Alpha reduced latency by 20 percent.", 0.9, List.of("narrative"),
                "synthetic fixture", "ExampleCo", "Engineer");
        var betaTech = new KnowledgeRetrievalResponse.Source(
                933, 1, "PROJECT_EXPERIENCE", "Project Beta",
                "Project Beta used Python.", 0.9, List.of("narrative"),
                "synthetic fixture", "ExampleCo", "Engineer");

        var coverage = GroundedAnswerValidation.assessEvidence(
                question, List.of(alphaTech, alphaOutcome, betaTech));

        assertAll(
                () -> assertEquals(GroundedAnswerValidation.SufficiencyStatus.PARTIALLY_SUPPORTED,
                coverage.status()),
                () -> assertEquals(4, coverage.coverage().requirements().size()),
                () -> assertEquals(List.of("project alpha", "project beta", "project alpha", "project beta"),
                coverage.coverage().requirements().stream()
                        .map(GroundedAnswerValidation.RequirementCoverage::scope).toList()),
                () -> assertEquals(List.of(GroundedAnswerValidation.EvidenceStatus.SUPPORTED,
                        GroundedAnswerValidation.EvidenceStatus.SUPPORTED,
                        GroundedAnswerValidation.EvidenceStatus.SUPPORTED,
                        GroundedAnswerValidation.EvidenceStatus.MISSING),
                coverage.coverage().requirements().stream()
                        .map(GroundedAnswerValidation.RequirementCoverage::evidenceStatus).toList()),
                () -> assertEquals(List.of(List.of(new GroundedAnswerValidation.SourceReference(931, 1)),
                        List.of(new GroundedAnswerValidation.SourceReference(933, 1)),
                        List.of(new GroundedAnswerValidation.SourceReference(932, 1)), List.of()),
                coverage.coverage().requirements().stream()
                        .map(GroundedAnswerValidation.RequirementCoverage::evidenceSourceVersions).toList()));
    }

    @Test
    void unresolvedPlannerRequestsRetainRecognizedRequirementsAndCannotBecomeGrounded() {
        String question = "Was the interview remote, what task did it include, and what color was the room?";
        var modality = new KnowledgeRetrievalResponse.Source(
                941, 1, "INTERVIEW_EXPERIENCE", "Interview",
                "The interview was conducted remotely.", 0.9, List.of("narrative"),
                "synthetic fixture", "ExampleCo", "Engineer");
        var task = new KnowledgeRetrievalResponse.Source(
                942, 1, "INTERVIEW_EXPERIENCE", "Interview",
                "The interview included a Java API task.", 0.9, List.of("narrative"),
                "synthetic fixture", "ExampleCo", "Engineer");

        var assessment = GroundedAnswerValidation.assessEvidence(question, List.of(modality, task));

        assertAll(
                () -> assertEquals(GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT, assessment.status()),
                () -> assertEquals(2, assessment.coverage().requirements().size()),
                () -> assertFalse(assessment.coverage().unsupportedParts().isEmpty()),
                () -> assertEquals(List.of(GroundedAnswerValidation.EvidenceStatus.SUPPORTED,
                        GroundedAnswerValidation.EvidenceStatus.SUPPORTED),
                assessment.coverage().requirements().stream()
                        .map(GroundedAnswerValidation.RequirementCoverage::evidenceStatus).toList()));
    }

    @Test
    void serviceRetrievesEachRequirementAndReturnsTheUnionOfSupportingSources() {
        String question = "Was the interview remote, and what task did it include?";
        var modality = new KnowledgeRetrievalResponse.Source(
                951, 1, "INTERVIEW_EXPERIENCE", "Interview",
                "The interview was conducted remotely.", 0.9, List.of("narrative"),
                "synthetic fixture", "ExampleCo", "Engineer");
        var task = new KnowledgeRetrievalResponse.Source(
                952, 1, "INTERVIEW_EXPERIENCE", "Interview",
                "The interview included a Java API task.", 0.9, List.of("narrative"),
                "synthetic fixture", "ExampleCo", "Engineer");
        GroundedAnswerProvider provider = providerReturning(
                "The interview was conducted remotely. [951:1]\n"
                + "The interview included a Java API task. [952:1]");
        GroundedAnswerProvider deterministic = mock(GroundedAnswerProvider.class);
        when(deterministic.id()).thenReturn("deterministic");
        KnowledgeRetrievalService retrieval = mock(KnowledgeRetrievalService.class);
        MentorDiscoveryService mentors = mock(MentorDiscoveryService.class);
        KnowledgeContributionService contributions = mock(KnowledgeContributionService.class);
        when(retrieval.retrieve(anyString(), isNull(), eq(0), eq(5))).thenAnswer(invocation -> {
            String query = invocation.getArgument(0, String.class).toLowerCase();
            List<KnowledgeRetrievalResponse.Source> matches = query.startsWith("interview task")
                    ? List.of(task) : List.of(modality);
            return new KnowledgeRetrievalResponse(query, 0, 5, false, matches);
        });
        when(contributions.recheckAiEligible(anyList()))
                .thenReturn(List.of(eligible(modality), eligible(task)));
        when(mentors.discover(anyString())).thenReturn(new MentorDiscoveryResponse(List.of(), "offline", true));
        GroundedKnowledgeAnswerService service = new GroundedKnowledgeAnswerService(
                retrieval, mentors, contributions, List.of(provider, deterministic));
        ReflectionTestUtils.setField(service, "provider", "groq");

        var response = service.answer(question, false);

        var queries = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(retrieval, times(2)).retrieve(queries.capture(), isNull(), eq(0), eq(5));
        Set<String> normalizedQueries = queries.getAllValues().stream().map(String::toLowerCase)
                .collect(java.util.stream.Collectors.toSet());
        assertAll(
                () -> assertEquals(2, normalizedQueries.size()),
                () -> assertTrue(normalizedQueries.stream().anyMatch(query ->
                query.startsWith("interview modality interview remote")
                        && query.contains("what task did it include"))),
                () -> assertTrue(normalizedQueries.stream().anyMatch(query ->
                query.startsWith("interview task interview")
                        && query.contains("was the interview remote"))),
                () -> assertEquals("ALUMNI_REPORTED_EVIDENCE", response.evidenceStatus()),
                () -> assertEquals(Set.of("951:1", "952:1"), response.sources().stream()
                .map(source -> source.contributionId() + ":" + source.version())
                .collect(java.util.stream.Collectors.toSet())));
        verify(provider).generate(anyString(), anyList(), anyBoolean());
    }

    @Test
    void serviceStopsBeforeAnyProviderWhenARequirementHasNoEvidence() {
        String question = "Was the interview remote, and what task did it include?";
        var modality = new KnowledgeRetrievalResponse.Source(
                961, 1, "INTERVIEW_EXPERIENCE", "Interview",
                "The interview was conducted remotely.", 0.9, List.of("narrative"),
                "synthetic fixture", "ExampleCo", "Engineer");
        GroundedAnswerProvider provider = providerReturning("The interview was conducted remotely. [961:1]");
        GroundedAnswerProvider deterministic = mock(GroundedAnswerProvider.class);
        when(deterministic.id()).thenReturn("deterministic");
        KnowledgeRetrievalService retrieval = mock(KnowledgeRetrievalService.class);
        MentorDiscoveryService mentors = mock(MentorDiscoveryService.class);
        KnowledgeContributionService contributions = mock(KnowledgeContributionService.class);
        when(retrieval.retrieve(anyString(), isNull(), eq(0), eq(5))).thenAnswer(invocation -> {
            String query = invocation.getArgument(0, String.class).toLowerCase();
            List<KnowledgeRetrievalResponse.Source> matches = query.startsWith("interview task")
                    ? List.of() : List.of(modality);
            return new KnowledgeRetrievalResponse(query, 0, 5, false, matches);
        });
        when(contributions.recheckAiEligible(anyList())).thenReturn(List.of(eligible(modality)));
        when(mentors.discover(anyString())).thenReturn(new MentorDiscoveryResponse(List.of(), "offline", true));
        GroundedKnowledgeAnswerService service = new GroundedKnowledgeAnswerService(
                retrieval, mentors, contributions, List.of(provider, deterministic));
        ReflectionTestUtils.setField(service, "provider", "groq");

        var response = service.answer(question, false);

        assertEquals("INSUFFICIENT_EVIDENCE", response.evidenceStatus());
        assertTrue(response.sources().isEmpty());
        verify(retrieval, times(2)).retrieve(anyString(), isNull(), eq(0), eq(5));
        verify(provider, never()).generate(anyString(), anyList(), anyBoolean());
        verify(deterministic, never()).generate(anyString(), anyList(), anyBoolean());
    }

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
    void validPersonalClaimDoesNotMaskUnattributedTeammateClaimAfterIt() {
        assertMixedClaimAnswerIsRejected(
                "I implemented Project A using Java. [60:1] Project B using Python. [60:1]");
    }

    @Test
    void validPersonalClaimDoesNotMaskUnattributedTeammateClaimBeforeIt() {
        assertMixedClaimAnswerIsRejected(
                "Project B using Python. [60:1] I implemented Project A using Java. [60:1]");
    }

    @Test
    void namedInterviewerMismatchIsNotReturnedAsRahulsIdentity() {
        var source = new KnowledgeRetrievalResponse.Source(
                61, 1, "INTERVIEW_EXPERIENCE", "Interview", "Arjun was the interviewer.",
                0.9, List.of("narrative"), "synthetic fixture", "ExampleCo", "Engineer");
        var provider = providerReturning("Arjun was the interviewer. [61:1]");

        var response = service(source, provider, new DeterministicGroundedAnswerProvider(), "groq")
                .answer("Was Rahul the interviewer?", false);

        assertAll(
                () -> assertNotEquals("ALUMNI_REPORTED_EVIDENCE", response.evidenceStatus()),
                () -> assertFalse(response.answer().contains("Arjun was the interviewer.")));
    }

    @Test
    void explicitlyNamedRahulInterviewerRemainsGrounded() {
        var source = new KnowledgeRetrievalResponse.Source(
                62, 1, "INTERVIEW_EXPERIENCE", "Interview", "Rahul was the interviewer.",
                0.9, List.of("narrative"), "synthetic fixture", "ExampleCo", "Engineer");
        var provider = providerReturning("Rahul was the interviewer. [62:1]");
        assertEquals(GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                GroundedAnswerValidation.assessEvidence(
                        "Was Rahul the interviewer?", List.of(source)).status());

        var response = service(source, provider, new DeterministicGroundedAnswerProvider(), "groq")
                .answer("Was Rahul the interviewer?", false);

        assertEquals("ALUMNI_REPORTED_EVIDENCE", response.evidenceStatus());
        assertTrue(response.answer().contains("Rahul was the interviewer."));
    }

    @Test
    void namedOfferRecipientMismatchIsNotReturnedAsRahulsOutcome() {
        var source = new KnowledgeRetrievalResponse.Source(
                63, 1, "OFFER_OUTCOME", "Offer", "Arjun received an offer.",
                0.9, List.of("narrative"), "synthetic fixture", "ExampleCo", "Engineer");
        var provider = providerReturning("Arjun received an offer. [63:1]");

        var response = service(source, provider, new DeterministicGroundedAnswerProvider(), "groq")
                .answer("Did Rahul receive an offer?", false);

        assertAll(
                () -> assertNotEquals("ALUMNI_REPORTED_EVIDENCE", response.evidenceStatus()),
                () -> assertFalse(response.answer().contains("Arjun received an offer.")));
    }

    @Test
    void explicitlyNamedRahulOfferRemainsGrounded() {
        var source = new KnowledgeRetrievalResponse.Source(
                64, 1, "OFFER_OUTCOME", "Offer", "Rahul received an offer.",
                0.9, List.of("narrative"), "synthetic fixture", "ExampleCo", "Engineer");
        var provider = providerReturning("Rahul received an offer. [64:1]");

        var response = service(source, provider, new DeterministicGroundedAnswerProvider(), "groq")
                .answer("Did Rahul receive an offer?", false);

        assertEquals("ALUMNI_REPORTED_EVIDENCE", response.evidenceStatus());
        assertTrue(response.answer().contains("Rahul received an offer."));
    }

    @Test
    void unsupportedNegativeOfferAnswerFallsBackToSupportedPositiveOutcome() {
        var source = new KnowledgeRetrievalResponse.Source(
                135, 1, "OFFER_OUTCOME", "Offer", "Rahul received an offer.",
                0.9, List.of("narrative"), "synthetic fixture", "ExampleCo", "Engineer");
        var provider = providerReturning("Rahul did not receive an offer. [135:1]");
        GroundedAnswerProvider deterministic = mock(GroundedAnswerProvider.class);
        when(deterministic.id()).thenReturn("deterministic");
        when(deterministic.generate(anyString(), anyList(), anyBoolean()))
                .thenReturn(source.excerpt() + " [135:1]");

        var response = service(source, provider, deterministic, "groq")
                .answer("Did Rahul not receive an offer?", false);

        assertAll(
                () -> assertEquals("ALUMNI_REPORTED_EVIDENCE", response.evidenceStatus()),
                () -> assertEquals("DETERMINISTIC_PROVIDER_FALLBACK", response.answerMode()),
                () -> assertTrue(response.answer().contains("Rahul received an offer.")),
                () -> assertFalse(response.answer().contains("Rahul did not receive an offer.")));
    }

    @Test
    void sharedTeammateAndAlumnusAnswerRemainsGroundedAndQualified() {
        var source = new KnowledgeRetrievalResponse.Source(
                65, 1, "PROJECT_EXPERIENCE", "Project A",
                "My teammate and I built Project A using Java.",
                0.9, List.of("narrative"), "synthetic fixture", "ExampleCo", "Engineer");
        var provider = providerReturning(source.excerpt() + " [65:1]");

        var response = service(source, provider, new DeterministicGroundedAnswerProvider(), "groq")
                .answer("Which language did my teammate and I use together?", false);

        assertEquals("ALUMNI_REPORTED_EVIDENCE", response.evidenceStatus());
        assertTrue(response.answer().contains("My teammate and I built Project A using Java."));
    }

    @Test
    void sharedAnswerThatDropsTheActorsFallsBackToQualifiedSharedEvidence() {
        var source = new KnowledgeRetrievalResponse.Source(
                91, 1, "PROJECT_EXPERIENCE", "Project A",
                "My teammate and I built Project A using Java.",
                0.9, List.of("narrative"), "synthetic fixture", "ExampleCo", "Engineer");
        var provider = providerReturning("Project A using Java. [91:1]");

        var response = service(source, provider, new DeterministicGroundedAnswerProvider(), "groq")
                .answer("Which language was used in Project A?", false);

        assertEquals("ALUMNI_REPORTED_EVIDENCE", response.evidenceStatus());
        assertEquals("DETERMINISTIC_PROVIDER_FALLBACK", response.answerMode());
        assertTrue(response.answer().contains("My teammate and I built Project A using Java."));
        assertNotEquals("Project A using Java. [91:1]", response.answer());
    }

    @Test
    void teammateTechnologyDoesNotAnswerPersonalServiceQuestion() {
        var source = new KnowledgeRetrievalResponse.Source(
                92, 1, "PROJECT_EXPERIENCE", "Project A",
                "I used Python, and my teammate used Java.",
                0.9, List.of("narrative"), "synthetic fixture", "ExampleCo", "Engineer");
        var provider = providerReturning("I used Python, and my teammate used Java. [92:1]");

        var response = service(source, provider, new DeterministicGroundedAnswerProvider(), "groq")
                .answer("Did I personally use Java as my programming language?", false);

        assertEquals("INSUFFICIENT_EVIDENCE", response.evidenceStatus());
        assertTrue(response.sources().isEmpty());
        assertFalse(response.answer().contains("Python"));
        verify(provider, never()).generate(anyString(), anyList(), anyBoolean());
    }

    @Test
    void anonymousInterviewerAbstainsButNamedInterviewerAnswersGenericIdentityQuestion() {
        var anonymous = new KnowledgeRetrievalResponse.Source(
                93, 1, "INTERVIEW_EXPERIENCE", "Interview", "Someone interviewed me.",
                0.9, List.of("narrative"), "synthetic fixture", "ExampleCo", "Engineer");
        var anonymousProvider = providerReturning("Someone interviewed me. [93:1]");

        var anonymousResponse = service(
                anonymous, anonymousProvider, new DeterministicGroundedAnswerProvider(), "groq")
                .answer("Who interviewed me?", false);

        assertEquals("INSUFFICIENT_EVIDENCE", anonymousResponse.evidenceStatus());
        assertTrue(anonymousResponse.sources().isEmpty());
        verify(anonymousProvider, never()).generate(anyString(), anyList(), anyBoolean());

        var named = new KnowledgeRetrievalResponse.Source(
                94, 1, "INTERVIEW_EXPERIENCE", "Interview", "Rahul and Arjun interviewed me.",
                0.9, List.of("narrative"), "synthetic fixture", "ExampleCo", "Engineer");
        var namedResponse = service(named, providerReturning(named.excerpt() + " [94:1]"),
                new DeterministicGroundedAnswerProvider(), "groq").answer("Who interviewed me?", false);

        assertEquals("ALUMNI_REPORTED_EVIDENCE", namedResponse.evidenceStatus());
        assertTrue(namedResponse.answer().contains("Rahul and Arjun interviewed me."));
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
    void projectSummaryRequiresTheRequestedProjectIdentity() {
        var projectB = new KnowledgeRetrievalResponse.Source(
                70, 1, "PROJECT_EXPERIENCE", "Project B",
                "Project B is a Java-based inventory management application.",
                0.9, List.of("narrative"), "synthetic fixture", "ExampleCo", "Engineer");
        GroundedAnswerProvider provider = providerReturning(projectB.excerpt() + " [70:1]");

        var rejected = service(projectB, provider, new DeterministicGroundedAnswerProvider(), "groq")
                .answer("Summarize Project A.", false);

        assertEquals("INSUFFICIENT_EVIDENCE", rejected.evidenceStatus());
        assertTrue(rejected.sources().isEmpty());
        assertFalse(rejected.answer().contains(projectB.excerpt()));
        verify(provider, never()).generate(anyString(), anyList(), anyBoolean());

        var projectA = new KnowledgeRetrievalResponse.Source(
                71, 1, "PROJECT_EXPERIENCE", "Project A",
                "Project A is a Java-based inventory management application.",
                0.9, List.of("narrative"), "synthetic fixture", "ExampleCo", "Engineer");
        var grounded = service(projectA, providerReturning(projectA.excerpt() + " [71:1]"),
                new DeterministicGroundedAnswerProvider(), "groq")
                .answer("Summarize Project A.", false);

        assertEquals("ALUMNI_REPORTED_EVIDENCE", grounded.evidenceStatus());
        assertTrue(grounded.answer().contains("Project A"));
    }

    @Test
    void preparationAdviceMustMatchTheRequestedCompany() {
        var companyB = new KnowledgeRetrievalResponse.Source(
                72, 1, "INTERVIEW_PREPARATION", "Company B preparation",
                "The alumnus reported preparation advice for Company B interviews: review concurrency.",
                0.9, List.of("narrative"), "synthetic fixture", "Company B", "Engineer");
        GroundedAnswerProvider provider = providerReturning(companyB.excerpt() + " [72:1]");

        var rejected = service(companyB, provider, new DeterministicGroundedAnswerProvider(), "groq")
                .answer("What interview preparation advice was reported for Company A?", false);

        assertEquals("INSUFFICIENT_EVIDENCE", rejected.evidenceStatus());
        assertTrue(rejected.sources().isEmpty());
        assertFalse(rejected.answer().contains(companyB.excerpt()));
        verify(provider, never()).generate(anyString(), anyList(), anyBoolean());

        var companyA = new KnowledgeRetrievalResponse.Source(
                73, 1, "INTERVIEW_PREPARATION", "Company A preparation",
                "The alumnus reported preparation advice for Company A interviews: review concurrency.",
                0.9, List.of("narrative"), "synthetic fixture", "Company A", "Engineer");
        var grounded = service(companyA, providerReturning(companyA.excerpt() + " [73:1]"),
                new DeterministicGroundedAnswerProvider(), "groq")
                .answer("What interview preparation advice was reported for Company A?", false);

        assertEquals("ALUMNI_REPORTED_EVIDENCE", grounded.evidenceStatus());
        assertTrue(grounded.answer().contains("Company A"));
    }

    @Test
    void preparationAdviceMustMatchTheRequestedRole() {
        var analyst = new KnowledgeRetrievalResponse.Source(
                136, 1, "INTERVIEW_PREPARATION", "Company A preparation",
                "The alumnus reported preparation advice for Company A interviews: review concurrency.",
                0.9, List.of("narrative"), "synthetic fixture", "Company A", "Data Analyst");

        var rejected = service(analyst, providerReturning(analyst.excerpt() + " [136:1]"),
                new DeterministicGroundedAnswerProvider(), "groq")
                .answer("What interview preparation advice was reported for the Software Engineer role at Company A?",
                        false);

        assertEquals("INSUFFICIENT_EVIDENCE", rejected.evidenceStatus());
        assertTrue(rejected.sources().isEmpty());

        var engineer = new KnowledgeRetrievalResponse.Source(
                137, 1, "INTERVIEW_PREPARATION", "Company A preparation",
                analyst.excerpt(), 0.9, List.of("narrative"), "synthetic fixture",
                "Company A", "Software Engineer");
        var grounded = service(engineer, providerReturning(engineer.excerpt() + " [137:1]"),
                new DeterministicGroundedAnswerProvider(), "groq")
                .answer("What interview preparation advice was reported for the Software Engineer role at Company A?",
                        false);

        assertEquals("ALUMNI_REPORTED_EVIDENCE", grounded.evidenceStatus());
        assertTrue(grounded.answer().contains("review concurrency"));
    }

    @Test
    void whenInterviewDateIsSupportedButInterviewDateCannotAnswerOfferDate() {
        var interview = new KnowledgeRetrievalResponse.Source(
                74, 1, "INTERVIEW_EXPERIENCE", "Interview", "Interview date: 2025-03-10.",
                0.9, List.of("narrative"), "synthetic fixture", "ExampleCo", "Engineer");
        var interviewAnswer = service(interview,
                providerReturning("Interview date: 2025-03-10. [74:1]"),
                new DeterministicGroundedAnswerProvider(), "groq")
                .answer("When did the interview happen?", false);

        var offerAnswer = service(interview,
                providerReturning("Interview date: 2025-03-10. [74:1]"),
                new DeterministicGroundedAnswerProvider(), "groq")
                .answer("When did the alumnus receive an offer?", false);

        var bothDates = new KnowledgeRetrievalResponse.Source(
                75, 1, "INTERVIEW_EXPERIENCE", "Interview and offer",
                "Interview date: 2025-03-10. Offer date: 2025-03-20.",
                0.9, List.of("narrative"), "synthetic fixture", "ExampleCo", "Engineer");
        var compoundAnswer = service(bothDates,
                providerReturning("Interview date: 2025-03-10. [75:1]\n"
                        + "Offer date: 2025-03-20. [75:1]"),
                new DeterministicGroundedAnswerProvider(), "groq")
                .answer("What was the interview date and offer date?", false);

        assertEquals("ALUMNI_REPORTED_EVIDENCE", interviewAnswer.evidenceStatus());
        assertTrue(interviewAnswer.answer().contains("2025-03-10"));
        assertEquals("INSUFFICIENT_EVIDENCE", offerAnswer.evidenceStatus());
        assertFalse(offerAnswer.answer().contains("2025-03-10"));
        assertEquals("ALUMNI_REPORTED_EVIDENCE", compoundAnswer.evidenceStatus());
        assertTrue(compoundAnswer.answer().contains("2025-03-10"));
        assertTrue(compoundAnswer.answer().contains("2025-03-20"));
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

    private static void assertMixedClaimAnswerIsRejected(String providerAnswer) {
        var source = new KnowledgeRetrievalResponse.Source(
                60, 1, "PROJECT_EXPERIENCE", "Projects",
                "I implemented Project A using Java. My teammate implemented Project B using Python.",
                0.9, List.of("narrative"), "synthetic fixture", "ExampleCo", "Engineer");
        GroundedAnswerProvider provider = mock(GroundedAnswerProvider.class);
        when(provider.id()).thenReturn("groq");
        when(provider.isConfigured()).thenReturn(true);
        when(provider.generate(anyString(), anyList(), anyBoolean())).thenReturn(providerAnswer);
        GroundedAnswerProvider deterministic = mock(GroundedAnswerProvider.class);
        when(deterministic.id()).thenReturn("deterministic");
        when(deterministic.generate(anyString(), anyList(), anyBoolean()))
                .thenReturn(source.excerpt() + " [60:1]");

        var response = service(source, provider, deterministic, "groq")
                .answer("Which programming language did I personally implement?", false);

        assertAll(
                () -> assertEquals("ALUMNI_REPORTED_EVIDENCE", response.evidenceStatus()),
                () -> assertEquals("DETERMINISTIC_PROVIDER_FALLBACK", response.answerMode()),
                () -> assertNotEquals(providerAnswer, response.answer()),
                () -> assertTrue(response.answer().contains(
                        "My teammate implemented Project B using Python.")));
    }

    private static GroundedAnswerProvider providerReturning(String answer) {
        GroundedAnswerProvider provider = mock(GroundedAnswerProvider.class);
        when(provider.id()).thenReturn("groq");
        when(provider.isConfigured()).thenReturn(true);
        when(provider.generate(anyString(), anyList(), anyBoolean())).thenReturn(answer);
        return provider;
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
