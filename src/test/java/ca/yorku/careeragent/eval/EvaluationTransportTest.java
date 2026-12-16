package ca.yorku.careeragent.eval;

import ca.yorku.careeragent.llm.Json;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import static org.junit.jupiter.api.Assertions.*;

class EvaluationTransportTest {
    @TempDir Path directory;

    @Test void eachInputUsesItsOwnReceiverTokenAndNeverSendsItToTheModel() throws Exception {
        HttpServer receiver = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        List<String> tokens = new CopyOnWriteArrayList<>();
        receiver.createContext("/v1/traces", exchange -> {
            tokens.add(exchange.getRequestHeaders().getFirst("Authorization"));
            assertTrue(exchange.getRequestBody().readAllBytes().length > 0);
            exchange.getResponseHeaders().set("Content-Type", "application/x-protobuf");
            exchange.sendResponseHeaders(200, -1); exchange.close();
        });
        receiver.start();
        try {
            String endpoint = "http://127.0.0.1:" + receiver.getAddress().getPort() + "/v1/traces";
            CareerEvaluationTest.Model model = new CareerEvaluationTest.Model(
                    Json.encode(Map.of("action", "profile.update", "input", Map.of("name", "Alex Doe", "education", "BSc"))),
                    Json.encode(Map.of("action", "profile.show", "input", Map.of())));
            StringBuilder requests = new StringBuilder();
            for (int i = 1; i <= 2; i++) requests.append(Json.encode(Map.of("id", "step-" + i,
                    "input", i == 1 ? "Create a profile named Alex Doe. Education: BSc." : "Show that saved profile.",
                    "otlp", Map.of("OTEL_EXPORTER_OTLP_TRACES_ENDPOINT", endpoint,
                            "OTEL_EXPORTER_OTLP_TRACES_PROTOCOL", "http/protobuf",
                            "OTEL_EXPORTER_OTLP_TRACES_HEADERS", "Authorization=Bearer local-receiver-" + i)))).append('\n');
            ByteArrayOutputStream out = new ByteArrayOutputStream(), err = new ByteArrayOutputStream();
            assertEquals(0, EvalMain.run(new ByteArrayInputStream(requests.toString().getBytes(StandardCharsets.UTF_8)),
                    new PrintStream(out), new PrintStream(err), () -> CareerSession.open(directory, model), EvalTrace::fromSettings));
            List<String> replies = out.toString(StandardCharsets.UTF_8).lines().toList();
            assertEquals(2, replies.size());
            assertTrue(replies.stream().map(Json::parse).map(Json::object).allMatch(r -> Boolean.TRUE.equals(r.get("telemetry_export_ok"))));
            assertTrue(tokens.contains("Bearer local-receiver-1")); assertTrue(tokens.contains("Bearer local-receiver-2"));
            assertTrue(model.contexts.stream().noneMatch(c -> c.contains("local-receiver-") || c.contains(endpoint)));
            assertEquals(0, err.size());
        } finally { receiver.stop(0); }
    }

    @Test void malformedUtf8StopsTheSessionAndDoesNotPrintAReplacementAnswer() {
        ByteArrayOutputStream out = new ByteArrayOutputStream(), err = new ByteArrayOutputStream();
        assertEquals(1, EvalMain.run(new ByteArrayInputStream(new byte[]{(byte)0xc3, 0x28}), new PrintStream(out), new PrintStream(err),
                () -> CareerSession.open(directory, new CareerEvaluationTest.Model()), ignored -> new EvalTrace(new CareerEvaluationTest.Capture())));
        assertEquals(0, out.size()); assertTrue(err.size() > 0);
    }

    @Test void failedModelCallRecordsItsFailureWithoutAnInventedModelResponse() {
        CareerEvaluationTest.Capture capture = new CareerEvaluationTest.Capture();
        try (CareerSession session = CareerSession.open(directory, new CareerEvaluationTest.Model()); EvalTrace trace = new EvalTrace(capture)) {
            assertTrue(session.answer("Show my saved profile.", trace).startsWith("ERROR:"));
            assertTrue(trace.delivered());
        }
        var span = capture.spans.stream().filter(s -> s.getName().startsWith("chat ")).findFirst().orElseThrow();
        assertEquals(io.opentelemetry.api.trace.StatusCode.ERROR, span.getStatus().getStatusCode());
        assertNull(span.getAttributes().get(io.opentelemetry.api.common.AttributeKey.stringKey("gen_ai.output.messages")));
    }
}
