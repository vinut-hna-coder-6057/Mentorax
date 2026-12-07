package com.alumni.alumni_connect.service;

import com.alumni.alumni_connect.dto.knowledge.KnowledgeRetrievalResponse;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

class GroundedAnswerValidationTest {
    private static final KnowledgeRetrievalResponse.Source PREPARATION = source(
            1, 1, "PREPARATION_STRATEGY", "Interview preparation",
            "For technical interviews, review concurrency, database indexing, and failure handling.",
            "ExampleCo", "Software Engineer");

    @Test
    void exactOfferDateIsInsufficientWithoutAnOfferDate() {
        var result = GroundedAnswerValidation.assessEvidence(
                "What date did the alumnus receive the offer?", List.of(PREPARATION));

        assertEquals(GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT, result.status());
    }

    @Test
    void interviewModeQueryDetectsConflictsAndGroundsAnExplicitMode() {
        var remote = source(141, 1, "INTERVIEW_EXPERIENCE", "Northwind backend interview",
                "The Northwind backend interview was remote.", "Northwind", "Backend Engineer");
        var onsite = source(142, 1, "INTERVIEW_EXPERIENCE", "Northwind backend interview",
                "The Northwind backend interview was onsite.", "Northwind", "Backend Engineer");

        assertEquals(GroundedAnswerValidation.SufficiencyStatus.CONFLICTING,
                GroundedAnswerValidation.assessEvidence(
                        "Northwind backend interview remote onsite", List.of(remote, onsite)).status());
        assertEquals(GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                GroundedAnswerValidation.validateAnswer(
                        "Was the Northwind backend interview remote?",
                        remote.excerpt() + " [141:1]", List.of(remote)).status());
    }

    @Test
    void passiveLanguageEvidenceDoesNotSupportPersonalQuestion() {
        var source = source(2, 1, "PROJECT_EXPERIENCE", "Backend project",
                "The project backend was implemented in Java.", "ExampleCo", "Software Engineer");

        var result = GroundedAnswerValidation.validateAnswer(
                "Which programming language did the alumnus use?",
                source.excerpt() + " [2:1]", List.of(source));

        assertEquals(GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT, result.status());
    }

    @Test
    void ambiguousLanguageQuestionDoesNotDefaultToProjectFact() {
        var source = source(3, 1, "PROJECT_EXPERIENCE", "Backend project",
                "The project backend was implemented in Java.", "ExampleCo", "Software Engineer");

        var result = GroundedAnswerValidation.validateAnswer(
                "What language was used for development?",
                source.excerpt() + " [3:1]", List.of(source));

        assertEquals(GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT, result.status());
    }

    @Test
    void keywordProjectFragmentIsNotTreatedAsAProjectSummaryQuestion() {
        var source = source(144, 1, "PROJECT_EXPERIENCE", "First draft",
                "Built a bounded example project. Relevant structured details: TECHNOLOGY: Java.",
                "ExampleCo", "Software Engineer");

        assertAll(
                () -> assertEquals(GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT,
                        GroundedAnswerValidation.assessEvidence(
                                "bounded example project Java", List.of(source)).status()),
                () -> assertEquals(GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                        GroundedAnswerValidation.assessEvidence("What project?", List.of(source)).status()));
    }

    @Test
    void explicitPreparationAdviceSupportsInterviewPreparationQuestion() {
        var result = GroundedAnswerValidation.validateAnswer(
                "What should I prepare for a technical interview?",
                PREPARATION.excerpt() + " [1:1]", List.of(PREPARATION));

        assertEquals(GroundedAnswerValidation.SufficiencyStatus.GROUNDED, result.status());
    }

    @Test
    void commonPreparationSearchPhrasingsAreGroundedByRelevantAdvice() {
        var source = source(143, 1, "INTERVIEW_PREPARATION", "Intern interview guide",
                "Practice interviews and technical topics.", "Microsoft", "Software Engineer Intern");

        assertAll(
                () -> assertEquals(GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                        GroundedAnswerValidation.assessEvidence(
                                "Microsoft software engineering intern preparation roadmap?", List.of(source)).status()),
                () -> assertEquals(GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                        GroundedAnswerValidation.assessEvidence(
                                "What should I study for Microsoft internship interviews?", List.of(source)).status()),
                () -> assertEquals(GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                        GroundedAnswerValidation.assessEvidence(
                                "Microsoft SWE intern interview prep", List.of(source)).status()));
    }

    @Test
    void generalAdviceCanUseMultipleExplicitAlumniRecommendations() {
        var second = source(9, 1, "CAREER_JOURNEY", "Feedback",
                "The alumnus recommends asking for feedback after each practice interview.",
                "ExampleCo", "Software Engineer");
        var result = GroundedAnswerValidation.validateAnswer(
                "Can you share general advice based on alumni experiences?",
                PREPARATION.excerpt() + " [1:1]\n" + second.excerpt() + " [9:1]",
                List.of(PREPARATION, second));

        assertEquals(GroundedAnswerValidation.SufficiencyStatus.GROUNDED, result.status());
    }

    @Test
    void compoundDateAndInterviewerQuestionIsPartialWhenOnlyDateIsPresent() {
        var source = source(4, 1, "INTERVIEW_EXPERIENCE", "Interview",
                "The technical interview took place on 2025-04-12 and covered Java.", "ExampleCo", "Engineer");

        var result = GroundedAnswerValidation.assessEvidence(
                "What was the interview date and interviewer name?", List.of(source));

        assertEquals(GroundedAnswerValidation.SufficiencyStatus.PARTIALLY_SUPPORTED, result.status());
    }

    @Test
    void interviewerNameMustBeExplicitRatherThanGenericRole() {
        var named = source(10, 1, "INTERVIEW_EXPERIENCE", "Interview",
                "The interview was conducted by Alice Smith.", "ExampleCo", "Engineer");
        var unnamed = source(11, 1, "INTERVIEW_EXPERIENCE", "Interview",
                "The interview was conducted by the recruiting panel.", "ExampleCo", "Engineer");

        var grounded = GroundedAnswerValidation.validateAnswer(
                "Who interviewed the alumnus?", named.excerpt() + " [10:1]", List.of(named));
        var insufficient = GroundedAnswerValidation.assessEvidence(
                "Who interviewed the alumnus?", List.of(unnamed));

        assertEquals(GroundedAnswerValidation.SufficiencyStatus.GROUNDED, grounded.status());
        assertEquals(GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT, insufficient.status());
    }

    @Test
    void contradictoryLanguagesForTheSameProjectAreConflicting() {
        var java = source(5, 1, "PROJECT_EXPERIENCE", "Reservation service",
                "The reservation service was implemented in Java.", "ExampleCo", "Software Engineer");
        var python = source(6, 1, "PROJECT_EXPERIENCE", "Reservation service",
                "The reservation service was implemented in Python.", "ExampleCo", "Software Engineer");

        var result = GroundedAnswerValidation.assessEvidence(
                "Which programming language was used for the reservation service?",
                List.of(java, python));

        assertEquals(GroundedAnswerValidation.SufficiencyStatus.CONFLICTING, result.status());
    }

    @Test
    void irrelevantResumeAdviceDoesNotEstablishOfferOutcome() {
        var result = GroundedAnswerValidation.assessEvidence(
                "Did the alumnus receive an offer?",
                List.of(source(7, 1, "CAREER_JOURNEY", "Resume advice",
                        "The alumnus recommends tailoring a resume to each role.", "ExampleCo", "Engineer")));

        assertEquals(GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT, result.status());
    }

    @Test
    void emptyEvidenceIsClassifiedSeparately() {
        var result = GroundedAnswerValidation.assessEvidence(
                "Which programming language did the alumnus use?", List.of());

        assertEquals(GroundedAnswerValidation.SufficiencyStatus.NO_EVIDENCE, result.status());
    }

    @Test
    void exactCitationCannotMakeIrrelevantEvidenceSufficient() {
        var result = GroundedAnswerValidation.validateAnswer(
                "What date did the alumnus receive the offer?",
                PREPARATION.excerpt() + " [1:1]", List.of(PREPARATION));

        assertEquals(GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT, result.status());
    }

    @Test
    void validEvidenceWithMissingOrInvalidCitationDoesNotProduceGroundedStatus() {
        var source = source(8, 1, "PROJECT_EXPERIENCE", "Backend project",
                "The project backend was implemented in Java.", "ExampleCo", "Software Engineer");

        var missing = GroundedAnswerValidation.validateAnswer(
                "Which programming language did the alumnus use?", source.excerpt(), List.of(source));
        var invalid = GroundedAnswerValidation.validateAnswer(
                "Which programming language did the alumnus use?", source.excerpt() + " [99:1]", List.of(source));

        assertEquals(GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT, missing.status());
        assertEquals(GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT, invalid.status());
    }

    @Test
    void refusalIsNotAcceptedAsAnAnswerClaim() {
        var result = GroundedAnswerValidation.validateAnswer(
                "What should I prepare for a technical interview?",
                "I do not have enough evidence to answer. [1:1]", List.of(PREPARATION));

        assertEquals(GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT, result.status());
    }

    @Test
    void offerAndInterviewDatesAreAssociatedWithExplicitEventLabelsOnly() {
        var interview = source(12, 1, "INTERVIEW_EXPERIENCE", "Interview",
                "Preparation: 2025-01-10. Interview date: 2025-02-14.", "ExampleCo", "Engineer");
        var offer = source(13, 1, "OFFER_OUTCOME", "Offer",
                "The alumnus received the offer on 2025-03-20.", "ExampleCo", "Engineer");
        var report = source(14, 1, "INTERVIEW_EXPERIENCE", "Interview",
                "The report was dated 2025-04-04. The team discussed a possible offer but recorded no outcome.",
                "ExampleCo", "Engineer");

        assertEquals(GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                GroundedAnswerValidation.assessEvidence("What was the interview date?", List.of(interview)).status());
        assertEquals(GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT,
                GroundedAnswerValidation.assessEvidence("What date did the alumnus receive the offer?",
                        List.of(source(15, 1, "INTERVIEW_EXPERIENCE", "Interview",
                                "Preparation: 2025-01-10.", "ExampleCo", "Engineer"))).status());
        assertEquals(GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                GroundedAnswerValidation.assessEvidence("What date did the alumnus receive the offer?",
                        List.of(offer)).status());
        assertEquals(GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT,
                GroundedAnswerValidation.assessEvidence("What date did the alumnus receive the offer?",
                        List.of(report)).status());
    }

    @Test
    void explicitPositiveAndNegativeOfferOutcomesPreservePolarity() {
        var positive = source(16, 1, "OFFER_OUTCOME", "Offer",
                "The company extended an offer.", "ExampleCo", "Engineer");
        var negative = source(17, 1, "OFFER_OUTCOME", "Offer",
                "The company did not extend an offer.", "ExampleCo", "Engineer");
        var declined = source(18, 1, "OFFER_OUTCOME", "Offer",
                "The offer was declined.", "ExampleCo", "Engineer");
        var hope = source(19, 1, "OFFER_OUTCOME", "Offer",
                "The alumnus hoped to receive an offer.", "ExampleCo", "Engineer");

        assertEquals(GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                GroundedAnswerValidation.assessEvidence("Did the alumnus receive an offer?",
                        List.of(positive)).status());
        assertEquals(GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                GroundedAnswerValidation.assessEvidence("Did the alumnus receive an offer?",
                        List.of(negative)).status());
        assertEquals(GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                GroundedAnswerValidation.assessEvidence("Did the alumnus receive an offer?",
                        List.of(declined)).status());
        assertEquals(GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT,
                GroundedAnswerValidation.assessEvidence("Did the alumnus receive an offer?",
                        List.of(hope)).status());
    }

    @Test
    void interviewerNamesMustBeSingleExplicitAndNotTeammates() {
        var named = source(20, 1, "INTERVIEW_EXPERIENCE", "Interview",
                "Interviewed by Alice Smith.", "ExampleCo", "Engineer");
        var ambiguous = source(21, 1, "INTERVIEW_EXPERIENCE", "Interview",
                "Interviewer: Rahul Sharma or Rahul Sinha.", "ExampleCo", "Engineer");
        var teammate = source(22, 1, "INTERVIEW_EXPERIENCE", "Interview",
                "Rahul Sharma was a teammate during the interview.", "ExampleCo", "Engineer");

        assertEquals(GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                GroundedAnswerValidation.assessEvidence("Who interviewed the alumnus?", List.of(named)).status());
        assertEquals(GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT,
                GroundedAnswerValidation.assessEvidence("Who interviewed the alumnus?", List.of(ambiguous)).status());
        assertEquals(GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT,
                GroundedAnswerValidation.assessEvidence("Who interviewed the alumnus?", List.of(teammate)).status());
    }

    @Test
    void preparationAdviceRejectsProjectRecommendationsAndOtherCompanies() {
        var relevant = source(23, 1, "INTERVIEW_PREPARATION", "Preparation",
                "The alumnus recommends reviewing concurrency before the interview.", "ExampleCo", "Engineer");
        var project = source(24, 1, "INTERVIEW_PREPARATION", "Preparation",
                "The interviewer recommends Java for a project, not interview preparation.", "ExampleCo", "Engineer");
        var differentCompany = source(25, 1, "INTERVIEW_PREPARATION", "Preparation",
                "The alumnus recommends reviewing system design before an interview.", "ExampleCo", "Engineer");
        var experience = source(26, 1, "INTERVIEW_EXPERIENCE", "Experience",
                "The interview covered arrays and concurrency in one round.", "ExampleCo", "Engineer");

        assertEquals(GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                GroundedAnswerValidation.assessEvidence("What should I prepare for a technical interview?",
                        List.of(relevant)).status());
        assertEquals(GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT,
                GroundedAnswerValidation.assessEvidence("What should I prepare for a Microsoft interview?",
                        List.of(project)).status());
        assertEquals(GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT,
                GroundedAnswerValidation.assessEvidence("What should I prepare for a Microsoft interview?",
                        List.of(differentCompany)).status());
        assertEquals(GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT,
                GroundedAnswerValidation.assessEvidence("What does the alumnus recommend for a technical interview?",
                        List.of(experience)).status());
    }

    @Test
    void projectLanguageFactsAreScopedToTheNamedProject() {
        var source = source(27, 1, "PROJECT_PORTFOLIO", "Project portfolio",
                "Project A was implemented in Java. Project B was implemented in Python.",
                "ExampleCo", "Engineer");

        assertEquals(GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                GroundedAnswerValidation.validateAnswer(
                        "Which language was implemented in Project A?",
                        "Project A was implemented in Java. [27:1]", List.of(source)).status());
    }

    @Test
    void namedPersonTechnologyQuestionRequiresPersonSpecificEvidence() {
        var personA = source(27_1, 1, "PROJECT_EXPERIENCE", "Project Alpha",
                "Person A used Java in Project Alpha.", "ExampleCo", "Engineer");
        var projectOnly = source(27_2, 1, "PROJECT_EXPERIENCE", "Project Alpha",
                "Project Alpha used Java.", "ExampleCo", "Engineer");
        var personB = source(27_3, 1, "PROJECT_EXPERIENCE", "Project Alpha",
                "Person B used Java in Project Alpha.", "ExampleCo", "Engineer");
        var ambiguousJoint = source(27_4, 1, "PROJECT_EXPERIENCE", "Project Alpha",
                "Person A and Person B used Java in Project Alpha.", "ExampleCo", "Engineer");

        assertAll(
                () -> assertEquals(GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                        GroundedAnswerValidation.assessEvidence(
                                "What technologies did Person A use in Project Alpha?",
                                List.of(personA)).status()),
                () -> assertEquals(GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT,
                        GroundedAnswerValidation.assessEvidence(
                                "What technologies did Person A use in Project Alpha?",
                                List.of(projectOnly)).status()),
                () -> assertEquals(GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT,
                        GroundedAnswerValidation.assessEvidence(
                                "What technologies did Person A use in Project Alpha?",
                                List.of(personB)).status()),
                () -> assertEquals(GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT,
                        GroundedAnswerValidation.assessEvidence(
                                "What technologies did Person A use in Project Alpha?",
                                List.of(ambiguousJoint)).status()));
    }

    @Test
    void interviewExampleAndConsideredButUnusedTechnologyAreNotImplementationEvidence() {
        var interviewExample = source(28, 1, "PROJECT_EXPERIENCE", "Project A",
                "Java is used in interview examples, not in Project A.", "ExampleCo", "Engineer");
        var considered = source(29, 1, "PROJECT_EXPERIENCE", "Project A",
                "Java was considered but never used in Project A.", "ExampleCo", "Engineer");

        assertEquals(GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT,
                GroundedAnswerValidation.assessEvidence(
                        "Which language was implemented in Project A?", List.of(interviewExample)).status());
        assertEquals(GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT,
                GroundedAnswerValidation.assessEvidence(
                        "Which language was implemented in Project A?", List.of(considered)).status());
    }

    @Test
    void ambiguousProjectReferencesAbstain() {
        var source = source(30, 1, "PROJECT_PORTFOLIO", "Project work",
                "The service used Java and Python, but the project names were unclear.", "ExampleCo", "Engineer");

        assertEquals(GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT,
                GroundedAnswerValidation.assessEvidence(
                        "Which language was implemented in Project A?", List.of(source)).status());
    }

    @Test
    void sameProjectWithDifferentRoleMetadataRemainsConflicting() {
        var engineer = source(31, 1, "PROJECT_EXPERIENCE", "Billing service",
                "The billing service was implemented in Java.", "ExampleCo", "Software Engineer");
        var senior = source(32, 1, "PROJECT_EXPERIENCE", "Billing service",
                "The billing service was implemented in Python.", "ExampleCo", "Senior Software Engineer");

        assertEquals(GroundedAnswerValidation.SufficiencyStatus.CONFLICTING,
                GroundedAnswerValidation.assessEvidence(
                        "Which language was used in the billing service?",
                        List.of(engineer, senior)).status());
    }

    @Test
    void oneSourceListingMultipleTechnologiesIsNotAConflict() {
        var source = source(31_1, 1, "PROJECT_EXPERIENCE", "Synthetic Project Beta",
                "Person B used Python and Rust in Synthetic Project Beta.",
                "SyntheticCo", "Backend Engineer");

        assertEquals(GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                GroundedAnswerValidation.assessEvidence(
                        "What technologies did Person B use in Synthetic Project Beta?",
                        List.of(source)).status());
    }

    @Test
    void namedPersonTechnologySourcesWithDifferentLanguagesConflict() {
        var python = source(31_2, 1, "PROJECT_EXPERIENCE", "Synthetic Project Alpha",
                "Person A used Python in Synthetic Project Alpha.",
                "SyntheticCo", "Backend Engineer");
        var java = source(31_3, 1, "PROJECT_EXPERIENCE", "Synthetic Project Alpha",
                "Person A used Java in Synthetic Project Alpha.",
                "SyntheticCo", "Backend Engineer");

        assertEquals(GroundedAnswerValidation.SufficiencyStatus.CONFLICTING,
                GroundedAnswerValidation.assessEvidence(
                        "What technologies did Person A use in Synthetic Project Alpha?",
                        List.of(python, java)).status());
    }

    @Test
    void differentlyTitledSourcesStillConflictForTheNamedProject() {
        var python = source(31_4, 1, "PROJECT_EXPERIENCE", "Synthetic Alpha Python report",
                "Person A used Python in Synthetic Project Alpha.",
                "SyntheticCo", "Backend Engineer");
        var java = source(31_5, 1, "PROJECT_EXPERIENCE", "Synthetic Alpha Java report",
                "Person A used Java in Synthetic Project Alpha.",
                "SyntheticCo", "Backend Engineer");

        assertEquals(GroundedAnswerValidation.SufficiencyStatus.CONFLICTING,
                GroundedAnswerValidation.assessEvidence(
                        "What technologies did Person A use in Synthetic Project Alpha?",
                        List.of(python, java)).status());
    }

    @Test
    void distinctProjectTitlesAndSimilarTitlesAreNotAutomaticallyTheSameConflict() {
        var projectA = source(33, 1, "PROJECT_EXPERIENCE", "Project A",
                "Project A was implemented in Java.", "ExampleCo", "Engineer");
        var projectB = source(34, 1, "PROJECT_EXPERIENCE", "Project B",
                "Project B was implemented in Python.", "ExampleCo", "Engineer");
        var similarA = source(35, 1, "PROJECT_EXPERIENCE", "Search service v1",
                "Search service v1 was implemented in Java.", "ExampleCo", "Engineer");
        var similarB = source(36, 1, "PROJECT_EXPERIENCE", "Search service v2",
                "Search service v2 was implemented in Python.", "ExampleCo", "Engineer");

        assertEquals(GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                GroundedAnswerValidation.assessEvidence(
                        "Which language was used in Project A?", List.of(projectA, projectB)).status());
        assertEquals(GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                GroundedAnswerValidation.assessEvidence(
                        "Which language was used in the Search service v1?",
                        List.of(similarA, similarB)).status());
    }

    @Test
    void sameProjectAgreementIsNotConflicting() {
        var first = source(37, 1, "PROJECT_EXPERIENCE", "Project A",
                "Project A was implemented in Java and used PostgreSQL.", "ExampleCo", "Engineer");
        var second = source(38, 1, "PROJECT_EXPERIENCE", "Project A",
                "Project A was implemented in Java and deployed on Linux.", "ExampleCo", "Senior Engineer");

        assertEquals(GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                GroundedAnswerValidation.assessEvidence(
                        "Which language was used in Project A?", List.of(first, second)).status());
    }

    @Test
    void completeCompanyInterviewProcessRejectsPartialPersonalExperience() {
        var partial = source(39, 1, "INTERVIEW_EXPERIENCE", "Interview",
                "The interview covered a technical screen and a behavioral round.",
                "ExampleCo", "Engineer");
        var anotherPartial = source(40, 1, "INTERVIEW_EXPERIENCE", "Interview",
                "The interview covered a coding round and a system design round.",
                "ExampleCo", "Engineer");

        assertEquals(GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT,
                GroundedAnswerValidation.assessEvidence(
                        "What was ExampleCo's complete interview process?",
                        List.of(partial)).status());
        assertEquals(GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT,
                GroundedAnswerValidation.assessEvidence(
                        "What was ExampleCo's complete interview process?",
                        List.of(partial, anotherPartial)).status());
    }

    @Test
    void qualifiedPersonalExperienceAndIndividualRoundRemainUsable() {
        var personal = source(41, 1, "INTERVIEW_EXPERIENCE", "Interview",
                "In my experience, the interview covered a technical screen.",
                "ExampleCo", "Engineer");

        assertEquals(GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                GroundedAnswerValidation.assessEvidence(
                        "What technical screen did the alumnus experience?", List.of(personal)).status());
        assertEquals(GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                GroundedAnswerValidation.assessEvidence(
                        "What round did this alumnus report?", List.of(personal)).status());
    }

    @Test
    void negatedTechnologyVariantsDoNotBecomePositiveImplementationEvidence() {
        for (String excerpt : List.of(
                "I did not use Java in the project.",
                "Java was considered but rejected.",
                "Java was never used.",
                "Java was not used for implementation.")) {
            var source = source(42, 1, "PROJECT_EXPERIENCE", "Project",
                    excerpt, "ExampleCo", "Engineer");
            assertEquals(GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT,
                    GroundedAnswerValidation.assessEvidence(
                            "Which language was implemented in the project?", List.of(source)).status(),
                    excerpt);
        }
    }

    @Test
    void negatedJavaDoesNotSuppressPositivePythonInAnotherSentence() {
        var source = source(43, 1, "PROJECT_EXPERIENCE", "Project",
                "I did not use Java. I implemented the project in Python.",
                "ExampleCo", "Engineer");

        assertEquals(GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                GroundedAnswerValidation.assessEvidence(
                        "Which language was implemented in the project?",
                        List.of(source)).status());
    }

    @Test
    void interviewerConjunctionAndAlternativeAreDistinguished() {
        var conjunction = source(44, 1, "INTERVIEW_EXPERIENCE", "Interview",
                "Rahul and Arjun interviewed me.", "ExampleCo", "Engineer");
        var alternative = source(45, 1, "INTERVIEW_EXPERIENCE", "Interview",
                "Rahul or Arjun interviewed me.", "ExampleCo", "Engineer");
        var namedAlternative = source(46, 1, "INTERVIEW_EXPERIENCE", "Interview",
                "Rahul Sharma or Rahul Sinha interviewed me.", "ExampleCo", "Engineer");
        var teammateSeparated = source(47, 1, "INTERVIEW_EXPERIENCE", "Interview",
                "Rahul interviewed me, and Arjun was my teammate.", "ExampleCo", "Engineer");

        assertEquals(GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                GroundedAnswerValidation.assessEvidence("Who interviewed the alumnus?", List.of(conjunction)).status());
        assertEquals(GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT,
                GroundedAnswerValidation.assessEvidence("Who interviewed the alumnus?", List.of(alternative)).status());
        assertEquals(GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT,
                GroundedAnswerValidation.assessEvidence("Who interviewed the alumnus?", List.of(namedAlternative)).status());
        assertEquals(GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                GroundedAnswerValidation.assessEvidence("Who interviewed the alumnus?", List.of(teammateSeparated)).status());
    }

    @Test
    void interviewerNamedBeforeRoleIsGroundedWithoutPromotingATeammate() {
        var source = source(52, 1, "INTERVIEW_EXPERIENCE", "Interview",
                "Rahul was the interviewer. Arjun was a teammate.", "ExampleCo", "Engineer");

        assertEquals(GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                GroundedAnswerValidation.validateAnswer("Who interviewed the alumnus?",
                        "Rahul was the interviewer. [52:1]", List.of(source)).status());
        assertEquals(GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT,
                GroundedAnswerValidation.validateAnswer("Who interviewed the alumnus?",
                        "Arjun was a teammate. [52:1]", List.of(source)).status());
    }

    @Test
    void allInterviewersRequiresExplicitCompletenessAndAnswerMustRetainIt() {
        var partial = source(53, 1, "INTERVIEW_EXPERIENCE", "Interview",
                "Rahul and Arjun interviewed me.", "ExampleCo", "Engineer");
        var complete = source(54, 1, "INTERVIEW_EXPERIENCE", "Interview",
                "Only Rahul and Arjun interviewed me.", "ExampleCo", "Engineer");

        assertEquals(GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT,
                GroundedAnswerValidation.assessEvidence(
                        "Who were all the interviewers?", List.of(partial)).status());
        assertEquals(GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                GroundedAnswerValidation.assessEvidence(
                        "Who were all the interviewers?", List.of(complete)).status());
        assertEquals(GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT,
                GroundedAnswerValidation.validateAnswer("Who were all the interviewers?",
                        "Rahul and Arjun interviewed me. [54:1]", List.of(complete)).status());
        assertEquals(GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                GroundedAnswerValidation.validateAnswer("Who were all the interviewers?",
                        complete.excerpt() + " [54:1]", List.of(complete)).status());
        assertEquals(GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                GroundedAnswerValidation.validateAnswer("Who interviewed me?",
                        "Rahul and Arjun interviewed me. [53:1]", List.of(partial)).status());
    }

    @Test
    void interviewRoundEvidenceStaysBoundToItsRoleAndRelation() {
        var engineer = source(55, 1, "INTERVIEW_EXPERIENCE", "Engineer interview",
                "The engineer interview included a coding round.", "ExampleCo", "Engineer");
        var otherRole = source(56, 1, "INTERVIEW_EXPERIENCE", "Product manager interview",
                "The product manager interview included a coding round.", "ExampleCo", "Product Manager");
        var splitRelation = source(57, 1, "INTERVIEW_EXPERIENCE", "Engineer interview",
                "The engineer interview took place in June. A coding round was included.",
                "ExampleCo", "Engineer");

        assertEquals(GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                GroundedAnswerValidation.validateAnswer(
                        "What did the alumnus report for the engineer interview?",
                        engineer.excerpt() + " [55:1]", List.of(engineer)).status());
        assertEquals(GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT,
                GroundedAnswerValidation.assessEvidence(
                        "What did the alumnus report for the engineer interview?",
                        List.of(otherRole)).status());
        assertEquals(GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT,
                GroundedAnswerValidation.assessEvidence(
                        "What did the alumnus report for the engineer interview?",
                        List.of(splitRelation)).status());
    }

    @Test
    void personalInterviewExperienceRequiresAndPreservesPersonalAttribution() {
        var personal = source(58, 1, "INTERVIEW_EXPERIENCE", "Interview",
                "In my experience, the interview included a technical screen.",
                "ExampleCo", "Engineer");
        var unattributed = source(59, 1, "INTERVIEW_EXPERIENCE", "Interview",
                "The interview included a technical screen.", "ExampleCo", "Engineer");

        assertEquals(GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                GroundedAnswerValidation.validateAnswer(
                        "What did the alumnus experience in the interview?",
                        personal.excerpt() + " [58:1]", List.of(personal)).status());
        assertEquals(GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT,
                GroundedAnswerValidation.validateAnswer(
                        "What did the alumnus experience in the interview?",
                        "The interview included a technical screen. [58:1]", List.of(personal)).status());
        assertEquals(GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT,
                GroundedAnswerValidation.assessEvidence(
                        "What did the alumnus experience in the interview?",
                        List.of(unattributed)).status());
    }

    @Test
    void teammateAndPersonalAttributionRemainSeparated() {
        var teammate = source(48, 1, "PROJECT_EXPERIENCE", "Billing service",
                "My teammate built the billing service using Java.", "ExampleCo", "Engineer");
        var personal = source(49, 1, "PROJECT_EXPERIENCE", "Payment service",
                "I built the payment service using Java.", "ExampleCo", "Engineer");
        var split = source(50, 1, "PROJECT_PORTFOLIO", "Projects",
                "My teammate built the billing service using Java; I built the payment service using Python.",
                "ExampleCo", "Engineer");
        var shared = source(51, 1, "PROJECT_EXPERIENCE", "Shared service",
                "We built the service using Java.", "ExampleCo", "Engineer");

        assertEquals(GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                GroundedAnswerValidation.assessEvidence(
                        "Which language was implemented in the billing service?", List.of(teammate)).status());
        assertEquals(GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                GroundedAnswerValidation.assessEvidence(
                        "Which language was implemented in the payment service?", List.of(personal)).status());
        assertEquals(GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                GroundedAnswerValidation.assessEvidence(
                        "Which language was implemented in the payment service?", List.of(split)).status());
        assertEquals(GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                GroundedAnswerValidation.assessEvidence(
                        "Which language was implemented in the service?", List.of(shared)).status());
    }

    @Test
    void validAnswerClaimDoesNotMaskAnUnattributedTeammateClaimAfterIt() {
        var source = source(60, 1, "PROJECT_EXPERIENCE", "Projects",
                "I implemented Project A using Java. My teammate implemented Project B using Python.",
                "ExampleCo", "Engineer");

        var result = GroundedAnswerValidation.validateAnswer(
                "Which programming language did I personally implement?",
                "I implemented Project A using Java. [60:1] Project B using Python. [60:1]",
                List.of(source));

        assertEquals(GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT, result.status());
    }

    @Test
    void validAnswerClaimDoesNotMaskAnUnattributedTeammateClaimBeforeIt() {
        var source = source(61, 1, "PROJECT_EXPERIENCE", "Projects",
                "I implemented Project A using Java. My teammate implemented Project B using Python.",
                "ExampleCo", "Engineer");

        var result = GroundedAnswerValidation.validateAnswer(
                "Which programming language did I personally implement?",
                "Project B using Python. [61:1] I implemented Project A using Java. [61:1]",
                List.of(source));

        assertEquals(GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT, result.status());
    }

    @Test
    void personallyAttributedExperienceDoesNotPromoteTeammateImplementation() {
        var source = source(62, 1, "PROJECT_EXPERIENCE", "Project A",
                "In my experience, my teammate built Project A using Java.",
                "ExampleCo", "Engineer");

        assertEquals(GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT,
                GroundedAnswerValidation.assessEvidence(
                        "Which programming language did I personally implement?",
                        List.of(source)).status());
    }

    @Test
    void teammateLanguageInMixedSentenceDoesNotSatisfyPersonalJavaQuestion() {
        var source = source(63, 1, "PROJECT_EXPERIENCE", "Project A",
                "I used Python, and my teammate used Java.", "ExampleCo", "Engineer");

        assertEquals(GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT,
                GroundedAnswerValidation.assessEvidence(
                        "Did I personally use Java as my programming language?",
                        List.of(source)).status());
        assertEquals(GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                GroundedAnswerValidation.validateAnswer(
                        "Did I personally use Python as my programming language?",
                        "I used Python. [63:1]", List.of(source)).status());
    }

    @Test
    void explicitSharedTeammateAndAlumnusParticipationIsNotLost() {
        var source = source(64, 1, "PROJECT_EXPERIENCE", "Project A",
                "My teammate and I built Project A using Java.", "ExampleCo", "Engineer");

        var result = GroundedAnswerValidation.validateAnswer(
                "Which language did my teammate and I use together?",
                source.excerpt() + " [64:1]", List.of(source));

        assertEquals(GroundedAnswerValidation.SufficiencyStatus.GROUNDED, result.status());
    }

    @Test
    void sharedParticipationRecognizesTeammateColleagueAndWeAsActors() {
        var teammate = source(79, 1, "PROJECT_EXPERIENCE", "Project A",
                "My teammate and I built Project A using Java.", "ExampleCo", "Engineer");
        var colleague = source(80, 1, "PROJECT_EXPERIENCE", "Project A",
                "My colleague and I implemented Project A using Java.", "ExampleCo", "Engineer");
        var team = source(81, 1, "PROJECT_EXPERIENCE", "Project A",
                "We built Project A using Java.", "ExampleCo", "Engineer");

        assertEquals(GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                GroundedAnswerValidation.validateAnswer(
                        "Which language did my teammate and I use together?",
                        teammate.excerpt() + " [79:1]", List.of(teammate)).status());
        assertEquals(GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                GroundedAnswerValidation.validateAnswer(
                        "Which language did my colleague and I use together?",
                        colleague.excerpt() + " [80:1]", List.of(colleague)).status());
        assertEquals(GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                GroundedAnswerValidation.validateAnswer(
                        "Which language did our team use in Project A?",
                        team.excerpt() + " [81:1]", List.of(team)).status());
    }

    @Test
    void anonymousInterviewerDoesNotSatisfyGenericIdentityQuestion() {
        var source = source(65, 1, "INTERVIEW_EXPERIENCE", "Interview",
                "Someone interviewed me.", "ExampleCo", "Engineer");

        assertEquals(GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT,
                GroundedAnswerValidation.assessEvidence(
                        "Who interviewed me?", List.of(source)).status());
    }

    @Test
    void anonymousInterviewerDoesNotSatisfyCompleteIdentityQuestion() {
        var source = source(66, 1, "INTERVIEW_EXPERIENCE", "Interview",
                "Only someone interviewed me.", "ExampleCo", "Engineer");

        assertEquals(GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT,
                GroundedAnswerValidation.assessEvidence(
                        "Who were all the interviewers?", List.of(source)).status());
    }

    @Test
    void genericInterviewerRolesDoNotEstablishAnIdentifiedPerson() {
        var someone = source(82, 1, "INTERVIEW_EXPERIENCE", "Interview",
                "Someone interviewed me.", "ExampleCo", "Engineer");
        var interviewer = source(83, 1, "INTERVIEW_EXPERIENCE", "Interview",
                "An interviewer conducted the interview.", "ExampleCo", "Engineer");
        var panel = source(84, 1, "INTERVIEW_EXPERIENCE", "Interview",
                "The engineering panel conducted the interview.", "ExampleCo", "Engineer");
        var oneNamed = source(85, 1, "INTERVIEW_EXPERIENCE", "Interview",
                "Rahul was the interviewer.", "ExampleCo", "Engineer");
        var twoNamed = source(86, 1, "INTERVIEW_EXPERIENCE", "Interview",
                "Rahul and Arjun interviewed me.", "ExampleCo", "Engineer");

        assertEquals(GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT,
                GroundedAnswerValidation.assessEvidence("Who interviewed me?", List.of(someone)).status());
        assertEquals(GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT,
                GroundedAnswerValidation.assessEvidence("Who interviewed me?", List.of(interviewer)).status());
        assertEquals(GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT,
                GroundedAnswerValidation.assessEvidence("Who interviewed me?", List.of(panel)).status());
        assertEquals(GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                GroundedAnswerValidation.assessEvidence("Who interviewed me?", List.of(oneNamed)).status());
        assertEquals(GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                GroundedAnswerValidation.assessEvidence("Who interviewed me?", List.of(twoNamed)).status());
    }

    @Test
    void contradictoryInterviewerDoesNotSatisfyCompleteListQuestion() {
        var source = source(67, 1, "INTERVIEW_EXPERIENCE", "Interview",
                "Only Rahul and Arjun interviewed me, but Priya also interviewed me.",
                "ExampleCo", "Engineer");

        assertEquals(GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT,
                GroundedAnswerValidation.assessEvidence(
                        "Who were all the interviewers?", List.of(source)).status());
    }

    @Test
    void offerOutcomeAndInterviewDateDoNotEstablishWhenOfferWasReceived() {
        var source = source(68, 1, "INTERVIEW_EXPERIENCE", "Interview",
                "The alumnus received an offer. Interview date: 2025-03-10.",
                "ExampleCo", "Engineer");

        assertEquals(GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT,
                GroundedAnswerValidation.assessEvidence(
                        "When did the alumnus receive an offer?", List.of(source)).status());
    }

    @Test
    void compoundInterviewAndOfferDateQuestionRetainsBothRequirements() {
        var source = source(69, 1, "INTERVIEW_EXPERIENCE", "Interview",
                "Interview date: 2025-03-10. The alumnus received an offer.",
                "ExampleCo", "Engineer");
        var bothDates = source(76, 1, "INTERVIEW_EXPERIENCE", "Interview",
                "Interview date: 2025-03-10. Offer date: 2025-03-20.",
                "ExampleCo", "Engineer");

        assertNotEquals(GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                GroundedAnswerValidation.assessEvidence(
                        "What was the interview date and offer date?", List.of(source)).status());
        assertEquals(GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                GroundedAnswerValidation.assessEvidence(
                        "What was the interview date and offer date?", List.of(bothDates)).status());
    }

    @Test
    void whenInterviewDateWordingIsSupportedByAnExplicitDate() {
        var source = source(70, 1, "INTERVIEW_EXPERIENCE", "Interview",
                "Interview date: 2025-03-10.", "ExampleCo", "Engineer");

        assertEquals(GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                GroundedAnswerValidation.assessEvidence(
                        "When did the interview happen?", List.of(source)).status());
    }

    @Test
    void preparationAdviceForAnotherUnlistedCompanyDoesNotSatisfyRequest() {
        var otherCompany = source(71, 1, "INTERVIEW_PREPARATION", "Preparation",
                "The alumnus reported preparation advice for FabrikamX interviews: review concurrency.",
                "FabrikamX", "Engineer");
        var requestedCompany = source(72, 1, "INTERVIEW_PREPARATION", "Preparation",
                "The alumnus reported preparation advice for NorthwindX interviews: review concurrency.",
                "NorthwindX", "Engineer");

        assertAll(
                () -> assertEquals(GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT,
                        GroundedAnswerValidation.assessEvidence(
                                "What interview preparation advice was reported for NorthwindX?",
                                List.of(otherCompany)).status()),
                () -> assertEquals(GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                        GroundedAnswerValidation.assessEvidence(
                                "What interview preparation advice was reported for NorthwindX?",
                                List.of(requestedCompany)).status()));
    }

    @Test
    void negatedDoesntUseJavaDoesNotCountAsPositiveImplementation() {
        var source = source(73, 1, "PROJECT_EXPERIENCE", "Project A",
                "The project doesn't use Java.", "ExampleCo", "Engineer");

        assertEquals(GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT,
                GroundedAnswerValidation.assessEvidence(
                        "Which language was used in Project A?", List.of(source)).status());
    }

    @Test
    void negatedDontUseJavaDoesNotCountAsPositiveImplementation() {
        var source = source(74, 1, "PROJECT_EXPERIENCE", "Project A",
                "The project don't use Java.", "ExampleCo", "Engineer");

        assertEquals(GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT,
                GroundedAnswerValidation.assessEvidence(
                        "Which language was used in Project A?", List.of(source)).status());
    }

    @Test
    void spacedDoesNotUseJavaRemainsNegative() {
        var source = source(75, 1, "PROJECT_EXPERIENCE", "Project A",
                "The project does not use Java.", "ExampleCo", "Engineer");

        assertEquals(GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT,
                GroundedAnswerValidation.assessEvidence(
                        "Which language was used in Project A?", List.of(source)).status());
    }

    @Test
    void positiveJavaImplementationRemainsGrounded() {
        var source = source(76, 1, "PROJECT_EXPERIENCE", "Project A",
                "The project uses Java.", "ExampleCo", "Engineer");

        assertEquals(GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                GroundedAnswerValidation.assessEvidence(
                        "Which language was used in Project A?", List.of(source)).status());
    }

    @Test
    void contractionsStayNegativeAndPositivePersonalJavaClaimsRemainSupported() {
        var dont = source(87, 1, "PROJECT_EXPERIENCE", "Project A",
                "I don't use Java in Project A.", "ExampleCo", "Engineer");
        var doesnt = source(88, 1, "PROJECT_EXPERIENCE", "Project A",
                "I doesn't use Java in Project A.", "ExampleCo", "Engineer");
        var positiveUse = source(89, 1, "PROJECT_EXPERIENCE", "Project A",
                "I use Java in Project A.", "ExampleCo", "Engineer");
        var positiveBuild = source(90, 1, "PROJECT_EXPERIENCE", "Project A",
                "I built the service using Java.", "ExampleCo", "Engineer");

        assertEquals(GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT,
                GroundedAnswerValidation.assessEvidence(
                        "Which language did I use in Project A?", List.of(dont)).status());
        assertEquals(GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT,
                GroundedAnswerValidation.assessEvidence(
                        "Which language did I use in Project A?", List.of(doesnt)).status());
        assertEquals(GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                GroundedAnswerValidation.assessEvidence(
                        "Which language did I use in Project A?", List.of(positiveUse)).status());
        assertEquals(GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                GroundedAnswerValidation.assessEvidence(
                        "Which language did I use in the service?", List.of(positiveBuild)).status());
    }

    @Test
    void projectBSummaryDoesNotSatisfyProjectARequest() {
        var projectB = source(77, 1, "PROJECT_EXPERIENCE", "Project B",
                "Project B is a Java-based inventory management application.",
                "ExampleCo", "Engineer");
        var projectA = source(78, 1, "PROJECT_EXPERIENCE", "Project A",
                "Project A is a Java-based inventory management application.",
                "ExampleCo", "Engineer");

        assertAll(
                () -> assertEquals(GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT,
                        GroundedAnswerValidation.validateAnswer(
                                "Summarize Project A.", projectB.excerpt() + " [77:1]", List.of(projectB)).status()),
                () -> assertEquals(GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                        GroundedAnswerValidation.validateAnswer(
                                "Summarize Project A.", projectA.excerpt() + " [78:1]", List.of(projectA)).status()));
    }

    private static KnowledgeRetrievalResponse.Source source(long id, int version, String category,
            String title, String excerpt, String company, String role) {
        return new KnowledgeRetrievalResponse.Source(id, version, category, title, excerpt, 0.8,
                List.of("narrative"), "synthetic fixture", company, role);
    }
}
