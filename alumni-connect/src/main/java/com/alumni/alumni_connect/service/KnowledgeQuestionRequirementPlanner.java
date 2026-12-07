package com.alumni.alumni_connect.service;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Builds a bounded, deterministic plan of recognized information requests. */
public final class KnowledgeQuestionRequirementPlanner {
    public static final int MAX_QUESTION_LENGTH = 500;

    private static final String REQUEST_CUE_WORDS =
            "(?:tell me|how many|how much|what|which|when|who|where|why|did|does|was|were|is|are|has|have|can)";
    private static final Pattern REQUEST_BOUNDARY = Pattern.compile(
            "(?:\\s+and\\s+|\\s*[,;?]\\s*)(?=" + REQUEST_CUE_WORDS + "\\b)");
    private static final Pattern PUNCTUATED_REQUEST_BOUNDARY = Pattern.compile(
            "\\s*[,;?]\\s*(?=" + REQUEST_CUE_WORDS + "\\b)");
    private static final Pattern OR = Pattern.compile("\\bor\\b");
    private static final Pattern INTERVIEW_MODE = Pattern.compile(
            "\\b(remote|virtual|onsite|on site|on-site|in person|in-person)\\b");
    private static final Pattern TECHNOLOGY = Pattern.compile(
            "\\b(spring boot|node\\.js|javascript|typescript|kubernetes|python|java|react|"
                    + "docker|node|golang|go|sql|aws|azure|gcp)\\b");
    private static final Pattern TECHNOLOGY_ALTERNATIVE = Pattern.compile(
            "\\b(spring boot|node\\.js|javascript|typescript|kubernetes|python|java|react|"
                    + "docker|node|golang|go|sql|aws|azure|gcp)\\s+or\\s+"
                    + "(spring boot|node\\.js|javascript|typescript|kubernetes|python|java|react|"
                    + "docker|node|golang|go|sql|aws|azure|gcp)\\b");
    private static final Pattern MODE_ALTERNATIVE = Pattern.compile(
            "\\b(remote|virtual|onsite|on site|on-site|in person|in-person)\\s+or\\s+"
                    + "(remote|virtual|onsite|on site|on-site|in person|in-person)\\b");
    private static final Pattern COMPANY_ALTERNATIVE = Pattern.compile(
            "\\b(?:join|joined|choose|chose)\\s*(?:the\\s+company\\s*)?,?\\s+"
                    + "([a-z][a-z0-9&.-]*)\\s+or\\s+([a-z][a-z0-9&.-]*)\\b");
    private static final Pattern TASK_ALTERNATIVE = Pattern.compile(
            "\\b(coding|system design|behavioral|technical|api)\\s+"
                    + "(?:task|exercise|round)?\\s+or\\s+"
                    + "(?:a\\s+)?(coding|system design|behavioral|technical|api)\\s+"
                    + "(?:task|exercise|round)?\\b");
    private static final Pattern ROUND_ALTERNATIVE = Pattern.compile(
            "\\b(one|two|three|four|five|[1-5])\\s+or\\s+"
                    + "(one|two|three|four|five|[1-5])\\s+rounds?\\b");
    private static final Pattern COMPARISON = Pattern.compile(
            "\\b(compare|compared|comparison|differ|difference between)\\b"
                    + "|\\bwhich\\b.{0,80}\\b(project|projects)\\b.{0,80}"
                    + "\\b(more|less|better|worse|higher|lower|faster|slower|longer|shorter)\\b");
    private static final Pattern PROJECT_ALTERNATIVE = Pattern.compile(
            "\\bproject\\s+[a-z0-9]+\\s+or\\s+project\\s+[a-z0-9]+\\b");
    private static final Pattern COMPARISON_CONTINUATION_CUE = Pattern.compile(
            "\\b(which|what)\\b.{0,60}\\b(more|less|better|worse|higher|lower|faster|slower|longer|shorter)\\b"
                    + "|\\b(compared|comparison|differ|difference|across|between)\\b");
    private static final Pattern UNSUPPORTED_COMPARISON_ATTRIBUTE = Pattern.compile(
            "\\b(responsibilities|responsibility|business impact|location|interviewer|"
                    + "interview task|role|when|completed|completion date|rounds?)\\b");
    private static final Pattern PROJECT_REFERENCE = Pattern.compile(
            "\\bproject\\s+(?!technologies?\\b|outcomes?\\b|results?\\b|impact\\b|"
                    + "used?\\b|uses?\\b|using\\b|built?\\b|builds?\\b|has\\b|had\\b|does\\b|did\\b|"
                    + "is\\b|was\\b|were\\b|by\\b|in\\b|with\\b|across\\b|between\\b|which\\b|more\\b|less\\b)"
                    + "[a-z0-9]+\\b");
    private static final Pattern INTERVIEW_SUMMARY = Pattern.compile(
            "\\b(what happened|what was .{0,25} interview like|describe .{0,25} interview|"
                    + "tell me about .{0,25} interview)\\b");
    private static final Pattern PREPARATION_ADVICE = Pattern.compile(
            "\\b(prepare|preparation|preparing|study|practice|prep|roadmap)\\b");
    private static final Pattern ROUND_COUNT = Pattern.compile(
            "\\b(how many|number of|count of)\\b.{0,30}\\brounds?\\b");
    private static final Pattern JOIN_TIME = Pattern.compile(
            "\\b(when|what date|which date|what day)\\b");
    private static final Pattern INTERVIEW_DATE = Pattern.compile(
            "\\b(date|when|what day|which day)\\b");
    private static final Pattern OFFER_DATE = Pattern.compile(
            "\\b(when|what date|which date|what day|which day)\\b");
    private static final Pattern INTERVIEWER = Pattern.compile(
            "\\b(who interviewed|who was the interviewer|who interviewed the|"
                    + "who asked|interviewed by)\\b");
    private static final Pattern OFFER_OUTCOME = Pattern.compile(
            "\\b(offer outcome|offer decision|whether .{0,40}offer|"
                    + "did .{0,40}(receive|get|make) .{0,20}offer)\\b");
    private static final Pattern JOIN_VERB = Pattern.compile("\\b(join|joined|joining|start|started)\\b");
    private static final String ATTRIBUTE_NAME =
            "(?:business impact|programming language|interview date|offer date|responsibilities|responsibility|"
                    + "technologies|technology|interviewer|modality|location|"
                    + "outcomes|outcome|results|result|date|role|task|exercise|challenge|impact)";
    private static final Pattern COORDINATED_ATTRIBUTE_PAIR = Pattern.compile(
            "\\b(" + ATTRIBUTE_NAME + ")\\s+and\\s+(" + ATTRIBUTE_NAME + ")\\b");
    private static final Pattern COORDINATED_ATTRIBUTE_LIST = Pattern.compile(
            "\\b(?:what|which)\\s+(?:(?:were|was|are|is)\\s+)?(?:the\\s+)?"
                    + "(.+?)(?=\\s+(?:did|does|were|was|are|is|have|had|reported|involved|used)\\b|$)");
    private static final Pattern ATTRIBUTE_ITEM = Pattern.compile("\\b(" + ATTRIBUTE_NAME + ")\\b");
    private static final Pattern ATTRIBUTE_LIST_RELATIONAL_WORD = Pattern.compile(
            "\\b(of|in|during|for|by|with|on|to)\\b");
    private static final Pattern ATTRIBUTE_WITH_UNKNOWN_RIGHT = Pattern.compile(
            "\\b(" + ATTRIBUTE_NAME + ")\\s+and\\s+"
                    + "([\\p{L}-]+(?:\\s+[\\p{L}-]+){0,2}?)"
                    + "(?:\\s+(?=(?:did|does|was|were|is|are|have|had|reported|involved)\\b)|$)");
    private static final Pattern UNKNOWN_LEFT_ATTRIBUTE = Pattern.compile(
            "\\b([\\p{L}-]+(?:\\s+[\\p{L}-]+){0,2}?)\\s+and\\s+(" + ATTRIBUTE_NAME + ")\\b");
    private static final Pattern REQUEST_CUE = Pattern.compile(
            "\\b(what|which|when|who|where|why|how many|how much)\\b");

    public QuestionPlan plan(String question) {
        if (question == null || question.isBlank()) {
            return incomplete(question, List.of(), "Question is empty.");
        }
        if (question.length() > MAX_QUESTION_LENGTH) {
            return incomplete(question, List.of(), "Question exceeds the planning length limit.");
        }

        String normalized = normalize(question);
        List<String> clauses = splitRequestClauses(normalized);
        if (clauses.size() > 1) {
            if (isComparisonRequest(clauses.get(0))) {
                Parsed comparison = parseComparison(normalized);
                if (comparison != null) {
                    return build(question, combineComparisonClauses(clauses, comparison));
                }
            }
            Parsed combined = combineRequestClauses(clauses);
            if (combined.relation() == Relation.ALL && PUNCTUATED_REQUEST_BOUNDARY.matcher(normalized).find()) {
                List<String> unsupported = new ArrayList<>(combined.unsupportedParts());
                unsupported.add("Punctuation-separated request clauses have ambiguous conjunction semantics.");
                combined = new Parsed(Relation.UNRESOLVED, combined.requirements(), unsupported);
            }
            return build(question, combined);
        }

        return build(question, parseClause(clauses.get(0), null));
    }

    private static Parsed parseComparison(String question) {
        if (!COMPARISON.matcher(question).find()) return null;
        if (!question.contains("project")) {
            return new Parsed(Relation.UNRESOLVED, List.of(),
                    List.of(question));
        }

        List<PositionedRequirement> dimensions = new ArrayList<>();
        int technologyAt = firstIndex(question, "technology", "technologies", "tech");
        if (technologyAt >= 0) {
            dimensions.add(new PositionedRequirement(technologyAt,
                    draft(RequirementType.PROJECT_TECHNOLOGIES, "technologies across the compared projects",
                            projectScope(question), List.of())));
        }
        int outcomeAt = firstIndex(question, "outcome", "outcomes", "result", "results", "impact");
        if (outcomeAt >= 0) {
            dimensions.add(new PositionedRequirement(outcomeAt,
                    draft(RequirementType.PROJECT_OUTCOMES, "outcomes across the compared projects",
                            projectScope(question), List.of())));
        }
        List<String> unsupported = new ArrayList<>();
        Matcher unsupportedAttribute = UNSUPPORTED_COMPARISON_ATTRIBUTE.matcher(question);
        while (unsupportedAttribute.find()) unsupported.add(unsupportedAttribute.group());
        if (hasUnrepresentableComparisonAlternative(question)) {
            unsupported.add("Comparison and OR relationships cannot be represented together: " + question);
        }
        if (dimensions.isEmpty()) unsupported.add(question);
        dimensions.sort(Comparator.comparingInt(PositionedRequirement::position));
        return new Parsed(unsupported.isEmpty() ? Relation.COMPARISON : Relation.UNRESOLVED,
                dimensions.stream().map(PositionedRequirement::requirement).toList(), unsupported);
    }

    private static boolean hasUnrepresentableComparisonAlternative(String question) {
        Matcher or = OR.matcher(question);
        while (or.find()) {
            Matcher projectAlternative = PROJECT_ALTERNATIVE.matcher(question);
            boolean projectSideChoice = false;
            while (projectAlternative.find()) {
                if (or.start() >= projectAlternative.start() && or.end() <= projectAlternative.end()) {
                    projectSideChoice = true;
                    break;
                }
            }
            if (!projectSideChoice) return true;
        }
        return false;
    }

    private static Parsed parseAlternative(String question, RequirementType previousType) {
        if (OR.matcher(question).results().count() != 1) return null;

        Matcher mode = MODE_ALTERNATIVE.matcher(question);
        if (mode.find() && (question.contains("interview") || isInterviewRequirement(previousType))) {
            return alternative(question, mode.start(), mode.end(), RequirementType.INTERVIEW_MODALITY,
                    "interview modality",
                    "interview", mode.group(1), mode.group(2));
        }

        Matcher technology = TECHNOLOGY_ALTERNATIVE.matcher(question);
        if (technology.find()) {
            return alternative(question, technology.start(), technology.end(),
                    RequirementType.TECHNOLOGIES, "technologies used",
                    scopeFor(RequirementType.TECHNOLOGIES, question),
                    technology.group(1), technology.group(2));
        }

        Matcher company = COMPANY_ALTERNATIVE.matcher(question);
        if (company.find() && question.contains("company")) {
            return alternative(question, company.start(), company.end(), RequirementType.COMPANY, "company joined",
                    "employment event", company.group(1), company.group(2));
        }

        Matcher task = TASK_ALTERNATIVE.matcher(question);
        if (task.find() && (question.contains("interview") || question.contains("task")
                || isInterviewRequirement(previousType))) {
            return alternative(question, task.start(), task.end(), RequirementType.INTERVIEW_TASK, "interview task",
                    "interview", task.group(1), task.group(2));
        }

        Matcher rounds = ROUND_ALTERNATIVE.matcher(question);
        if (rounds.find() && (question.contains("interview") || isInterviewRequirement(previousType))) {
            return alternative(question, rounds.start(), rounds.end(), RequirementType.INTERVIEW_ROUND_COUNT,
                    "number of interview rounds",
                    "interview", rounds.group(1), rounds.group(2));
        }
        return null;
    }

    private static Parsed alternative(String question, int alternativeStart, int alternativeEnd, RequirementType type,
            String information, String scope, String first, String second) {
        DraftRequirement alternative = draft(type, information, scope, List.of(first, second));
        List<DraftRequirement> requirements = new ArrayList<>();
        List<String> unsupported = new ArrayList<>();

        String prefix = question.substring(0, alternativeStart).strip();
        if (!prefix.isEmpty()) {
            DraftRequirement preceding = parseSingle(prefix, null);
            if (preceding != null && preceding.type() != type) {
                requirements.add(preceding);
                unsupported.add("The preceding request cannot be combined with ANY_OF semantics: " + prefix);
            } else if (preceding == null && REQUEST_CUE.matcher(prefix).find()) {
                unsupported.add("Unparsed request before the alternative: " + prefix);
            }
        }
        requirements.add(alternative);

        String remainder = question.substring(alternativeEnd).strip();
        if (!remainder.isEmpty()) {
            String additionalText = remainder.replaceFirst("^and\\s+", "").strip();
            DraftRequirement additional = attributeRequirement(additionalText, question);
            if (additional == null && looksLikeIndependentRequest(additionalText)) {
                additional = parseSingle(additionalText, type);
            }
            if (additional != null) requirements.add(additional);
            unsupported.add(additional == null
                    ? "Unparsed alternative remainder: " + remainder
                    : "The alternative and trailing request cannot be represented together: " + remainder);
        }

        return new Parsed(unsupported.isEmpty() ? Relation.ANY_OF : Relation.UNRESOLVED,
                requirements, unsupported);
    }

    private static boolean looksLikeIndependentRequest(String text) {
        return Pattern.compile("^(?:what|which|when|who|where|why|how many|how much|did|does|was|were|"
                + "is|are|has|have|can|build|built|use|used|implement|implemented)\\b").matcher(text).find();
    }

    private static Parsed combineComparisonClauses(List<String> clauses, Parsed comparison) {
        List<DraftRequirement> requirements = new ArrayList<>(comparison.requirements());
        List<String> unsupported = new ArrayList<>(comparison.unsupportedParts());
        if (comparison.relation() != Relation.COMPARISON) {
            unsupported.add(clauses.get(0));
        }

        for (int index = 1; index < clauses.size(); index++) {
            String clause = clauses.get(index);
            if (isComparisonContinuation(clause)) continue;

            Parsed additional = parseClause(clause,
                    requirements.isEmpty() ? null : requirements.get(requirements.size() - 1).type());
            requirements.addAll(additional.requirements());
            unsupported.addAll(additional.unsupportedParts().isEmpty()
                    ? List.of(clause) : additional.unsupportedParts());
            unsupported.add("Comparison and additional request relationships cannot be represented together: "
                    + clause);
        }

        Relation relation = unsupported.isEmpty() ? comparison.relation() : Relation.UNRESOLVED;
        return new Parsed(relation, requirements, unsupported);
    }

    private static boolean isComparisonRequest(String clause) {
        return COMPARISON.matcher(clause).find();
    }

    private static boolean isComparisonContinuation(String clause) {
        boolean hasComparisonDimension = firstIndex(clause, "technology", "technologies", "tech",
                "outcome", "outcomes", "result", "results", "impact") >= 0;
        boolean hasComparisonCue = COMPARISON_CONTINUATION_CUE.matcher(clause).find();
        boolean hasIndependentAttribute = Pattern.compile(
                "\\b(role|responsibilit|location|task|interviewer|company|rounds?|when|date)\\b")
                .matcher(clause).find();
        return hasComparisonDimension && hasComparisonCue && !hasIndependentAttribute;
    }

    private static Parsed combineRequestClauses(List<String> clauses) {
        List<DraftRequirement> requirements = new ArrayList<>();
        List<String> unsupported = new ArrayList<>();
        boolean hasAlternative = false;
        boolean hasComparison = false;
        boolean hasUnresolved = false;
        RequirementType previousType = null;

        for (String clause : clauses) {
            Parsed parsed = parseClause(clause, previousType);
            requirements.addAll(parsed.requirements());
            unsupported.addAll(parsed.unsupportedParts());
            hasAlternative |= parsed.relation() == Relation.ANY_OF;
            hasComparison |= parsed.relation() == Relation.COMPARISON;
            hasUnresolved |= parsed.relation() == Relation.UNRESOLVED;
            if (!parsed.requirements().isEmpty()) {
                previousType = parsed.requirements().get(parsed.requirements().size() - 1).type();
            }
        }

        if (hasAlternative || hasComparison) {
            String relationship = hasAlternative && hasComparison ? "ANY_OF and COMPARISON"
                    : hasAlternative ? "multiple ANY_OF" : "multiple COMPARISON";
            unsupported.add("Combined " + relationship
                    + " request relationships cannot be represented: " + String.join(" | ", clauses));
        }

        Relation relation = hasAlternative || hasComparison || hasUnresolved || !unsupported.isEmpty()
                ? Relation.UNRESOLVED : Relation.ALL;
        return new Parsed(relation, requirements, unsupported);
    }

    private static Parsed parseClause(String clause, RequirementType previousType) {
        Parsed comparison = parseComparison(clause);
        if (comparison != null) return comparison;

        Parsed alternative = parseAlternative(clause, previousType);
        if (alternative != null) return alternative;

        if (OR.matcher(clause).find()) {
            DraftRequirement recognized = parseSingle(clause, previousType);
            return new Parsed(Relation.UNRESOLVED,
                    recognized == null ? List.of() : List.of(recognized), List.of(clause));
        }

        Parsed attributes = parseCoordinatedAttributes(clause);
        if (attributes != null) return attributes;

        DraftRequirement requirement = parseSingle(clause, previousType);
        if (requirement == null) {
            return new Parsed(Relation.UNRESOLVED, List.of(), List.of(clause));
        }
        if (hasMultipleRequestCues(clause)) {
            return new Parsed(Relation.UNRESOLVED, List.of(requirement), List.of(clause));
        }
        String unparsedSuffix = unparsedModalitySuffix(clause, requirement.type());
        if (!unparsedSuffix.isEmpty()) {
            return new Parsed(Relation.UNRESOLVED, List.of(requirement),
                    List.of("Unparsed trailing request text: " + unparsedSuffix));
        }
        return new Parsed(Relation.SINGLE, List.of(requirement), List.of());
    }

    private static String unparsedModalitySuffix(String clause, RequirementType type) {
        if (type != RequirementType.INTERVIEW_MODALITY) return "";
        Matcher mode = INTERVIEW_MODE.matcher(clause);
        int end = -1;
        while (mode.find()) end = mode.end();
        return end < 0 ? "" : clause.substring(end).replaceAll("[.,;?]+$", "").strip();
    }

    private static Parsed parseCoordinatedAttributes(String question) {
        Parsed list = parseCoordinatedAttributeList(question);
        if (list != null) return list;

        List<PositionedRequirement> attributes = new ArrayList<>();
        List<String> unsupported = new ArrayList<>();
        Matcher pair = COORDINATED_ATTRIBUTE_PAIR.matcher(question);
        boolean foundPair = false;
        while (pair.find()) {
            foundPair = true;
            addCoordinatedAttribute(attributes, unsupported, pair.group(1), pair.start(1), question);
            addCoordinatedAttribute(attributes, unsupported, pair.group(2), pair.start(2), question);
        }

        Matcher unknownRight = ATTRIBUTE_WITH_UNKNOWN_RIGHT.matcher(question);
        while (unknownRight.find()) {
            String attribute = unknownRight.group(2).strip();
            if (attributeRequirement(attribute, question) == null
                    && unsupported.stream().noneMatch(part -> part.equals(attribute))) {
                foundPair = true;
                addCoordinatedAttribute(attributes, unsupported, unknownRight.group(1),
                        unknownRight.start(1), question);
                unsupported.add(attribute);
            }
        }

        Matcher unknownLeft = UNKNOWN_LEFT_ATTRIBUTE.matcher(question);
        while (unknownLeft.find()) {
            DraftRequirement left = attributeRequirement(unknownLeft.group(1).strip(), question);
            DraftRequirement right = attributeRequirement(unknownLeft.group(2), question);
            if (right == null) continue;
            foundPair = true;
            if (left == null) {
                unsupported.add(unknownLeft.group(1).strip());
            } else {
                attributes.add(new PositionedRequirement(unknownLeft.start(1), left));
            }
            attributes.add(new PositionedRequirement(unknownLeft.start(2), right));
        }

        if (!foundPair) return null;
        attributes.sort(Comparator.comparingInt(PositionedRequirement::position));
        List<DraftRequirement> distinct = new ArrayList<>();
        for (PositionedRequirement attribute : attributes) {
            if (distinct.stream().noneMatch(requirement ->
                    requirement.type() == attribute.requirement().type())) {
                distinct.add(attribute.requirement());
            }
        }
        return new Parsed(unsupported.isEmpty() ? Relation.ALL : Relation.UNRESOLVED,
                distinct, unsupported);
    }

    private static Parsed parseCoordinatedAttributeList(String question) {
        Matcher list = COORDINATED_ATTRIBUTE_LIST.matcher(question);
        if (!list.find()) return null;

        String content = list.group(1).strip();
        if (ATTRIBUTE_LIST_RELATIONAL_WORD.matcher(content).find()) return null;
        String[] items = content.split("\\s*,\\s*(?:and\\s+)?|\\s+and\\s+");
        if (items.length < 2) return null;

        List<DraftRequirement> requirements = new ArrayList<>();
        List<String> unsupported = new ArrayList<>();
        for (String item : items) {
            String attributeText = item.replaceFirst("^(?:the|their)\\s+", "").strip();
            Matcher attribute = ATTRIBUTE_ITEM.matcher(attributeText);
            if (!attribute.find()) {
                unsupported.add(attributeText);
                continue;
            }

            DraftRequirement requirement = attributeRequirement(attribute.group(1), question);
            if (requirement == null) {
                unsupported.add(attributeText);
            } else if (requirements.stream().noneMatch(existing ->
                    existing.type() == requirement.type())) {
                requirements.add(requirement);
            }
        }
        return new Parsed(unsupported.isEmpty() ? Relation.ALL : Relation.UNRESOLVED,
                requirements, unsupported);
    }

    private static void addCoordinatedAttribute(List<PositionedRequirement> target,
            List<String> unsupported, String attribute, int position, String question) {
        DraftRequirement requirement = attributeRequirement(attribute, question);
        if (requirement == null) {
            if (unsupported.stream().noneMatch(part -> part.equals(attribute))) unsupported.add(attribute);
            return;
        }
        target.add(new PositionedRequirement(position, requirement));
    }

    private static List<String> splitRequestClauses(String question) {
        Matcher matcher = REQUEST_BOUNDARY.matcher(question);
        List<String> clauses = new ArrayList<>();
        int previous = 0;
        while (matcher.find()) {
            String clause = question.substring(previous, matcher.start())
                    .replaceAll("[,;?]+$", "").strip();
            if (!clause.isBlank()) clauses.add(clause);
            previous = matcher.end();
        }
        String last = question.substring(previous).replaceAll("^[,;?]+", "")
                .replaceAll("[;?]+$", "").strip();
        if (!last.isBlank()) clauses.add(last);
        if (clauses.isEmpty()) {
            return List.of(question.replaceAll("[;?]+", " ").strip().replaceAll("\\s+", " "));
        }
        return List.copyOf(clauses);
    }

    private static DraftRequirement parseSingle(String clause, RequirementType previousType) {
        boolean interviewContext = clause.contains("interview") || isInterviewRequirement(previousType);
        if (INTERVIEW_SUMMARY.matcher(clause).find() && clause.contains("interview")) {
            return draft(RequirementType.INTERVIEW_SUMMARY, "interview experience", "interview", List.of());
        }
        if (ROUND_COUNT.matcher(clause).find() && interviewContext) {
            return draft(RequirementType.INTERVIEW_ROUND_COUNT, "number of interview rounds", "interview", List.of());
        }
        if (INTERVIEWER.matcher(clause).find()) {
            return draft(RequirementType.INTERVIEWER, "interviewer identity", "interview", List.of());
        }
        Matcher requestedMode = INTERVIEW_MODE.matcher(clause);
        if ((requestedMode.find() || clause.contains("modality")) && interviewContext) {
            List<String> requestedModes = new ArrayList<>();
            do {
                if (!requestedModes.contains(requestedMode.group())) requestedModes.add(requestedMode.group());
            } while (requestedMode.find());
            return draft(RequirementType.INTERVIEW_MODALITY, "interview modality", "interview",
                    requestedModes);
        }
        if (containsTask(clause) && interviewContext) {
            return draft(RequirementType.INTERVIEW_TASK, "interview task", "interview", List.of());
        }
        if (isJoiningTime(clause, previousType)) {
            return draft(RequirementType.JOINING_TIME, "when the company was joined", "employment event", List.of());
        }
        if (isCompanyQuestion(clause)) {
            return draft(RequirementType.COMPANY, "company joined", "employment event", List.of());
        }
        if (INTERVIEW_DATE.matcher(clause).find() && interviewContext
                && (clause.contains("date") || clause.contains("when") || clause.contains("day"))) {
            return draft(RequirementType.INTERVIEW_DATE, "interview date", "interview", List.of());
        }
        if (OFFER_DATE.matcher(clause).find() && clause.contains("offer")
                && Pattern.compile("\\b(receive|received|get|got|make|made|offer)\\b")
                        .matcher(clause).find()) {
            return draft(RequirementType.OFFER_DATE, "offer date", "offer event", List.of());
        }
        if (OFFER_OUTCOME.matcher(clause).find()) {
            return draft(RequirementType.OFFER_OUTCOME, "offer outcome", "offer event", List.of());
        }
        if (PREPARATION_ADVICE.matcher(clause).find()) {
            return draft(RequirementType.PREPARATION_ADVICE, "preparation advice",
                    scopeFor(RequirementType.PREPARATION_ADVICE, clause), List.of());
        }
        if (isTechnologyQuestion(clause)) {
            return draft(RequirementType.TECHNOLOGIES, "technologies used",
                    scopeFor(RequirementType.TECHNOLOGIES, clause), List.of());
        }
        if (isRoleQuestion(clause)) {
            return draft(RequirementType.ROLE, "person's role", scopeFor(RequirementType.ROLE, clause), List.of());
        }
        if (isProjectOutcomeQuestion(clause)) {
            return draft(RequirementType.PROJECT_OUTCOMES, "project outcomes", projectScope(clause), List.of());
        }
        if (isExperienceSummary(clause)) {
            return draft(RequirementType.EXPERIENCE_SUMMARY, "alumnus experience", "alumnus", List.of());
        }
        return null;
    }

    private static boolean containsTask(String question) {
        return Pattern.compile("\\b(task|exercise|challenge|coding problem)\\b").matcher(question).find();
    }

    private static boolean hasMultipleRequestCues(String question) {
        Matcher matcher = REQUEST_CUE.matcher(question);
        return matcher.find() && matcher.find();
    }

    private static boolean isInterviewRequirement(RequirementType type) {
        return type == RequirementType.INTERVIEW_MODALITY || type == RequirementType.INTERVIEW_TASK
                || type == RequirementType.INTERVIEWER || type == RequirementType.INTERVIEW_ROUND_COUNT
                || type == RequirementType.INTERVIEW_DATE || type == RequirementType.INTERVIEW_SUMMARY;
    }

    private static boolean isJoiningTime(String clause, RequirementType previousType) {
        if (!JOIN_TIME.matcher(clause).find()) return false;
        boolean explicitEmploymentContext = JOIN_VERB.matcher(clause).find()
                && (clause.contains("company") || clause.contains("join"));
        boolean establishedCompanyFollowup = previousType == RequirementType.COMPANY
                && clause.matches("(?:when|what date|which date|what day|which day)");
        return explicitEmploymentContext || establishedCompanyFollowup;
    }

    private static boolean isCompanyQuestion(String question) {
        return Pattern.compile("\\b(which|what)\\s+(?:company|employer)\\b"
                + "|\\b(?:join|joined|joining)\\b.{0,30}\\bcompany\\b"
                + "|\\bcompany\\b.{0,30}\\b(?:join|joined|joining)\\b")
                .matcher(question).find();
    }

    private static boolean isTechnologyQuestion(String question) {
        return question.contains("technolog") || question.contains("programming language")
                || question.contains("language used") || TECHNOLOGY.matcher(question).find()
                && Pattern.compile("\\b(use|uses|used|using|implement|implemented|build|built)\\b")
                        .matcher(question).find();
    }

    private static boolean isRoleQuestion(String question) {
        return question.contains("role") && Pattern.compile("\\b(what|which|person|alumnus|alumna)\\b")
                .matcher(question).find();
    }

    private static boolean isProjectOutcomeQuestion(String clause) {
        return clause.contains("project")
                && Pattern.compile("\\b(outcome|outcomes|result|results|impact)\\b").matcher(clause).find();
    }

    private static boolean isExperienceSummary(String question) {
        return question.contains("experience") && (question.contains("tell me about")
                || question.contains("alumnus") || question.contains("alumna"));
    }

    private static int firstIndex(String text, String... values) {
        int first = -1;
        for (String value : values) {
            int index = text.indexOf(value);
            if (index >= 0 && (first < 0 || index < first)) first = index;
        }
        return first;
    }

    private static String scopeFor(RequirementType type, String question) {
        if (question.contains("project")) return projectScope(question);
        if (type == RequirementType.COMPANY || type == RequirementType.JOINING_TIME) return "employment event";
        if (question.contains("interview")) return "interview";
        return "question context";
    }

    private static DraftRequirement attributeRequirement(String attribute, String question) {
        return switch (attribute) {
            case "technology", "technologies", "programming language" -> {
                if (question.contains("project")) {
                    yield draft(RequirementType.PROJECT_TECHNOLOGIES, "project technologies",
                            projectScope(question), List.of());
                }
                yield draft(RequirementType.TECHNOLOGIES, "technologies used",
                        scopeFor(RequirementType.TECHNOLOGIES, question), List.of());
            }
            case "role" -> draft(RequirementType.ROLE, "person's role",
                    scopeFor(RequirementType.ROLE, question), List.of());
            case "modality" -> question.contains("interview")
                    ? draft(RequirementType.INTERVIEW_MODALITY, "interview modality", "interview", List.of())
                    : null;
            case "task", "exercise", "challenge" -> question.contains("interview")
                    ? draft(RequirementType.INTERVIEW_TASK, "interview task", "interview", List.of())
                    : null;
            case "interviewer" -> question.contains("interview")
                    ? draft(RequirementType.INTERVIEWER, "interviewer identity", "interview", List.of())
                    : null;
            case "interview date" -> draft(RequirementType.INTERVIEW_DATE,
                    "interview date", "interview", List.of());
            case "offer date" -> draft(RequirementType.OFFER_DATE, "offer date", "offer event", List.of());
            case "date" -> question.contains("offer")
                    ? draft(RequirementType.OFFER_DATE, "offer date", "offer event", List.of())
                    : question.contains("interview")
                    ? draft(RequirementType.INTERVIEW_DATE, "interview date", "interview", List.of())
                    : null;
            case "outcome", "outcomes", "result", "results", "impact" -> question.contains("project")
                    ? draft(RequirementType.PROJECT_OUTCOMES, "project outcomes",
                            projectScope(question), List.of())
                    : draft(RequirementType.PROJECT_OUTCOMES, "outcomes", "question context", List.of());
            default -> null;
        };
    }

    private static String projectScope(String question) {
        Matcher matcher = PROJECT_REFERENCE.matcher(question);
        List<String> projects = new ArrayList<>();
        while (matcher.find()) if (!projects.contains(matcher.group())) projects.add(matcher.group());
        if (projects.size() > 1) return String.join(" versus ", projects);
        if (projects.size() == 1) return projects.get(0);
        return "compared projects";
    }

    private static DraftRequirement draft(RequirementType type, String information,
            String scope, List<String> alternatives) {
        return new DraftRequirement(type, information, scope, alternatives);
    }

    private static QuestionPlan build(String originalQuestion, Parsed parsed) {
        List<Requirement> requirements = new ArrayList<>();
        for (int index = 0; index < parsed.requirements().size(); index++) {
            DraftRequirement draft = parsed.requirements().get(index);
            String type = draft.type().name().toLowerCase(Locale.ROOT).replace('_', '-');
            requirements.add(new Requirement("req-" + (index + 1) + "-" + type,
                    draft.type(), draft.informationRequested(), draft.scope(), draft.alternatives()));
        }
        return new QuestionPlan(originalQuestion, parsed.relation(), requirements, parsed.unsupportedParts());
    }

    private static QuestionPlan incomplete(String originalQuestion, List<String> unsupportedParts, String reason) {
        return new QuestionPlan(originalQuestion, Relation.UNRESOLVED, List.of(),
                unsupportedParts.isEmpty() ? List.of(reason) : unsupportedParts);
    }

    private static String normalize(String question) {
        return Normalizer.normalize(question, Normalizer.Form.NFKC)
                .toLowerCase(Locale.ROOT)
                .replace('’', '\'')
                .replaceAll("[^\\p{L}\\p{N}+#'.,;?-]+", " ")
                .strip()
                .replaceAll("\\s+", " ");
    }

    public enum Relation {
        SINGLE,
        ALL,
        ANY_OF,
        COMPARISON,
        UNRESOLVED
    }

    public enum RequirementType {
        COMPANY,
        JOINING_TIME,
        INTERVIEW_MODALITY,
        INTERVIEW_TASK,
        TECHNOLOGIES,
        ROLE,
        PROJECT_TECHNOLOGIES,
        PROJECT_OUTCOMES,
        INTERVIEW_SUMMARY,
        INTERVIEW_ROUND_COUNT,
        INTERVIEW_DATE,
        OFFER_DATE,
        INTERVIEWER,
        OFFER_OUTCOME,
        PREPARATION_ADVICE,
        EXPERIENCE_SUMMARY
    }

    public record Requirement(String id, RequirementType type, String informationRequested,
            String scope, List<String> alternatives) {
        public Requirement {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(informationRequested, "informationRequested");
            Objects.requireNonNull(scope, "scope");
            alternatives = List.copyOf(alternatives);
        }
    }

    public record QuestionPlan(String originalQuestion, Relation relation,
            List<Requirement> requirements, List<String> unsupportedParts) {
        public QuestionPlan {
            Objects.requireNonNull(relation, "relation");
            requirements = List.copyOf(requirements);
            unsupportedParts = unsupportedParts.stream().distinct().toList();
            if (relation == Relation.UNRESOLVED && unsupportedParts.isEmpty()) {
                unsupportedParts = List.of("The request contains an unresolved relationship.");
            }
            unsupportedParts = List.copyOf(unsupportedParts);
        }

        public boolean multipleRequirements() {
            return requirements.size() > 1;
        }

        public boolean uncertain() {
            return relation == Relation.UNRESOLVED || !unsupportedParts.isEmpty();
        }
    }

    private record DraftRequirement(RequirementType type, String informationRequested,
            String scope, List<String> alternatives) {
        private DraftRequirement {
            alternatives = List.copyOf(alternatives);
        }
    }

    private record PositionedRequirement(int position, DraftRequirement requirement) {}

    private record Parsed(Relation relation, List<DraftRequirement> requirements, List<String> unsupportedParts) {
        private Parsed {
            requirements = List.copyOf(requirements);
            unsupportedParts = List.copyOf(unsupportedParts.stream().distinct().toList());
        }
    }
}
