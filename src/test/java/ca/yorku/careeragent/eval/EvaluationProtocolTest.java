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
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;

class EvaluationProtocolTest {
    @TempDir Path data;
    private CareerEvalSession session() { return new CareerEvalSession(data,(i,c)->{throw new AssertionError("No model expected");}); }
    private String request(String id,String input,Map<String,String> settings) {
        return Json.encode(Map.of("id",id,"input",input,"otlp",settings))+"\n";
    }
    private String task(String action,Map<String,String> input) {return Json.encode(Map.of("action",action,"input",input));}
    @Test void multipleInputsReturnOnlyMatchingJsonLinesAndActualSharedState() {
        String inputs=request("é-1",task("profile.update",Map.of("name","Demo","education","BSc")),Map.of())
                +request("2",task("profile.show",Map.of()),Map.of());
        ByteArrayOutputStream out=new ByteArrayOutputStream(),err=new ByteArrayOutputStream();
        assertEquals(0,EvalMain.execute(new ByteArrayInputStream(inputs.getBytes(StandardCharsets.UTF_8)),new PrintStream(out),new PrintStream(err),session()));
        List<String> lines=out.toString(StandardCharsets.UTF_8).lines().toList();assertEquals(2,lines.size());
        assertEquals("é-1",Json.object(Json.parse(lines.get(0))).get("id"));
        Map<?,?> second=Json.object(Json.parse(lines.get(1)));assertEquals("2",second.get("id"));
        assertTrue(second.get("output").toString().contains("Demo"));assertEquals(false,second.get("telemetry_export_ok"));
        assertTrue(err.toString().contains("Capture note")); assertFalse(out.toString().contains("career-agent>"));
    }
    @Test void malformedProtocolIsNonzeroAndNeverEchoesTheRejectedPayload() {
        for(String input:List.of("{invalid-sensitive-value}\n","{\"id\":2,\"input\":\"test\"}\n","x".repeat(1_048_577)+"\n")) {
            ByteArrayOutputStream out=new ByteArrayOutputStream(),err=new ByteArrayOutputStream();
            assertNotEquals(0,EvalMain.execute(new ByteArrayInputStream(input.getBytes(StandardCharsets.UTF_8)),new PrintStream(out),new PrintStream(err),session()));
            assertEquals("",out.toString());assertFalse(err.toString().contains("invalid-sensitive-value"));
        }
    }
    @Test void eofClosesNormallyAndMalformedUtf8Fails() {
        assertEquals(0,EvalMain.execute(new ByteArrayInputStream(new byte[0]),System.out,System.err,session()));
        ByteArrayOutputStream out=new ByteArrayOutputStream(),err=new ByteArrayOutputStream();
        assertEquals(1,EvalMain.execute(new ByteArrayInputStream(new byte[]{(byte)0xC3,(byte)0x28}),new PrintStream(out),new PrintStream(err),session()));
        assertEquals("",out.toString());
    }
    @Test void traceSettingsRejectRemoteDestinationsAndMalformedTokens() {
        assertThrows(IllegalArgumentException.class,()->EvalTrace.fromSettings(settings("http://example.com:1234/v1/traces","token")));
        assertThrows(IllegalArgumentException.class,()->EvalTrace.fromSettings(settings("http://127.0.0.1:1234/v1/traces","token\nInjected: true")));
        try(EvalTrace trace=EvalTrace.disabled()){assertFalse(trace.delivered());}
    }
    private Map<String,String> settings(String endpoint,String token) {
        return Map.of("OTEL_EXPORTER_OTLP_TRACES_ENDPOINT",endpoint,"OTEL_EXPORTER_OTLP_TRACES_PROTOCOL","http/protobuf", "OTEL_EXPORTER_OTLP_TRACES_HEADERS","Authorization=Bearer "+token);
    }
    @Test void actualExportsUseFreshInputTokensAndObserveExecutedTools() throws Exception {
        List<String> tokens=new ArrayList<>(),bodies=new ArrayList<>();
        HttpServer server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/v1/traces",exchange->{
            synchronized(tokens){tokens.add(exchange.getRequestHeaders().getFirst("Authorization"));bodies.add(new String(exchange.getRequestBody().readAllBytes(),StandardCharsets.ISO_8859_1));}
            exchange.getResponseHeaders().set("Content-Type","application/x-protobuf");exchange.sendResponseHeaders(200,-1);exchange.close();
        });server.start();
        try {
            String endpoint="http://127.0.0.1:"+server.getAddress().getPort()+"/v1/traces";
            CareerEvalSession session=session();
            for(String token:List.of("lease-one","lease-two")) {
                try(EvalTrace trace=EvalTrace.fromSettings(settings(endpoint,token))) {
                    assertTrue(session.answer(task("profile.show",Map.of()),trace).contains("No candidate profile"));
                    assertTrue(trace.delivered());
                }
            }
            assertTrue(tokens.contains("Bearer lease-one"));assertTrue(tokens.contains("Bearer lease-two"));
            assertTrue(bodies.stream().anyMatch(b->b.contains("execute_tool")&&b.contains("profile.show")));
            assertTrue(bodies.stream().allMatch(b->!b.contains("lease-one")&&!b.contains("lease-two")));
        } finally {server.stop(0);}
    }
    @Test void failedExportsDoNotClaimSuccessOrSuppressTheActualAnswer() throws Exception {
        HttpServer server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/v1/traces",exchange->{exchange.getRequestBody().close();exchange.sendResponseHeaders(401,-1);exchange.close();});server.start();
        try(EvalTrace trace=EvalTrace.fromSettings(settings("http://127.0.0.1:"+server.getAddress().getPort()+"/v1/traces","rejected-lease"))) {
            assertTrue(session().answer(task("profile.show",Map.of()),trace).contains("No candidate profile"));
            assertFalse(trace.delivered());
        } finally {server.stop(0);}
    }
    @Test void modelObservationsContainActualMessagesButNeverTheExporterLease() throws Exception {
        List<String> observed=new ArrayList<>(),contexts=new ArrayList<>();
        HttpServer server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/v1/traces",exchange->{observed.add(new String(exchange.getRequestBody().readAllBytes(),StandardCharsets.ISO_8859_1));exchange.sendResponseHeaders(200,-1);exchange.close();});server.start();
        String proposal="{\"actions\":[{\"action\":\"profile.show\",\"input\":{}}]}";
        CareerEvalSession agent=new CareerEvalSession(data,(instruction,context)->{contexts.add(context);return proposal;});
        try(EvalTrace trace=EvalTrace.fromSettings(settings("http://127.0.0.1:"+server.getAddress().getPort()+"/v1/traces","private-input-lease"))) {
            assertTrue(agent.answer("Show my saved profile.",trace).contains("No candidate profile"));assertTrue(trace.delivered());
            assertTrue(observed.stream().anyMatch(body->body.contains("gen_ai.input.messages")&&body.contains("Show my saved profile.")));
            assertTrue(observed.stream().anyMatch(body->body.contains("gen_ai.output.messages")&&body.contains("profile.show")));
            assertTrue(contexts.stream().noneMatch(body->body.contains("private-input-lease")||body.contains("OTEL_EXPORTER")));
        } finally {server.stop(0);}
    }
    @Test void packagedLauncherDispatchUsesTheProtocolAndClosesItsCaseStore() {
        String input=request("1",task("profile.update",Map.of("name","Private Case","education","BSc")),Map.of())
                +request("2",task("profile.show",Map.of()),Map.of());
        ByteArrayOutputStream out=new ByteArrayOutputStream(),err=new ByteArrayOutputStream();
        int status=ca.yorku.careeragent.ui.CommandLine.execute(new String[]{"--eval-session"},
                new ByteArrayInputStream(input.getBytes(StandardCharsets.UTF_8)),new PrintStream(out),new PrintStream(err));
        assertEquals(0,status);assertEquals(2,out.toString().lines().count());assertTrue(out.toString().contains("Private Case"));
        out.reset();
        assertEquals(2,ca.yorku.careeragent.ui.CommandLine.execute(new String[]{"--eval-session","--allow-ai"},
                new ByteArrayInputStream(new byte[0]),new PrintStream(out),new PrintStream(err)));
        assertEquals("",out.toString());
    }
}
