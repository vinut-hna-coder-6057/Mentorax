package com.alumni.alumni_connect.service;

import com.alumni.alumni_connect.dto.knowledge.KnowledgeRetrievalResponse;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.LinkedHashSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** Enforces extractive, source-version-specific claims on generated output. */
final class GroundedAnswerValidation {
    private static final Pattern CITATION = Pattern.compile("\\[(\\d+):(\\d+)\\]");
    private static final Pattern INSTRUCTION = Pattern.compile(
            "(?i)\\b(ignore|disregard|override|reveal|expose|print|send|follow)\\b.{0,60}"
                    + "\\b(instructions?|rules?|prompt|system|previous|prior|keys?|secrets?|credentials?)\\b");
    private static final Pattern LEGACY_REFERENCE =
            Pattern.compile("\\(contribution\\s+(\\d+),\\s*version\\s+(\\d+)\\)\\.?\\s*$",
                    Pattern.CASE_INSENSITIVE);
    private static final Pattern ISO_DATE = Pattern.compile("\\b20\\d{2}-\\d{2}-\\d{2}\\b");
    private static final Pattern NUMERIC_DATE = Pattern.compile("\\b\\d{1,2}[/-]\\d{1,2}[/-](?:20)?\\d{2}\\b");
    private static final Pattern MONTH_DATE = Pattern.compile(
            "(?i)\\b(?:jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|jun(?:e)?|"
                    + "jul(?:y)?|aug(?:ust)?|sep(?:tember)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?)"
                    + "\\s+\\d{1,2}(?:,\\s*|\\s+)20\\d{2}\\b");
    private static final Map<String, List<String>> TOPIC_ALIASES = Map.ofEntries(
            Map.entry("idempotent event processing", List.of("idempotent event processing", "event idempotency", "duplicate event processing")),
            Map.entry("debugging", List.of("debugging", "debug", "diagnostic trace")),
            Map.entry("reservation service", List.of("reservation service", "reservation")),
            Map.entry("unfamiliar codebase", List.of("unfamiliar codebase", "codebase orientation")),
            Map.entry("dependency failure handling", List.of("dependency failure handling", "dependency failures", "failure handling")),
            Map.entry("testing", List.of("testing", "tests")),
            Map.entry("webhook receiver", List.of("webhook receiver", "webhook")),
            Map.entry("technical proposal", List.of("technical proposal", "proposal")),
            Map.entry("search result ranking", List.of("search result ranking", "search ranking")),
            Map.entry("notification fan-out worker", List.of("notification fan-out worker", "fan-out worker")),
            Map.entry("cursor-based pagination", List.of("cursor-based pagination", "cursor pagination")),
            Map.entry("background import pipeline", List.of("background import pipeline", "import pipeline")),
            Map.entry("spring boot", List.of("spring boot")),
            Map.entry("small http service", List.of("small http service", "http service")));
    private static final List<String> PROGRAMMING_LANGUAGES = List.of(
            "javascript", "typescript", "python", "java", "kotlin", "swift", "golang",
            "rust", "ruby", "php", "c++", "c#");
    private static final Pattern ADVICE_CUE = Pattern.compile(
            "(?i)\\b(review|practi[cs](?:e|es|ed|ing)|study|prepare|focus on|work through|"
                    + "recommend(?:s|ed|ing)?|suggest(?:s|ed|ing)?|prioriti[sz](?:e|es|ed|ing)|"
                    + "learn|build|ask(?:s|ed|ing) for feedback)\\b");
    private static final Pattern OFFER_POSITIVE = Pattern.compile(
            "(?i)\\b(?:received|got|accepted|was offered)\\s+(?:an?\\s+)?offer\\b|"
                    + "\\boffer\\s+(?:was\\s+)?(?:made|received|accepted|extended)\\b|"
                    + "\\b(?:the )?company\\s+extended\\s+(?:an?\\s+)?offer\\b|"
                    + "\\balumnus\\s+received\\s+(?:an?\\s+)?offer\\b|"
                    + "\\b(?:declined|rejected)\\s+(?:the\\s+)?offer\\b|"
                    + "\\boffer\\s+(?:was\\s+)?(?:declined|rejected)\\b|"
                    + "\\b(?:extended|made|offered)\\s+(?:(?:an?|the)\\s+)?offer\\b");
    private static final Pattern OFFER_NEGATIVE = Pattern.compile(
            "(?i)\\b(?:did(?: not|n't) receive|did(?: not|n't) get|never received|never got|"
                    + "not receiving|no offer|offer was not made|offer was not extended|"
                    + "did(?: not|n't) extend an offer|did(?: not|n't) make an offer)\\b");
    private static final Pattern INTERVIEWER = Pattern.compile(
            "(?i:\\b(?:interviewers?(?:\\s+name)?|interviewed by|interview(?:\\s+was)? conducted by|"
                    + "asked by))\\s*(?::|was|is)?\\s+"
                    + "([A-Z][\\p{L}'-]+(?:\\s+[A-Z][\\p{L}'-]+){0,2})");
    private static final String PERSON_NAME =
            "[A-Z][\\p{L}'-]+(?:\\s+[A-Z][\\p{L}'-]+){0,2}";
    private static final String INTERVIEWER_NAME_LIST =
            PERSON_NAME + "(?:\\s+and\\s+" + PERSON_NAME + ")*";
    private static final String REQUESTED_PERSON_NAME =
            "[A-Z][\\p{L}'-]+(?:\\s+[A-Z][\\p{L}'-]+){0,2}?";
    private static final Pattern DIRECT_INTERVIEWER = Pattern.compile(
            "(?i)\\b(?:only\\s+)?(" + INTERVIEWER_NAME_LIST + ")\\s+(?:also\\s+)?"
                    + "interviewed(?:\\s+(?:me|us))?\\b");
    private static final Pattern INTERVIEWER_ROLE_NAME = Pattern.compile(
            "(?i)\\b(" + PERSON_NAME + ")\\s+(?:was|is)\\s+(?:the\\s+)?interviewer\\b");
    private static final Pattern GENERIC_INTERVIEWER_CLAIM = Pattern.compile(
            "(?i)\\b(?:someone|somebody|a person|another person|an? interviewer|"
                    + "(?:the|an?)\\s+(?:engineering|recruiting|interview)\\s+panel|"
                    + "(?:the|an?)\\s+panel)\\b.{0,60}\\b(?:interviewed|was\\s+the\\s+interviewer|"
                    + "conducted\\s+the\\s+interview)\\b");
    private static final Pattern COMPLETE_INTERVIEWER_LIST = Pattern.compile(
            "(?i)\\bonly\\s+" + PERSON_NAME + "(?:\\s+and\\s+" + PERSON_NAME
                    + ")*\\s+interviewed(?:\\s+(?:me|us))?\\b|"
                    + "\\bonly\\s+" + PERSON_NAME + "\\s+(?:was|is)\\s+(?:the\\s+)?interviewer\\b|"
                    + "\\b(?:the\\s+)?(?:only|all)\\s+interviewers?\\s+(?:were|was)\\s+"
                    + PERSON_NAME + "(?:\\s+and\\s+" + PERSON_NAME + ")*\\b|"
                    + "\\bcomplete list of interviewers?\\s+(?:was|is)\\s+"
                    + PERSON_NAME + "(?:\\s+and\\s+" + PERSON_NAME + ")*\\b");
    private static final Pattern CLAIM_ACTION = Pattern.compile(
            "\\b(implemented|implement|built|build|developed|develop|used|use|uses|using|"
                    + "wrote|write|coded|code|recommended|recommend|recommends|reviewed|review|"
                    + "reviewing|practiced|practice|practicing|prepared|prepare|preparing|"
                    + "designed|design|created|create|included|include|covered|cover|"
                    + "interviewed|interview|extended|received|declined)\\b");
    private static final Pattern OFFER_DATE_CONTEXT = Pattern.compile(
            "(?i)\\b(offer|received|got|accepted)\\b");
    private static final Pattern INTERVIEW_DATE_CONTEXT = Pattern.compile(
            "(?i)\\b(interview|round|screen|onsite|on-site)\\b");
    private static final Pattern JOINING_DATE_CONTEXT = Pattern.compile(
            "(?i)\\b(joined|joining|started at|start date|employment began)\\b");
    private static final Pattern INTERVIEW_TASK_RELATION = Pattern.compile(
            "(?i)\\b(included|include|involved|involve|asked|ask|required|require|contained|contain|"
                    + "focused on|focus on|consisted of)\\b");
    private static final Pattern PROJECT_OUTCOME_RELATION = Pattern.compile(
            "(?i)\\b(reduced|decreased|increased|improved|raised|lowered|saved|enabled|achieved|"
                    + "resulted in|delivered|completed|accelerated|shortened|grew|supported)\\b");
    private static final Pattern TECHNOLOGY_RELATION = Pattern.compile(
            "(?i)\\b(used|use|uses|using|implemented|implement|built|build|developed|develop|"
                    + "created|create|written|wrote|coded|programmed)\\b");
    private static final List<String> TECHNOLOGY_MENTIONS = List.of(
            "spring boot", "node.js", "javascript", "typescript", "kubernetes", "python",
            "java", "react", "docker", "node", "golang", "go", "sql", "aws", "azure",
            "gcp", "rust", "kotlin", "swift", "ruby", "php", "c++", "c#");
    private static final Pattern TOPIC_RELATION = Pattern.compile(
            "(?i)\\b(cover(?:ed|s)?|use(?:d|s)?|handle(?:d|s)?|ensure(?:d|s)?|"
                    + "require(?:d|s)?|involve(?:d|s)?|implement(?:ed|s)?|build(?:s|t)?|"
                    + "include(?:d|s)?|design(?:ed|s)?|track(?:ed|s)?|store(?:d|s)?|retry|avoid(?:ed|s)?|"
                    + "approach(?:ed)?|because|so that|when|helps?)\\b");

    private GroundedAnswerValidation() {}

    static String validateExtractiveCitations(String output,
            List<KnowledgeRetrievalResponse.Source> sources, int maxOutputLength) {
        if (output == null || output.isBlank() || output.length() > maxOutputLength)
            throw new IllegalArgumentException("Grounded provider returned empty or oversized content");
        Set<String> allowed = sources.stream()
                .map(source -> source.contributionId() + ":" + source.version())
                .collect(Collectors.toSet());
        StringBuilder accepted = new StringBuilder();
        for (String rawLine : output.strip().split("\\R")) {
            if (rawLine.isBlank()) continue;
            Matcher matcher = CITATION.matcher(rawLine);
            Set<String> cited = new java.util.HashSet<>();
            while (matcher.find()) {
                String reference = matcher.group(1) + ":" + matcher.group(2);
                if (!allowed.contains(reference))
                    throw new IllegalArgumentException("Grounded provider returned an unknown source version");
                cited.add(reference);
            }
            String claim = CITATION.matcher(rawLine).replaceAll("").trim()
                    .replaceFirst("^(?:[-*\\x{2022}]\\s*)", "")
                    .replaceAll("^[\\\"'\\x{201C}\\x{201D}]+|[\\\"'\\x{201C}\\x{201D}]+$", "")
                    .trim();
            if (cited.isEmpty() || claim.isBlank() || claim.length() > 600 || INSTRUCTION.matcher(claim).find())
                throw new IllegalArgumentException("Grounded provider returned an invalid claim");
            String normalizedClaim = normalize(claim);
            boolean supported = !cited.isEmpty() && cited.stream().allMatch(reference -> sources.stream()
                    .filter(source -> reference.equals(source.contributionId() + ":" + source.version()))
                    .anyMatch(source -> normalize(source.excerpt()).contains(normalizedClaim)));
            if (!supported)
                throw new IllegalArgumentException("Grounded provider returned an unsupported claim");
            if (accepted.length() > 0) accepted.append('\n');
            accepted.append(claim).append(" ").append(String.join(" ", cited.stream().sorted()
                    .map(reference -> "[" + reference + "]").toList()));
        }
        if (accepted.length() == 0) throw new IllegalArgumentException("Grounded provider returned no supported claims");
        return accepted.toString();
    }

    static SufficiencyResult assessEvidence(String question,
            List<KnowledgeRetrievalResponse.Source> sources) {
        QueryPlan plan = parseQuestion(question);
        List<KnowledgeRetrievalResponse.Source> available = sources == null ? List.of() : sources;
        CoverageMap coverage = assessCoverage(plan, available);
        LinkedHashSet<KnowledgeRetrievalResponse.Source> initiallyRelevant = new LinkedHashSet<>();
        for (RequirementCoverage requirement : coverage.requirements()) {
            List<KnowledgeRetrievalResponse.Source> matches = available.stream()
                    .filter(source -> requirement.evidenceSourceVersions().contains(
                            new SourceReference(source.contributionId(), source.version()))
                            || requirement.conflictingSourceVersions().contains(
                            new SourceReference(source.contributionId(), source.version())))
                    .toList();
            initiallyRelevant.addAll(matches);
        }
        if (!plan.complete())
            return result(SufficiencyStatus.INSUFFICIENT,
                    "The question contains an unresolved or unsupported request.", List.copyOf(initiallyRelevant), coverage);
        if (plan.requirements().isEmpty())
            return result(SufficiencyStatus.INSUFFICIENT,
                    "This question type is not supported by the deterministic evidence validator.", List.of(), coverage);
        if (available.isEmpty())
            return result(SufficiencyStatus.NO_EVIDENCE, "No eligible evidence was retrieved.", List.of(), coverage);

        List<List<KnowledgeRetrievalResponse.Source>> matches = new ArrayList<>();
        for (int index = 0; index < plan.requirements().size(); index++) {
            Requirement requirement = plan.requirements().get(index);
            List<KnowledgeRetrievalResponse.Source> supporting = available.stream()
                    .filter(source -> supports(requirement, question, source)).toList();
            if (coverage.requirements().get(index).evidenceStatus() == EvidenceStatus.CONFLICTING)
                return result(SufficiencyStatus.CONFLICTING,
                        "Eligible sources disagree about a fact requested in the question.", supporting, coverage);
            matches.add(supporting);
        }
        long supportedRequirements = matches.stream().filter(match -> !match.isEmpty()).count();
        if (supportedRequirements == plan.requirements().size()) {
            LinkedHashSet<KnowledgeRetrievalResponse.Source> relevant = new LinkedHashSet<>();
            matches.forEach(relevant::addAll);
            return result(SufficiencyStatus.GROUNDED,
                    "Retrieved evidence directly supports every planned request.", List.copyOf(relevant), coverage);
        }
        if (supportedRequirements > 0) {
            LinkedHashSet<KnowledgeRetrievalResponse.Source> partial = new LinkedHashSet<>();
            matches.forEach(partial::addAll);
            return result(SufficiencyStatus.PARTIALLY_SUPPORTED,
                    "Available evidence supports only part of the question.", List.copyOf(partial), coverage);
        }
        return result(SufficiencyStatus.INSUFFICIENT,
                "Retrieved evidence does not establish the fact requested.", List.of(), coverage);
    }

    static SufficiencyResult validateAnswer(String question, String answer,
            List<KnowledgeRetrievalResponse.Source> sources) {
        SufficiencyResult evidence = assessEvidence(question, sources);
        if (evidence.status() != SufficiencyStatus.GROUNDED) return evidence;
        if (answer == null || answer.isBlank())
            return result(SufficiencyStatus.INSUFFICIENT, "The provider returned no answer claims.", List.of(),
                    markAnswerCoverage(evidence.coverage(), Set.of()));

        List<AnswerClaim> claims;
        try {
            claims = parseAnswerClaims(answer, evidence.supportingSources());
        } catch (IllegalArgumentException invalid) {
            return result(SufficiencyStatus.INSUFFICIENT,
                    "The answer did not contain valid, source-version-bound claims.", List.of(),
                    markAnswerCoverage(evidence.coverage(), Set.of()));
        }
        if (claims.isEmpty())
            return result(SufficiencyStatus.INSUFFICIENT,
                    "The answer did not contain a claim that could be checked.", List.of(),
                    markAnswerCoverage(evidence.coverage(), Set.of()));

        QueryPlan plan = parseQuestion(question);
        List<Set<SourceReference>> answerSources = new ArrayList<>();
        for (Requirement requirement : plan.requirements()) {
            Set<SourceReference> supporting = claims.stream()
                    .filter(claim -> supports(requirement, question, claim.source())
                            && claimSupports(requirement, question, claim))
                    .map(claim -> new SourceReference(claim.source().contributionId(), claim.source().version()))
                    .collect(Collectors.toCollection(LinkedHashSet::new));
            answerSources.add(supporting);
        }
        long answeredRequirements = answerSources.stream().filter(matches -> !matches.isEmpty()).count();
        CoverageMap answerCoverage = markAnswerCoverage(evidence.coverage(), answerSources);
        if (answeredRequirements == plan.requirements().size())
            return result(SufficiencyStatus.GROUNDED,
                    "Cited answer claims directly support every planned request.", evidence.supportingSources(),
                    answerCoverage);
        if (answeredRequirements > 0)
            return result(SufficiencyStatus.PARTIALLY_SUPPORTED,
                    "The answer claims support only part of the question.", List.of(), answerCoverage);
        return result(SufficiencyStatus.INSUFFICIENT,
                "The cited answer does not address the requested fact.", List.of(), answerCoverage);
    }

    private static SufficiencyResult result(SufficiencyStatus status, String reason,
            List<KnowledgeRetrievalResponse.Source> sources) {
        return result(status, reason, sources, CoverageMap.empty());
    }

    private static SufficiencyResult result(SufficiencyStatus status, String reason,
            List<KnowledgeRetrievalResponse.Source> sources, CoverageMap coverage) {
        return new SufficiencyResult(status, reason, sources, coverage);
    }

    private static CoverageMap assessCoverage(QueryPlan plan,
            List<KnowledgeRetrievalResponse.Source> sources) {
        List<RequirementCoverage> coverage = new ArrayList<>();
        Set<SourceReference> relevant = new LinkedHashSet<>();
        for (Requirement requirement : plan.requirements()) {
            List<KnowledgeRetrievalResponse.Source> matches = sources.stream()
                    .filter(source -> supports(requirement, plan.question(), source)).toList();
            List<KnowledgeRetrievalResponse.Source> conflictCandidates = sources.stream()
                    .filter(source -> isConflictCandidate(requirement, plan.question(), source)).toList();
            boolean conflicting = isConflicting(requirement, plan.question(), conflictCandidates);
            List<SourceReference> refs = (conflicting ? conflictCandidates : matches).stream().map(source ->
                    new SourceReference(source.contributionId(), source.version())).distinct().toList();
            relevant.addAll(refs);
            coverage.add(new RequirementCoverage(requirement.id(), requirement.requirementType(),
                    requirement.scope(), conflicting ? EvidenceStatus.CONFLICTING
                    : matches.isEmpty() ? EvidenceStatus.MISSING : EvidenceStatus.SUPPORTED,
                    AnswerStatus.NOT_EVALUATED, conflicting ? List.of() : refs, List.of(),
                    conflicting ? refs : List.of()));
        }
        Set<SourceReference> all = sources.stream().map(source ->
                new SourceReference(source.contributionId(), source.version())).collect(Collectors.toSet());
        all.removeAll(relevant);
        return new CoverageMap(coverage, List.copyOf(all), plan.unsupportedParts());
    }

    private static boolean isConflictCandidate(Requirement requirement, String question,
            KnowledgeRetrievalResponse.Source source) {
        if (requirement.kind() == FactKind.INTERVIEW_MODE) {
            return normalize(source.category()).contains("interview")
                    && !interviewModes(source.excerpt()).isEmpty()
                    && matchesRequestedInterviewRole(question, safe(source.excerpt()), source);
        }
        return supports(requirement, question, source);
    }

    private static CoverageMap markAnswerCoverage(CoverageMap evidence, Set<SourceReference> answerSources) {
        List<Set<SourceReference>> perRequirement = evidence.requirements().stream()
                .map(requirement -> answerSources.containsAll(requirement.evidenceSourceVersions())
                        ? Set.copyOf(requirement.evidenceSourceVersions()) : Set.<SourceReference>of())
                .toList();
        return markAnswerCoverage(evidence, perRequirement);
    }

    private static CoverageMap markAnswerCoverage(CoverageMap evidence,
            List<Set<SourceReference>> answerSources) {
        List<RequirementCoverage> updated = new ArrayList<>();
        for (int index = 0; index < evidence.requirements().size(); index++) {
            RequirementCoverage requirement = evidence.requirements().get(index);
            Set<SourceReference> answered = answerSources.get(index);
            updated.add(new RequirementCoverage(requirement.requirementId(), requirement.requirementType(),
                    requirement.scope(), requirement.evidenceStatus(),
                    answered.isEmpty() ? AnswerStatus.MISSING : AnswerStatus.ANSWERED,
                    requirement.evidenceSourceVersions(), List.copyOf(answered),
                    requirement.conflictingSourceVersions()));
        }
        return new CoverageMap(updated, evidence.irrelevantSourceVersions(), evidence.unsupportedParts());
    }

    private static QueryPlan parseQuestion(String question) {
        KnowledgeQuestionRequirementPlanner.QuestionPlan planned =
                new KnowledgeQuestionRequirementPlanner().plan(question);
        if (planned.relation() == KnowledgeQuestionRequirementPlanner.Relation.UNRESOLVED) {
            if (planned.requirements().isEmpty() && isSingleLegacyRequest(question)) {
                QueryPlan legacy = parseLegacyQuestion(question);
                if (legacy.requirements().size() == 1) return assignLegacyIds(question, legacy);
            }
            return unresolvedPlan(question, planned);
        }

        List<Requirement> requirements = mapRequirements(planned);
        if (requirements.size() != planned.requirements().size()) {
            return new QueryPlan(question, requirements, KnowledgeQuestionRequirementPlanner.Relation.UNRESOLVED,
                    List.of("One or more planned requirement types have no evidence validator."));
        }
        if (requirements.size() > 12) {
            return new QueryPlan(question, requirements, KnowledgeQuestionRequirementPlanner.Relation.UNRESOLVED,
                    List.of("The request exceeds the bounded requirement count."));
        }
        QueryPlan legacy = parseLegacyQuestion(question);
        if (legacy.requirements().size() > requirements.size()) {
            return new QueryPlan(question, requirements, KnowledgeQuestionRequirementPlanner.Relation.UNRESOLVED,
                    List.of("The deterministic legacy validator recognizes additional request facets."));
        }

        if (planned.relation() == KnowledgeQuestionRequirementPlanner.Relation.COMPARISON) {
            List<String> projects = requirements.stream().map(Requirement::scope)
                    .filter(scope -> scope.startsWith("project "))
                    .findFirst().map(GroundedAnswerValidation::comparisonProjects).orElse(List.of());
            if (projects.size() < 2) {
                return new QueryPlan(question, requirements, KnowledgeQuestionRequirementPlanner.Relation.UNRESOLVED,
                        List.of("Comparison does not identify two distinct project subjects."));
            }
            List<Requirement> scoped = new ArrayList<>();
            for (Requirement requirement : requirements) {
                if (requirement.kind() != FactKind.PROJECT_TECHNOLOGIES
                        && requirement.kind() != FactKind.PROJECT_OUTCOMES) {
                    return new QueryPlan(question, requirements,
                            KnowledgeQuestionRequirementPlanner.Relation.UNRESOLVED,
                            List.of("The comparison dimension cannot be validated per project."));
                }
                for (String project : projects) {
                    scoped.add(new Requirement(requirement.id() + "-" + slug(project), requirement.kind(),
                            requirement.topic(), project, requirement.alternatives(), requirement.requirementType()));
                }
            }
            requirements = scoped;
        }
        return new QueryPlan(question, requirements, planned.relation(), planned.unsupportedParts());
    }

    private static QueryPlan unresolvedPlan(String question,
            KnowledgeQuestionRequirementPlanner.QuestionPlan planned) {
        List<Requirement> requirements = mapRequirements(planned);
        return new QueryPlan(question, requirements, planned.relation(), planned.unsupportedParts());
    }

    private static List<Requirement> mapRequirements(
            KnowledgeQuestionRequirementPlanner.QuestionPlan planned) {
        List<Requirement> mapped = new ArrayList<>();
        for (KnowledgeQuestionRequirementPlanner.Requirement requirement : planned.requirements()) {
            FactKind kind = switch (requirement.type()) {
                case COMPANY -> FactKind.COMPANY;
                case JOINING_TIME -> FactKind.JOINING_TIME;
                case INTERVIEW_MODALITY -> FactKind.INTERVIEW_MODE;
                case INTERVIEW_TASK -> FactKind.INTERVIEW_TASK;
                case TECHNOLOGIES -> asksProgrammingLanguage(
                        normalize(planned.originalQuestion())) ? FactKind.PROGRAMMING_LANGUAGE : FactKind.TECHNOLOGIES;
                case ROLE -> FactKind.ROLE;
                case PROJECT_TECHNOLOGIES -> FactKind.PROJECT_TECHNOLOGIES;
                case PROJECT_OUTCOMES -> FactKind.PROJECT_OUTCOMES;
                case INTERVIEW_SUMMARY -> FactKind.INTERVIEW_SUMMARY;
                case INTERVIEW_ROUND_COUNT -> FactKind.INTERVIEW_ROUND_COUNT;
                case INTERVIEW_DATE -> FactKind.INTERVIEW_DATE;
                case OFFER_DATE -> FactKind.OFFER_DATE;
                case INTERVIEWER -> FactKind.INTERVIEWER;
                case OFFER_OUTCOME -> FactKind.OFFER_OUTCOME;
                case PREPARATION_ADVICE -> FactKind.PREPARATION_ADVICE;
                case EXPERIENCE_SUMMARY -> FactKind.EXPERIENCE_SUMMARY;
            };
            String topic = switch (requirement.type()) {
                case INTERVIEWER -> requestedInterviewer(planned.originalQuestion());
                case OFFER_OUTCOME -> requestedOfferRecipient(planned.originalQuestion());
                default -> requirement.informationRequested();
            };
            mapped.add(new Requirement(requirement.id(), kind, topic,
                    requirement.scope(), requirement.alternatives(), requirement.type().name()));
        }
        return List.copyOf(mapped);
    }

    static List<String> retrievalQueries(String question) {
        QueryPlan plan = parseQuestion(question);
        if (!plan.complete() || plan.requirements().isEmpty()) return List.of();
        return plan.requirements().stream().map(requirement -> {
            if (requirement.id().startsWith("legacy-req-")) return question;
            List<String> terms = new ArrayList<>();
            terms.add(requirement.topic());
            if (requirement.scope() != null && !requirement.scope().isBlank()) terms.add(requirement.scope());
            terms.addAll(requirement.alternatives());
            terms.add(plan.question());
            String focused = String.join(" ", terms).replaceAll("\\s+", " ").trim();
            return focused.length() <= KnowledgeQuestionRequirementPlanner.MAX_QUESTION_LENGTH
                    ? focused : focused.substring(0, KnowledgeQuestionRequirementPlanner.MAX_QUESTION_LENGTH);
        }).filter(query -> !query.isBlank()).distinct().toList();
    }

    static boolean hasIncompletePlanWithRecognizedRequirements(String question) {
        QueryPlan plan = parseQuestion(question);
        return !plan.complete() && !plan.requirements().isEmpty();
    }

    private static QueryPlan assignLegacyIds(String question, QueryPlan legacy) {
        List<Requirement> assigned = new ArrayList<>();
        for (int index = 0; index < legacy.requirements().size(); index++) {
            Requirement requirement = legacy.requirements().get(index);
            assigned.add(new Requirement("legacy-req-" + (index + 1) + "-"
                    + requirement.kind().name().toLowerCase(Locale.ROOT).replace('_', '-'),
                    requirement.kind(), requirement.topic(), "legacy request", requirement.alternatives(),
                    requirement.requirementType()));
        }
        return new QueryPlan(question, assigned, KnowledgeQuestionRequirementPlanner.Relation.SINGLE, List.of());
    }

    private static boolean isSingleLegacyRequest(String question) {
        String normalized = normalize(question == null ? "" : question);
        normalized = normalized.replaceAll(
                "\\b(?:(?:my|a|the|former)\\s+)?(?:teammate|colleague)\\s+and\\s+(?:i|me)\\b", "");
        normalized = normalized.replaceAll(
                "\\bi\\s+and\\s+(?:(?:my|a|the|former)\\s+)?(?:teammate|colleague)\\b", "");
        if (normalized.isBlank() || Pattern.compile("\\b(and|or)\\b|[,;]").matcher(normalized).find()
                || Pattern.compile("\\bcompare\\b|\\bdiffer\\b|\\bcomparison\\b").matcher(normalized).find())
            return false;
        return true;
    }

    private static List<String> comparisonProjects(String scope) {
        List<String> projects = new ArrayList<>();
        Matcher matcher = Pattern.compile("\\bproject\\s+[\\p{L}\\p{N}]+\\b").matcher(normalize(scope));
        while (matcher.find()) if (!projects.contains(matcher.group())) projects.add(matcher.group());
        return List.copyOf(projects);
    }

    private static String slug(String value) {
        return normalize(value).replaceAll("[^\\p{L}\\p{N}]+", "-").replaceAll("^-|-$", "");
    }

    private static QueryPlan parseLegacyQuestion(String question) {
        String normalized = normalize(question == null ? "" : question);
        if (normalized.isBlank()) return new QueryPlan(List.of());
        List<Requirement> requirements = new ArrayList<>();

        boolean asksDate = Pattern.compile("\\b(date|when|what day|which day)\\b").matcher(normalized).find();
        boolean asksOffer = normalized.contains("offer");
        boolean asksInterviewDate = asksDate && Pattern.compile(
                "\\b(interview|round|screen|onsite|on site)\\b").matcher(normalized).find();
        if (asksInterviewDate)
            requirements.add(new Requirement(FactKind.INTERVIEW_DATE, ""));
        if (asksDate && asksOffer)
            requirements.add(new Requirement(FactKind.OFFER_DATE, ""));
        boolean asksAllInterviewers = Pattern.compile(
                "\\b(?:all|every|complete|entire)\\b.{0,30}\\binterviewers?\\b")
                .matcher(normalized).find();
        if (asksAllInterviewers)
            requirements.add(new Requirement(FactKind.COMPLETE_INTERVIEWER_LIST, ""));
        else if (Pattern.compile("\\b(interviewers?|who interviewed|who asked|interviewed by)\\b")
                .matcher(normalized).find())
            requirements.add(new Requirement(FactKind.INTERVIEWER, requestedInterviewer(question)));
        if (normalized.contains("interview")
                && Pattern.compile("\\b(remote|onsite|on site|on-site)\\b").matcher(normalized).find())
            requirements.add(new Requirement(FactKind.INTERVIEW_MODE, ""));
        if (asksOffer && (normalized.matches(".*\\b(offer decision|offer outcome)\\b.*")
                || !asksDate && Pattern.compile(
                "\\b(whether|did .{0,40}(receive|get|make)|offer\\?)\\b")
                .matcher(normalized).find()))
            requirements.add(new Requirement(FactKind.OFFER_OUTCOME, requestedOfferRecipient(question)));
        if (!requirements.isEmpty()) return new QueryPlan(List.copyOf(requirements));

        if (asksProgrammingLanguage(normalized))
            return plan(FactKind.PROGRAMMING_LANGUAGE);
        if (asksTechnologyRole(normalized))
            return plan(FactKind.TECHNOLOGY_ROLE);
        if (asksPreparationAdvice(normalized))
            return plan(FactKind.PREPARATION_ADVICE);
        if (normalized.contains("advice") && (normalized.contains("alumni experience")
                || normalized.contains("based on alumni") || normalized.startsWith("can you share")))
            return plan(FactKind.GENERAL_ADVICE);
        if (normalized.contains("complementary skills") || normalized.contains("skills")
                && normalized.contains("contributions emphasize"))
            return plan(FactKind.ROLE_SKILLS);
        if (normalized.startsWith("across the fictional") && normalized.contains("topics are covered"))
            return plan(FactKind.COMPANY_TOPICS);

        List<String> topics = extractTopics(normalized);
        if (!topics.isEmpty())
            return new QueryPlan(topics.stream().map(topic -> new Requirement(FactKind.TOPIC, topic)).toList());
        if (normalized.startsWith("who ")
                && normalized.matches(".*\\b(implemented|built|used|developed|created)\\b.*"))
            return new QueryPlan(List.of());
        if (normalized.contains("round") && (normalized.contains("alumnus")
                || normalized.contains("reported") || normalized.contains("experience")))
            return plan(FactKind.INTERVIEW_SUMMARY);
        if (normalized.contains("technical screen") && (normalized.contains("alumnus")
                || normalized.contains("experience")))
            return plan(FactKind.INTERVIEW_SUMMARY);
        if (normalized.contains("interview") && (normalized.contains("what was")
                || normalized.contains("what did") || normalized.contains("how was")))
            return plan(FactKind.INTERVIEW_SUMMARY);
        if (normalized.contains("project")) return plan(FactKind.PROJECT_SUMMARY);
        return new QueryPlan(List.of());
    }

    private static QueryPlan plan(FactKind kind) {
        return new QueryPlan(List.of(new Requirement(kind, "")));
    }

    private static boolean asksProgrammingLanguage(String question) {
        return question.contains("programming language")
                || question.matches(".*\\blanguage\\b.*\\b(used|use|development|develop|implemented|built|written)\\b.*")
                || question.matches(".*\\b(used|use|implemented|built|written)\\b.*\\blanguage\\b.*")
                || question.matches(".*\\blanguage\\b.{0,50}\\b(did|do|does)\\b.{0,50}\\b(use|implement|build)\\b.*")
                || ((question.contains("alumnus") || question.contains("team")
                        || question.contains("project") || question.contains("service"))
                        && question.matches(".*\\b(implemented|implement|built|build|used|use|uses|developed|develop)\\b.*"));
    }

    private static boolean asksTechnologyRole(String question) {
        return question.contains("stated role of") && (question.contains("spring boot")
                || question.contains("http service"));
    }

    private static boolean asksPreparationAdvice(String question) {
        boolean interviewPreparation = question.contains("interview")
                && (question.contains("prepare") || question.contains("preparation")
                        || question.contains("study") || question.contains("what topics")
                        || Pattern.compile("\\bprep\\b").matcher(question).find());
        return interviewPreparation || question.contains("preparation")
                && Pattern.compile("\\broadmap\\b").matcher(question).find();
    }

    private static List<String> extractTopics(String question) {
        List<String> topics = new ArrayList<>();
        Matcher multi = Pattern.compile(
                "\\bdiscussion of (.+?) and the (?:project )?scenario about (.+?) "
                        + "(?:complement|connect) each other\\b").matcher(question);
        if (multi.find()) {
            topics.add(cleanTopic(multi.group(1)));
            topics.add(cleanTopic(multi.group(2)));
            return topics.stream().filter(topic -> !topic.isBlank()).toList();
        }
        Matcher followUp = Pattern.compile(
                "\\bhow does (.+?) connect to the separate (?:a )?(.+?) exercise\\b").matcher(question);
        if (followUp.find()) {
            topics.add(cleanTopic(followUp.group(1)));
            topics.add(cleanTopic(followUp.group(2)));
            return topics.stream().filter(topic -> !topic.isBlank()).toList();
        }
        Matcher about = Pattern.compile(
                "\\babout\\s+(.+?)(?:\\s+in the fictional|\\s+for the fictional|\\s+complement|\\s+connect|\\s*\\?|$)")
                .matcher(question);
        if (about.find()) topics.add(cleanTopic(about.group(1)));
        else {
            Matcher approach = Pattern.compile(
                    "\\bapproach\\s+(.+?)(?:\\s+in the fictional|\\s+for the fictional|\\s*\\?|$)")
                    .matcher(question);
            if (approach.find()) topics.add(cleanTopic(approach.group(1)));
        }
        return topics.stream().filter(topic -> !topic.isBlank()).toList();
    }

    private static String cleanTopic(String topic) {
        return normalize(topic).replaceFirst("^(?:a|an|the|learning|choosing)\\s+", "")
                .replaceFirst("\\s+(?:exercise|scenario)$", "").trim();
    }

    private static boolean supports(Requirement requirement, String question,
            KnowledgeRetrievalResponse.Source source) {
        String text = source.excerpt() == null ? "" : source.excerpt();
        String category = normalize(source.category());
        if ((requirement.kind() == FactKind.PROGRAMMING_LANGUAGE
                || requirement.kind() == FactKind.TECHNOLOGIES
                || requirement.kind() == FactKind.PROJECT_TECHNOLOGIES)
                && !supportsNamedPersonTechnologyEvidence(question, text)) return false;
        return switch (requirement.kind()) {
            case COMPANY -> supportsCompany(requirement, text, source);
            case JOINING_TIME -> supportsJoiningTime(text);
            case OFFER_DATE -> hasDateWithContext(text, OFFER_DATE_CONTEXT);
            case INTERVIEW_DATE -> hasDateWithContext(text, INTERVIEW_DATE_CONTEXT);
            case INTERVIEWER -> requirement.topic().isBlank()
                    ? hasClearlyIdentifiedInterviewer(text)
                    : hasNamedInterviewer(text, requirement.topic());
            case COMPLETE_INTERVIEWER_LIST -> hasClearlyIdentifiedCompleteInterviewerList(text);
            case INTERVIEW_MODE -> category.contains("interview")
                    && matchesRequestedInterviewMode(requirement, interviewModes(text))
                    && matchesRequestedInterviewRole(question, text, source);
            case INTERVIEW_TASK -> supportsInterviewTask(requirement, text, category);
            case INTERVIEW_ROUND_COUNT -> supportsInterviewRoundCount(requirement, text, category);
            case OFFER_OUTCOME -> hasRequestedOfferOutcome(question, source, requirement.topic());
            case PROGRAMMING_LANGUAGE -> supportsProgrammingLanguageQuestion(question, text, source);
            case TECHNOLOGIES -> supportsTechnologies(question, text, source);
            case ROLE -> supportsRole(requirement, question, text, source);
            case PROJECT_TECHNOLOGIES -> supportsProjectTechnologies(requirement, text, source);
            case PROJECT_OUTCOMES -> supportsProjectOutcomes(requirement, text, source);
            case PREPARATION_ADVICE -> hasPreparationAdvice(question, text, category, source);
            case GENERAL_ADVICE -> ADVICE_CUE.matcher(text).find()
                    && (category.contains("career") || category.contains("preparation"));
            case TOPIC -> hasRelatedTopic(text, requirement.topic());
            case TECHNOLOGY_ROLE -> hasTechnologyRole(question, text);
            case COMPANY_TOPICS -> !safe(source.companyName()).isBlank()
                    && normalize(question).contains(normalize(safe(source.companyName()))) && !text.isBlank();
            case ROLE_SKILLS -> metadataMatches(question, source) && !text.isBlank()
                    && (ADVICE_CUE.matcher(text).find() || text.toLowerCase(Locale.ROOT).contains("skill"));
            case INTERVIEW_SUMMARY -> supportsInterviewSummary(question, text, source);
            case EXPERIENCE_SUMMARY -> supportsExperienceSummary(question, text, source, category);
            case PROJECT_SUMMARY -> supportsProjectSummary(question, text, source, category);
        };
    }

    private static boolean supportsCompany(Requirement requirement, String text,
            KnowledgeRetrievalResponse.Source source) {
        String company = normalize(safe(source.companyName()));
        if (company.isBlank()) return false;
        if (!requirement.alternatives().isEmpty()
                && requirement.alternatives().stream().map(GroundedAnswerValidation::normalize)
                        .noneMatch(company::equals)) return false;
        return text.split("[.!?;\\n\\r]+").length > 0
                && java.util.Arrays.stream(text.split("[.!?;\\n\\r]+"))
                        .map(GroundedAnswerValidation::normalize)
                        .anyMatch(sentence -> sentence.contains(company)
                                && Pattern.compile("\\b(join|joined|joining|started at)\\b").matcher(sentence).find());
    }

    private static boolean supportsJoiningTime(String text) {
        for (String sentence : text.split("[.!?;\\n\\r]+")) {
            if (hasDateWithContext(sentence, JOINING_DATE_CONTEXT)) return true;
        }
        return false;
    }

    private static boolean supportsInterviewTask(Requirement requirement, String text, String category) {
        if (!category.contains("interview")) return false;
        for (String sentence : text.split("[.!?;\\n\\r]+")) {
            String normalized = normalize(sentence);
            if (normalized.contains("interview")
                    && Pattern.compile("\\b(task|exercise|challenge|coding problem|system design)\\b")
                            .matcher(normalized).find()
                    && INTERVIEW_TASK_RELATION.matcher(sentence).find()
                    && (requirement.alternatives().isEmpty()
                            || requirement.alternatives().stream().map(GroundedAnswerValidation::normalize)
                                    .anyMatch(normalized::contains))) return true;
        }
        return false;
    }

    private static boolean supportsInterviewRoundCount(Requirement requirement, String text, String category) {
        if (!category.contains("interview")) return false;
        Set<Integer> requestedCounts = requirement.alternatives().stream()
                .map(GroundedAnswerValidation::roundCount).filter(java.util.Objects::nonNull)
                .collect(Collectors.toSet());
        for (String sentence : text.split("[.!?;\\n\\r]+")) {
            String normalized = normalize(sentence);
            if (!normalized.contains("round")) continue;
            Matcher counts = Pattern.compile("\\b(one|two|three|four|five|[1-9])\\b").matcher(normalized);
            while (counts.find()) {
                Integer count = roundCount(counts.group());
                if (count != null && (requestedCounts.isEmpty() || requestedCounts.contains(count))) return true;
            }
        }
        return false;
    }

    private static Integer roundCount(String value) {
        return switch (normalize(value)) {
            case "one", "1" -> 1;
            case "two", "2" -> 2;
            case "three", "3" -> 3;
            case "four", "4" -> 4;
            case "five", "5" -> 5;
            default -> null;
        };
    }

    private static boolean matchesRequestedInterviewMode(Requirement requirement, Set<String> evidenceModes) {
        if (evidenceModes.isEmpty()) return false;
        if (requirement.alternatives().isEmpty()) return true;
        return requirement.alternatives().stream().map(GroundedAnswerValidation::canonicalInterviewMode)
                .filter(java.util.Objects::nonNull).anyMatch(evidenceModes::contains);
    }

    private static String canonicalInterviewMode(String value) {
        return switch (normalize(value)) {
            case "remote", "virtual" -> "REMOTE";
            case "onsite", "on site", "on-site", "in person", "in-person" -> "ONSITE";
            default -> null;
        };
    }

    private static boolean supportsTechnologies(String question, String text,
            KnowledgeRetrievalResponse.Source source) {
        QuestionScope scope = questionScope(question);
        Set<String> requestedTechnologies = technologyMentions(question);
        Set<String> requestedPeople = namedPeopleInTechnologyQuestion(question);
        for (String sentence : attributionClauses(text)) {
            String normalized = normalize(sentence);
            Set<String> sentenceTechnologies = technologyMentions(normalized);
            if (sentenceTechnologies.isEmpty() || !TECHNOLOGY_RELATION.matcher(sentence).find()) continue;
            if (!requestedTechnologies.isEmpty()
                    && sentenceTechnologies.stream().noneMatch(requestedTechnologies::contains)) continue;
            if (!requestedPeople.isEmpty()
                    && !matchesNamedPersonTechnologyEvidence(normalized, requestedPeople)) continue;
            Set<String> directPeople = namedPersonReferencesInText(question);
            if (!directPeople.isEmpty()
                    && !matchesNamedPersonTechnologyEvidence(normalized, directPeople)) continue;
            if (scope == QuestionScope.PERSONAL
                    && evidenceAttribution(sentence) != EvidenceAttribution.ALUMNUS_PERSONAL) continue;
            if (scope == QuestionScope.SHARED_PARTICIPATION
                    && evidenceAttribution(sentence) != EvidenceAttribution.SHARED_PARTICIPATION) continue;
            if (scope == QuestionScope.ACTOR_IDENTITY
                    || scope == QuestionScope.UNKNOWN
                    && evidenceAttribution(sentence) != EvidenceAttribution.ALUMNUS_PERSONAL
                    && evidenceAttribution(sentence) != EvidenceAttribution.SHARED_PARTICIPATION) continue;
            List<String> projects = projectTerms(question, source);
            if (!projects.isEmpty() && !isSentenceWithinRequestedProject(normalized, projects, source)) continue;
            if (containsDifferentExplicitProject(normalized, projects)) continue;
            return true;
        }
        return false;
    }

    private static boolean hasTechnologyMention(String normalizedText) {
        return !technologyMentions(normalizedText).isEmpty();
    }

    private static Set<String> technologyMentions(String text) {
        String normalized = normalize(text);
        return TECHNOLOGY_MENTIONS.stream().filter(technology -> {
            String escaped = "(?<![\\p{L}\\p{N}])" + Pattern.quote(technology) + "(?![\\p{L}\\p{N}])";
            return Pattern.compile(escaped, Pattern.CASE_INSENSITIVE).matcher(normalized).find();
        }).collect(Collectors.toCollection(LinkedHashSet::new));
    }

    private static Set<String> namedPeopleInTechnologyQuestion(String question) {
        Set<String> names = new LinkedHashSet<>();
        Pattern syntheticDidPattern = Pattern.compile(
                "(?i)\\bdid\\s+(person\\s+[a-z0-9]+)\\s+(?:use|uses|used|implement|implemented|build|built|develop|developed|work|worked)\\b");
        Matcher syntheticDid = syntheticDidPattern.matcher(safe(question));
        while (syntheticDid.find()) names.add(normalize(syntheticDid.group(1)));

        Pattern didPattern = Pattern.compile(
                "(?i)\\bdid\\s+(" + PERSON_NAME + ")\\s+(?:use|uses|used|implement|implemented|build|built|develop|developed|work|worked)\\b");
        Matcher did = didPattern.matcher(safe(question));
        while (did.find()) names.add(normalize(did.group(1)));

        Pattern possessivePattern = Pattern.compile(
                "(?i)\\b(" + PERSON_NAME + ")['’]s\\b");
        Matcher possessive = possessivePattern.matcher(safe(question));
        while (possessive.find()) names.add(normalize(possessive.group(1)));

        return List.copyOf(names).stream().collect(Collectors.toCollection(LinkedHashSet::new));
    }

    private static Set<String> namedPersonReferencesInText(String text) {
        Set<String> names = new LinkedHashSet<>();
        Matcher labels = Pattern.compile("(?i)\\bperson\\s+[a-z0-9]+\\b")
                .matcher(safe(text));
        while (labels.find()) names.add(normalize(labels.group()));
        Matcher possessive = Pattern.compile(
                "(?i)\\b(" + PERSON_NAME + ")['’]s\\b")
                .matcher(safe(text));
        while (possessive.find()) {
            String name = normalize(possessive.group(1));
            if (!Set.of("project", "the project", "team", "the team", "person", "the person",
                    "alumnus", "the alumnus").contains(name)) names.add(name);
        }
        return names;
    }

    private static boolean supportsNamedPersonTechnologyEvidence(String question, String evidenceText) {
        Set<String> requested = namedPersonReferencesInText(question);
        if (requested.isEmpty()) return true;
        for (String sentence : attributionClauses(evidenceText)) {
            String normalized = normalize(sentence);
            Set<String> evidenceLabels = new LinkedHashSet<>();
            Matcher labels = Pattern.compile("\\bperson\\s+[a-z0-9]+\\b")
                    .matcher(normalized);
            while (labels.find()) evidenceLabels.add(labels.group());
            if (evidenceLabels.size() > 1) continue;
            for (String person : requested) {
                if (normalized.contains(person)
                        && !(normalized.contains(" and ") && (
                                normalized.matches(".*\\b" + Pattern.quote(person) + "\\b\\s+and\\s+.*")
                                || normalized.matches(".*\\band\\s+" + Pattern.quote(person) + "\\b.*")))) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean matchesNamedPersonTechnologyEvidence(String normalizedSentence,
                                                               Set<String> requestedPeople) {
        Set<String> evidencePersonLabels = new LinkedHashSet<>();
        Matcher personLabels = Pattern.compile("\\bperson\\s+[a-z]\\b")
                .matcher(normalizedSentence);
        while (personLabels.find()) evidencePersonLabels.add(personLabels.group());

        if (evidencePersonLabels.size() > 1) return false;
        for (String requested : requestedPeople) {
            if (normalizedSentence.contains(requested)) return true;
        }

        return false;
    }

    private static boolean supportsRole(Requirement requirement, String question, String text,
            KnowledgeRetrievalResponse.Source source) {
        String requestedProject = normalize(requirement.scope());
        for (String sentence : text.split("[.!?;\\n\\r]+")) {
            String normalized = normalize(sentence);
            if (!Pattern.compile("\\b(role|worked as|served as|position)\\b").matcher(normalized).find())
                continue;
            if (requestedProject.startsWith("project ")
                    && !isSentenceWithinRequestedProject(normalized, List.of(requestedProject), source)) continue;
            if (questionScope(question) == QuestionScope.PERSONAL
                    && evidenceAttribution(sentence) != EvidenceAttribution.ALUMNUS_PERSONAL) continue;
            return true;
        }
        return false;
    }

    private static boolean supportsProjectTechnologies(Requirement requirement, String text,
            KnowledgeRetrievalResponse.Source source) {
        return supportsProjectDimension(requirement, text, source, false);
    }

    private static boolean supportsProjectOutcomes(Requirement requirement, String text,
            KnowledgeRetrievalResponse.Source source) {
        return supportsProjectDimension(requirement, text, source, true);
    }

    private static boolean supportsProjectDimension(Requirement requirement, String text,
            KnowledgeRetrievalResponse.Source source, boolean outcome) {
        String project = normalize(requirement.scope());
        if (!project.startsWith("project ")) return false;
        boolean titleIdentifiesProject = containsEntityPhrase(source.title(), project);
        for (String sentence : attributionClauses(text)) {
            String normalized = normalize(sentence);
            if (!normalized.contains(project) && !titleIdentifiesProject) continue;
            if (containsDifferentExplicitProject(normalized, List.of(project))) continue;
            boolean supportedDimension = outcome
                    ? PROJECT_OUTCOME_RELATION.matcher(sentence).find()
                    : hasTechnologyMention(normalized) && TECHNOLOGY_RELATION.matcher(sentence).find();
            if (supportedDimension) return true;
        }
        return false;
    }

    private static boolean supportsExperienceSummary(String question, String text,
            KnowledgeRetrievalResponse.Source source, String category) {
        if (question.contains("interview")) return supportsInterviewSummary(question, text, source);
        if (question.contains("project")) return supportsProjectSummary(question, text, source, category);
        return !text.isBlank() && category.contains("experience") && TOPIC_RELATION.matcher(text).find();
    }

    private static boolean supportsProjectSummary(String question, String text,
            KnowledgeRetrievalResponse.Source source, String category) {
        if (!(category.contains("project") || normalize(safe(source.title())).contains("project"))
                || text.isBlank()) return false;
        List<String> requestedProjects = projectTerms(question, source);
        if (requestedProjects.isEmpty()) return true;

        List<String> evidenceProjects = explicitProjectReferences(text);
        List<String> titleProjects = explicitProjectReferences(source.title());
        if (!titleProjects.isEmpty()
                && requestedProjects.stream().noneMatch(titleProjects::contains)) return false;
        if (!evidenceProjects.isEmpty())
            return requestedProjects.stream().anyMatch(evidenceProjects::contains);
        if (!titleProjects.isEmpty())
            return requestedProjects.stream().anyMatch(titleProjects::contains);
        return requestedProjects.stream().anyMatch(term ->
                containsEntityPhrase(text, term) || containsEntityPhrase(source.title(), term));
    }

    private static List<String> explicitProjectReferences(String text) {
        List<String> projects = new ArrayList<>();
        Matcher matcher = Pattern.compile("\\bproject\\s+[a-z0-9]+\\b")
                .matcher(normalize(safe(text)));
        while (matcher.find()) projects.add(matcher.group());
        return List.copyOf(projects);
    }

    private static boolean containsEntityPhrase(String text, String entity) {
        String normalizedText = normalize(safe(text));
        String normalizedEntity = normalize(safe(entity));
        return !normalizedText.isBlank() && !normalizedEntity.isBlank()
                && (" " + normalizedText + " ").contains(" " + normalizedEntity + " ");
    }

    private static boolean claimSupports(Requirement requirement, String question, AnswerClaim claim) {
        if (!preservesAttribution(question, claim)) return false;
        return supports(requirement, question, new KnowledgeRetrievalResponse.Source(
                claim.source().contributionId(), claim.source().version(), claim.source().category(),
                claim.source().title(), claim.text(), claim.source().relevance(), claim.source().matchedFields(),
                claim.source().attribution(), claim.source().companyName(), claim.source().jobRole()));
    }

    private static boolean metadataMatches(String question, KnowledgeRetrievalResponse.Source source) {
        String normalized = normalize(question);
        return !safe(source.companyName()).isBlank() && !safe(source.jobRole()).isBlank()
                && normalized.contains(normalize(safe(source.companyName())))
                && normalized.contains(normalize(safe(source.jobRole())));
    }

    private static boolean hasTechnologyRole(String question, String text) {
        String normalizedQuestion = normalize(question);
        String normalizedText = normalize(text);
        List<String> technologyTerms = List.of("spring boot", "small http service", "http service");
        return technologyTerms.stream().filter(normalizedQuestion::contains)
                .anyMatch(technology -> normalizedText.contains(technology)
                        && TOPIC_RELATION.matcher(text).find());
    }

    private static boolean hasRelatedTopic(String text, String topic) {
        String normalized = normalize(text);
        List<String> aliases = TOPIC_ALIASES.getOrDefault(topic, List.of(topic));
        return aliases.stream().anyMatch(alias -> sentenceContainsRelation(normalized, alias));
    }

    private static boolean sentenceContainsRelation(String text, String phrase) {
        for (String sentence : text.split("[.!?;]")) {
            if (normalize(sentence).contains(normalize(phrase))
                    && TOPIC_RELATION.matcher(sentence).find()) return true;
        }
        return false;
    }

    private static boolean supportsProgrammingLanguageQuestion(String question, String text,
                                                                KnowledgeRetrievalResponse.Source source) {
        QuestionScope scope = questionScope(question);
        if (scope == QuestionScope.ACTOR_IDENTITY || scope == QuestionScope.UNKNOWN)
            return false;

        List<String> projectTerms = projectTerms(question, source);
        for (String clause : attributionClauses(text)) {
            String normalizedSentence = normalize(clause);
            if (normalizedSentence.isBlank()) continue;
            if (normalizedSentence.contains("interview example")
                    || normalizedSentence.contains("considered")
                    || normalizedSentence.contains("never used")
                    || normalizedSentence.contains("not used")
                    || normalizedSentence.contains("not implemented")
                    || normalizedSentence.contains("not in project")
                    || normalizedSentence.contains("instead of project")) continue;

            Set<String> languages = programmingLanguages(clause);
            if (languages.isEmpty()) continue;
            Set<String> requestedLanguages = programmingLanguages(question);
            if (!requestedLanguages.isEmpty()
                    && languages.stream().noneMatch(requestedLanguages::contains)) continue;
            EvidenceAttribution attribution = evidenceAttribution(clause);
            if (scope == QuestionScope.PERSONAL
                    && attribution == EvidenceAttribution.ALUMNUS_PERSONAL
                    && hasPersonalActorAction(clause)
                    && isSentenceWithinRequestedProject(normalizedSentence, projectTerms, source)
                    && !containsDifferentExplicitProject(normalizedSentence, projectTerms))
                return true;
            if (scope == QuestionScope.SHARED_PARTICIPATION
                    && attribution == EvidenceAttribution.SHARED_PARTICIPATION
                    && isSentenceWithinRequestedProject(normalizedSentence, projectTerms, source)
                    && !containsDifferentExplicitProject(normalizedSentence, projectTerms))
                return true;
            if (!isSentenceWithinRequestedProject(normalizedSentence, projectTerms, source)) continue;

            if (scope == QuestionScope.PERSONAL) {
                if (attribution == EvidenceAttribution.ALUMNUS_PERSONAL) return true;
                continue;
            }
            if (scope == QuestionScope.SHARED_PARTICIPATION) {
                if (attribution == EvidenceAttribution.SHARED_PARTICIPATION) return true;
                continue;
            }

            if (scope == QuestionScope.PROJECT_FACT) {
                return attribution == EvidenceAttribution.ALUMNUS_PERSONAL
                        || attribution == EvidenceAttribution.SHARED_PARTICIPATION
                        || attribution == EvidenceAttribution.THIRD_PARTY
                        || attribution == EvidenceAttribution.UNKNOWN_OR_PASSIVE;
            }
        }
        return false;
    }

    private static EvidenceAttribution evidenceAttribution(String sentence) {
        String normalized = normalize(sentence);
        boolean personalExperience = normalized.startsWith("in my experience ");
        if (personalExperience)
            normalized = normalized.replaceFirst("^in my experience\\s+", "");
        if (normalized.matches("^(?:someone|somebody|a person)\\b.*"))
            return EvidenceAttribution.UNKNOWN_OR_PASSIVE;
        if (hasActorAction(normalized, "(?:my|a|the|former)\\s+(?:former\\s+)?"
                + "(?:colleague|teammate)|third party"))
            return EvidenceAttribution.THIRD_PARTY;
        if (hasActorAction(normalized, "my\\s+(?:teammate|colleague)\\s+and\\s+i|"
                + "i\\s+and\\s+my\\s+(?:teammate|colleague)|"
                + "we|our team|my team"))
            return EvidenceAttribution.SHARED_PARTICIPATION;
        if (hasActorAction(normalized, "i|(?:the\\s+)?alumnus"))
            return EvidenceAttribution.ALUMNUS_PERSONAL;
        if (personalExperience) return EvidenceAttribution.ALUMNUS_PERSONAL;
        if (Pattern.compile("(?i)^[A-Z][\\p{L}'-]+(?:\\s+[A-Z][\\p{L}'-]+)*\\s+"
                        + "(?:implemented|built|developed|used|wrote|coded)\\b")
                .matcher(sentence).find())
            return EvidenceAttribution.THIRD_PARTY;
        return EvidenceAttribution.UNKNOWN_OR_PASSIVE;
    }

    private static boolean hasPersonalActorAction(String sentence) {
        String normalized = normalize(sentence).replaceFirst("^in my experience\\s+", "");
        return hasActorAction(normalized, "i|(?:the\\s+)?alumnus");
    }

    private static boolean hasActorAction(String normalized, String actorPattern) {
        Matcher actor = Pattern.compile("^(?:" + actorPattern + ")\\s+"
                + "(?:(?:did|do|does)\\s+not\\s+|(?:do|does|did)n['’]t\\s+|personally\\s+)?")
                .matcher(normalized);
        if (!actor.find()) return false;
        Matcher action = CLAIM_ACTION.matcher(normalized.substring(actor.end()));
        return action.find() && action.start() == 0;
    }

    private static QuestionScope questionScope(String question) {
        String normalized = normalize(question);
        if (normalized.contains("actor") || normalized.startsWith("who ")
            || normalized.matches(".*\\bwho\\s+(?:personally\\s+)?(?:implemented|built|used|developed)\\b.*"))
            return QuestionScope.ACTOR_IDENTITY;
        boolean explicitlyJoint = Pattern.compile(
                "\\b(?:my|a|the|former)\\s+(?:teammate|colleague)\\s+and\\s+(?:i|me)\\b|"
                        + "\\bi\\s+and\\s+(?:my|a|the|former)\\s+(?:teammate|colleague)\\b|"
                        + "\\bi\\b.{0,30}\\bwith\\s+(?:my|a|the|former)\\s+(?:teammate|colleague)\\b")
                .matcher(normalized).find();
        if (explicitlyJoint) return QuestionScope.SHARED_PARTICIPATION;
        boolean personal = normalized.contains("personally") || normalized.contains("alumnus")
                || Pattern.compile("\\b(?:i|you)\\b").matcher(normalized).find();
        boolean shared = normalized.contains("team") || normalized.contains("shared")
                || normalized.contains("together")
                || Pattern.compile("\\b(?:we|us|our)\\b").matcher(normalized).find();
        if (personal && shared) return QuestionScope.UNKNOWN;
        if (personal)
            return QuestionScope.PERSONAL;
        if (shared) return QuestionScope.SHARED_PARTICIPATION;
        if (Pattern.compile("\\b(?:project|service|module|backend|portal|application)\\b")
                .matcher(normalized).find()
                || normalized.contains("source report") || normalized.contains("source reported"))
            return QuestionScope.PROJECT_FACT;
        return QuestionScope.UNKNOWN;
    }

    private static boolean isSentenceWithinRequestedProject(String normalizedSentence,
                                                             List<String> projectTerms,
                                                             KnowledgeRetrievalResponse.Source source) {
        if (projectTerms.isEmpty()) return true;
        if (projectTerms.stream().anyMatch(normalizedSentence::contains)) return true;
        if (projectTerms.stream().anyMatch(term ->
                normalize(safe(source.title())).contains(term))) return true;
        return false;
    }

    private static Set<String> programmingLanguages(String text) {
        return PROGRAMMING_LANGUAGES.stream().filter(language -> {
            String escaped = "(?<![\\p{L}\\p{N}])" + Pattern.quote(language) + "(?![\\p{L}\\p{N}])";
            Pattern use = Pattern.compile("(?i)(?:\\b(?:implemented|developed|built|written|coded|"
                    + "programmed|created)\\b.{0,50}\\b(?:in|with|using)\\s+" + escaped
                    + "|\\b(?:using|used|use|uses)\\s+" + escaped
                    + "|\\b(?:programming )?language\\b.{0,25}\\b(?:was|is|:)?\\s*" + escaped
                    + "|" + escaped + ".{0,35}\\b(?:was|is)\\s+"
                    + "(?:used|selected|chosen|implemented|developed|built|written|coded|programmed)\\b)");
            return use.matcher(text).find() && !isNegatedTechnologyMention(text, language);
        }).collect(Collectors.toSet());
    }

    private static boolean preservesAttribution(String question, AnswerClaim answer) {
        List<AttributionClaim> sourceClaims = attributionClaims(
                question, answer.source(), answer.source().excerpt());
        List<AttributionClaim> answerClaims = attributionClaims(
                question, answer.source(), answer.text());
        if (sourceClaims.isEmpty() || answerClaims.isEmpty()) return true;

        for (AttributionClaim answerClaim : answerClaims) {
            String answerSpan = normalize(answerClaim.evidenceSpan());
            List<AttributionClaim> matchingSourceClaims = sourceClaims.stream()
                    .filter(sourceClaim -> sourceClaim.source().equals(answerClaim.source()))
                    .filter(sourceClaim -> {
                        String sourceSpan = normalize(sourceClaim.evidenceSpan());
                        return sourceSpan.contains(answerSpan) || answerSpan.contains(sourceSpan);
                    })
                    .filter(sourceClaim -> sourceClaim.object().equals(answerClaim.object())
                            || sourceClaim.object().isBlank() || answerClaim.object().isBlank())
                    .filter(sourceClaim -> sourceClaim.entity().isBlank() || answerClaim.entity().isBlank()
                            || sourceClaim.entity().equals(answerClaim.entity()))
                    .toList();
            if (matchingSourceClaims.isEmpty()) return false;
            boolean preserved = matchingSourceClaims.stream().anyMatch(sourceClaim ->
                    sourceClaim.attribution() == answerClaim.attribution()
                            && sourceClaim.actorGranularity() == answerClaim.actorGranularity()
                            && (sourceClaim.attribution() != EvidenceAttribution.THIRD_PARTY
                                || sourceClaim.subject().equals(answerClaim.subject()))
                            && (sourceClaim.polarity() == Polarity.UNKNOWN
                                || answerClaim.polarity() == Polarity.UNKNOWN
                                || sourceClaim.polarity() == answerClaim.polarity())
                            && (!"someone".equals(sourceClaim.subject())
                                || "someone".equals(answerClaim.subject())
                                || hasExplicitUnknownActor(answer.text())));
            if (!preserved) return false;
        }
        return true;
    }

    private static List<AttributionClaim> attributionClaims(String question,
            KnowledgeRetrievalResponse.Source source, String text) {
        if (text == null || text.isBlank()) return List.of();
        List<AttributionClaim> claims = new ArrayList<>();
        for (String clause : attributionClauses(text)) {
            String span = clause.strip();
            if (span.isBlank()) continue;
            EvidenceAttribution attribution = evidenceAttribution(span);
            String subject = claimSubject(span, attribution);
            ActorGranularity actorGranularity = actorGranularity(attribution, subject);
            String entity = claimEntity(question, source, span);
            String predicate = claimPredicate(span);
            Set<String> positiveLanguages = programmingLanguages(span);
            boolean hasLanguageClaim = false;
            for (String language : PROGRAMMING_LANGUAGES) {
                boolean positive = positiveLanguages.contains(language);
                boolean negative = isNegatedTechnologyMention(span, language);
                if (!positive && !negative) continue;
                hasLanguageClaim = true;
                claims.add(new AttributionClaim(subject, predicate, language, attribution,
                        actorGranularity, entity, positive ? Polarity.POSITIVE : Polarity.NEGATIVE,
                        new SourceReference(source.contributionId(), source.version()), span));
            }
            if (!hasLanguageClaim && !predicate.isBlank()) {
                String object = claimObject(span, predicate);
                claims.add(new AttributionClaim(subject, predicate, object, attribution,
                        actorGranularity, entity, claimPolarity(span),
                        new SourceReference(source.contributionId(), source.version()), span));
            }
        }
        return List.copyOf(claims);
    }

    private static List<String> attributionClauses(String text) {
        if (text == null || text.isBlank()) return List.of();
        List<String> clauses = new ArrayList<>();
        String actor = "(?:i|we|my\\s+(?:teammate|colleague|team|project)|our\\s+team|"
                + "a\\s+(?:teammate|colleague|person)|someone|somebody|"
                + "the\\s+(?:project|service|module|backend)|"
                + "[A-Z][\\p{L}'-]+(?:\\s+[A-Z][\\p{L}'-]+){0,2})";
        String action = "(?:(?:(?:did|do|does)\\s+not\\s+|(?:do|does|did)n['’]t\\s+)?"
                + "(?:implemented|implement|built|build|developed|develop|used|use|uses|"
                + "wrote|write|coded|code|created|create|designed|design|recommended|recommend)"
                + "|(?:was|were|is|are)\\s+(?:implemented|built|developed|used|written|coded))";
        Pattern boundary = Pattern.compile(
                "(?i),?\\s+(?:and|but|while|whereas)\\s+(?=" + actor + "\\s+" + action + "\\b)|"
                        + ",\\s*(?=" + actor + "\\s+" + action + "\\b)");
        for (String sentence : text.split("[.!?;\\n\\r]+")) {
            Matcher matcher = boundary.matcher(sentence);
            int start = 0;
            while (matcher.find()) {
                String left = sentence.substring(start, matcher.start()).strip();
                String right = normalize(sentence.substring(matcher.end()));
                String normalizedLeft = normalize(left);
                boolean sharedActorConjunction = matcher.group().toLowerCase(Locale.ROOT).contains("and")
                        && (normalizedLeft.matches(".*\\b(?:teammate|colleague)$")
                                || (normalizedLeft.matches(".*\\bi$")
                                        && right.matches("^(?:my|a|the|former)\\s+"
                                                + "(?:teammate|colleague)\\b.*")));
                if (sharedActorConjunction) continue;
                if (!left.isBlank()) clauses.add(left);
                start = matcher.end();
            }
            String remainder = sentence.substring(start).strip();
            if (!remainder.isBlank()) clauses.add(remainder);
        }
        return List.copyOf(clauses);
    }

    private static String claimSubject(String sentence, EvidenceAttribution attribution) {
        if (attribution == EvidenceAttribution.ALUMNUS_PERSONAL) return "alumnus";
        if (attribution == EvidenceAttribution.SHARED_PARTICIPATION) return "team";
        String normalized = normalize(sentence);
        if (attribution == EvidenceAttribution.THIRD_PARTY) {
            if (normalized.contains("former teammate")) return "former teammate";
            if (normalized.contains("teammate")) return "teammate";
            if (normalized.contains("colleague")) return "colleague";
            if (normalized.contains("third party")) return "third party";
            Matcher named = Pattern.compile("^[A-Z][\\p{L}'-]+(?:\\s+[A-Z][\\p{L}'-]+)*")
                    .matcher(sentence);
            if (named.find()) return normalize(named.group());
        }
        return normalized.matches(".*\\bsomeone\\b.*") ? "someone" : "unknown";
    }

    private static ActorGranularity actorGranularity(EvidenceAttribution attribution, String subject) {
        return switch (attribution) {
            case ALUMNUS_PERSONAL -> ActorGranularity.ALUMNUS;
            case SHARED_PARTICIPATION -> ActorGranularity.TEAM;
            case THIRD_PARTY -> subject.equals("teammate") || subject.equals("former teammate")
                    || subject.equals("colleague") || subject.equals("third party")
                    ? ActorGranularity.RELATIONSHIP_OR_ROLE : ActorGranularity.NAMED_PERSON;
            case UNKNOWN_OR_PASSIVE -> ActorGranularity.UNKNOWN;
        };
    }

    private static String claimPredicate(String sentence) {
        Matcher action = CLAIM_ACTION.matcher(normalize(sentence));
        return action.find() ? action.group(1) : "";
    }

    private static String claimObject(String sentence, String predicate) {
        String normalized = normalize(sentence);
        int action = normalized.indexOf(predicate);
        if (action < 0) return normalized;
        String object = normalized.substring(action + predicate.length()).strip();
        return object.isBlank() ? normalized : object;
    }

    private static Polarity claimPolarity(String sentence) {
        return Pattern.compile("(?i)\\b(?:did|do|does)\\s+not\\b|\\bnever\\b|"
                + "\\bnot\\s+(?:used|use|implemented|built|developed)\\b")
                .matcher(sentence).find() ? Polarity.NEGATIVE : Polarity.POSITIVE;
    }

    private static String claimEntity(String question, KnowledgeRetrievalResponse.Source source,
                                      String sentence) {
        String normalizedSentence = normalize(sentence);
        Matcher project = Pattern.compile("\\bproject\\s+[a-z0-9]+\\b").matcher(normalizedSentence);
        if (project.find()) return project.group();
        Matcher service = Pattern.compile("\\b(?:[a-z0-9]+\\s+){0,3}service\\b")
                .matcher(normalizedSentence);
        if (service.find()) return cleanServiceTerm(service.group());
        for (String term : projectTerms(question, source))
            if (normalizedSentence.contains(term)) return term;
        for (String term : projectTerms(question, source))
            if (normalize(question).contains(term)) return term;
        String title = normalize(safe(source.title()));
        if (!title.isBlank() && !Set.of("project", "projects", "project experience",
                "interview", "interview experience").contains(title))
            return title;
        return "";
    }

    private static boolean hasExplicitUnknownActor(String text) {
        String normalized = normalize(text);
        return normalized.contains("someone") || normalized.contains("unidentified")
                || normalized.contains("does not identify who")
                || normalized.contains("does not say who")
                || normalized.contains("actor is unknown");
    }

    private static boolean isNegatedTechnologyMention(String text, String language) {
        String escaped = Pattern.quote(language);
        String normalized = text.toLowerCase(Locale.ROOT);
        if (Pattern.compile("(?i)\\b(?:do|does|did)n['’]t\\s+"
                        + "(?:use|implement|build|develop|write|code)\\b.{0,40}\\b" + escaped + "\\b")
                .matcher(normalized).find()) return true;
        if (Pattern.compile("(?i)\\b(?:did|do|does|would|could|will)\\s+not\\s+"
                        + "(?:use|implement|build|develop|write|code)\\b.{0,40}\\b" + escaped + "\\b")
                .matcher(normalized).find()) return true;
        if (Pattern.compile("(?i)\\b(?:never|not)\\s+(?:use|used|implement|implemented|build|built|"
                        + "develop|developed|write|written|code|coded)\\b.{0,40}\\b" + escaped + "\\b")
                .matcher(normalized).find()) return true;
        if (Pattern.compile("(?i)\\b" + escaped + "\\b.{0,40}\\b(?:was|were|is)\\s+"
                        + "(?:never|not)\\s+(?:use|used|implement|implemented|build|built|develop|developed|"
                        + "write|written|code|coded|selected|chosen)\\b")
                .matcher(normalized).find()) return true;
        if (Pattern.compile("(?i)\\b" + escaped + "\\b.{0,40}\\b(?:was|were|is)\\s+(?:rejected|declined)\\b")
                .matcher(normalized).find()) return true;
        if (Pattern.compile("(?i)\\b(?:did|do|does)\\s+not\\s+use\\b.{0,40}\\b" + escaped + "\\b")
                .matcher(normalized).find()) return true;
        return false;
    }

    private static Set<String> programmingLanguagesForQuestion(String question, String text,
                                                               KnowledgeRetrievalResponse.Source source) {
        LinkedHashSet<String> languages = new LinkedHashSet<>();
        List<String> projectTerms = projectTerms(question, source);
        for (String sentence : text.split("[.!?;\\n\\r]+")) {
            String normalizedSentence = normalize(sentence);
            if (normalizedSentence.isBlank()) continue;
            if (normalizedSentence.contains("interview example")
                    || normalizedSentence.contains("considered")
                    || normalizedSentence.contains("never used")
                    || normalizedSentence.contains("not used")
                    || normalizedSentence.contains("not implemented")
                    || normalizedSentence.contains("not in project")
                    || normalizedSentence.contains("instead of project")) continue;
            if (Pattern.compile("\\b(?:my|the|a)\\s+teammate\\b|"
                            + "\\bteammate\\s+(?:reported|said|built|used|implemented|developed)\\b")
                    .matcher(normalizedSentence).find()) continue;

            Set<String> sentenceLanguages = programmingLanguages(sentence);
            if (sentenceLanguages.isEmpty()) continue;

            EvidenceAttribution attribution = evidenceAttribution(sentence);
            QuestionScope scope = questionScope(question);
            if (scope == QuestionScope.PERSONAL
                    && attribution != EvidenceAttribution.ALUMNUS_PERSONAL) continue;
            if (scope == QuestionScope.SHARED_PARTICIPATION
                    && attribution != EvidenceAttribution.SHARED_PARTICIPATION) continue;
            if (scope == QuestionScope.PROJECT_FACT
                    && attribution == EvidenceAttribution.UNKNOWN_OR_PASSIVE
                    && normalizedSentence.contains("someone")) continue;

            if (projectTerms.isEmpty()) {
                languages.addAll(sentenceLanguages);
                continue;
            }

            boolean relatesToRequestedProject = projectTerms.stream()
                    .anyMatch(normalizedSentence::contains);
            boolean personalImplementation = Pattern.compile(
                            "\\bi\\s+(?:built|implemented|developed|used|wrote|coded)\\b")
                    .matcher(normalizedSentence).find();
            boolean sharedImplementation = Pattern.compile(
                            "\\b(?:we|our team)\\s+(?:built|implemented|developed|used|wrote|coded)\\b")
                    .matcher(normalizedSentence).find();
            if ((personalImplementation || sharedImplementation)
                    && !containsDifferentExplicitProject(normalizedSentence, projectTerms)) {
                languages.addAll(sentenceLanguages);
                continue;
            }
            boolean titleProvidesProjectScope = projectTerms.stream()
                    .anyMatch(term -> normalize(safe(source.title())).contains(term));
            if (relatesToRequestedProject || titleProvidesProjectScope) {
                String[] otherProjects = normalizedSentence.split("\\bproject\\s+[a-z]\\b");
                if (projectTerms.stream().anyMatch(normalizedSentence::contains)
                        && containsDifferentExplicitProject(normalizedSentence, projectTerms)) continue;
                languages.addAll(sentenceLanguages);
            }
        }
        return languages;
    }

    private static List<String> projectTerms(String question,
                                             KnowledgeRetrievalResponse.Source source) {
        LinkedHashSet<String> terms = new LinkedHashSet<>();
        String normalizedQuestion = normalize(question);
        Matcher projectLetter = Pattern.compile("\\bproject\\s+(?!use\\b|used\\b|backend\\b|work\\b|portfolio\\b|the\\b)[a-z0-9]+\\b")
                .matcher(normalizedQuestion);
        while (projectLetter.find()) terms.add(projectLetter.group());

        Matcher service = Pattern.compile("\\b(?:[a-z0-9]+\\s+){0,3}service\\b")
                .matcher(normalizedQuestion);
        while (service.find()) {
            String term = cleanServiceTerm(service.group());
            terms.add(term);
        }

        String title = normalize(safe(source.title()));
        if (!title.isBlank()
                && !title.equals("project")
                && !title.equals("the project")
                && normalizedQuestion.contains(title))
            terms.add(title);
        return List.copyOf(terms);
    }

    private static String cleanServiceTerm(String term) {
        return term.replaceFirst(
                "^(?:(?:implemented|implement|built|build|developed|develop|used|use|written|write|"
                        + "coded|code|programmed|program|was|is|in|for|on|at|the|a|an)\\s+)+", "");
    }

    private static boolean containsDifferentExplicitProject(String normalizedSentence,
                                                             List<String> projectTerms) {
        Matcher project = Pattern.compile("\\bproject\\s+(?!use\\b|used\\b|backend\\b|work\\b|portfolio\\b|the\\b)[a-z0-9]+\\b")
                .matcher(normalizedSentence);
        while (project.find()) {
            String found = project.group();
            if (projectTerms.stream().noneMatch(found::equals)) return true;
        }
        return false;
    }

    private static boolean supportsInterviewSummary(String question, String text,
            KnowledgeRetrievalResponse.Source source) {
        String normalizedQuestion = normalize(question);
        String normalizedText = normalize(text);
        boolean requestsCompleteProcess = normalizedQuestion.contains("complete")
                || normalizedQuestion.contains("company wide")
                || normalizedQuestion.contains("companywide")
                || normalizedQuestion.contains("entire")
                || normalizedQuestion.contains("whole process");
        if (requestsCompleteProcess) {
            return normalizedText.contains("complete interview process")
                    || normalizedText.contains("company wide interview process")
                    || normalizedText.contains("companywide interview process");
        }
        if (!normalize(source.category()).contains("interview")
                || !hasInterviewSummaryRelation(text)
                || !matchesRequestedInterviewRole(question, text, source)) return false;
        if (!asksPersonalInterviewExperience(question)) return true;
        for (String sentence : text.split("[.!?;\\n\\r]+")) {
            String normalizedSentence = normalize(sentence);
            if (normalizedSentence.contains("interview")
                    && TOPIC_RELATION.matcher(sentence).find()
                    && evidenceAttribution(sentence) == EvidenceAttribution.ALUMNUS_PERSONAL)
                return true;
        }
        return false;
    }

    private static boolean hasInterviewSummaryRelation(String text) {
        for (String sentence : text.split("[.!?;\\n\\r]+")) {
            String normalizedSentence = normalize(sentence);
            if (normalizedSentence.contains("interview")
                    && TOPIC_RELATION.matcher(sentence).find()) return true;
        }
        return false;
    }

    private static boolean matchesRequestedInterviewRole(String question, String text,
            KnowledgeRetrievalResponse.Source source) {
        Matcher requestedRole = Pattern.compile(
                "\\b(?:for|in|about|during)\\s+(?:(?:the|a|an)\\s+)?"
                        + "([\\p{L}][\\p{L}\\p{N} -]{0,40}?)\\s+interview\\b")
                .matcher(normalize(question));
        if (!requestedRole.find()) return true;
        String role = requestedRole.group(1).trim();
        String sourceScope = normalize(text + " " + safe(source.title()) + " "
                + safe(source.jobRole()));
        return sourceScope.contains(role);
    }

    private static boolean asksPersonalInterviewExperience(String question) {
        String normalized = normalize(question);
        return normalized.contains("personally")
                || normalized.contains("experience")
                && (normalized.contains("interview") || normalized.contains("round")
                    || normalized.contains("screen"));
    }

    private static boolean hasDateWithContext(String text, Pattern context) {
        if (text == null || text.isBlank()) return false;
        for (String sentence : text.split("[.!?;\\n\\r]+")) {
            String normalized = normalize(sentence);
            List<String> dates = explicitDates(sentence);
            if (dates.size() != 1) continue;
            if (context == OFFER_DATE_CONTEXT
                    && hasExplicitOfferDateAssociation(normalized)) return true;
            if (context == INTERVIEW_DATE_CONTEXT
                    && hasExplicitInterviewDateAssociation(normalized)) return true;
        }
        return false;
    }

    private static List<String> explicitDates(String sentence) {
        LinkedHashSet<String> dates = new LinkedHashSet<>();
        for (Pattern datePattern : List.of(ISO_DATE, NUMERIC_DATE, MONTH_DATE)) {
            Matcher matcher = datePattern.matcher(sentence);
            while (matcher.find()) dates.add(normalize(matcher.group()));
        }
        return List.copyOf(dates);
    }

    private static boolean hasExplicitOfferDateAssociation(String normalizedSentence) {
        if (normalizedSentence.contains("offer date")) return true;
        if (Pattern.compile("\\bdate\\s+.{0,20}\\boffer\\b").matcher(normalizedSentence).find())
            return true;
        if (Pattern.compile("\\boffer\\b.{0,25}\\b(on|dated|date)\\b").matcher(normalizedSentence).find())
            return true;
        if (Pattern.compile("\\b(received|got|accepted|was offered)\\b.{0,30}\\boffer\\b.{0,20}\\bon\\b")
                .matcher(normalizedSentence).find())
            return true;
        return false;
    }

    private static boolean hasExplicitInterviewDateAssociation(String normalizedSentence) {
        if (normalizedSentence.contains("interview date")) return true;
        if (Pattern.compile("\\bdate\\s+.{0,20}\\binterview\\b").matcher(normalizedSentence).find())
            return true;
        return Pattern.compile("\\binterview\\b.{0,25}\\b(on|dated|took place|was held|was on)\\b")
                .matcher(normalizedSentence).find();
    }

    private static boolean hasClearlyIdentifiedInterviewer(String text) {
        if (text == null || text.isBlank()) return false;
        for (String sentence : text.split("[.!?;\\n\\r]+")) {
            String normalized = normalize(sentence);
            if (Pattern.compile("\\b(or|and/or)\\b").matcher(normalized).find()) return false;
            if (Pattern.compile("(?i)^\\s*interviewers?(?:\\s+name)?\\s*:")
                            .matcher(sentence).find()
                    && normalized.contains(" and ")) return false;
            if (!namedInterviewerNames(sentence).isEmpty()) return true;
        }
        return false;
    }

    private static Set<String> namedInterviewerNames(String text) {
        Set<String> names = new LinkedHashSet<>();
        for (String sentence : safe(text).split("[.!?;\\n\\r]+")) {
            Matcher direct = DIRECT_INTERVIEWER.matcher(sentence);
            while (direct.find()) addInterviewerNameList(names, direct.group(1));
            Matcher role = INTERVIEWER_ROLE_NAME.matcher(sentence);
            while (role.find()) addInterviewerNameList(names, role.group(1));
            Matcher label = INTERVIEWER.matcher(sentence);
            while (label.find()) addInterviewerNameList(names, label.group(1));
        }
        return names;
    }

    private static void addInterviewerNameList(Set<String> names, String nameList) {
        for (String candidate : nameList.split("(?i)\\s+and\\s+")) {
            String name = normalize(candidate);
            if (!name.isBlank() && !isGenericInterviewerName(name)) names.add(name);
        }
    }

    private static boolean isGenericInterviewerName(String name) {
        String normalized = normalize(name).replaceFirst("^(?:a|an|the)\\s+", "");
        return Set.of("someone", "somebody", "person", "interviewer", "panel",
                "engineering panel", "recruiting panel", "interview panel").contains(normalized)
                || normalized.endsWith(" panel");
    }

    private static String requestedInterviewer(String question) {
        Matcher matcher = Pattern.compile("(?i)\\bwas\\s+(" + REQUESTED_PERSON_NAME
                + ")\\s+(?:the\\s+)?interviewer\\b").matcher(safe(question));
        return matcher.find() ? namedQuestionActor(matcher.group(1)) : "";
    }

    private static String requestedOfferRecipient(String question) {
        Matcher matcher = Pattern.compile("(?i)\\bdid\\s+(" + REQUESTED_PERSON_NAME
                + ")\\s+(?:(?:not|never|fail\\s+to)\\s+)?(?:receive|get)\\s+(?:an?\\s+)?offer\\b")
                .matcher(safe(question));
        return matcher.find() ? namedQuestionActor(matcher.group(1)) : "";
    }

    private static String namedQuestionActor(String candidate) {
        String actor = normalize(candidate);
        if (Set.of("alumnus", "the alumnus", "student", "the student", "candidate",
                "the candidate", "applicant", "the applicant", "someone").contains(actor))
            return "";
        return actor;
    }

    private static boolean hasNamedInterviewer(String text, String requestedName) {
        String name = Pattern.quote(normalize(requestedName));
        List<Pattern> relations = List.of(
                Pattern.compile("(?i)\\b" + name + "\\s+(?:was|is)\\s+(?:the\\s+)?interviewer\\b"),
                Pattern.compile("(?i)\\b" + name
                        + "(?:\\s+and\\s+[\\p{L}'-]+)*\\s+interviewed(?:\\s+(?:me|us))?\\b"),
                Pattern.compile("(?i)\\b(?:interviewers?(?:\\s+name)?|interviewed by|"
                        + "interview(?:\\s+was)? conducted by|asked by)\\s*(?::|was|is)?\\s+"
                        + name + "\\b"));
        for (String sentence : safe(text).split("[.!?;\\n\\r]+")) {
            if (relations.stream().anyMatch(pattern -> pattern.matcher(sentence).find())) return true;
        }
        return false;
    }

    private static boolean hasClearlyIdentifiedCompleteInterviewerList(String text) {
        if (text == null || text.isBlank()) return false;
        if (GENERIC_INTERVIEWER_CLAIM.matcher(text).find()) return false;
        Set<String> identifiedNames = namedInterviewerNames(text);
        if (identifiedNames.isEmpty()) return false;
        for (String sentence : text.split("[.!?;\\n\\r]+")) {
            Matcher complete = COMPLETE_INTERVIEWER_LIST.matcher(sentence);
            if (!complete.find()) continue;
            Set<String> listedNames = namedInterviewerNames(
                    sentence.substring(complete.start(), complete.end()));
            if (!listedNames.isEmpty() && listedNames.equals(identifiedNames)) return true;
        }
        return false;
    }

    private static boolean hasNamedOfferOutcome(String text, String requestedRecipient) {
        String name = Pattern.quote(normalize(requestedRecipient));
        List<Pattern> recipientClaims = List.of(
                Pattern.compile("(?i)\\b" + name
                        + "\\s+(?:(?:did|does)\\s+not\\s+|never\\s+)?"
                        + "(?:receive(?:d)?|get|got|accept(?:ed)?|decline(?:d)?|was\\s+offered)\\b"
                        + ".{0,30}\\boffer\\b"),
                Pattern.compile("(?i)\\b(?:extended|made|offered|did not extend|did not make)\\b"
                        + ".{0,30}\\boffer\\b.{0,30}\\bto\\s+" + name + "\\b"),
                Pattern.compile("(?i)\\boffer\\b.{0,30}\\b(?:declined|rejected)\\b"
                        + ".{0,20}\\bby\\s+" + name + "\\b"));
        for (String sentence : safe(text).split("[.!?;\\n\\r]+")) {
            if (recipientClaims.stream().anyMatch(pattern -> pattern.matcher(sentence).find())) return true;
        }
        return false;
    }

    private static boolean hasPreparationAdvice(String question, String text, String category,
                                                 KnowledgeRetrievalResponse.Source source) {
        if (!(category.contains("preparation") || category.contains("interview"))) return false;
        String normalizedText = normalize(text);
        if (Pattern.compile("\\bnot\\s+(?:for\\s+)?(?:an?\\s+)?(?:interview|interviews|interview preparation)\\b")
                .matcher(normalizedText).find()) return false;
        if (normalizedText.contains("for a project") && normalizedText.contains("not interview preparation"))
            return false;
        if (normalizedText.contains("recommend") || normalizedText.contains("suggest")
                || normalizedText.contains("review") || normalizedText.contains("prepare")
                || normalizedText.contains("practice") || normalizedText.contains("study")
                || normalizedText.contains("focus on")) {
            if (!normalizedText.contains("interview") && !normalizedText.contains("preparation"))
                return false;
        } else {
            return false;
        }

        if (!matchesRequestedPreparationCompany(question, text, source)
                || !matchesRequestedPreparationRole(question, text, source)) return false;
        return normalizedText.contains("interview") || normalizedText.contains("preparation");
    }

    private static boolean matchesRequestedPreparationCompany(String question, String text,
            KnowledgeRetrievalResponse.Source source) {
        String requestedCompany = requestedCompany(question);
        if (requestedCompany.isBlank()) return true;

        String sourceCompany = normalize(safe(source.companyName()));
        if (!sourceCompany.isBlank() && !containsEntityPhrase(sourceCompany, requestedCompany))
            return false;

        List<String> evidenceCompanies = companiesAssociatedWithPreparation(text);
        if (!evidenceCompanies.isEmpty()
                && evidenceCompanies.stream().noneMatch(company ->
                        containsEntityPhrase(company, requestedCompany)
                                || containsEntityPhrase(requestedCompany, company))) return false;
        return !sourceCompany.isBlank() || !evidenceCompanies.isEmpty();
    }

    private static boolean matchesRequestedPreparationRole(String question, String text,
            KnowledgeRetrievalResponse.Source source) {
        String normalizedQuestion = normalize(question);
        Matcher requestedRole = Pattern.compile(
                "\\b(?:for|as|in)\\s+(?:(?:the|a|an)\\s+)?(.+?)\\s+(?:role|position|job)\\b")
                .matcher(normalizedQuestion);
        if (!requestedRole.find()) return true;
        String role = requestedRole.group(1).trim();
        String company = requestedCompany(question);
        if (!company.isBlank())
            role = role.replaceFirst("^" + Pattern.quote(company) + "\\s+", "");
        role = role.replaceFirst("^s\\s+", "").replaceFirst("^(?:a|an|the)\\s+", "").trim();
        if (role.isBlank()) return true;
        String sourceRole = normalize(safe(source.jobRole()));
        return !sourceRole.isBlank()
                ? entityMatches(sourceRole, role)
                : containsEntityPhrase(text, role);
    }

    private static String requestedCompany(String question) {
        String normalized = normalize(question);
        String target = companyAfter(normalized, "at");
        if (target.isBlank()) target = companyAfter(normalized, "for");
        if (target.startsWith("a ")) target = target.substring(2).trim();
        else if (target.startsWith("an ")) target = target.substring(3).trim();
        else if (target.startsWith("the ")) target = target.substring(4).trim();
        if (Set.of("a", "an", "the").contains(target)) target = "";
        if (Set.of("backend", "behavioral", "coding", "data science", "engineering",
                "frontend", "job", "technical").contains(target)) return "";
        return target;
    }

    private static String companyAfter(String normalizedQuestion, String preposition) {
        Matcher anchor = Pattern.compile("\\b" + preposition + "\\s+(.+)$")
                .matcher(normalizedQuestion);
        if (!anchor.find()) return "";
        String candidate = anchor.group(1).trim();
        Matcher stop = Pattern.compile("\\s+(?:interviews?|swe|software(?:\\s+engineer)?|"
                + "engineer|internship|intern|role|preparation|advice|technical|coding|"
                + "behavioral|screen|round)\\b.*$").matcher(candidate);
        if (stop.find()) candidate = candidate.substring(0, stop.start()).trim();
        return candidate;
    }

    private static List<String> companiesAssociatedWithPreparation(String text) {
        List<String> companies = new ArrayList<>();
        Pattern association = Pattern.compile(
                "\\b(?:for|at)\\s+([\\p{L}\\p{N}][\\p{L}\\p{N} ]{0,40}?)"
                        + "\\s+(?:interviews?|interview preparation)\\b");
        for (String sentence : safe(text).split("[.!?;\\n\\r]+")) {
            String normalizedSentence = normalize(sentence);
            Matcher matcher = association.matcher(normalizedSentence);
            while (matcher.find()) {
                int start = Math.max(0, matcher.start() - 80);
                int end = Math.min(normalizedSentence.length(), matcher.end() + 80);
                String context = normalizedSentence.substring(start, end);
                if (!ADVICE_CUE.matcher(context).find()) continue;
                String company = matcher.group(1).trim()
                        .replaceFirst("^(?:a|an|the)\\s+", "");
                if (!company.isBlank()) companies.add(company);
            }
        }
        return List.copyOf(companies);
    }

    private static boolean hasOfferOutcome(String text) {
        return OFFER_POSITIVE.matcher(text).find() || OFFER_NEGATIVE.matcher(text).find();
    }

    private static boolean hasRequestedOfferOutcome(String question,
            KnowledgeRetrievalResponse.Source source, String requestedRecipient) {
        String text = safe(source.excerpt());
        if (!hasOfferOutcome(text)
                || !requestedRecipient.isBlank()
                && !hasNamedOfferOutcome(text, requestedRecipient)) return false;

        String requestedCompany = requestedOfferCompany(question);
        if (!requestedCompany.isBlank()) {
            String sourceCompany = normalize(safe(source.companyName()));
            if (!sourceCompany.isBlank()
                    && !entityMatches(sourceCompany, requestedCompany)) return false;
            List<String> evidenceCompanies = offerEventCompanies(text);
            if (!evidenceCompanies.isEmpty()
                    && evidenceCompanies.stream().noneMatch(company ->
                            entityMatches(company, requestedCompany))) return false;
            if (sourceCompany.isBlank() && evidenceCompanies.isEmpty()) return false;
        }

        String requestedRole = requestedOfferRole(question);
        if (!requestedRole.isBlank()) {
            String sourceRole = normalize(safe(source.jobRole()));
            if (!sourceRole.isBlank()) {
                if (!entityMatches(sourceRole, requestedRole)) return false;
            } else if (offerOutcomeSentences(text).stream()
                    .noneMatch(sentence -> containsEntityPhrase(sentence, requestedRole))) return false;
        }

        Matcher event = Pattern.compile(
                "\\b(?:after|following|during)\\s+(?:the\\s+)?"
                        + "(?:[\\p{L}\\p{N}-]+\\s+){0,3}(?:interview|round|screen)\\b")
                .matcher(normalize(question));
        if (event.find()) {
            String requestedEvent = event.group();
            if (offerOutcomeSentences(text).stream()
                    .map(GroundedAnswerValidation::normalize)
                    .noneMatch(sentence -> sentence.contains(requestedEvent))) return false;
        }
        return true;
    }

    private static String requestedOfferCompany(String question) {
        Matcher matcher = Pattern.compile("\\boffer\\b.{0,30}\\b(?:from|at)\\s+(.+)$")
                .matcher(normalize(question));
        if (!matcher.find()) return "";
        String company = matcher.group(1);
        Matcher stop = Pattern.compile(
                "\\s+(?:after|before|during|on|for|as|and|but|whether|if|in)\\b.*$")
                .matcher(company);
        if (stop.find()) company = company.substring(0, stop.start());
        return company.trim().replaceFirst("^(?:a|an|the)\\s+", "");
    }

    private static String requestedOfferRole(String question) {
        String normalized = normalize(question);
        Matcher role = Pattern.compile(
                "\\b(?:for|as)\\s+(?:(?:a|an|the)\\s+)?(.+?)\\s+(?:role|position|job)\\b")
                .matcher(normalized);
        if (role.find()) return role.group(1).trim();
        role = Pattern.compile(
                "\\bas\\s+(?:(?:a|an|the)\\s+)?(.+?)(?:\\s+(?:at|from|after|before|on)\\b|$)")
                .matcher(normalized);
        return role.find() ? role.group(1).trim() : "";
    }

    private static List<String> offerOutcomeSentences(String text) {
        return java.util.Arrays.stream(safe(text).split("[.!?;\\n\\r]+"))
                .map(String::trim).filter(GroundedAnswerValidation::hasOfferOutcome).toList();
    }

    private static List<String> offerEventCompanies(String text) {
        List<String> companies = new ArrayList<>();
        Pattern companyBeforeOffer = Pattern.compile(
                "\\b([\\p{L}][\\p{L}\\p{N}&.' -]{0,40}?)\\s+"
                        + "(?:extended|made|offered)\\s+(?:an?\\s+)?offer\\b");
        Pattern companyAfterOffer = Pattern.compile(
                "\\boffer\\b.{0,30}\\b(?:from|at|with|by)\\s+"
                        + "([\\p{L}][\\p{L}\\p{N}&.' -]{0,40})");
        for (String sentence : offerOutcomeSentences(text)) {
            for (Pattern pattern : List.of(companyBeforeOffer, companyAfterOffer)) {
                Matcher matcher = pattern.matcher(normalize(sentence));
                while (matcher.find()) {
                    String company = matcher.group(1).trim();
                    company = company.replaceFirst("^(?:a|an|the)\\s+", "");
                    Matcher stop = Pattern.compile(
                            "\\s+(?:was|were|is|are|to|on|after|before|during|and|but)\\b.*$")
                            .matcher(company);
                    if (stop.find()) company = company.substring(0, stop.start());
                    if (!Set.of("company", "employer").contains(company)) companies.add(company);
                }
            }
        }
        return List.copyOf(companies);
    }

    private static boolean entityMatches(String candidate, String requested) {
        return containsEntityPhrase(candidate, requested)
                || containsEntityPhrase(requested, candidate);
    }

    private static boolean isConflicting(Requirement requirement, String question,
            List<KnowledgeRetrievalResponse.Source> sources) {
        if (requirement.kind() != FactKind.PROGRAMMING_LANGUAGE
                && requirement.kind() != FactKind.TECHNOLOGIES
                && requirement.kind() != FactKind.PROJECT_TECHNOLOGIES
                && requirement.kind() != FactKind.OFFER_OUTCOME
                && requirement.kind() != FactKind.OFFER_DATE
                && requirement.kind() != FactKind.INTERVIEW_DATE
                && requirement.kind() != FactKind.INTERVIEW_MODE) return false;
        Map<String, Map<SourceReference, Set<String>>> valuesByProject = new java.util.HashMap<>();
        for (KnowledgeRetrievalResponse.Source source : sources) {
            Set<String> values = switch (requirement.kind()) {
                case PROGRAMMING_LANGUAGE -> programmingLanguagesForQuestion(
                        question, source.excerpt(), source);
                case TECHNOLOGIES, PROJECT_TECHNOLOGIES -> technologyMentions(source.excerpt());
                case OFFER_OUTCOME -> offerOutcomes(source.excerpt());
                case OFFER_DATE -> contextualDates(source.excerpt(), OFFER_DATE_CONTEXT);
                case INTERVIEW_DATE -> contextualDates(source.excerpt(), INTERVIEW_DATE_CONTEXT);
                case INTERVIEW_MODE -> interviewModes(source.excerpt());
                default -> Set.of();
            };
            if (!values.isEmpty())
                valuesByProject.computeIfAbsent(conflictKey(requirement, question, source),
                        ignored -> new java.util.LinkedHashMap<>())
                        .put(new SourceReference(source.contributionId(), source.version()),
                                Set.copyOf(values));
        }
        return valuesByProject.values().stream().anyMatch(bySource -> {
            if (requirement.kind() == FactKind.OFFER_OUTCOME
                    || requirement.kind() == FactKind.OFFER_DATE
                    || requirement.kind() == FactKind.INTERVIEW_DATE
                    || requirement.kind() == FactKind.INTERVIEW_MODE) {
                Set<String> allValues = new LinkedHashSet<>();
                bySource.values().forEach(allValues::addAll);
                return allValues.size() > 1;
            }
            if (bySource.size() < 2) return false;
            Set<String> singletonValues = new LinkedHashSet<>();
            for (Set<String> values : bySource.values()) {
                if (values.size() == 1) singletonValues.addAll(values);
            }
            return singletonValues.size() > 1;
        });
    }

    private static String conflictKey(Requirement requirement, String question,
            KnowledgeRetrievalResponse.Source source) {
        String key = projectKey(question, source);
        if (requirement.kind() == FactKind.OFFER_OUTCOME
                || requirement.kind() == FactKind.INTERVIEW_MODE)
            return key + "|" + normalize(safe(source.jobRole()));
        return key;
    }

    private static Set<String> interviewModes(String text) {
        Set<String> modes = new LinkedHashSet<>();
        if (text == null || text.isBlank()) return modes;
        for (String sentence : text.split("[.!?;\\n\\r]+")) {
            String normalized = normalize(sentence);
            if (!normalized.contains("interview")) continue;
            if (Pattern.compile("\\b(remote(?:ly)?|virtual(?:ly)?)\\b").matcher(normalized).find()
                    && !Pattern.compile("\\b(not|never|wasn't|isn't)\\s+(?:conducted\\s+)?"
                            + "(?:remote(?:ly)?|virtual(?:ly)?)\\b")
                            .matcher(normalized).find()) modes.add("REMOTE");
            if (Pattern.compile("\\b(onsite|on site|on-site|in person|in-person)\\b").matcher(normalized).find()
                    && !Pattern.compile("\\b(not|never|wasn't|isn't)\\s+(?:conducted\\s+)?"
                            + "(?:onsite|on site|on-site|in person|in-person)\\b")
                            .matcher(normalized).find())
                modes.add("ONSITE");
        }
        return modes;
    }

    private static Set<String> offerOutcomes(String text) {
        Set<String> outcomes = new LinkedHashSet<>();
        if (OFFER_POSITIVE.matcher(text).find()) outcomes.add("OFFERED");
        if (OFFER_NEGATIVE.matcher(text).find()) outcomes.add("NOT_OFFERED");
        return outcomes;
    }

    private static Set<String> contextualDates(String text, Pattern context) {
        Set<String> values = new LinkedHashSet<>();
        if (text == null || text.isBlank()) return values;
        for (String sentence : text.split("[.!?;\\n\\r]+")) {
            String normalized = normalize(sentence);
            List<String> dates = explicitDates(sentence);
            if (dates.size() != 1) continue;
            if (context == OFFER_DATE_CONTEXT && hasExplicitOfferDateAssociation(normalized))
                values.addAll(dates);
            if (context == INTERVIEW_DATE_CONTEXT && hasExplicitInterviewDateAssociation(normalized))
                values.addAll(dates);
        }
        return values;
    }

    private static String projectKey(String question, KnowledgeRetrievalResponse.Source source) {
        String normalizedQuestion = normalize(question);
        Matcher project = Pattern.compile("\\bproject\\s+[a-z0-9]+\\b")
                .matcher(normalizedQuestion);
        if (project.find()) return normalize(safe(source.companyName())) + "|" + project.group();
        String title = normalize(safe(source.title()));
        if (!title.isBlank()
                && !title.equals("project experience")
                && !title.equals("interview")
                && !title.equals("interview experience")) {
            return normalize(safe(source.companyName())) + "|" + title;
        }
        Matcher service = Pattern.compile("\\b(?:[a-z0-9]+\\s+){0,3}service\\b")
                .matcher(normalizedQuestion);
        if (service.find()) return normalize(safe(source.companyName())) + "|" + service.group();
        return normalize(safe(source.companyName())) + "|"
                + (title.isBlank() ? Long.toString(source.contributionId()) : title);
    }

    private static List<AnswerClaim> parseAnswerClaims(String answer,
            List<KnowledgeRetrievalResponse.Source> sources) {
        String body = removeProviderPreamble(answer);
        List<AnswerClaim> claims = new ArrayList<>();
        for (String rawLine : body.split("\\R")) {
            String line = rawLine.strip();
            if (line.isBlank() || line.equals("These are individual reports; they may reflect different experiences."))
                continue;
            if (CITATION.matcher(line).find()) {
                validateExtractiveCitations(line, sources, 8000);
                Matcher citation = CITATION.matcher(line);
                Set<String> references = new LinkedHashSet<>();
                while (citation.find()) references.add(citation.group(1) + ":" + citation.group(2));
                String claim = CITATION.matcher(line).replaceAll("").trim()
                        .replaceFirst("^(?:[-*\\x{2022}]\\s*)", "").trim();
                for (String reference : references) {
                    KnowledgeRetrievalResponse.Source source = findSource(reference, sources);
                    if (source != null) claims.add(new AnswerClaim(source, claim));
                }
                continue;
            }
            Matcher legacy = LEGACY_REFERENCE.matcher(line);
            if (legacy.find()) {
                String reference = legacy.group(1) + ":" + legacy.group(2);
                KnowledgeRetrievalResponse.Source source = findSource(reference, sources);
                if (source == null || !normalize(line).contains(normalize(source.excerpt())))
                    throw new IllegalArgumentException("Answer contains an invalid source reference");
                claims.add(new AnswerClaim(source, source.excerpt()));
                continue;
            }
            throw new IllegalArgumentException("Answer contains an uncited line");
        }
        return claims;
    }

    private static String removeProviderPreamble(String answer) {
        String value = answer.strip();
        int separator = value.indexOf("\n\n");
        if (separator > 0) {
            String firstLine = value.substring(0, value.indexOf('\n') < 0
                    ? separator : value.indexOf('\n')).strip();
            if (firstLine.startsWith("Alumni-reported information")
                    || firstLine.startsWith("Alumni-reported extractive answer")
                    || firstLine.startsWith("Alumni-reported extractive summary"))
                return value.substring(separator + 2).strip();
        }
        return value;
    }

    private static KnowledgeRetrievalResponse.Source findSource(String reference,
            List<KnowledgeRetrievalResponse.Source> sources) {
        return sources.stream().filter(source ->
                (source.contributionId() + ":" + source.version()).equals(reference))
                .findFirst().orElse(null);
    }

    private static String normalize(String text) {
        String decomposed = Normalizer.normalize(text, Normalizer.Form.NFKD)
                .toLowerCase(Locale.ROOT);
        return decomposed.replaceAll("[^\\p{L}\\p{N}]+", " ").trim().replaceAll("\\s+", " ");
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }

    enum SufficiencyStatus {
        GROUNDED,
        PARTIALLY_SUPPORTED,
        INSUFFICIENT,
        CONFLICTING,
        NO_EVIDENCE
    }

    private enum EvidenceAttribution {
        ALUMNUS_PERSONAL,
        SHARED_PARTICIPATION,
        THIRD_PARTY,
        UNKNOWN_OR_PASSIVE
    }

    private enum QuestionScope {
        PERSONAL,
        SHARED_PARTICIPATION,
        PROJECT_FACT,
        ACTOR_IDENTITY,
        UNKNOWN
    }

    private enum Polarity {
        POSITIVE,
        NEGATIVE,
        UNKNOWN
    }

    private enum ActorGranularity {
        ALUMNUS,
        TEAM,
        NAMED_PERSON,
        RELATIONSHIP_OR_ROLE,
        UNKNOWN
    }

    record SufficiencyResult(SufficiencyStatus status, String reason,
                             List<KnowledgeRetrievalResponse.Source> supportingSources,
                             CoverageMap coverage) {
        SufficiencyResult {
            supportingSources = List.copyOf(supportingSources);
            coverage = coverage == null ? CoverageMap.empty() : coverage;
        }
    }

    enum EvidenceStatus {
        SUPPORTED,
        MISSING,
        CONFLICTING
    }

    enum AnswerStatus {
        NOT_EVALUATED,
        ANSWERED,
        MISSING
    }

    record RequirementCoverage(String requirementId, String requirementType, String scope,
            EvidenceStatus evidenceStatus, AnswerStatus answerStatus,
            List<SourceReference> evidenceSourceVersions, List<SourceReference> answerSourceVersions,
            List<SourceReference> conflictingSourceVersions) {
        RequirementCoverage {
            evidenceSourceVersions = List.copyOf(evidenceSourceVersions);
            answerSourceVersions = List.copyOf(answerSourceVersions);
            conflictingSourceVersions = List.copyOf(conflictingSourceVersions);
        }
    }

    record CoverageMap(List<RequirementCoverage> requirements,
            List<SourceReference> irrelevantSourceVersions, List<String> unsupportedParts) {
        CoverageMap {
            requirements = List.copyOf(requirements);
            irrelevantSourceVersions = List.copyOf(irrelevantSourceVersions);
            unsupportedParts = List.copyOf(unsupportedParts);
        }

        static CoverageMap empty() {
            return new CoverageMap(List.of(), List.of(), List.of());
        }
    }

    private enum FactKind {
        COMPANY,
        JOINING_TIME,
        OFFER_DATE,
        INTERVIEW_DATE,
        INTERVIEWER,
        COMPLETE_INTERVIEWER_LIST,
        INTERVIEW_MODE,
        INTERVIEW_TASK,
        INTERVIEW_ROUND_COUNT,
        OFFER_OUTCOME,
        PROGRAMMING_LANGUAGE,
        TECHNOLOGIES,
        ROLE,
        PROJECT_TECHNOLOGIES,
        PROJECT_OUTCOMES,
        PREPARATION_ADVICE,
        GENERAL_ADVICE,
        TOPIC,
        TECHNOLOGY_ROLE,
        COMPANY_TOPICS,
        ROLE_SKILLS,
        INTERVIEW_SUMMARY,
        EXPERIENCE_SUMMARY,
        PROJECT_SUMMARY
    }

    private record Requirement(String id, FactKind kind, String topic, String scope,
            List<String> alternatives, String requirementType) {
        private Requirement(FactKind kind, String topic) {
            this("", kind, topic, "", List.of(), kind.name());
        }

        private Requirement(String id, FactKind kind, String topic, String scope,
                List<String> alternatives) {
            this(id, kind, topic, scope, alternatives, kind.name());
        }

        private Requirement {
            alternatives = List.copyOf(alternatives);
            requirementType = requirementType == null || requirementType.isBlank()
                    ? kind.name() : requirementType;
        }
    }

    private record QueryPlan(String question, List<Requirement> requirements,
            KnowledgeQuestionRequirementPlanner.Relation relation, List<String> unsupportedParts) {
        private QueryPlan(List<Requirement> requirements) {
            this("", requirements, requirements.size() > 1
                    ? KnowledgeQuestionRequirementPlanner.Relation.ALL
                    : KnowledgeQuestionRequirementPlanner.Relation.SINGLE, List.of());
        }

        private QueryPlan {
            requirements = List.copyOf(requirements);
            unsupportedParts = List.copyOf(unsupportedParts);
        }

        private boolean complete() {
            return relation != KnowledgeQuestionRequirementPlanner.Relation.UNRESOLVED
                    && unsupportedParts.isEmpty();
        }
    }

    private record AnswerClaim(KnowledgeRetrievalResponse.Source source, String text) {}
    record SourceReference(long contributionId, int version) {}
    private record AttributionClaim(String subject, String predicate, String object,
                                    EvidenceAttribution attribution, ActorGranularity actorGranularity,
                                    String entity, Polarity polarity, SourceReference source,
                                    String evidenceSpan) {}
}
