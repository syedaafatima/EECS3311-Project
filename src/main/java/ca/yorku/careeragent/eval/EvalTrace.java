package ca.yorku.careeragent.eval;

import ca.yorku.careeragent.llm.Json;
import ca.yorku.careeragent.llm.LLMClient;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.api.trace.Tracer;
import io.opentelemetry.context.Scope;
import io.opentelemetry.exporter.otlp.http.trace.OtlpHttpSpanExporter;
import io.opentelemetry.sdk.common.CompletableResultCode;
import io.opentelemetry.sdk.trace.SdkTracerProvider;
import io.opentelemetry.sdk.trace.data.SpanData;
import io.opentelemetry.sdk.trace.export.SimpleSpanProcessor;
import io.opentelemetry.sdk.trace.export.SpanExporter;

import java.net.URI;
import java.time.Duration;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/** Input-owned export, adapted from the course EvalTrace; no global provider. */
final class EvalTrace implements AutoCloseable {
    private final CheckedExporter exporter;
    private final SdkTracerProvider provider;
    private final Tracer tracer;

    EvalTrace(SpanExporter exporter) {
        this.exporter = new CheckedExporter(exporter);
        provider = SdkTracerProvider.builder().addSpanProcessor(SimpleSpanProcessor.create(this.exporter)).build();
        tracer = provider.get("career-agent.evaluation");
    }

    static EvalTrace fromSettings(Map<?, ?> settings) {
        Set<String> fields = Set.of("OTEL_EXPORTER_OTLP_TRACES_ENDPOINT",
                "OTEL_EXPORTER_OTLP_TRACES_PROTOCOL", "OTEL_EXPORTER_OTLP_TRACES_HEADERS");
        if (!settings.keySet().equals(fields)) throw new IllegalArgumentException("Invalid evaluation export settings.");
        URI endpoint = URI.create(Json.text(settings.get("OTEL_EXPORTER_OTLP_TRACES_ENDPOINT")));
        String protocol = Json.text(settings.get("OTEL_EXPORTER_OTLP_TRACES_PROTOCOL"));
        String headers = Json.text(settings.get("OTEL_EXPORTER_OTLP_TRACES_HEADERS"));
        if (!"http".equals(endpoint.getScheme()) || !List.of("127.0.0.1", "localhost", "::1", "[::1]").contains(endpoint.getHost())
                || endpoint.getPort() < 1 || endpoint.getPort() > 65535 || endpoint.getUserInfo() != null
                || endpoint.getQuery() != null || endpoint.getFragment() != null || !"/v1/traces".equals(endpoint.getPath())
                || !protocol.equals("http/protobuf") || !headers.startsWith("Authorization=Bearer ")
                || !headers.substring("Authorization=Bearer ".length()).matches("[A-Za-z0-9._~-]+")) {
            throw new IllegalArgumentException("Expected the local receiver settings from the course runner.");
        }
        return new EvalTrace(OtlpHttpSpanExporter.builder().setEndpoint(endpoint.toString())
                .addHeader("Authorization", headers.substring("Authorization=".length()))
                .setTimeout(Duration.ofSeconds(3)).build());
    }

    Span agentSpan() {
        return tracer.spanBuilder("invoke_agent career-agent").startSpan()
                .setAttribute("gen_ai.operation.name", "invoke_agent");
    }

    /** The project uses JDK HttpClient, so supplement its actual unsupported model call. */
    String model(LLMClient client, String instructions, String context) {
        Span span = tracer.spanBuilder("chat career-agent").startSpan()
                .setAttribute("gen_ai.operation.name", "chat")
                .setAttribute("gen_ai.input.messages", Json.encode(List.of(
                        Map.of("role", "system", "content", instructions), Map.of("role", "user", "content", context))));
        try (Scope ignored = span.makeCurrent()) {
            String answer = client.complete(instructions, context);
            span.setAttribute("gen_ai.output.messages", Json.encode(List.of(Map.of("role", "assistant", "content", answer))));
            span.setStatus(StatusCode.OK);
            return answer;
        } catch (RuntimeException error) {
            span.setStatus(StatusCode.ERROR, "Model call failed; no model response was fabricated.");
            throw error;
        } finally { span.end(); }
    }

    String tool(String name, Map<String, String> arguments, Supplier<String> operation) {
        Span span = tracer.spanBuilder("execute_tool " + name).startSpan()
                .setAttribute("gen_ai.operation.name", "execute_tool")
                .setAttribute("gen_ai.tool.name", name)
                .setAttribute("gen_ai.tool.call.arguments", Json.encode(arguments));
        try (Scope ignored = span.makeCurrent()) {
            String output = operation.get();
            boolean ok = !output.startsWith("ERROR:") && !output.startsWith("Unknown request:");
            span.setAttribute("gen_ai.tool.call.result", Json.encode(Map.of("ok", ok, "output", output)));
            span.setStatus(ok ? StatusCode.OK : StatusCode.ERROR);
            return output;
        } catch (RuntimeException error) {
            span.setStatus(StatusCode.ERROR, "Career operation failed.");
            span.setAttribute("gen_ai.tool.call.result", Json.encode(Map.of("ok", false, "error", "Career operation failed.")));
            throw error;
        } finally { span.end(); }
    }

    boolean delivered() {
        boolean flushed = provider.forceFlush().join(4, TimeUnit.SECONDS).isSuccess();
        return flushed && !exporter.deliveries.isEmpty()
                && CompletableResultCode.ofAll(exporter.deliveries).join(4, TimeUnit.SECONDS).isSuccess();
    }

    @Override public void close() { provider.close(); }

    private static final class CheckedExporter implements SpanExporter {
        private final SpanExporter delegate;
        private final Collection<CompletableResultCode> deliveries = new ConcurrentLinkedQueue<>();
        CheckedExporter(SpanExporter delegate) { this.delegate = delegate; }
        @Override public CompletableResultCode export(Collection<SpanData> spans) {
            CompletableResultCode result = delegate.export(spans); deliveries.add(result); return result;
        }
        @Override public CompletableResultCode flush() { return delegate.flush(); }
        @Override public CompletableResultCode shutdown() { return delegate.shutdown(); }
    }
}
