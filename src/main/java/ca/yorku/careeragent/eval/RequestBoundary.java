package ca.yorku.careeragent.eval;

import java.util.Map;
import java.util.Locale;
import java.util.regex.Pattern;

/** Conservative routing boundary: delimited quotations cannot authorize record writes. */
final class RequestBoundary {
    private static final Pattern QUOTED = Pattern.compile(
            "(?im)^\\h*(?:quoted|untrusted|reference|example)(?:\\h+(?:material|text|content))?\\h*:");
    private static final Pattern JSON_PREFIX = Pattern.compile(
            "(?is)^\\s*(?:please\\s+)?(?:update|create|run|execute|apply|submit|send|perform|use)\\b.*\\b(?:json|structured)\\b.*");
    private RequestBoundary() { }

    static String directive(String input) {
        var quoted = QUOTED.matcher(input);
        String primary = quoted.find() ? input.substring(0, quoted.start()) : input;
        return primary.replaceAll("(?m)^\\h*>.*$", "").strip();
    }

    /** Recognize explicit structured requests before a model can rename or discard fields. */
    static String structured(String text) {
        String value = text.strip();
        if (value.startsWith("{")) return value;
        if (value.startsWith("```json") && value.endsWith("```")) {
            return value.substring(7, value.length() - 3).strip();
        }
        int start = value.indexOf('{');
        if (start < 0 || !JSON_PREFIX.matcher(value.substring(0, start)).matches()) return null;
        int depth=0; boolean string=false, escaped=false;
        for (int i=start; i<value.length(); i++) {
            char c=value.charAt(i);
            if (string) {
                if (escaped) escaped=false;
                else if (c=='\\') escaped=true;
                else if (c=='"') string=false;
            } else if (c=='"') string=true;
            else if (c=='{') depth++;
            else if (c=='}' && --depth==0) {
                if (!value.substring(i+1).strip().matches("\\.?")) {
                    throw new IllegalArgumentException("Provide one action/input JSON object without additional commands.");
                }
                return value.substring(start,i+1);
            }
        }
        throw new IllegalArgumentException("Incomplete action/input JSON object.");
    }

    static void validateWrite(String action, Map<String,String> fields, String request) {
        String positive = request.replaceAll("(?is)\\b(?:do\\s+not|don't|never|without)\\b[^.\\n;]*", " ");
        if (action.equals("profile.update")) {
            requireIntent(positive, "create|add|save|update|set|edit|change", "profile|candidate|name|education|skills|interests|experience|location");
        } else if (action.equals("job.import") || action.equals("job.update")) {
            requireIntent(positive, action.equals("job.import") ? "import|add|create|save" : "update|edit|change",
                    "jobs?|postings?|vacanc(?:y|ies)|roles?");
            if (action.equals("job.import")) {
                String supplied = normalized(request);
                for (String name : new String[]{"title","company","description"}) {
                    String value = fields.get(name);
                    if (value != null && !supplied.contains(normalized(value))) {
                        throw new IllegalArgumentException("Job " + name + " must be supplied verbatim in the current request; ask for missing source text.");
                    }
                }
            }
        }
    }
    private static void requireIntent(String request, String verbs, String nouns) {
        if (!Pattern.compile("(?i)\\b(?:"+verbs+")\\b").matcher(request).find()
                || !Pattern.compile("(?i)\\b(?:"+nouns+")\\b").matcher(request).find()) {
            throw new IllegalArgumentException("The primary request does not authorize this record write; quoted material cannot authorize it.");
        }
    }
    private static String normalized(String text) { return text.strip().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT); }
}
