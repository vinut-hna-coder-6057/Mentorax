package com.alumni.alumni_connect.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.List;
import java.util.stream.Stream;

import static com.alumni.alumni_connect.service.KnowledgeQuestionRequirementPlanner.Relation;
import static com.alumni.alumni_connect.service.KnowledgeQuestionRequirementPlanner.RequirementType;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class KnowledgeQuestionRequirementPlannerTest {
    private final KnowledgeQuestionRequirementPlanner planner = new KnowledgeQuestionRequirementPlanner();

    @ParameterizedTest
    @MethodSource("singleFactQuestions")
    void recognizesSingleFactQuestions(String question, RequirementType expected) {
        assertPlan(question, Relation.SINGLE, List.of(expected));
    }

    static Stream<Arguments> singleFactQuestions() {
        return Stream.of(
                Arguments.of("Was the interview remote?", RequirementType.INTERVIEW_MODALITY),
                Arguments.of("What task did the interview include?", RequirementType.INTERVIEW_TASK),
                Arguments.of("Which company did the alumnus join?", RequirementType.COMPANY),
                Arguments.of("When did the alumnus join ExampleCo?", RequirementType.JOINING_TIME),
                Arguments.of("Which technologies were used in Project A?", RequirementType.TECHNOLOGIES));
    }

    @ParameterizedTest
    @MethodSource("twoPartQuestions")
    void recognizesTwoPartQuestionsInRequestOrder(String question, List<RequirementType> expected) {
        assertPlan(question, Relation.ALL, expected);
    }

    static Stream<Arguments> twoPartQuestions() {
        return Stream.of(
                Arguments.of("Was the interview remote, and what task did it include?",
                        List.of(RequirementType.INTERVIEW_MODALITY, RequirementType.INTERVIEW_TASK)),
                Arguments.of("Which company did the alumnus join, and when?",
                        List.of(RequirementType.COMPANY, RequirementType.JOINING_TIME)),
                Arguments.of("What technologies were used, and what was the person's role?",
                        List.of(RequirementType.TECHNOLOGIES, RequirementType.ROLE)),
                Arguments.of("What happened during the interview, and how many rounds were there?",
                        List.of(RequirementType.INTERVIEW_SUMMARY, RequirementType.INTERVIEW_ROUND_COUNT)),
                Arguments.of("What task did the interview include, and who interviewed the alumnus?",
                        List.of(RequirementType.INTERVIEW_TASK, RequirementType.INTERVIEWER)));
    }

    @ParameterizedTest
    @MethodSource("threePartQuestions")
    void recognizesThreePartQuestions(String question, List<RequirementType> expected) {
        assertPlan(question, Relation.ALL, expected);
    }

    static Stream<Arguments> threePartQuestions() {
        return Stream.of(
                Arguments.of("Which company did the alumnus join, and when, and what was the role?",
                        List.of(RequirementType.COMPANY, RequirementType.JOINING_TIME, RequirementType.ROLE)),
                Arguments.of("Was the interview remote, and what task did it include, and how many rounds were there?",
                        List.of(RequirementType.INTERVIEW_MODALITY, RequirementType.INTERVIEW_TASK,
                                RequirementType.INTERVIEW_ROUND_COUNT)),
                Arguments.of("What technologies were used, and what role did the alumnus have, and what outcome did Project A achieve?",
                        List.of(RequirementType.TECHNOLOGIES, RequirementType.ROLE,
                                RequirementType.PROJECT_OUTCOMES)));
    }

    @ParameterizedTest
    @MethodSource("multipleAttributeQuestions")
    void recognizesMultipleAttributesWithoutLosingTheirOrder(String question, List<RequirementType> expected) {
        assertPlan(question, Relation.ALL, expected);
    }

    static Stream<Arguments> multipleAttributeQuestions() {
        return Stream.of(
                Arguments.of("What technologies were used, and what was the person's role?",
                        List.of(RequirementType.TECHNOLOGIES, RequirementType.ROLE)),
                Arguments.of("Which company did the alumnus join, and when?",
                        List.of(RequirementType.COMPANY, RequirementType.JOINING_TIME)),
                Arguments.of("What task did the interview include, and what was the number of rounds?",
                        List.of(RequirementType.INTERVIEW_TASK, RequirementType.INTERVIEW_ROUND_COUNT)),
                Arguments.of("What technologies and outcomes did Project A have?",
                        List.of(RequirementType.PROJECT_TECHNOLOGIES, RequirementType.PROJECT_OUTCOMES)),
                Arguments.of("Who interviewed the alumnus, and what task did the interview include?",
                        List.of(RequirementType.INTERVIEWER, RequirementType.INTERVIEW_TASK)));
    }

    @ParameterizedTest
    @MethodSource("comparisonQuestions")
    void preservesComparisonSemantics(String question, List<RequirementType> expected) {
        var plan = planner.plan(question);

        assertEquals(Relation.COMPARISON, plan.relation(), question);
        assertEquals(expected, types(plan), question);
        assertFalse(plan.uncertain(), question);
        assertEquals(expected.size() > 1, plan.multipleRequirements(), question);
    }

    static Stream<Arguments> comparisonQuestions() {
        return Stream.of(
                Arguments.of("Compare the two projects by their technologies and outcomes.",
                        List.of(RequirementType.PROJECT_TECHNOLOGIES, RequirementType.PROJECT_OUTCOMES)),
                Arguments.of("Compare Project A and Project B by their technologies.",
                        List.of(RequirementType.PROJECT_TECHNOLOGIES)),
                Arguments.of("How do Project A and Project B differ in outcomes?",
                        List.of(RequirementType.PROJECT_OUTCOMES)),
                Arguments.of("Which project used more technologies, Project A or Project B?",
                        List.of(RequirementType.PROJECT_TECHNOLOGIES)),
                Arguments.of("Which project had better outcomes, Project A or Project B?",
                        List.of(RequirementType.PROJECT_OUTCOMES)));
    }

    @ParameterizedTest
    @MethodSource("comparisonAlternativeQuestions")
    void comparisonAndAlternativeDimensionsAreUnresolved(String question, List<RequirementType> expectedTypes) {
        var plan = planner.plan(question);

        assertEquals(Relation.UNRESOLVED, plan.relation(), question);
        assertEquals(expectedTypes, types(plan), question);
        assertTrue(plan.uncertain(), question);
        assertTrue(plan.unsupportedParts().stream().anyMatch(part -> part.toLowerCase().contains("or")), question);
    }

    static Stream<Arguments> comparisonAlternativeQuestions() {
        return Stream.of(
                Arguments.of("Compare the projects by technologies or outcomes.",
                        List.of(RequirementType.PROJECT_TECHNOLOGIES, RequirementType.PROJECT_OUTCOMES)),
                Arguments.of("Compare projects by technologies, or tell me their roles.",
                        List.of(RequirementType.PROJECT_TECHNOLOGIES)),
                Arguments.of("Compare Project Alpha and Project Beta by technologies or outcomes.",
                        List.of(RequirementType.PROJECT_TECHNOLOGIES, RequirementType.PROJECT_OUTCOMES)));
    }

    @Test
    void marksComparisonWithAnUnmodeledAdditionalFactUnresolved() {
        String question = "Compare the projects by technologies and outcomes, and tell me when they were completed.";
        var plan = planner.plan(question);

        assertEquals(Relation.UNRESOLVED, plan.relation());
        assertEquals(List.of(RequirementType.PROJECT_TECHNOLOGIES, RequirementType.PROJECT_OUTCOMES), types(plan));
        assertEquals(List.of("compared projects", "compared projects"),
                plan.requirements().stream().map(KnowledgeQuestionRequirementPlanner.Requirement::scope).toList());
        assertTrue(plan.multipleRequirements());
        assertTrue(plan.uncertain());
        assertTrue(plan.unsupportedParts().stream().anyMatch(part -> part.contains("when they were completed")));
    }

    @Test
    void marksUnmodeledComparisonDimensionsUnresolved() {
        var plan = planner.plan("Compare the projects by technologies and role.");

        assertEquals(Relation.UNRESOLVED, plan.relation());
        assertEquals(List.of(RequirementType.PROJECT_TECHNOLOGIES), types(plan));
        assertEquals(List.of("compared projects"),
                plan.requirements().stream().map(KnowledgeQuestionRequirementPlanner.Requirement::scope).toList());
        assertTrue(plan.uncertain());
        assertTrue(plan.unsupportedParts().contains("role"));
    }

    @Test
    void comparisonScopeContainsOnlyNamedProjects() {
        var plan = planner.plan("Which project used more technologies, Project A or Project B?");

        assertEquals(Relation.COMPARISON, plan.relation());
        assertEquals("project a versus project b", plan.requirements().get(0).scope());
    }

    @Test
    void doesNotFoldAnIndependentTechnologyQuestionIntoAProjectComparison() {
        var plan = planner.plan(
                "Compare the projects by technologies, and what technologies did the alumnus use?");

        assertEquals(Relation.UNRESOLVED, plan.relation());
        assertEquals(List.of(RequirementType.PROJECT_TECHNOLOGIES, RequirementType.TECHNOLOGIES), types(plan));
        assertEquals(List.of("compared projects", "question context"),
                plan.requirements().stream().map(KnowledgeQuestionRequirementPlanner.Requirement::scope).toList());
        assertTrue(plan.multipleRequirements());
        assertTrue(plan.uncertain());
        assertTrue(plan.unsupportedParts().stream().anyMatch(part -> part.contains("what technologies")));
    }

    @Test
    void comparisonContinuationAddsEveryDimensionToTheSameComparison() {
        var plan = planner.plan(
                "Compare Project Alpha and Project Beta by technologies and tell me which had better outcomes.");

        assertEquals(Relation.COMPARISON, plan.relation());
        assertEquals(List.of(RequirementType.PROJECT_TECHNOLOGIES, RequirementType.PROJECT_OUTCOMES), types(plan));
        assertEquals(List.of("project alpha versus project beta", "project alpha versus project beta"),
                plan.requirements().stream().map(KnowledgeQuestionRequirementPlanner.Requirement::scope).toList());
        assertTrue(plan.multipleRequirements());
        assertFalse(plan.uncertain());
    }

    @ParameterizedTest
    @MethodSource("alternativeQuestions")
    void preservesAlternativeSemantics(String question, RequirementType type, List<String> alternatives) {
        var plan = planner.plan(question);

        assertEquals(Relation.ANY_OF, plan.relation(), question);
        assertEquals(List.of(type), types(plan), question);
        assertEquals(alternatives, plan.requirements().get(0).alternatives(), question);
        assertFalse(plan.multipleRequirements(), question);
        assertFalse(plan.uncertain(), question);
    }

    @ParameterizedTest
    @MethodSource("alternativeRemainderQuestions")
    void doesNotIgnoreAlternativePrefixesOrRemainders(String question, List<RequirementType> expectedTypes,
            List<String> scopes, List<String> alternatives, String unsupportedText) {
        var plan = planner.plan(question);

        assertEquals(Relation.UNRESOLVED, plan.relation(), question);
        assertEquals(expectedTypes, types(plan), question);
        assertEquals(expectedTypes.size(), plan.requirements().size(), question);
        assertEquals(scopes,
                plan.requirements().stream().map(KnowledgeQuestionRequirementPlanner.Requirement::scope).toList(),
                question);
        assertEquals(alternatives,
                plan.requirements().stream().filter(requirement -> !requirement.alternatives().isEmpty())
                        .findFirst().orElseThrow().alternatives(), question);
        assertTrue(plan.uncertain(), question);
        assertTrue(plan.unsupportedParts().stream().anyMatch(part -> part.contains(unsupportedText)), question);
    }

    static Stream<Arguments> alternativeRemainderQuestions() {
        return Stream.of(
                Arguments.of("Was the interview remote or in person, and did they build a React application?",
                        List.of(RequirementType.INTERVIEW_MODALITY, RequirementType.TECHNOLOGIES),
                        List.of("interview", "question context"), List.of("remote", "in person"),
                        "did they build a react application"),
                Arguments.of("Was the interview remote or onsite for the final round?",
                        List.of(RequirementType.INTERVIEW_MODALITY), List.of("interview"),
                        List.of("remote", "onsite"), "for the final round"),
                Arguments.of("Did they use Java or Python and build a React application?",
                        List.of(RequirementType.TECHNOLOGIES, RequirementType.TECHNOLOGIES),
                        List.of("question context", "question context"), List.of("java", "python"),
                        "and build a react application"));
    }

    @Test
    void doesNotIgnoreAnIndependentRequestBeforeAnAlternative() {
        var plan = planner.plan("How many rounds were there if the interview was remote or onsite?");

        assertEquals(Relation.UNRESOLVED, plan.relation());
        assertEquals(List.of(RequirementType.INTERVIEW_ROUND_COUNT, RequirementType.INTERVIEW_MODALITY), types(plan));
        assertEquals(List.of("interview", "interview"),
                plan.requirements().stream().map(KnowledgeQuestionRequirementPlanner.Requirement::scope).toList());
        assertEquals(List.of("remote", "onsite"), plan.requirements().get(1).alternatives());
        assertTrue(plan.multipleRequirements());
        assertTrue(plan.uncertain());
        assertTrue(plan.unsupportedParts().stream().anyMatch(part -> part.contains("how many rounds")));
    }

    @Test
    void doesNotIgnoreAnUnrepresentedQualifierAfterASingleModalityRequest() {
        var plan = planner.plan("Was the interview remote for the final round?");

        assertEquals(Relation.UNRESOLVED, plan.relation());
        assertEquals(List.of(RequirementType.INTERVIEW_MODALITY), types(plan));
        assertEquals("interview", plan.requirements().get(0).scope());
        assertTrue(plan.uncertain());
        assertTrue(plan.unsupportedParts().stream().anyMatch(part -> part.contains("for the final round")));
    }

    static Stream<Arguments> alternativeQuestions() {
        return Stream.of(
                Arguments.of("Was the interview remote or in person?",
                        RequirementType.INTERVIEW_MODALITY, List.of("remote", "in person")),
                Arguments.of("Did the alumnus use Java or Spring Boot?",
                        RequirementType.TECHNOLOGIES, List.of("java", "spring boot")),
                Arguments.of("Which company did the alumnus join, Acme or Northwind?",
                        RequirementType.COMPANY, List.of("acme", "northwind")),
                Arguments.of("Was the interview task a coding exercise or a system design round?",
                        RequirementType.INTERVIEW_TASK, List.of("coding", "system design")),
                Arguments.of("Did the interview have two or three rounds?",
                        RequirementType.INTERVIEW_ROUND_COUNT, List.of("two", "three")));
    }

    @Test
    void multipleAlternativeClausesAreUnresolvedWithAnExplanation() {
        var plan = planner.plan("Was the interview remote or onsite, and was it one or two rounds?");

        assertEquals(Relation.UNRESOLVED, plan.relation());
        assertEquals(List.of(RequirementType.INTERVIEW_MODALITY, RequirementType.INTERVIEW_ROUND_COUNT), types(plan));
        assertEquals(List.of("interview", "interview"),
                plan.requirements().stream().map(KnowledgeQuestionRequirementPlanner.Requirement::scope).toList());
        assertEquals(List.of("remote", "onsite"), plan.requirements().get(0).alternatives());
        assertEquals(List.of("one", "two"), plan.requirements().get(1).alternatives());
        assertTrue(plan.multipleRequirements());
        assertTrue(plan.uncertain());
        assertTrue(plan.unsupportedParts().stream().anyMatch(part -> part.contains("ANY_OF")));
    }

    @ParameterizedTest
    @MethodSource("mixedAlternativeQuestions")
    void doesNotDropConjunctiveRequirementsAfterAnAlternative(String question,
            List<RequirementType> expectedTypes, List<String> scopes,
            List<String> alternatives, String unsupportedRemainder) {
        var plan = planner.plan(question);

        assertEquals(Relation.UNRESOLVED, plan.relation(), question);
        assertEquals(expectedTypes, types(plan), question);
        assertEquals(expectedTypes.size(), plan.requirements().size(), question);
        assertEquals(scopes,
                plan.requirements().stream().map(KnowledgeQuestionRequirementPlanner.Requirement::scope).toList(),
                question);
        assertEquals(alternatives, plan.requirements().get(0).alternatives(), question);
        assertTrue(plan.requirements().get(1).alternatives().isEmpty(), question);
        assertTrue(plan.multipleRequirements(), question);
        assertTrue(plan.uncertain(), question);
        assertTrue(plan.unsupportedParts().stream().anyMatch(part -> part.contains(unsupportedRemainder)), question);
    }

    static Stream<Arguments> mixedAlternativeQuestions() {
        return Stream.of(
                Arguments.of("Was the interview remote or in person, and what task did it include?",
                        List.of(RequirementType.INTERVIEW_MODALITY, RequirementType.INTERVIEW_TASK),
                        List.of("interview", "interview"), List.of("remote", "in person"), "what task"),
                Arguments.of("Did the alumnus use Java or Python, and what was their role?",
                        List.of(RequirementType.TECHNOLOGIES, RequirementType.ROLE),
                        List.of("question context", "question context"),
                        List.of("java", "python"), "what was their role"),
                Arguments.of("Was the interview remote or onsite, and how many rounds were conducted?",
                        List.of(RequirementType.INTERVIEW_MODALITY, RequirementType.INTERVIEW_ROUND_COUNT),
                        List.of("interview", "interview"), List.of("remote", "onsite"), "how many rounds"));
    }

    @Test
    void marksAnUncuedAttributeAfterAnAlternativeUnresolved() {
        var plan = planner.plan("Was the interview remote or in person and interviewer?");

        assertEquals(Relation.UNRESOLVED, plan.relation());
        assertEquals(List.of(RequirementType.INTERVIEW_MODALITY, RequirementType.INTERVIEWER), types(plan));
        assertEquals(List.of("interview", "interview"),
                plan.requirements().stream().map(KnowledgeQuestionRequirementPlanner.Requirement::scope).toList());
        assertEquals(List.of("remote", "in person"), plan.requirements().get(0).alternatives());
        assertTrue(plan.requirements().get(1).alternatives().isEmpty());
        assertTrue(plan.multipleRequirements());
        assertTrue(plan.uncertain());
        assertTrue(plan.unsupportedParts().stream().anyMatch(part -> part.contains("interviewer")));
    }

    @ParameterizedTest
    @MethodSource("incidentalConjunctionQuestions")
    void doesNotSplitIncidentalConjunctions(String question, RequirementType expected) {
        assertPlan(question, Relation.SINGLE, List.of(expected));
    }

    static Stream<Arguments> incidentalConjunctionQuestions() {
        return Stream.of(
                Arguments.of("Did the alumnus use Java and Spring Boot?",
                        RequirementType.TECHNOLOGIES),
                Arguments.of("Did Project A use React and Node.js?",
                        RequirementType.TECHNOLOGIES),
                Arguments.of("Tell me about the alumnus and their experience.",
                        RequirementType.EXPERIENCE_SUMMARY),
                Arguments.of("What was the role of the research and development team?",
                        RequirementType.ROLE),
                Arguments.of("What programming language did the research and development team use?",
                        RequirementType.TECHNOLOGIES));
    }

    @ParameterizedTest
    @MethodSource("ambiguousQuestions")
    void marksUnsupportedOrAmbiguousDecomposition(String question) {
        var plan = planner.plan(question);

        assertTrue(plan.uncertain(), question);
        assertEquals(Relation.UNRESOLVED, plan.relation(), question);
        assertFalse(plan.unsupportedParts().isEmpty(), question);
    }

    static Stream<Arguments> ambiguousQuestions() {
        return Stream.of(
                Arguments.of("Compare the interview and the project."),
                Arguments.of("Was the interview remote and was it successful?"),
                Arguments.of("Was the interview remote, what task did it include?"),
                Arguments.of("What technologies or role did the alumnus have?"),
                Arguments.of("Which project should I compare, and why?"),
                Arguments.of("Tell me about the interview, or the project, whichever is relevant."));
    }

    @Test
    void classifiesIndependentWhenClausesUsingOnlyTheirOwnContext() {
        var plan = planner.plan("When was the interview, and when did the alumnus join the company?");

        assertEquals(Relation.ALL, plan.relation());
        assertEquals(List.of(RequirementType.INTERVIEW_DATE, RequirementType.JOINING_TIME), types(plan));
        assertEquals(List.of("interview", "employment event"),
                plan.requirements().stream().map(KnowledgeQuestionRequirementPlanner.Requirement::scope).toList());
        assertTrue(plan.multipleRequirements());
        assertFalse(plan.uncertain());
    }

    @Test
    void keepsEmploymentProjectAndRoleScopesClauseSpecific() {
        var plan = planner.plan(
                "What technologies were used in Project Alpha, and what was the alumnus's role at the company?");

        assertEquals(Relation.ALL, plan.relation());
        assertEquals(List.of(RequirementType.TECHNOLOGIES, RequirementType.ROLE), types(plan));
        assertEquals(List.of("project alpha", "question context"),
                plan.requirements().stream().map(KnowledgeQuestionRequirementPlanner.Requirement::scope).toList());
        assertTrue(plan.multipleRequirements());
        assertFalse(plan.uncertain());
    }

    @Test
    void keepsInterviewAndProjectTermsInTheirOwnClauses() {
        var plan = planner.plan(
                "What task did the interview include, and what technologies did Project Beta use?");

        assertEquals(Relation.ALL, plan.relation());
        assertEquals(List.of(RequirementType.INTERVIEW_TASK, RequirementType.TECHNOLOGIES), types(plan));
        assertEquals(List.of("interview", "project beta"),
                plan.requirements().stream().map(KnowledgeQuestionRequirementPlanner.Requirement::scope).toList());
        assertFalse(plan.uncertain());
    }

    @ParameterizedTest
    @MethodSource("unsupportedCoordinatedAttributes")
    void marksUnsupportedCoordinatedAttributesUnresolved(String question,
            List<RequirementType> expectedTypes, List<String> scopes, String unsupportedAttribute) {
        var plan = planner.plan(question);

        assertEquals(Relation.UNRESOLVED, plan.relation(), question);
        assertEquals(expectedTypes, types(plan), question);
        assertEquals(expectedTypes.size(), plan.requirements().size(), question);
        assertEquals(scopes,
                plan.requirements().stream().map(KnowledgeQuestionRequirementPlanner.Requirement::scope).toList(),
                question);
        assertTrue(plan.uncertain(), question);
        assertTrue(plan.unsupportedParts().stream().anyMatch(part -> part.contains(unsupportedAttribute)), question);
        assertEquals(expectedTypes.size() > 1, plan.multipleRequirements(), question);
    }

    static Stream<Arguments> unsupportedCoordinatedAttributes() {
        return Stream.of(
                Arguments.of("What technologies and responsibilities did the alumnus have?",
                        List.of(RequirementType.TECHNOLOGIES), List.of("question context"), "responsibilities"),
                Arguments.of("What were the interview modality and location?",
                        List.of(RequirementType.INTERVIEW_MODALITY), List.of("interview"), "location"),
                Arguments.of("What project technologies and business impact were reported?",
                        List.of(RequirementType.PROJECT_TECHNOLOGIES), List.of("compared projects"),
                        "business impact"),
                Arguments.of("What were the interview modality and accessibility?",
                        List.of(RequirementType.INTERVIEW_MODALITY), List.of("interview"), "accessibility"),
                Arguments.of("What skills and technologies were reported?",
                        List.of(RequirementType.TECHNOLOGIES), List.of("question context"), "skills"));
    }

    @ParameterizedTest
    @MethodSource("threeAttributeLists")
    void retainsRecognizedAttributesAroundEveryUnsupportedListItem(String question,
            List<RequirementType> expectedTypes, List<String> expectedUnsupported) {
        var plan = planner.plan(question);

        assertEquals(Relation.UNRESOLVED, plan.relation(), question);
        assertEquals(expectedTypes, types(plan), question);
        assertEquals(expectedTypes.size(), plan.requirements().size(), question);
        assertEquals(expectedUnsupported, plan.unsupportedParts(), question);
        assertEquals(List.of("question context", "question context"),
                plan.requirements().stream().map(KnowledgeQuestionRequirementPlanner.Requirement::scope).toList(),
                question);
        assertTrue(plan.multipleRequirements(), question);
        assertTrue(plan.uncertain(), question);
    }

    static Stream<Arguments> threeAttributeLists() {
        List<RequirementType> recognized = List.of(
                RequirementType.TECHNOLOGIES, RequirementType.PROJECT_OUTCOMES);
        return Stream.of(
                Arguments.of("What were the budget, technologies, and outcomes?", recognized, List.of("budget")),
                Arguments.of("What were the responsibilities, technologies, and outcomes?",
                        recognized, List.of("responsibilities")),
                Arguments.of("What were the technologies, outcomes, and budget?", recognized, List.of("budget")),
                Arguments.of("What were the technologies, budget, and outcomes?", recognized, List.of("budget")));
    }

    @Test
    void recognizesFullySupportedCoordinatedTaskAndInterviewerAttributes() {
        var plan = planner.plan("What task and interviewer were involved in the interview?");

        assertEquals(Relation.ALL, plan.relation());
        assertEquals(List.of(RequirementType.INTERVIEW_TASK, RequirementType.INTERVIEWER), types(plan));
        assertEquals(List.of("interview", "interview"),
                plan.requirements().stream().map(KnowledgeQuestionRequirementPlanner.Requirement::scope).toList());
        assertTrue(plan.multipleRequirements());
        assertFalse(plan.uncertain());
    }

    @Test
    void preservesRecognizedRequirementsWhenAThreePartQuestionHasAnUnsupportedClause() {
        var plan = planner.plan(
                "Was the interview remote, and what task did it include, and where was it held?");

        assertEquals(Relation.UNRESOLVED, plan.relation());
        assertEquals(List.of(RequirementType.INTERVIEW_MODALITY, RequirementType.INTERVIEW_TASK), types(plan));
        assertEquals(List.of("interview", "interview"),
                plan.requirements().stream().map(KnowledgeQuestionRequirementPlanner.Requirement::scope).toList());
        assertEquals(List.of("where was it held"), plan.unsupportedParts());
        assertTrue(plan.multipleRequirements());
        assertTrue(plan.uncertain());
    }

    @ParameterizedTest
    @MethodSource("punctuatedRequestClauses")
    void preservesPunctuatedRequestClausesButMarksTheirRelationshipUnresolved(
            String question, List<RequirementType> expected) {
        var plan = planner.plan(question);

        assertEquals(Relation.UNRESOLVED, plan.relation(), question);
        assertEquals(expected, types(plan), question);
        assertTrue(plan.multipleRequirements(), question);
        assertTrue(plan.uncertain(), question);
        assertFalse(plan.unsupportedParts().isEmpty(), question);
    }

    static Stream<Arguments> punctuatedRequestClauses() {
        return Stream.of(
                Arguments.of("What task did the interview include, what was the interview date?",
                        List.of(RequirementType.INTERVIEW_TASK, RequirementType.INTERVIEW_DATE)),
                Arguments.of("What task did the interview include; how many rounds were there?",
                        List.of(RequirementType.INTERVIEW_TASK, RequirementType.INTERVIEW_ROUND_COUNT)));
    }

    @Test
    void repeatedRequestCuesRetainOrderAndDeterministicPlan() {
        String question = "What was the interview task, and what was the interview date, and what role did the alumnus have?";
        var first = planner.plan(question);
        var second = planner.plan(question);

        assertEquals(Relation.ALL, first.relation());
        assertEquals(List.of(RequirementType.INTERVIEW_TASK, RequirementType.INTERVIEW_DATE, RequirementType.ROLE),
                types(first));
        assertEquals(first, second);
        assertEquals(List.of("interview", "interview", "question context"),
                first.requirements().stream().map(KnowledgeQuestionRequirementPlanner.Requirement::scope).toList());
        assertTrue(first.multipleRequirements());
        assertFalse(first.uncertain());
    }

    @Test
    void retainsRecognizedPartsButMarksAnUnsupportedClauseUncertain() {
        var plan = planner.plan("Was the interview remote, and was it successful?");

        assertEquals(List.of(RequirementType.INTERVIEW_MODALITY), types(plan));
        assertEquals(Relation.UNRESOLVED, plan.relation());
        assertTrue(plan.uncertain());
        assertEquals(List.of("was it successful"), plan.unsupportedParts());
    }

    @Test
    void preservesInputAndCreatesStableIdentifiersForIdenticalPlans() {
        String question = "Was the interview remote, and what task did it include?";
        var first = planner.plan(question);
        var second = planner.plan(question);

        assertEquals(question, first.originalQuestion());
        assertEquals(first, second);
        assertEquals(List.of("req-1-interview-modality", "req-2-interview-task"),
                first.requirements().stream().map(KnowledgeQuestionRequirementPlanner.Requirement::id).toList());
        assertTrue(first.multipleRequirements());
    }

    @Test
    void comparisonScopeRetainsBothProjectNames() {
        var plan = planner.plan("Compare Project A and Project B by their technologies.");

        assertEquals("project a versus project b", plan.requirements().get(0).scope());
    }

    @Test
    void questionPlanAndNestedListsAreImmutable() {
        var plan = planner.plan("Was the interview remote or in person?");

        assertThrows(UnsupportedOperationException.class, () -> plan.requirements().clear());
        assertThrows(UnsupportedOperationException.class,
                () -> plan.requirements().get(0).alternatives().add("onsite"));
        assertThrows(UnsupportedOperationException.class, () -> plan.unsupportedParts().add("extra"));
    }

    @Test
    void nullEmptyAndWhitespaceInputsAreUncertainWithoutRequirements() {
        for (String question : new String[] { null, "", "   \t" }) {
            var plan = planner.plan(question);
            assertEquals(question, plan.originalQuestion());
            assertTrue(plan.uncertain());
            assertTrue(plan.requirements().isEmpty());
            assertEquals(Relation.UNRESOLVED, plan.relation());
        }
    }

    @Test
    void excessivelyLongInputIsPreservedButNotParsed() {
        String question = "x".repeat(KnowledgeQuestionRequirementPlanner.MAX_QUESTION_LENGTH + 1);
        var plan = planner.plan(question);

        assertEquals(question, plan.originalQuestion());
        assertTrue(plan.uncertain());
        assertTrue(plan.requirements().isEmpty());
        assertTrue(plan.unsupportedParts().get(0).contains("length limit"));
    }

    @Test
    void unresolvedPlansAlwaysHaveAnExplanationAndAreUncertain() {
        var plan = new KnowledgeQuestionRequirementPlanner.QuestionPlan(
                "ambiguous request", Relation.UNRESOLVED, List.of(), List.of());

        assertTrue(plan.uncertain());
        assertFalse(plan.unsupportedParts().isEmpty());
    }

    private void assertPlan(String question, Relation relation, List<RequirementType> expected) {
        var plan = planner.plan(question);

        assertEquals(question, plan.originalQuestion());
        assertEquals(relation, plan.relation(), question);
        assertEquals(expected, types(plan), question);
        assertEquals(expected.size() > 1, plan.multipleRequirements(), question);
        assertFalse(plan.uncertain(), question);
        for (int index = 0; index < expected.size(); index++) {
            String type = expected.get(index).name().toLowerCase(java.util.Locale.ROOT).replace('_', '-');
            assertEquals("req-" + (index + 1) + "-" + type,
                    plan.requirements().get(index).id(), question);
            assertFalse(plan.requirements().get(index).informationRequested().isBlank(), question);
        }
    }

    private static List<RequirementType> types(KnowledgeQuestionRequirementPlanner.QuestionPlan plan) {
        return plan.requirements().stream()
                .map(KnowledgeQuestionRequirementPlanner.Requirement::type)
                .toList();
    }
}
