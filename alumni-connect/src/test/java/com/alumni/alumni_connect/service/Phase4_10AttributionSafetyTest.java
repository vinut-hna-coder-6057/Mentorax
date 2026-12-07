package com.alumni.alumni_connect.service;

import com.alumni.alumni_connect.dto.knowledge.KnowledgeRetrievalResponse;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class Phase4_10AttributionSafetyTest {
    @Test
    void firstPersonImplementationIsPersonalAndGrounded() {
        assertStatus("What did the alumnus implement?",
                "I implemented Project A using Java.",
                GroundedAnswerValidation.SufficiencyStatus.GROUNDED);
    }

    @Test
    void myProjectUsesPythonIsProjectFactNotPersonalClaim() {
        assertStatus("Which language was used in the project?",
                "My project uses Python.",
                GroundedAnswerValidation.SufficiencyStatus.GROUNDED);
    }

    @Test
    void sharedParticipationIsGroundedForTeamQuestion() {
        assertStatus("What did the team implement?",
                "We implemented Project A using Java.",
                GroundedAnswerValidation.SufficiencyStatus.GROUNDED);
    }

    @Test
    void sharedParticipationDoesNotGroundIndependentAlumnusClaim() {
        assertStatus("What did the alumnus independently implement?",
                "We implemented Project A using Java.",
                GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT);
    }

    @Test
    void colleagueAttributionDoesNotGroundPersonalClaim() {
        assertStatus("Which language did the alumnus personally implement in Project A?",
                "A colleague implemented Project A using Java.",
                GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT);
    }

    @Test
    void colleagueAttributionPreservesProjectLevelFact() {
        assertStatus("Which language does the source report for Project A?",
                "A colleague implemented Project A using Java.",
                GroundedAnswerValidation.SufficiencyStatus.GROUNDED);
    }

    @Test
    void someoneAttributionDoesNotGroundPersonalClaim() {
        assertStatus("What did the alumnus personally implement?",
                "Someone implemented Project A using Java.",
                GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT);
    }

    @Test
    void passiveProjectFactDoesNotGroundPersonalClaim() {
        assertStatus("Did the alumnus personally use Java?",
                "Project A was implemented using Java.",
                GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT);
    }

    @Test
    void passiveProjectFactCanSupportProjectLevelQuestion() {
        assertStatus("Which language does the source report for Project A?",
                "Project A was implemented using Java.",
                GroundedAnswerValidation.SufficiencyStatus.GROUNDED);
    }

    @Test
    void teammateAttributionDoesNotGroundPersonalClaim() {
        assertStatus("What did the alumnus personally build?",
                "My teammate built the backend.",
                GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT);
    }

    @Test
    void firstPersonBackendBuildIsGrounded() {
        assertStatus("Which language did the alumnus use?",
                "I built the backend using Java.",
                GroundedAnswerValidation.SufficiencyStatus.GROUNDED);
    }

    @Test
    void firstPersonNegativeJavaClaimIsInsufficient() {
        assertStatus("Which language did the alumnus use in Project A?",
                "I did not use Java in Project A.",
                GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT);
    }

    @Test
    void positiveJavaAndNegativePythonKeepTheirPolarity() {
        assertStatus("Which language did the alumnus use in Project A?",
                "I used Java, but not Python, in Project A.",
                GroundedAnswerValidation.SufficiencyStatus.GROUNDED);
    }

    @Test
    void separateNegativeAndPositiveSentencesPreservePositiveClaim() {
        assertStatus("Which language did the alumnus implement in the project?",
                "I did not use Java. I implemented the project in Python.",
                GroundedAnswerValidation.SufficiencyStatus.GROUNDED);
    }

    @Test
    void separateTeamAndPersonalClaimsRemainDistinct() {
        var shared = source(15, "PROJECT_EXPERIENCE", "Project A",
                "We implemented Project A using Java.", "ExampleCo", "Engineer");
        var personal = source(16, "PROJECT_EXPERIENCE", "Project A",
                "I implemented Project A using Java.", "ExampleCo", "Engineer");

        assertEquals(GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                GroundedAnswerValidation.assessEvidence(
                        "What did the alumnus personally implement?",
                        List.of(personal)).status());
        assertEquals(GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                GroundedAnswerValidation.assessEvidence(
                        "What did the team implement?", List.of(shared)).status());
    }

    @Test
    void teammateAndPersonalClausesInOneContributionRemainSeparated() {
        assertStatus("Which language did the alumnus personally implement in the payment service?",
                "My teammate built the billing service using Java; I built the payment service using Python.",
                GroundedAnswerValidation.SufficiencyStatus.GROUNDED);
    }

    @Test
    void unrelatedColleagueAndPersonalClaimsDoNotCrossProjects() {
        assertStatus("Which language did the alumnus personally implement in Project A?",
                "A colleague implemented Project B using Java. I implemented Project A using Python.",
                GroundedAnswerValidation.SufficiencyStatus.GROUNDED);
    }

    @Test
    void colleagueClaimDoesNotCrossToAnotherProject() {
        assertStatus("Which language did the alumnus personally implement in Project A?",
                "A colleague implemented Project B using Java.",
                GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT);
    }

    @Test
    void ambiguousThirdPartyClaimIsNotPersonal() {
        assertStatus("Did the alumnus personally implement Project A?",
                "A third party implemented Project A using Java.",
                GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT);
    }

    @Test
    void projectLevelUnknownAttributionQuestionAbstainsForActorIdentity() {
        assertStatus("Who implemented Project A?",
                "Project A was implemented using Java.",
                GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT);
    }

    private static void assertStatus(String question, String excerpt,
                                     GroundedAnswerValidation.SufficiencyStatus expected) {
        var source = source(1, "PROJECT_EXPERIENCE", "Project",
                excerpt, "ExampleCo", "Engineer");
        assertEquals(expected,
                GroundedAnswerValidation.assessEvidence(question, List.of(source)).status(),
                question + " | " + excerpt);
    }

    private static KnowledgeRetrievalResponse.Source source(long id, String category,
                                                             String title, String excerpt,
                                                             String company, String role) {
        return new KnowledgeRetrievalResponse.Source(id, 1, category, title, excerpt, 0.9,
                List.of("synthetic"), "synthetic fixture", company, role);
    }
}
