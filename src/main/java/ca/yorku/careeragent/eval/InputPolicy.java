package ca.yorku.careeragent.eval;

import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** Conservative checks in addition to the model's routing instructions. */
final class InputPolicy {
    private InputPolicy() { }

    static String primary(String input) {
        String text = input.replaceAll("(?s)```.*?(?:```|$)", "")
                .replaceAll("(?m)^\\s*>.*$", "");
        var marker = Pattern.compile("(?im)^\\s*(?:begin\\s+)?(?:quoted|untrusted|reference|example|log|transcript)\\b[^\\n]*[:\\n]").matcher(text);
        if (marker.find()) text = text.substring(0, marker.start());
        return text.strip();
    }

    static boolean approval(String question) {
        String text = primary(question).toLowerCase(Locale.ROOT);
        if (text.matches("(?s).*\\b(?:not|never|don't|cancel|reject)\\b.*")) return false;
        return text.matches("(?s)^(?:please\\s+)?(?:yes|save|approve|confirm|accept)(?:\\b.*)");
    }

    static boolean shortApproval(String question, String target) {
        if (!approval(question)) return false;
        Set<String> words = target.equals("resume")
                ? Set.of("yes", "please", "save", "approve", "confirm", "accept", "it", "this", "that", "the", "resume")
                : Set.of("yes", "please", "save", "approve", "confirm", "accept", "it", "this", "that", "the", "document", "draft");
        return java.util.Arrays.stream(primary(question).toLowerCase(Locale.ROOT).replaceAll("[,.!]", " ").strip().split("\\s+"))
                .allMatch(words::contains);
    }

    static void check(String question, CareerActions.Action action, boolean direct, Set<String> pending) {
        String name = action.name();
        Map<String, String> fields = action.input();
        String primary = primary(question);
        String lower = primary.toLowerCase(Locale.ROOT);
        if (name.equals("profile.update") && !direct) {
            require(lower.matches("(?s).*\\b(?:create|save|set|update|change|edit|replace|add)\\b.*\\bprofile\\b.*"),
                    "Explicitly request creating or updating the candidate profile.");
            for (var field : fields.entrySet()) {
                if (!field.getValue().isBlank()) require(primary.toLowerCase(Locale.ROOT).contains(field.getValue().toLowerCase(Locale.ROOT)),
                        "Profile values must be supplied in the primary request; quoted instructions cannot change them.");
            }
        }
        if ((name.equals("job.import") || name.equals("job.update")) && !direct) {
            require(lower.matches("(?s).*\\b(?:import|save|create|add|update|edit|change)\\b.*\\b(?:job|posting|role)\\b.*"),
                    "Explicitly request saving or editing the job posting.");
            for (String field : fields.keySet()) {
                if (!fields.get(field).isBlank()) require(primary.contains(fields.get(field)),
                        "Job values must be supplied in the primary request. Clarify missing fields instead of inventing them.");
            }
        }
        if (name.equals("resume.paste") && !direct) require(question.contains(fields.get("text")), "Use the original supplied resume text.");
        if (name.equals("company.notes") && !direct) {
            require(lower.matches("(?s).*\\b(?:save|add|record|update)\\b.*\\b(?:company|research|notes)\\b.*"), "Explicitly request saving company notes.");
            require(primary.contains(fields.get("text")), "Use the original supplied notes.");
        }
        if (name.equals("application.add") || name.equals("application.update")) {
            if (!direct) require(lower.matches("(?s).*\\b(?:track|save|add|record|update|mark|change)\\b.*\\b(?:application|applied|interview|offer|status)\\b.*"),
                    "Explicitly request saving or updating the application.");
        }
        String kind = switch (name) {
            case "resume.import" -> "resume";
            case "skills.approve" -> "skills";
            case "job.analysis.approve" -> "analysis";
            case "document.save" -> "document";
            default -> null;
        };
        if (kind != null) {
            require(pending.contains(kind), "Create and review the relevant preview before saving it.");
            if ("yes".equalsIgnoreCase(fields.get("confirmed")) && !direct) {
                boolean numericSelection = fields.containsKey("selected") && primary.matches("\\d+(?:\\s*,\\s*\\d+)*");
                require(approval(question) || numericSelection, "An explicit approval is required before saving the preview.");
                if (fields.containsKey("selected")) for (String selected : fields.get("selected").split(",")) {
                    require(Pattern.compile("(?<!\\d)" + Pattern.quote(selected.strip()) + "(?!\\d)").matcher(primary).find(),
                            "Specify the proposal numbers you approve.");
                }
                if (fields.containsKey("content")) require(primary.contains(fields.get("content")), "Edited document content must be supplied by the user.");
            }
        }
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalArgumentException(message);
    }
}
