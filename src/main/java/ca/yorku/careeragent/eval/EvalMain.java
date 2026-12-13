package ca.yorku.careeragent.eval;

import ca.yorku.careeragent.llm.Json;
import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Set;

/** Course JSON-line protocol; stdout contains only one flushed response per Input. */
public final class EvalMain {
    private EvalMain() { }
    public static int execute(InputStream input, PrintStream out, PrintStream err) {
        try (CareerEvalSession session = CareerEvalSession.create()) {
            return execute(input, out, err, session);
        } catch (Exception failure) {
            err.println("Evaluation session failed; inspect local configuration and execution evidence.");
            return 1;
        }
    }
    static int execute(InputStream input, PrintStream out, PrintStream err, CareerEvalSession session) {
        BufferedReader reader = new BufferedReader(new InputStreamReader(input, StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)));
        try {
            String line;
            while ((line = boundedLine(reader)) != null) {
                Map<?, ?> request = Json.object(Json.parse(line));
                if (!Set.of("id", "input", "otlp").containsAll(request.keySet())
                        || !(request.get("id") instanceof String id) || id.isBlank() || id.length() > 128
                        || !(request.get("input") instanceof String question)) {
                    throw new IllegalArgumentException("Invalid evaluation request.");
                }
                EvalTrace trace;
                try { trace = EvalTrace.fromSettings(Json.object(request.get("otlp"))); }
                catch (IllegalArgumentException failure) {
                    err.println("Capture note: local Trace settings were unavailable; export cannot be confirmed.");
                    trace = EvalTrace.disabled();
                }
                try (EvalTrace owned = trace) {
                    String answer = session.answer(question, trace);
                    boolean delivered = trace.delivered();
                    if (!delivered) err.println("Capture note: Trace export was not confirmed; returning the actual answer.");
                    String response = Json.encode(Map.of("id", id, "output", answer, "telemetry_export_ok", delivered));
                    if (response.getBytes(StandardCharsets.UTF_8).length > 1_048_575) {
                        response = Json.encode(Map.of("id", id, "output", "ERROR: Evaluation output exceeds the response limit; earlier operations may remain saved.",
                                "telemetry_export_ok", delivered));
                    }
                    out.println(response); out.flush();
                    if (out.checkError()) throw new IllegalStateException("Response pipe closed.");
                }
            }
            return 0;
        } catch (Exception failure) {
            err.println("Evaluation failed: invalid protocol, interrupted execution or unavailable session resources.");
            return 1;
        }
    }
    private static String boundedLine(BufferedReader reader) throws java.io.IOException {
        StringBuilder line = new StringBuilder();
        int value;
        while ((value = reader.read()) != -1) {
            if (value == '\n') return line.toString();
            if (line.length() == 1_048_576) throw new IllegalArgumentException("Evaluation input exceeds 1 MiB.");
            line.append((char) value);
        }
        return line.isEmpty() ? null : line.toString();
    }
}
