package com.alumni.alumni_connect.service;

import com.alumni.alumni_connect.dto.knowledge.KnowledgeRetrievalResponse;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class Phase4_11TypedAttributionValidationTest {
    @Test
    void firstPersonEvidenceSupportsPersonalQuestion() {
        assertEvidence("Which language did you use in Project A?",
                "I implemented Project A using Java.",
                GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                "The first-person actor and project match the personal question.");
    }

    @Test
    void passiveEvidenceDoesNotSupportPersonalQuestion() {
        assertEvidence("Which language did you use in Project A?",
                "Project A was implemented using Java.",
                GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT,
                "Passive evidence does not establish personal ownership.");
    }

    @Test
    void teammateEvidenceDoesNotSupportPersonalQuestion() {
        assertEvidence("Which language did you use in Project A?",
                "My teammate implemented Project A using Java.",
                GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT,
                "The teammate, not the alumnus, is the actor.");
    }

    @Test
    void sharedEvidenceDoesNotSupportIndependentPersonalQuestion() {
        assertEvidence("Which language did you personally use in Project A?",
                "We implemented Project A using Java.",
                GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT,
                "Shared participation does not prove individual ownership.");
    }

    @Test
    void anonymousEvidenceDoesNotSupportPersonalQuestion() {
        assertEvidence("Which language did you personally use in Project A?",
                "Someone implemented Project A using Java.",
                GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT,
                "An unidentified actor cannot be assigned to the alumnus.");
    }

    @Test
    void passiveEvidenceSupportsQualifiedProjectFact() {
        assertAnswer("Which language was used in Project A?",
                "Project A was implemented using Java.",
                "Project A was implemented using Java.",
                GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                "The answer retains the passive, actor-unknown form.");
    }

    @Test
    void teammateEvidenceSupportsProjectFactWhenQualificationIsPreserved() {
        assertAnswer("Which language was used in Project A?",
                "My teammate implemented Project A using Java.",
                "My teammate implemented Project A using Java.",
                GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                "The answer retains the explicit teammate attribution.");
    }

    @Test
    void teammateQualificationCannotBeDroppedFromProjectFact() {
        assertAnswer("Which language was used in Project A?",
                "My teammate implemented Project A using Java.",
                "Project A using Java",
                GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT,
                "The cited substring omits material third-party attribution.");
    }

    @Test
    void colleagueEvidenceSupportsProjectFactWhenQualificationIsPreserved() {
        assertAnswer("Which language was used in Project A?",
                "A colleague implemented Project A using Java.",
                "A colleague implemented Project A using Java.",
                GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                "The answer preserves the colleague as the actor.");
    }

    @Test
    void sharedProjectFactMustRetainSharedAttribution() {
        assertAnswer("Which language was used in Project A?",
                "We implemented Project A using Java.",
                "We implemented Project A using Java.",
                GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                "The answer retains the shared actor.");

        assertAnswer("Which language was used in Project A?",
                "We implemented Project A using Java.",
                "Project A using Java",
                GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT,
                "The answer must not silently turn shared evidence into unattributed work.");
    }

    @Test
    void firstPersonProjectFactMustRetainPersonalAttribution() {
        assertAnswer("Which language was used in Project A?",
                "I implemented Project A using Java.",
                "I implemented Project A using Java.",
                GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                "The answer retains the personal actor.");

        assertAnswer("Which language was used in Project A?",
                "I implemented Project A using Java.",
                "Java",
                GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT,
                "The answer drops material personal attribution.");
    }

    @Test
    void anonymousEvidenceSupportsProjectFactOnlyWhenAnonymityIsPreserved() {
        assertAnswer("Which language was used in Project A?",
                "Someone implemented Project A using Java.",
                "Someone implemented Project A using Java.",
                GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                "The answer preserves the anonymous actor.");

        assertAnswer("Which language was used in Project A?",
                "Someone implemented Project A using Java.",
                "Project A using Java",
                GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT,
                "The answer omits that the source explicitly leaves the actor unidentified.");
    }

    @Test
    void anonymousEvidenceCannotBeChangedToAClaimedTeammate() {
        assertAnswer("Which language was used in Project A?",
                "Someone implemented Project A using Java.",
                "A teammate implemented Project A using Java.",
                GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT,
                "The source does not identify the anonymous actor as a teammate.");
    }

    @Test
    void teamQuestionRequiresExplicitSharedEvidence() {
        assertEvidence("Which language did your team use in Project A?",
                "We implemented Project A using Java.",
                GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                "First-person plural evidence establishes shared participation.");
        assertEvidence("Which language did your team use in Project A?",
                "Project A was implemented using Java.",
                GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT,
                "Passive project evidence does not establish team participation.");
        assertEvidence("Which language did your team use in Project A?",
                "A colleague implemented Project A using Java.",
                GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT,
                "A colleague's work does not establish shared participation.");
    }

    @Test
    void sharedAnswerCannotBeChangedToPersonalAttribution() {
        assertAnswer("Which language did your team use in Project A?",
                "We implemented Project A using Java; I implemented Project A using Java.",
                "I implemented Project A using Java",
                GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT,
                "A personal clause does not answer the shared-participation question.");
    }

    @Test
    void personalEvidenceCannotBeChangedToAnonymousAttribution() {
        assertAnswer("Which language was used in Project A?",
                "I implemented Project A using Java.",
                "Project A using Java",
                GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT,
                "The answer changes explicit personal attribution to unknown attribution.");
    }

    @Test
    void personalQuestionRecognizesSecondPersonWording() {
        assertEvidence("Which language did you use?",
                "I used Java.",
                GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                "Second-person wording asks for the alumnus's personal use.");
    }

    @Test
    void ambiguousStandaloneLanguageQuestionAbstains() {
        assertEvidence("What language was used?",
                "Project A was implemented using Java.",
                GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT,
                "No project referent or personal actor is established by the question.");
    }

    @Test
    void projectPossessiveDoesNotEstablishPersonalUse() {
        assertEvidence("Which language did you personally use?",
                "My project uses Python.",
                GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT,
                "The project is the grammatical subject; 'my' alone is not personal use.");
        assertAnswer("Which language was used in the project?",
                "My project uses Python.",
                "My project uses Python.",
                GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                "The evidence supports a project fact while leaving the actor unspecified.");
    }

    @Test
    void negativeLanguageEvidenceDoesNotBecomePositiveImplementationEvidence() {
        assertEvidence("Which language did you use in Project A?",
                "I did not use Java in Project A.",
                GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT,
                "A negative Java statement does not support a positive language answer.");
    }

    @Test
    void positiveLanguageRemainsSupportedWhenAnotherLanguageIsNegated() {
        assertAnswer("Which language did you use in Project A?",
                "I did not use Python in Project A. I used Java in Project A.",
                "I did not use Python in Project A. I used Java in Project A.",
                GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                "The positive Java claim remains separate from the negative Python claim.");
    }

    @Test
    void attributionDoesNotLeakAcrossIndependentClauses() {
        String evidence = "My teammate built the billing service using Java; "
                + "I built the payment service using Python.";
        assertEvidence("Which language did you personally use in the payment service?",
                evidence,
                GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                "The first clause's teammate attribution does not contaminate the personal second clause.");
        assertEvidence("Which language did you personally use in the billing service?",
                evidence,
                GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT,
                "The teammate attribution remains attached to the billing-service clause.");
    }

    private static void assertEvidence(String question, String evidence,
            GroundedAnswerValidation.SufficiencyStatus expected, String reason) {
        var source = source(evidence);
        var result = GroundedAnswerValidation.assessEvidence(question, List.of(source));
        assertEquals(expected, result.status(), reason + " Actual reason: " + result.reason()
                + " Question: " + question + " Evidence: " + evidence);
    }

    private static void assertAnswer(String question, String evidence, String answer,
            GroundedAnswerValidation.SufficiencyStatus expected, String reason) {
        var source = source(evidence);
        var result = GroundedAnswerValidation.validateAnswer(
                question, answer + " [1:1]", List.of(source));
        assertEquals(expected, result.status(),
                reason + " Question: " + question + " Evidence: " + evidence + " Answer: " + answer);
    }

    private static KnowledgeRetrievalResponse.Source source(String excerpt) {
        return new KnowledgeRetrievalResponse.Source(1, 1, "PROJECT_EXPERIENCE", "Project A",
                excerpt, 0.9, List.of("narrative"), "synthetic fixture", "ExampleCo", "Engineer");
    }
}
