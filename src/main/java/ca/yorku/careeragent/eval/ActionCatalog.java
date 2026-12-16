package ca.yorku.careeragent.eval;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Closed translation boundary into existing controller operations; no shell or arbitrary file tools. */
final class ActionCatalog {
    private record Spec(List<String> fields, List<String> required) { }
    private static final Map<String, Spec> ACTIONS = new LinkedHashMap<>();
    static {
        add("profile.update", "name,education,experience,skills,interests,location");
        add("profile.show", "");
        add("resume.paste", "text!"); add("resume.import", "confirmed!"); add("resume.cancel", "");
        add("resume.list", ""); add("resume.show", "resumeId!");
        add("resume.extract-skills", "resumeId!"); add("skills.approve", "confirmed!,selected!"); add("skills.cancel", "");
        add("job.import", "title!,company!,description!,salary,location,deadline");
        add("job.update", "jobId!,title!,company!,description!,salary,location,deadline");
        add("job.list", ""); add("job.show", "jobId!"); add("job.analyze", "jobId!");
        add("job.analysis.approve", "confirmed!,selected!"); add("job.analysis.cancel", "");
        add("job.requirements", "jobId!,required!,preferred"); add("job.gaps", "jobId!");
        add("job.gaps.explain", "jobId!"); add("job.match", "strategy"); add("job.match.explain", "strategy");
        add("job.compare", "jobIds!,strategy");
        add("resume.suggest", "resumeId!,jobId!"); add("letter.draft", "resumeId!,jobId!,tone");
        add("document.save", "confirmed!,content"); add("document.cancel", "");
        add("document.list", ""); add("document.show", "documentId!");
        add("interview.questions", "jobId!,count"); add("interview.question-sets", "");
        add("interview.questions.show", "questionSetId!"); add("interview.start", "questionSetId!");
        add("interview.list", ""); add("interview.show", "sessionId!"); add("interview.answer", "sessionId!,answer!");
        for (String action : List.of("skip", "pause", "resume", "finish", "feedback")) add("interview." + action, "sessionId!");
        add("application.add", "jobId!,submissionDate!,status"); add("application.update", "applicationId!,status!");
        add("application.list", ""); add("deadlines.list", ""); add("deadlines.check", "");
        add("company.notes", "jobId!,text!,sources"); add("company.show", "jobId!"); add("company.summarize", "jobId!");
        add("career.plan", "jobIds!,goals!,hours!,budget!");
    }
    private static void add(String action, String declaration) {
        List<String> fields = new ArrayList<>(), required = new ArrayList<>();
        if (!declaration.isEmpty()) for (String word : declaration.split(",")) {
            String field = word.replace("!", ""); fields.add(field); if (word.endsWith("!")) required.add(field);
        }
        ACTIONS.put(action, new Spec(List.copyOf(fields), List.copyOf(required)));
    }
    static boolean approval(String action) {
        return Set.of("resume.import", "skills.approve", "job.analysis.approve", "document.save").contains(action);
    }
    static void validate(String action, Map<String, String> input) {
        Spec spec = ACTIONS.get(action);
        if (spec == null) throw new IllegalArgumentException("Unsupported evaluation action.");
        if (!spec.fields.containsAll(input.keySet())) {
            List<String> unexpected = input.keySet().stream().filter(k -> !spec.fields.contains(k)).sorted().toList();
            throw new IllegalArgumentException("Unexpected action fields: " + String.join(", ", unexpected)
                    + ". Allowed fields: " + String.join(", ", spec.fields) + ".");
        }
        for (String field : spec.required) if (input.getOrDefault(field, "").isBlank()) {
            throw new IllegalArgumentException("Missing required field: " + field);
        }
        if (input.values().stream().anyMatch(v -> v == null || v.length() > 60_000)) {
            throw new IllegalArgumentException("Action fields exceed the supported text limit.");
        }
    }
    static Map<String, Object> routingSchema() {
        Map<String, Object> schema = new LinkedHashMap<>();
        ACTIONS.forEach((name, spec) -> {
            if (!approval(name)) schema.put(name, Map.of("fields", spec.fields, "required", spec.required));
        });
        return schema;
    }
}
