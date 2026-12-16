package ca.yorku.careeragent.eval;

import ca.yorku.careeragent.llm.ConfiguredLLMClient;
import ca.yorku.careeragent.llm.Json;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Supplier;

/** One application session per Case, one UTF-8 JSON response per Input. */
public final class EvalMain {
    private EvalMain() { }

    public static int run(InputStream in, PrintStream out, PrintStream err) {
        return run(in, out, err, () -> CareerSession.open(Path.of("."), new ConfiguredLLMClient()), EvalTrace::fromSettings);
    }

    static int run(InputStream in, PrintStream out, PrintStream err, Supplier<CareerSession> sessions,
            Function<Map<?, ?>, EvalTrace> traces) {
        try (CareerSession agent = sessions.get()) {
            BufferedReader input = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)));
            String line;
            while ((line = boundedLine(input)) != null) {
                Map<?, ?> request = Json.object(Json.parse(line));
                if (!request.keySet().equals(Set.of("id", "input", "otlp"))
                        || !(request.get("id") instanceof String id) || id.isBlank() || id.length() > 128
                        || !(request.get("input") instanceof String question) || question.isBlank() || question.length() > 16_000) {
                    throw new IllegalArgumentException("Invalid evaluation Input.");
                }
                String answer;
                boolean exported;
                try (EvalTrace trace = traces.apply(Json.object(request.get("otlp")))) {
                    answer = agent.answer(question, trace);
                    exported = trace.delivered();
                }
                if (!exported) err.println("Trace export incomplete; returning the actual agent output.");
                String response = Json.encode(Map.of("id", id, "output", answer, "telemetry_export_ok", exported)) + "\n";
                byte[] bytes = response.getBytes(StandardCharsets.UTF_8);
                if (bytes.length > 1_048_576) throw new IllegalStateException("Evaluation output exceeds the protocol limit.");
                out.write(bytes, 0, bytes.length); out.flush();
                if (out.checkError()) throw new IllegalStateException("Response pipe closed.");
            }
            return 0;
        } catch (Exception error) {
            // Inputs, credentials and receiver tokens must never be echoed on either stream.
            err.println("Evaluation failed. Check JSON input, agent execution and receiver settings.");
            return 1;
        }
    }

    private static String boundedLine(BufferedReader input) throws java.io.IOException {
        StringBuilder line = new StringBuilder();
        for (int c; (c = input.read()) != -1;) {
            if (c == '\n') return line.toString();
            if (line.length() >= 1_048_576) throw new IllegalArgumentException("Input exceeds the protocol limit.");
            line.append((char) c);
        }
        return line.isEmpty() ? null : line.toString();
    }
}
