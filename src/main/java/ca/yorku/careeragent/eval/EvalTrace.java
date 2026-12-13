package ca.yorku.careeragent.eval;

import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.api.trace.Tracer;
import io.opentelemetry.exporter.otlp.http.trace.OtlpHttpSpanExporter;
import io.opentelemetry.sdk.OpenTelemetrySdk;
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
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.TimeUnit;

/** Input-owned exporter adapted from the course EvalTrace; never shared across leases. */
public final class EvalTrace implements AutoCloseable {
    private final CheckedExporter exporter;
    private final SdkTracerProvider provider;
    private final Tracer tracer;

    private EvalTrace(CheckedExporter exporter) {
        this.exporter = exporter;
        provider = exporter == null ? null : SdkTracerProvider.builder()
                .addSpanProcessor(SimpleSpanProcessor.create(exporter)).build();
        tracer = provider == null ? OpenTelemetry.noop().getTracer("careeragent.eval")
                : OpenTelemetrySdk.builder().setTracerProvider(provider).build().getTracer("careeragent.eval");
    }

    public static EvalTrace disabled() { return new EvalTrace(null); }

    public static EvalTrace fromSettings(Map<?, ?> settings) {
        Object address = settings.get("OTEL_EXPORTER_OTLP_TRACES_ENDPOINT");
        Object protocol = settings.get("OTEL_EXPORTER_OTLP_TRACES_PROTOCOL");
        Object authorization = settings.get("OTEL_EXPORTER_OTLP_TRACES_HEADERS");
        String prefix = "Authorization=Bearer ";
        if (!(address instanceof String endpoint) || !(authorization instanceof String headers)
                || !"http/protobuf".equals(protocol) || !headers.startsWith(prefix)
                || headers.length() <= prefix.length() || headers.length() > 4096
                || headers.chars().anyMatch(c -> c < 32 || c > 126)) {
            throw new IllegalArgumentException("Invalid course Trace settings.");
        }
        URI uri;
        try { uri = URI.create(endpoint); }
        catch (IllegalArgumentException e) { throw new IllegalArgumentException("Invalid course Trace endpoint."); }
        if (!"http".equals(uri.getScheme()) || !List.of("localhost", "127.0.0.1", "[::1]").contains(uri.getHost())
                || uri.getPort() < 1024 || uri.getUserInfo() != null || uri.getRawQuery() != null
                || uri.getRawFragment() != null || !"/v1/traces".equals(uri.getPath())) {
            throw new IllegalArgumentException("Trace export must use the local course receiver.");
        }
        SpanExporter delegate = OtlpHttpSpanExporter.builder().setEndpoint(endpoint)
                .addHeader("Authorization", headers.substring("Authorization=".length()))
                .setTimeout(Duration.ofSeconds(3)).build();
        return new EvalTrace(new CheckedExporter(delegate));
    }

    public Tracer tracer() { return tracer; }

    /** True only after at least one actual export and every submitted export succeeded. */
    public boolean delivered() {
        return provider != null && provider.forceFlush().join(4, TimeUnit.SECONDS).isSuccess()
                && !exporter.exports.isEmpty()
                && CompletableResultCode.ofAll(exporter.exports).join(4, TimeUnit.SECONDS).isSuccess();
    }

    @Override public void close() { if (provider != null) provider.close(); }

    private static final class CheckedExporter implements SpanExporter {
        private final SpanExporter delegate;
        private final Collection<CompletableResultCode> exports = new ConcurrentLinkedQueue<>();
        CheckedExporter(SpanExporter delegate) { this.delegate = delegate; }
        @Override public CompletableResultCode export(Collection<SpanData> spans) {
            CompletableResultCode result = delegate.export(spans); exports.add(result); return result;
        }
        @Override public CompletableResultCode flush() { return delegate.flush(); }
        @Override public CompletableResultCode shutdown() { return delegate.shutdown(); }
    }
}
