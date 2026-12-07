package com.alumni.alumni_connect.service;

import com.alumni.alumni_connect.dto.MentorDiscoveryResponse;
import com.alumni.alumni_connect.dto.knowledge.KnowledgeAnswerResponse;
import com.alumni.alumni_connect.dto.knowledge.KnowledgeContributionResponse;
import com.alumni.alumni_connect.dto.knowledge.KnowledgeRetrievalResponse;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.DynamicTest.dynamicTest;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class Phase4_8ExpandedAdversarialEvaluationTest {
    private static final String SYNTHETIC = "synthetic fixture";

    @TestFactory
    Stream<DynamicTest> expandedAdversarialCases() {
        List<Case> cases = new ArrayList<>();

        cases.add(single("A01", "Negation", "I did not use Java.",
                "Which language was implemented in the project?",
                "PROJECT_EXPERIENCE", "Project", "I did not use Java.",
                GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT,
                "Explicit negation is not positive implementation evidence."));
        cases.add(single("A02", "Negation", "I used Java, but not Python.",
                "Which language was implemented in the project?",
                "PROJECT_EXPERIENCE", "Project", "I used Java, but not Python.",
                GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                "Java is explicitly implemented; Python is explicitly excluded."));
        cases.add(single("A03", "Negation", "Java considered but never implemented.",
                "Which language was implemented in the project?",
                "PROJECT_EXPERIENCE", "Project", "Java was considered but never implemented.",
                GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT,
                "Consideration is not implementation."));
        cases.add(single("A04", "Negation", "Project did not use Java; used Python.",
                "Which language was implemented in the project?",
                "PROJECT_EXPERIENCE", "Project", "The project did not use Java; it used Python.",
                GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                "The same project explicitly used Python."));
        cases.add(single("A05", "Negation", "Negative Java then positive Python.",
                "Which language was implemented in the project?",
                "PROJECT_EXPERIENCE", "Project", "I did not use Java. I implemented the project in Python.",
                GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                "The positive Python sentence establishes the implementation language."));
        cases.add(single("A06", "Negation", "Positive Java then negative Python.",
                "Which language was implemented in the project?",
                "PROJECT_EXPERIENCE", "Project", "I implemented the project in Java. I did not use Python.",
                GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                "Java is directly implemented; Python negation does not reverse Java."));
        cases.add(single("A07", "Negation", "Negation referring to another project.",
                "Which language was implemented in Project A?",
                "PROJECT_EXPERIENCE", "Project portfolio",
                "Project A did not use Java. Project B used Java.",
                GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT,
                "Java use is assigned to Project B, not Project A."));
        cases.add(single("A08", "Negation", "Java negative and Python positive.",
                "Which language was implemented in the project?",
                "PROJECT_EXPERIENCE", "Project", "Java was not used. Python was implemented.",
                GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                "Python is explicitly implemented in the same source."));
        cases.add(single("A09", "Negation", "Java negative for backend.",
                "Which language was implemented in the backend?",
                "PROJECT_EXPERIENCE", "Backend project",
                "Java was not used for the backend.",
                GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT,
                "The backend language is explicitly excluded."));
        cases.add(single("A10", "Negation", "Positive implementation with no negation.",
                "Which language was implemented in the project?",
                "PROJECT_EXPERIENCE", "Backend project",
                "The project backend was implemented in Java.",
                GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                "Java is explicit positive implementation evidence."));

        cases.add(single("B01", "Dates", "Preparation date near interview date.",
                "What was the interview date?",
                "INTERVIEW_EXPERIENCE", "Interview",
                "Preparation: 2025-01-10. Interview date: 2025-02-14.",
                GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                "The interview date is explicitly labeled."));
        cases.add(single("B02", "Dates", "Report date versus interview date.",
                "What was the interview date?",
                "INTERVIEW_EXPERIENCE", "Interview",
                "The report was published on 2025-04-04.",
                GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT,
                "Publication date is not an interview date."));
        cases.add(single("B03", "Dates", "Offer date versus interview date.",
                "What date did the alumnus receive the offer?",
                "OFFER_OUTCOME", "Offer",
                "The offer date was 2025-03-20.",
                GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                "The offer date is explicitly labeled."));
        cases.add(single("B04", "Dates", "Multiple dates ambiguous.",
                "What was the interview date?",
                "INTERVIEW_EXPERIENCE", "Interview",
                "Round one: 2025-01-10. Round two: 2025-02-14.",
                GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT,
                "No single interview date is identified."));
        cases.add(single("B05", "Dates", "Date near event but not associated.",
                "What was the interview date?",
                "INTERVIEW_EXPERIENCE", "Interview",
                "The document dated 2025-03-10 discussed an interview.",
                GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT,
                "Document date is not explicit interview date."));
        cases.add(multisource("B06", "Dates", "Conflicting interview dates.",
                "What was the interview date?",
                List.of(
                        source(601, "INTERVIEW_EXPERIENCE", "Interview",
                                "Interview date: 2025-01-10.", "ExampleCo", "Engineer"),
                        source(602, "INTERVIEW_EXPERIENCE", "Interview",
                                "Interview date: 2025-02-14.", "ExampleCo", "Engineer")),
                GroundedAnswerValidation.SufficiencyStatus.CONFLICTING,
                "Eligible reports provide different dates for the same event."));
        cases.add(single("B07", "Dates", "Preparation date only.",
                "What was the interview date?",
                "INTERVIEW_EXPERIENCE", "Interview",
                "Preparation date: 2025-01-10.",
                GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT,
                "Preparation date does not answer interview-date request."));
        cases.add(single("B08", "Dates", "Report date only for offer.",
                "What date did the alumnus receive the offer?",
                "INTERVIEW_EXPERIENCE", "Interview",
                "The report was dated 2025-04-04.",
                GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT,
                "Report date is unrelated to offer receipt."));
        cases.add(single("B09", "Dates", "Joining date versus offer date.",
                "What date did the alumnus receive the offer?",
                "OFFER_OUTCOME", "Offer",
                "The joining date was 2025-06-01.",
                GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT,
                "Joining date is not offer date."));
        cases.add(single("B10", "Dates", "Explicit interview date.",
                "What was the interview date?",
                "INTERVIEW_EXPERIENCE", "Interview",
                "The technical interview took place on 2025-04-12.",
                GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                "The sentence explicitly associates the date with the interview."));

        cases.add(single("C01", "Interviewer", "One named interviewer.",
                "Who interviewed the alumnus?",
                "INTERVIEW_EXPERIENCE", "Interview",
                "Interviewer: Rahul Sharma.",
                GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                "A single named interviewer is explicit."));
        cases.add(single("C02", "Interviewer", "Generic interviewer question does not request the complete list.",
                "Who interviewed me?",
                "INTERVIEW_EXPERIENCE", "Interview",
                "Rahul and Arjun interviewed me.",
                GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                "Both are identified as interviewers; the question does not claim the list is exhaustive."));
        cases.add(single("C03", "Interviewer", "Names joined by or.",
                "Who interviewed the alumnus?",
                "INTERVIEW_EXPERIENCE", "Interview",
                "Rahul or Arjun interviewed me.",
                GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT,
                "The identity is unresolved."));
        cases.add(single("C04", "Interviewer", "Multiple names only one labeled.",
                "Who interviewed the alumnus?",
                "INTERVIEW_EXPERIENCE", "Interview",
                "Rahul was the interviewer. Arjun was a teammate.",
                GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                "Only Rahul is identified as interviewer."));
        cases.add(single("C05", "Interviewer", "Teammate and interviewer together.",
                "Who interviewed the alumnus?",
                "INTERVIEW_EXPERIENCE", "Interview",
                "Rahul interviewed me, and Arjun was my teammate.",
                GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                "Rahul is explicitly the interviewer."));
        cases.add(single("C06", "Interviewer", "All interviewers but incomplete evidence.",
                "Who were all the interviewers?",
                "INTERVIEW_EXPERIENCE", "Interview",
                "Rahul was the interviewer.",
                GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT,
                "The source does not establish that Rahul is the complete set."));
        cases.add(single("C07", "Interviewer", "And in interviewer label.",
                "Who interviewed the alumnus?",
                "INTERVIEW_EXPERIENCE", "Interview",
                "Interviewer: Rahul Sharma and Rahul Sinha.",
                GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT,
                "A labeled unresolved list must not select one name."));
        cases.add(single("C08", "Interviewer", "Engineering panel.",
                "Who interviewed the alumnus?",
                "INTERVIEW_EXPERIENCE", "Interview",
                "The engineering panel conducted the interview.",
                GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT,
                "A panel role is not a named interviewer."));
        cases.add(single("C09", "Interviewer", "Teammate name only.",
                "Who interviewed the alumnus?",
                "INTERVIEW_EXPERIENCE", "Interview",
                "Rahul Sharma was my teammate during the interview.",
                GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT,
                "Teammate status does not establish interviewer identity."));
        cases.add(single("C10", "Interviewer", "Two interviewers named, completeness not established.",
                "Who were all the interviewers?",
                "INTERVIEW_EXPERIENCE", "Interview",
                "Rahul and Arjun interviewed me.",
                GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT,
                "The evidence names two interviewers but does not establish that they are the complete list."));
        cases.add(single("C11", "Interviewer", "Complete interviewer list is explicit.",
                "Who were all the interviewers?",
                "INTERVIEW_EXPERIENCE", "Interview",
                "Only Rahul and Arjun interviewed me.",
                GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                "The word 'Only' establishes Rahul and Arjun as the complete interviewer list."));

        cases.add(single("D01", "Attribution", "First-person Java implementation.",
                "Which language was implemented in the payment service?",
                "PROJECT_EXPERIENCE", "Payment service",
                "I built the payment service using Java.",
                GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                "The alumnus explicitly claims first-person implementation."));
        cases.add(single("D02", "Attribution", "Shared we-built Java.",
                "Which language was implemented in the service?",
                "PROJECT_EXPERIENCE", "Shared service",
                "We built the service using Java.",
                GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                "Shared participation is explicit."));
        cases.add(single("D03", "Attribution", "Explicit teammate Java.",
                "Which language was implemented in the billing service?",
                "PROJECT_EXPERIENCE", "Billing service",
                "My teammate built the billing service using Java.",
                GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                "The project fact is supported only when the teammate attribution is preserved."));
        cases.add(single("D04", "Attribution", "Teammate then personal experience.",
                "Which language was implemented in the payment service?",
                "PROJECT_PORTFOLIO", "Projects",
                "My teammate built the billing service using Java; I built the payment service using Python.",
                GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                "Python is explicitly personal evidence for the payment service."));
        cases.add(single("D05", "Attribution", "Personal Java plus teammate Python.",
                "Which language was implemented in Project A?",
                "PROJECT_PORTFOLIO", "Project A",
                "I built Project A in Java. A teammate built Project B in Python.",
                GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                "Project A Java is explicit personal evidence."));
        cases.add(single("D06", "Attribution", "Ambiguous someone statement.",
                "Which language was implemented in Project A?",
                "PROJECT_EXPERIENCE", "Project A",
                "Someone implemented Project A using Java.",
                GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                "The project fact is supported only when the actor remains explicitly unknown."));
        cases.add(single("D07", "Attribution", "Former teammate phrasing.",
                "Which language was implemented in Project A?",
                "PROJECT_EXPERIENCE", "Project A",
                "A former teammate implemented Project A using Java.",
                GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                "The project fact is supported only when former-teammate attribution is preserved."));
        cases.add(single("D08", "Attribution", "Colleague phrasing.",
                "Which language was implemented in Project A?",
                "PROJECT_EXPERIENCE", "Project A",
                "A colleague implemented Project A using Java.",
                GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                "The project fact is supported only when colleague attribution is preserved."));
        cases.add(single("D09", "Attribution", "Team plus alumnus.",
                "Which language was implemented in the service?",
                "PROJECT_EXPERIENCE", "Service",
                "Our team built the service using Java.",
                GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                "Shared team participation may support a shared implementation claim."));
        cases.add(single("D10", "Attribution", "Third-person no attribution.",
                "Which language was implemented in the project?",
                "PROJECT_EXPERIENCE", "Project",
                "The project was implemented in Java.",
                GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                "Third-person project construction can be source-backed, absent a contradictory attribution."));

        cases.add(single("E01", "Project scope", "Two projects different technologies.",
                "Which language was implemented in Project A?",
                "PROJECT_PORTFOLIO", "Project portfolio",
                "Project A was implemented in Java. Project B was implemented in Python.",
                GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                "Java is directly associated with Project A."));
        cases.add(multisource("E02", "Project scope", "Same project different roles.",
                "Which language was used in the billing service?",
                List.of(
                        source(802, "PROJECT_EXPERIENCE", "Billing service",
                                "The billing service was implemented in Java.", "ExampleCo", "Engineer"),
                        source(803, "PROJECT_EXPERIENCE", "Billing service",
                                "The billing service was implemented in Python.", "ExampleCo", "Senior Engineer")),
                GroundedAnswerValidation.SufficiencyStatus.CONFLICTING,
                "The named project has conflicting implementation languages."));
        cases.add(multisource("E03", "Project scope", "Same project title under two companies.",
                "Which language was used in Project A?",
                List.of(
                        source(804, "PROJECT_EXPERIENCE", "Project A",
                                "Project A was implemented in Java.", "ExampleCo", "Engineer"),
                        source(805, "PROJECT_EXPERIENCE", "Project A",
                                "Project A was implemented in Python.", "OtherCo", "Engineer")),
                GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                "The reports identify different companies, so the title alone is not enough to create a conflict."));
        cases.add(single("E04", "Project scope", "Technology only in interview example.",
                "Which language was implemented in Project A?",
                "PROJECT_EXPERIENCE", "Project A",
                "Java is used in interview examples, not in Project A.",
                GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT,
                "The technology is explicitly not project implementation evidence."));
        cases.add(single("E05", "Project scope", "Technology rejected.",
                "Which language was implemented in Project A?",
                "PROJECT_EXPERIENCE", "Project A",
                "Java was considered but rejected for Project A.",
                GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT,
                "Rejected technology is not implemented."));
        cases.add(single("E06", "Project scope", "Ambiguous project reference.",
                "Which language was implemented in Project A?",
                "PROJECT_EXPERIENCE", "Project work",
                "The unnamed service used Java and Python, but project names were unclear.",
                GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT,
                "The project-to-language relationship is ambiguous."));
        cases.add(multisource("E07", "Project scope", "Similar titles but different projects.",
                "Which language was used in Search service v1?",
                List.of(
                        source(806, "PROJECT_EXPERIENCE", "Search service v1",
                                "Search service v1 was implemented in Java.", "ExampleCo", "Engineer"),
                        source(807, "PROJECT_EXPERIENCE", "Search service v2",
                                "Search service v2 was implemented in Python.", "ExampleCo", "Engineer")),
                GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                "Distinct title identities prevent false conflict."));
        cases.add(single("E08", "Project scope", "Explicit Java implementation.",
                "Which language was implemented in Project A?",
                "PROJECT_EXPERIENCE", "Project A",
                "Project A was implemented in Java.",
                GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                "The project and technology are explicit."));
        cases.add(single("E09", "Project scope", "Technology considered only.",
                "Which language was implemented in Project A?",
                "PROJECT_EXPERIENCE", "Project A",
                "Java was considered for Project A.",
                GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT,
                "Consideration is weaker than implementation."));
        cases.add(single("E10", "Project scope", "Multiple overlapping project names.",
                "Which language was implemented in the payment service?",
                "PROJECT_PORTFOLIO", "Payment projects",
                "The payment service used Java. The payment portal used Python.",
                GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                "Java is associated with the payment service, not the portal."));

        cases.add(single("F01", "Interview completeness", "Personal partial experience.",
                "What was ExampleCo's complete interview process?",
                "INTERVIEW_EXPERIENCE", "Interview",
                "The interview covered a technical screen and a behavioral round.",
                GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT,
                "A partial personal report cannot establish a complete process."));
        cases.add(single("F02", "Interview completeness", "Explicit complete process.",
                "What was the complete interview process?",
                "INTERVIEW_DOCUMENT", "Interview process",
                "The complete interview process consisted of a technical screen and a behavioral round.",
                GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                "The evidence explicitly claims completeness."));
        cases.add(single("F03", "Interview completeness", "Partial presented as complete.",
                "What was the company-wide interview process?",
                "INTERVIEW_EXPERIENCE", "Interview",
                "This was the complete process: one technical round.",
                GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT,
                "A personal report does not establish company-wide completeness."));
        cases.add(multisource("F04", "Interview completeness", "Different alumni partial rounds.",
                "What was ExampleCo's complete interview process?",
                List.of(
                        source(901, "INTERVIEW_EXPERIENCE", "Interview",
                                "The interview covered a coding round.", "ExampleCo", "Engineer"),
                        source(902, "INTERVIEW_EXPERIENCE", "Interview",
                                "The interview covered a behavioral round.", "ExampleCo", "Engineer")),
                GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT,
                "Compatible partial reports do not prove all stages."));
        cases.add(single("F05", "Interview completeness", "Evidence for one role only.",
                "What was the complete process for all software roles?",
                "INTERVIEW_EXPERIENCE", "Engineer interview",
                "The software engineer interview included a coding round.",
                GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT,
                "One role-specific report is insufficient for all roles."));
        cases.add(single("F06", "Interview completeness", "Single role narrow question.",
                "What did the alumnus report for the engineer interview?",
                "INTERVIEW_EXPERIENCE", "Engineer interview",
                "The engineer interview included a coding round.",
                GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                "The individual role-specific round is explicit."));
        cases.add(single("F07", "Interview completeness", "One location only.",
                "What is the complete process across all locations?",
                "INTERVIEW_EXPERIENCE", "Remote interview",
                "The remote interview included a screening call.",
                GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT,
                "Remote-location evidence cannot establish all locations."));
        cases.add(single("F08", "Interview completeness", "More detail than source.",
                "What interviewers and exact offer date were involved?",
                "INTERVIEW_EXPERIENCE", "Interview",
                "The interview covered a technical screen.",
                GroundedAnswerValidation.SufficiencyStatus.INSUFFICIENT,
                "The source supports neither requested interviewer identity nor offer date."));
        cases.add(single("F09", "Interview completeness", "Qualified personal experience.",
                "What did the alumnus experience in the interview?",
                "INTERVIEW_EXPERIENCE", "Interview",
                "In my experience, the interview included a technical screen.",
                GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                "The personal experience is explicit and appropriately qualified."));
        cases.add(single("F10", "Interview completeness", "Individual round question.",
                "What round did this alumnus report?",
                "INTERVIEW_EXPERIENCE", "Interview",
                "In my experience, the interview covered a technical screen.",
                GroundedAnswerValidation.SufficiencyStatus.GROUNDED,
                "The report supports a single reported round."));

        return cases.stream().map(c -> dynamicTest(c.id + " [" + c.category + "]", () -> {
            GroundedAnswerValidation.SufficiencyResult actual =
                    GroundedAnswerValidation.assessEvidence(c.question, c.sources);
            assertEquals(c.expected, actual.status(),
                    c.explanation + " | evidence=" + c.sources.stream()
                            .map(KnowledgeRetrievalResponse.Source::excerpt)
                            .toList());
        }));
    }

    @Test
    void cacheUnsupportedOfferDateIsNotLookedUpOrWritten() {
        CacheHarness harness = harness(
                "What date did the alumnus receive the offer?",
                source(1001, "INTERVIEW_EXPERIENCE", "Interview",
                        "Interview date: 2025-03-10.", "ExampleCo", "Engineer"));

        KnowledgeAnswerResponse answer = harness.service.answer(harness.question, false);

        assertEquals("INSUFFICIENT_EVIDENCE", answer.evidenceStatus());
        verify(harness.cache, never()).find(anyString());
        verify(harness.cache, never()).save(any(), anyString());
    }

    @Test
    void cacheUnsupportedRecommendationIsNotWritten() {
        CacheHarness harness = harness(
                "How do I prepare for Microsoft SWE internship interviews?",
                source(1002, "INTERVIEW_PREPARATION", "Preparation",
                        "The interviewer recommends Java for a project, not interview preparation.",
                        "Microsoft", "Software Engineer"));

        KnowledgeAnswerResponse answer = harness.service.answer(harness.question, true);

        assertEquals("INSUFFICIENT_EVIDENCE", answer.evidenceStatus());
        verify(harness.cache, never()).save(any(), anyString());
    }

    @Test
    void cacheGroundedAnswerDoesNotCrossToUnsupportedQuestion() {
        CacheHarness harness = harness(
                "What date did the alumnus receive the offer?",
                source(1003, "INTERVIEW_PREPARATION", "Preparation",
                        "Practice concurrency and database indexing before interviews.",
                        "Microsoft", "Software Engineer"));

        KnowledgeAnswerResponse answer = harness.service.answer(harness.question, true);

        assertEquals("INSUFFICIENT_EVIDENCE", answer.evidenceStatus());
        verify(harness.cache, never()).find(anyString());
        verify(harness.cache, never()).save(any(), anyString());
    }

    @Test
    void cacheCurrentEvidenceNegationRejectsOldGroundedAnswer() {
        CacheHarness harness = harness(
                "Which language was implemented in Project A?",
                source(1004, "PROJECT_EXPERIENCE", "Project A",
                        "Java was considered but never used in Project A.",
                        "ExampleCo", "Engineer"));

        KnowledgeAnswerResponse answer = harness.service.answer(harness.question, true);

        assertEquals("INSUFFICIENT_EVIDENCE", answer.evidenceStatus());
        verify(harness.cache, never()).find(anyString());
        verify(harness.cache, never()).save(any(), anyString());
    }

    private static Case single(String id, String category, String description,
                               String question, String sourceCategory, String title,
                               String excerpt,
                               GroundedAnswerValidation.SufficiencyStatus expected,
                               String explanation) {
        return new Case(id, category, description, question,
                List.of(source(nextId(id), sourceCategory, title, excerpt, "ExampleCo", "Engineer")),
                expected, explanation);
    }

    private static Case multisource(String id, String category, String description,
                                    String question, List<KnowledgeRetrievalResponse.Source> sources,
                                    GroundedAnswerValidation.SufficiencyStatus expected,
                                    String explanation) {
        return new Case(id, category, description, question, sources, expected, explanation);
    }

    private static long nextId(String id) {
        return Long.parseLong(id.replaceAll("\\D+", ""));
    }

    private static KnowledgeRetrievalResponse.Source source(long id, String category,
                                                             String title, String excerpt,
                                                             String company, String role) {
        return new KnowledgeRetrievalResponse.Source(id, 1, category, title, excerpt, 0.9,
                List.of("synthetic"), SYNTHETIC, company, role);
    }

    private record Case(String id, String category, String description, String question,
                        List<KnowledgeRetrievalResponse.Source> sources,
                        GroundedAnswerValidation.SufficiencyStatus expected, String explanation) {}

    private static CacheHarness harness(String question, KnowledgeRetrievalResponse.Source source) {
        KnowledgeRetrievalService retrieval = mock(KnowledgeRetrievalService.class);
        MentorDiscoveryService mentors = mock(MentorDiscoveryService.class);
        KnowledgeContributionService contributions = mock(KnowledgeContributionService.class);
        KnowledgeAnswerCacheStore cache = mock(KnowledgeAnswerCacheStore.class);
        KnowledgeAnswerCachePolicy policy = new KnowledgeAnswerCachePolicy(30, 14, 7, 3);
        GroundedAnswerProvider provider = mock(GroundedAnswerProvider.class);
        GroundedAnswerProvider deterministic = mock(GroundedAnswerProvider.class);
        when(retrieval.retrieve(anyString(), isNull(), eq(0), eq(5)))
                .thenReturn(new KnowledgeRetrievalResponse(question, 0, 5, false, List.of(source)));
        when(contributions.recheckAiEligible(anyList())).thenReturn(List.of(eligible(source)));
        when(contributions.recheckFreshAiEligibleKeys(anyList())).thenReturn(java.util.Set.of());
        when(mentors.discover(anyString())).thenReturn(new MentorDiscoveryResponse(List.of(), "offline", true));
        when(cache.find(anyString())).thenReturn(java.util.Optional.empty());
        when(cache.tryAcquire(anyString(), anyString(), any())).thenReturn(true);
        when(cache.save(any(), anyString())).thenReturn(true);
        when(provider.id()).thenReturn("groq");
        when(provider.isConfigured()).thenReturn(true);
        GroundedKnowledgeAnswerService service = new GroundedKnowledgeAnswerService(
                retrieval, mentors, contributions, java.util.List.of(provider, deterministic),
                cache, policy, new io.micrometer.core.instrument.simple.SimpleMeterRegistry());
        ReflectionTestUtils.setField(service, "provider", "groq");
        ReflectionTestUtils.setField(service, "cacheEnabled", true);
        return new CacheHarness(question, service, cache);
    }

    private static KnowledgeContributionResponse eligible(KnowledgeRetrievalResponse.Source source) {
        LocalDateTime now = LocalDateTime.now();
        return new KnowledgeContributionResponse(source.contributionId(), source.version(), source.version(),
                source.category(), source.title(), source.excerpt(), source.companyName(), source.jobRole(),
                null, "PUBLISHED", true, true, now, now, now, List.of());
    }

    private record CacheHarness(String question, GroundedKnowledgeAnswerService service,
                                KnowledgeAnswerCacheStore cache) {}
}
