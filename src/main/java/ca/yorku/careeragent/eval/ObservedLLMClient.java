package ca.yorku.careeragent.eval;

import ca.yorku.careeragent.llm.Json;
import ca.yorku.careeragent.llm.LLMClient;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.context.Scope;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/** Targeted observation of the existing custom HTTP client, not OpenAI-SDK instrumentation. */
final class ObservedLLMClient implements LLMClient {
    private final LLMClient delegate;
    private final Supplier<EvalTrace> current;
    ObservedLLMClient(LLMClient delegate, Supplier<EvalTrace> current) {
        this.delegate = delegate; this.current = current;
    }
    @Override public String complete(String instructions, String context) {
        EvalTrace trace = current.get();
        if (trace == null) return delegate.complete(instructions, context);
        Span span = trace.tracer().spanBuilder("chat career-agent").startSpan();
        span.setAttribute("gen_ai.operation.name", "chat");
        span.setAttribute("gen_ai.input.messages", Json.encode(List.of(
                Map.of("role", "system", "content", instructions), Map.of("role", "user", "content", context))));
        try (Scope ignored = span.makeCurrent()) {
            String output = delegate.complete(instructions, context);
            span.setAttribute("gen_ai.output.messages", Json.encode(List.of(Map.of("role", "assistant", "content", output))));
            span.setStatus(StatusCode.OK);
            return output;
        } catch (RuntimeException e) {
            span.setStatus(StatusCode.ERROR); throw e;
        } finally { span.end(); }
    }
    @Override public String configurationStatus() { return delegate.configurationStatus(); }
}
