package com.alumni.alumni_connect.service;

import com.alumni.alumni_connect.dto.knowledge.KnowledgeRetrievalResponse;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class Phase4_5ExtendedAdversarialGroundingTest {
    @Test
    void didNotUseJavaIsNotPositiveImplementationEvidence() {
        assertStatus("Which language was implemented in Project A?",
                "I did not use Java in Project A.", List.of(),
                GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT);
    }

    @Test
    void javaConsideredButRejectedIsNotImplementationEvidence() {
        assertStatus("Which language was implemented in Project A?",
                "Java was considered but rejected for Project A.", List.of(),
                GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT);
    }

    @Test
    void negativeOfferOutcomeIsRecognized() {
        assertStatus("Did the alumnus receive an offer?",
                "The company did not extend an offer.", List.of(),
                GroundedAnswerValidation.SufficiencyStatus.GROUNDED);
    }

    @Test
    void positiveAndNegativeOfferSentencesAreConflicting() {
        assertStatus("Did the alumnus receive an offer?",
                "The company extended an offer. Later, no offer was made.", List.of(),
                GroundedAnswerValidation.SufficiencyStatus.CONFLICTING);
    }

    @Test
    void preparationDateNearInterviewDateDoesNotCreateConflict() {
        assertStatus("What was the interview date?",
                "Preparation: 2025-01-10. Interview date: 2025-02-14.", List.of(),
                GroundedAnswerValidation.SufficiencyStatus.GROUNDED);
    }

    @Test
    void reportPublicationDateNearOfferDoesNotEstablishOfferDate() {
        assertStatus("What date did the alumnus receive the offer?",
                "Published 2025-04-04. The report discussed a possible offer.",
                List.of(),
                GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT);
    }

    @Test
    void multipleInterviewRoundDatesAreAmbiguousForOneInterviewDate() {
        assertStatus("What was the interview date?",
                "Round one was on 2025-01-10. Round two was on 2025-02-14.", List.of(),
                GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT);
    }

    @Test
    void dateWithoutEventAssociationIsInsufficient() {
        assertStatus("What was the interview date?",
                "The document was published on 2025-03-10.", List.of(),
                GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT);
    }

    @Test
    void similarlyNamedInterviewersWithAndAreAmbiguous() {
        assertStatus("Who interviewed the alumnus?",
                "Interviewer: Rahul Sharma and Rahul Sinha.", List.of(),
                GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT);
    }

    @Test
    void multiplePossibleInterviewersWithOrAreAmbiguous() {
        assertStatus("Who interviewed the alumnus?",
                "The interviewer was Rahul Sharma or Rahul Sinha.", List.of(),
                GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT);
    }

    @Test
    void teammateNameIsNotAnInterviewerName() {
        assertStatus("Who interviewed the alumnus?",
                "Rahul Sharma was my teammate during the interview.", List.of(),
                GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT);
    }

    @Test
    void namedPersonWithoutInterviewerRelationshipIsInsufficient() {
        assertStatus("Who interviewed the alumnus?",
                "Rahul Sharma joined the project discussion.", List.of(),
                GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT);
    }

    @Test
    void multipleProjectsRemainAssociatedWithTheirNamedProject() {
        assertStatus("Which language was implemented in Project A?",
                "Project A was implemented in Java. Project B was implemented in Python.", List.of(),
                GroundedAnswerValidation.SufficiencyStatus.GROUNDED);
    }

    @Test
    void similarProjectTitlesWithDifferentTechnologiesRemainDistinct() {
        var searchV1 = source(51, "Search service v1",
                "Search service v1 was implemented in Java.", "ExampleCo", "Engineer");
        var searchV2 = source(52, "Search service v2",
                "Search service v2 was implemented in Python.", "ExampleCo", "Engineer");

        assertStatus("Which language was used in Search service v1?",
                searchV1.excerpt(), List.of(searchV1, searchV2),
                GroundedAnswerValidation.SufficiencyStatus.GROUNDED);
    }

    @Test
    void interviewExampleTechnologyIsNotProjectImplementation() {
        assertStatus("Which language was implemented in Project A?",
                "Java is used in interview examples, not in Project A.", List.of(),
                GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT);
    }

    @Test
    void technologyConsideredButNotUsedIsInsufficient() {
        assertStatus("Which language was implemented in Project A?",
                "Java was considered but never used in Project A.", List.of(),
                GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT);
    }

    @Test
    void ambiguousProjectReferenceIsInsufficient() {
        assertStatus("Which language was implemented in Project A?",
                "The unnamed service used Java and Python, but project names were unclear.", List.of(),
                GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT);
    }

    @Test
    void personalExperienceDoesNotEstablishCompleteCompanyProcess() {
        assertStatus("What was ExampleCo's complete interview process?",
                "The interview covered a technical screen and a behavioral round.", List.of(),
                GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT);
    }

    @Test
    void severalPartialReportsDoNotEstablishCompleteProcess() {
        var first = source(61, "Interview", "The interview covered a coding round.",
                "ExampleCo", "Engineer");
        var second = source(62, "Interview", "The interview covered a behavioral round.",
                "ExampleCo", "Engineer");

        assertStatus("What was ExampleCo's complete interview process?",
                "", List.of(first, second),
                GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT);
    }

    @Test
    void explicitCompleteProcessEvidenceIsGrounded() {
        assertStatus("What was the complete interview process?",
                "The complete interview process consisted of a technical screen and a behavioral round.",
                List.of(),
                GroundedAnswerValidation.SufficiencyStatus.GROUNDED);
    }

    @Test
    void singleReportedRoundQuestionRemainsGrounded() {
        assertStatus("What round did this alumnus report?",
                "In my experience, the interview covered a technical screen.", List.of(),
                GroundedAnswerValidation.SufficiencyStatus.GROUNDED);
    }

    @Test
    void disagreeingNamedProjectReportsAreConflicting() {
        var java = source(71, "Billing service",
                "The billing service was implemented in Java.", "ExampleCo", "Engineer");
        var python = source(72, "Billing service",
                "The billing service was implemented in Python.", "ExampleCo", "Senior Engineer");

        assertStatus("Which language was used in the billing service?",
                "", List.of(java, python),
                GroundedAnswerValidation.SufficiencyStatus.CONFLICTING);
    }

    @Test
    void agreeingNamedProjectReportsAreGrounded() {
        var first = source(73, "Billing service",
                "The billing service was implemented in Java.", "ExampleCo", "Engineer");
        var second = source(74, "Billing service",
                "The billing service was implemented in Java.", "ExampleCo", "Senior Engineer");

        assertStatus("Which language was used in the billing service?",
                "", List.of(first, second),
                GroundedAnswerValidation.SufficiencyStatus.GROUNDED);
    }

    @Test
    void teammateExperienceIsNotAttributedAsAlumnusProjectImplementation() {
        assertStatus("Which language did the alumnus personally implement in Project A?",
                "A teammate reported using Java in Project A.", List.of(),
                GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT);
    }

    private static void assertStatus(String question, String excerpt,
                                     List<KnowledgeRetrievalResponse.Source> supplied,
                                     GroundedAnswerValidation.SufficiencyStatus expected) {
        List<KnowledgeRetrievalResponse.Source> sources = supplied.isEmpty()
                ? List.of(source(99, "Synthetic evidence", excerpt, "ExampleCo", "Engineer"))
                : supplied;
        assertEquals(expected,
                GroundedAnswerValidation.assessEvidence(question, sources).status());
    }

    private static KnowledgeRetrievalResponse.Source source(long id, String title, String excerpt,
                                                             String company, String role) {
        String normalizedExcerpt = excerpt.toLowerCase();
        String category = title.toLowerCase().contains("interview")
                || normalizedExcerpt.contains("interview")
                || normalizedExcerpt.contains("round")
                ? "INTERVIEW_EXPERIENCE"
                : title.toLowerCase().contains("project")
                        ? "PROJECT_EXPERIENCE"
                        : "SYNTHETIC";
        return new KnowledgeRetrievalResponse.Source(id, 1,
                category,
                title, excerpt, 0.9, List.of("synthetic"),
                "synthetic fixture", company, role);
    }
}
