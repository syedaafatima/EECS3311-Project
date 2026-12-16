package ca.yorku.careeragent.eval;

import ca.yorku.careeragent.llm.Json;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/** Closed catalog of existing controller operations; never permits arbitrary file or shell tools. */
final class CareerActions {
    record Action(String name, Map<String, String> input) { }
    private record Schema(Set<String> required, Set<String> optional) { }
    private static final Map<String, Schema> CATALOG = new LinkedHashMap<>();
    static {
        add("profile.update", "", "name education experience skills interests location");
        add("profile.show", "", "");
        add("resume.paste", "text", ""); add("resume.import", "confirmed", "");
        add("resume.cancel", "", ""); add("resume.list", "", ""); add("resume.show", "resumeId", "");
        add("resume.extract-skills", "resumeId", ""); add("skills.approve", "confirmed selected", "");
        add("skills.cancel", "", "");
        add("job.import", "title company description", "salary location deadline");
        add("job.update", "jobId title company description", "salary location deadline");
        add("job.list", "", ""); add("job.show", "jobId", ""); add("job.analyze", "jobId", "");
        add("job.analysis.approve", "confirmed selected", ""); add("job.analysis.cancel", "", "");
        add("job.requirements", "jobId", "required preferred");
        add("job.gaps", "jobId", ""); add("job.gaps.explain", "jobId", "");
        add("job.match", "", "strategy"); add("job.match.explain", "", "strategy");
        add("job.compare", "jobIds", "strategy");
        add("resume.suggest", "resumeId jobId", ""); add("letter.draft", "resumeId jobId", "tone");
        add("document.save", "confirmed", "content"); add("document.cancel", "", "");
        add("document.list", "", ""); add("document.show", "documentId", "");
        add("interview.questions", "jobId count", ""); add("interview.question-sets", "", "");
        add("interview.questions.show", "questionSetId", ""); add("interview.start", "questionSetId", "");
        add("interview.list", "", ""); add("interview.show", "sessionId", "");
        add("interview.answer", "sessionId answer", "");
        for (String action : Set.of("skip", "pause", "resume", "finish", "feedback")) add("interview." + action, "sessionId", "");
        add("application.add", "jobId submissionDate status", "");
        add("application.update", "applicationId status", ""); add("application.list", "", "");
        add("deadlines.list", "", ""); add("deadlines.check", "", "");
        add("company.notes", "jobId text", "sources"); add("company.show", "jobId", "");
        add("company.summarize", "jobId", ""); add("career.plan", "jobIds goals hours budget", "");
    }

    private static Set<String> words(String value) { return value.isBlank() ? Set.of() : Set.of(value.split(" ")); }
    private static void add(String name, String required, String optional) {
        CATALOG.put(name, new Schema(words(required), words(optional)));
    }

    static Action parse(Map<?, ?> request) {
        if (!request.keySet().equals(Set.of("action", "input"))) {
            throw new IllegalArgumentException("A career request must contain only action and input.");
        }
        String name = Json.text(request.get("action"));
        Schema schema = CATALOG.get(name);
        if (schema == null) throw new IllegalArgumentException("Unsupported career action. Ask for a supported career workflow.");
        Map<?, ?> raw = Json.object(request.get("input"));
        if (!raw.keySet().containsAll(schema.required())) throw new IllegalArgumentException("Required career inputs are missing.");
        Map<String, String> fields = new LinkedHashMap<>();
        for (var entry : raw.entrySet()) {
            if (!(entry.getKey() instanceof String key) || !(entry.getValue() instanceof String value)
                    || !(schema.required().contains(key) || schema.optional().contains(key)) || value.length() > 16_000) {
                throw new IllegalArgumentException("Unknown input field or invalid value; use the supported string fields.");
            }
            if (schema.required().contains(key) && value.isBlank()) throw new IllegalArgumentException("Required career inputs are blank.");
            fields.put(key, value);
        }
        return new Action(name, Map.copyOf(fields));
    }

    static Map<String, Object> catalog() {
        Map<String, Object> result = new LinkedHashMap<>();
        CATALOG.forEach((name, schema) -> result.put(name, Map.of("required", schema.required().stream().sorted().toList(),
                "optional", schema.optional().stream().sorted().toList())));
        return result;
    }
}
