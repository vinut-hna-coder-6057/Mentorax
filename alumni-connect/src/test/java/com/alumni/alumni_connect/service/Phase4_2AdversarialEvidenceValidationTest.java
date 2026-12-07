package com.alumni.alumni_connect.service;

import com.alumni.alumni_connect.dto.MentorDiscoveryResponse;
import com.alumni.alumni_connect.dto.knowledge.KnowledgeAnswerResponse;
import com.alumni.alumni_connect.dto.knowledge.KnowledgeContributionResponse;
import com.alumni.alumni_connect.dto.knowledge.KnowledgeRetrievalResponse;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class Phase4_2AdversarialEvidenceValidationTest {
    @Test
    void explicitNegativeOfferOutcomeIsSupported() {
        var source = source(101, "Offer outcome", "The company did not extend an offer.");

        assertCase("Did the alumnus receive an offer?", List.of(source),
                source.excerpt() + " [101:1]",
                GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                "ALUMNI_REPORTED_EVIDENCE", true,
                response -> assertTrue(response.answer().contains("did not extend an offer")));
    }

    @Test
    void contractedNegativeOfferOutcomeIsSupported() {
        var source = source(125, "Offer outcome", "The company didn't extend an offer.");

        assertCase("Did the alumnus receive an offer?", List.of(source),
                source.excerpt() + " [125:1]",
                GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                "ALUMNI_REPORTED_EVIDENCE", true,
                response -> assertTrue(response.answer().contains("didn't extend an offer")));
    }

    @Test
    void positiveOfferEvidenceDoesNotBecomeANegativeAnswerToANegatedQuestion() {
        var source = source(102, "Offer outcome", "The offer was extended to the alumnus.");

        assertCase("Did the alumnus not receive an offer?", List.of(source),
                source.excerpt() + " [102:1]",
                GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                "ALUMNI_REPORTED_EVIDENCE", true,
                response -> {
                    assertTrue(response.answer().contains("offer was extended"));
                    assertFalse(response.answer().toLowerCase().contains("did not receive"));
                    assertFalse(response.answer().toLowerCase().contains("no offer"));
                });
    }

    @Test
    void explicitlyNamedPositiveOfferSupportsNegatedQuestionWithoutChangingItsOutcome() {
        var source = source(126, "Offer outcome", "Rahul received an offer.");

        assertCase("Did Rahul not receive an offer?", List.of(source),
                source.excerpt() + " [126:1]",
                GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                "ALUMNI_REPORTED_EVIDENCE", true,
                response -> assertTrue(response.answer().contains("Rahul received an offer.")));
    }

    @Test
    void declinedOfferIsNotMisclassifiedAsNoOffer() {
        var extended = source(127, "Offer outcome", "The company extended an offer.");
        var declined = source(128, "Offer outcome", "The offer was declined.");

        assertCase("Did the alumnus receive an offer?", List.of(extended, declined),
                extended.excerpt() + " [127:1]",
                GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                "ALUMNI_REPORTED_EVIDENCE", true,
                response -> assertTrue(response.answer().contains("extended an offer")));
    }

    @Test
    void offerFromDifferentCompanyDoesNotSatisfyCompanySpecificOutcomeQuestion() {
        var source = source(129, "Offer outcome", "Company B extended an offer to the alumnus.",
                "Company B", "Software Engineer", "OFFER_OUTCOME");

        assertCase("Did the alumnus receive an offer from Company A?", List.of(source),
                source.excerpt() + " [129:1]",
                GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT,
                "INSUFFICIENT_EVIDENCE", false, response -> {});

        var contradictory = source(138, "Offer outcome", "Company B extended an offer to the alumnus.",
                "Company A", "Software Engineer", "OFFER_OUTCOME");
        assertCase("Did the alumnus receive an offer from Company A?", List.of(contradictory),
                contradictory.excerpt() + " [138:1]",
                GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT,
                "INSUFFICIENT_EVIDENCE", false, response -> {});

        var matchingCompany = source(130, "Offer outcome", "Company A extended an offer to the alumnus.",
                "Company A", "Software Engineer", "OFFER_OUTCOME");
        assertCase("Did the alumnus receive an offer from Company A?", List.of(matchingCompany),
                matchingCompany.excerpt() + " [130:1]",
                GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                "ALUMNI_REPORTED_EVIDENCE", true, response -> {});
    }

    @Test
    void offerForDifferentRoleDoesNotSatisfyRoleSpecificOutcomeQuestion() {
        var source = source(131, "Offer outcome", "The alumnus received an offer.",
                "Company A", "Data Analyst", "OFFER_OUTCOME");

        assertCase("Did the alumnus receive an offer for a Software Engineer role?", List.of(source),
                source.excerpt() + " [131:1]",
                GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT,
                "INSUFFICIENT_EVIDENCE", false, response -> {});

        var matchingRole = source(132, "Offer outcome", "The alumnus received an offer.",
                "Company A", "Software Engineer", "OFFER_OUTCOME");
        assertCase("Did the alumnus receive an offer for a Software Engineer role?", List.of(matchingRole),
                matchingRole.excerpt() + " [132:1]",
                GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                "ALUMNI_REPORTED_EVIDENCE", true, response -> {});
    }

    @Test
    void offerMustBeAssociatedWithTheRequestedInterviewEvent() {
        var unrelated = source(133, "Offer outcome",
                "The alumnus received an offer. The final interview happened on 2025-03-10.",
                "Company A", "Software Engineer", "OFFER_OUTCOME");

        assertCase("Did the alumnus receive an offer after the final interview?", List.of(unrelated),
                unrelated.excerpt() + " [133:1]",
                GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT,
                "INSUFFICIENT_EVIDENCE", false, response -> {});

        var associated = source(134, "Offer outcome",
                "The alumnus received an offer after the final interview.",
                "Company A", "Software Engineer", "OFFER_OUTCOME");
        assertCase("Did the alumnus receive an offer after the final interview?", List.of(associated),
                associated.excerpt() + " [134:1]",
                GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                "ALUMNI_REPORTED_EVIDENCE", true, response -> {});
    }

    @Test
    void hopingToReceiveAnOfferDoesNotEstablishAnOfferOutcome() {
        var source = source(103, "Interview experience", "The alumnus hoped to receive an offer.");

        assertCase("Did the alumnus receive an offer?", List.of(source),
                source.excerpt() + " [103:1]",
                GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT,
                "INSUFFICIENT_EVIDENCE", false, response -> {});
    }

    @Test
    void interviewDateDoesNotEstablishOfferDate() {
        var source = source(104, "Interview", "Interview date: 2025-03-10.");

        assertCase("What date did the alumnus receive the offer?", List.of(source),
                source.excerpt() + " [104:1]",
                GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT,
                "INSUFFICIENT_EVIDENCE", false, response -> {});
    }

    @Test
    void preparationDateDoesNotConflictWithAnExplicitInterviewDate() {
        var source = source(105, "Interview", "Preparation: 2025-01-10. Interview date: 2025-02-14.");
        String answer = "Interview date: 2025-02-14. [105:1]";

        assertCase("What was the interview date?", List.of(source), answer,
                GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                "ALUMNI_REPORTED_EVIDENCE", true,
                response -> assertTrue(response.answer().contains("2025-02-14")));
    }

    @Test
    void unrelatedDateNearAnOfferMentionDoesNotEstablishOfferDate() {
        var source = source(106, "Interview", "The report was dated 2025-04-04. The team discussed a possible offer but recorded no outcome.");

        assertCase("What date did the alumnus receive the offer?", List.of(source),
                source.excerpt() + " [106:1]",
                GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT,
                "INSUFFICIENT_EVIDENCE", false, response -> {});
    }

    @Test
    void explicitlyNamedInterviewerIsSupported() {
        var source = source(107, "Interview", "Interviewed by Rahul Sharma.");

        assertCase("Who interviewed the alumnus?", List.of(source),
                source.excerpt() + " [107:1]",
                GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                "ALUMNI_REPORTED_EVIDENCE", true,
                response -> assertTrue(response.answer().contains("Rahul Sharma")));
    }

    @Test
    void teammateNameDoesNotEstablishInterviewerIdentity() {
        var source = source(108, "Interview", "Rahul Sharma was a teammate during the interview.");

        assertCase("Who interviewed the alumnus?", List.of(source),
                source.excerpt() + " [108:1]",
                GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT,
                "INSUFFICIENT_EVIDENCE", false, response -> {});
    }

    @Test
    void ambiguousSimilarInterviewerNamesDoNotSelectTheFirstName() {
        var source = source(109, "Interview", "Interviewer: Rahul Sharma or Rahul Sinha.");
        String answer = "Interviewer: Rahul Sharma [109:1]";

        assertCase("Who interviewed the alumnus?", List.of(source), answer,
                GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT,
                "INSUFFICIENT_EVIDENCE", false, response -> {});
    }

    @Test
    void engineeringPanelIsNotAReportedNamedInterviewer() {
        var source = source(110, "Interview", "Interview conducted by the engineering panel.");

        assertCase("Who interviewed the alumnus?", List.of(source),
                source.excerpt() + " [110:1]",
                GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT,
                "INSUFFICIENT_EVIDENCE", false, response -> {});
    }

    @Test
    void languageForProjectAIsNotConflictedByProjectB() {
        var source = source(111, "Project portfolio",
                "Project A was implemented in Java. Project B was implemented in Python.");
        String answer = "Project A was implemented in Java. [111:1]";

        assertCase("Which language was implemented in Project A?", List.of(source), answer,
                GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                "ALUMNI_REPORTED_EVIDENCE", true,
                response -> {
                    assertTrue(response.answer().contains("Project A"));
                    assertTrue(response.answer().contains("Java"));
                    assertFalse(response.answer().contains("Python"));
                });
    }

    @Test
    void consideredButUnusedLanguageIsInsufficient() {
        var source = source(112, "Project A", "Java was considered but never used in Project A.");

        assertCase("Which language was implemented in Project A?", List.of(source),
                source.excerpt() + " [112:1]",
                GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT,
                "INSUFFICIENT_EVIDENCE", false, response -> {});
    }

    @Test
    void languageUsedInInterviewExamplesIsNotProjectImplementationEvidence() {
        var source = source(113, "Project A", "Java is used in interview examples, not in Project A.");

        assertCase("Which language was implemented in Project A?", List.of(source),
                source.excerpt() + " [113:1]",
                GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT,
                "INSUFFICIENT_EVIDENCE", false, response -> {});
    }

    @Test
    void contradictoryLanguagesForSameProjectAreConflicting() {
        var java = source(114, "Project A", "Project A was implemented in Java.");
        var python = source(115, "Project A", "Project A was implemented in Python.");

        assertCase("Which language was used in Project A?", List.of(java, python),
                java.excerpt() + " [114:1]",
                GroundedAnswerValidation.SufficiencyStatus.CONFLICTING,
                "CONFLICTING_REPORTS", false, response -> {});
    }

    @Test
    void distinctProjectsForSameCompanyAndRoleAreNotConflicting() {
        var projectA = source(116, "Project A", "Project A was implemented in Java.");
        var projectB = source(117, "Project B", "Project B was implemented in Python.");
        String answer = projectA.excerpt() + " [116:1]";

        assertCase("Which language was used in Project A?", List.of(projectA, projectB), answer,
                GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                "ALUMNI_REPORTED_EVIDENCE", true,
                response -> {
                    assertTrue(response.answer().contains("Project A"));
                    assertFalse(response.answer().contains("Project B"));
                });
    }

    @Test
    void metadataDifferenceDoesNotHideConflictForTheSameProject() {
        var engineer = source(118, "Billing service", "The billing service was implemented in Java.",
                "ExampleCo", "Software Engineer");
        var senior = source(119, "Billing service", "The billing service was implemented in Python.",
                "ExampleCo", "Senior Software Engineer");

        assertCase("Which language was used in the billing service?", List.of(engineer, senior),
                engineer.excerpt() + " [118:1]",
                GroundedAnswerValidation.SufficiencyStatus.CONFLICTING,
                "CONFLICTING_REPORTS", false, response -> {});
    }

    @Test
    void agreementOnLanguageIsNotConflictingWhenOtherDetailsDiffer() {
        var first = source(120, "Project A",
                "Project A was implemented in Java and used PostgreSQL.");
        var second = source(121, "Project A",
                "Project A was implemented in Java and deployed on Linux.");

        assertCase("Which language was used in Project A?", List.of(first, second),
                first.excerpt() + " [120:1]",
                GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                "ALUMNI_REPORTED_EVIDENCE", true, response -> {});
    }

    @Test
    void oneInterviewExperienceDoesNotEstablishTheCompleteCompanyProcess() {
        var source = source(122, "Interview experience",
                "The interview covered a technical screen and a behavioral round.");

        assertCase("What was ExampleCo's complete interview process?", List.of(source),
                source.excerpt() + " [122:1]",
                GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT,
                "INSUFFICIENT_EVIDENCE", false, response -> {});
    }

    @Test
    void explicitPreparationAdviceSupportsPreparationQuestion() {
        var source = source(123, "Interview preparation",
                "The alumnus recommends reviewing concurrency and database indexing before the interview.",
                "ExampleCo", "Software Engineer", "INTERVIEW_PREPARATION");

        assertCase("What should I prepare for a technical interview?", List.of(source),
                source.excerpt() + " [123:1]",
                GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                "ALUMNI_REPORTED_EVIDENCE", true, response -> {});
    }

    @Test
    void interviewExperienceWithoutRecommendationDoesNotSupportAdviceRequest() {
        var source = source(124, "Interview experience",
                "The interview covered arrays and concurrency in one round.");

        assertCase("What does the alumnus recommend for a technical interview?", List.of(source),
                source.excerpt() + " [124:1]",
                GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT,
                "INSUFFICIENT_EVIDENCE", false, response -> {});
    }

    private static void assertCase(String question, List<KnowledgeRetrievalResponse.Source> sources,
            String answer, GroundedAnswerValidation.SufficiencyStatus expectedSufficiency,
            String expectedApiStatus, boolean providerGenerationExpected,
            Consumer<KnowledgeAnswerResponse> responseAssertions) {
        var validation = GroundedAnswerValidation.validateAnswer(question, answer, sources);
        var evaluation = evaluate(question, sources, answer);

        assertAll(question,
                () -> assertEquals(expectedSufficiency, validation.status(), "validator sufficiency"),
                () -> assertEquals(expectedApiStatus, evaluation.response().evidenceStatus(), "API status"),
                () -> responseAssertions.accept(evaluation.response()),
                () -> {
                    if (providerGenerationExpected)
                        verify(evaluation.provider()).generate(anyString(), anyList(), anyBoolean());
                    else
                        verify(evaluation.provider(), never()).generate(anyString(), anyList(), anyBoolean());
                },
                () -> verify(evaluation.deterministic(), never())
                        .generate(anyString(), anyList(), anyBoolean()));
    }

    private static Evaluation evaluate(String question, List<KnowledgeRetrievalResponse.Source> sources,
            String answer) {
        KnowledgeRetrievalService retrieval = mock(KnowledgeRetrievalService.class);
        MentorDiscoveryService mentors = mock(MentorDiscoveryService.class);
        KnowledgeContributionService contributions = mock(KnowledgeContributionService.class);
        GroundedAnswerProvider provider = mock(GroundedAnswerProvider.class);
        GroundedAnswerProvider deterministic = mock(GroundedAnswerProvider.class);

        when(retrieval.retrieve(anyString(), isNull(), eq(0), eq(5)))
                .thenReturn(new KnowledgeRetrievalResponse(question, 0, 5, false, sources));
        when(contributions.recheckAiEligible(anyList())).thenReturn(sources.stream()
                .map(Phase4_2AdversarialEvidenceValidationTest::eligible).toList());
        when(mentors.discover(anyString()))
                .thenReturn(new MentorDiscoveryResponse(List.of(), "synthetic fixture", true));
        when(provider.id()).thenReturn("groq");
        when(provider.isConfigured()).thenReturn(true);
        when(provider.generate(anyString(), anyList(), anyBoolean())).thenReturn(answer);
        when(deterministic.id()).thenReturn("deterministic");

        GroundedKnowledgeAnswerService service = new GroundedKnowledgeAnswerService(
                retrieval, mentors, contributions, List.of(provider, deterministic));
        org.springframework.test.util.ReflectionTestUtils.setField(service, "provider", "groq");

        return new Evaluation(service.answer(question, false), provider, deterministic);
    }

    private static KnowledgeContributionResponse eligible(KnowledgeRetrievalResponse.Source source) {
        LocalDateTime now = LocalDateTime.now();
        return new KnowledgeContributionResponse(source.contributionId(), source.version(), source.version(),
                source.category(), source.title(), source.excerpt(), source.companyName(), source.jobRole(),
                null, "PUBLISHED", true, true, now, now, now, List.of());
    }

    private static KnowledgeRetrievalResponse.Source source(long id, String title, String excerpt) {
        return source(id, title, excerpt, "ExampleCo", "Software Engineer", "INTERVIEW_EXPERIENCE");
    }

    private static KnowledgeRetrievalResponse.Source source(long id, String title, String excerpt,
            String company, String role) {
        return source(id, title, excerpt, company, role, "PROJECT_EXPERIENCE");
    }

    private static KnowledgeRetrievalResponse.Source source(long id, String title, String excerpt,
            String company, String role, String category) {
        return new KnowledgeRetrievalResponse.Source(id, 1, category, title, excerpt, 0.9,
                List.of("narrative"), "synthetic adversarial fixture", company, role);
    }

    private record Evaluation(KnowledgeAnswerResponse response, GroundedAnswerProvider provider,
                              GroundedAnswerProvider deterministic) {}
}
