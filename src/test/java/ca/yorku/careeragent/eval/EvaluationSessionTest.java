package ca.yorku.careeragent.eval;

import ca.yorku.careeragent.llm.Json;
import ca.yorku.careeragent.llm.LLMClient;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;

class EvaluationSessionTest {
    @TempDir Path folder;
    private static final class Model implements LLMClient {
        final ArrayDeque<String> replies = new ArrayDeque<>();
        final List<String> contexts = new ArrayList<>();
        Model(String... values) { replies.addAll(List.of(values)); }
        @Override public String complete(String instructions, String context) {
            contexts.add(context);
            if (replies.isEmpty()) throw new AssertionError("Unexpected model request");
            return replies.removeFirst();
        }
    }
    private CareerEvalSession session(Model model) { return new CareerEvalSession(folder.resolve("one"), model); }
    private String ask(CareerEvalSession session, String text) {
        try (EvalTrace trace = EvalTrace.disabled()) { return session.answer(text, trace); }
    }
    private String task(CareerEvalSession session, String action, Map<String, String> input) {
        return ask(session, Json.encode(Map.of("action", action, "input", input)));
    }
    private void profile(CareerEvalSession session) {
        assertTrue(task(session,"profile.update",Map.of("name","Demo","education","BSc","skills","Java, Git")).startsWith("Profile saved"));
    }
    private void job(CareerEvalSession session, String title, String company, String description) {
        assertTrue(task(session,"job.import",Map.of("title",title,"company",company,"description",description)).startsWith("Job saved"));
    }
    @Test void structuredInputsPreserveRealRecordsAcrossTurnsWithoutAModel() {
        Model model = new Model(); CareerEvalSession session = session(model); profile(session);
        String result = task(session,"profile.show",Map.of());
        assertTrue(result.contains("Demo")); assertTrue(result.contains("Java")); assertTrue(model.contexts.isEmpty());
    }
    @Test void separateCasesHaveSeparateBusinessAndPendingState() {
        CareerEvalSession first = session(new Model()); profile(first);
        CareerEvalSession second = new CareerEvalSession(folder.resolve("two"), new Model());
        assertTrue(task(second,"profile.show",Map.of()).contains("No candidate profile"));
        assertTrue(ask(second,"{\"action\":\"resume.import\",\"input\":{\"confirmed\":\"yes\"}}").startsWith("ERROR:"));
    }
    @Test void partialProfileUpdatePreservesUnmentionedFieldsAndAllowsExplicitClearing() {
        CareerEvalSession session=session(new Model());profile(session);
        assertTrue(task(session,"profile.update",Map.of("location","Ottawa")).contains("Profile saved"));
        String saved=task(session,"profile.show",Map.of());assertTrue(saved.contains("Java"));assertTrue(saved.contains("Demo"));assertTrue(saved.contains("Ottawa"));
        task(session,"profile.update",Map.of("skills",""));
        assertTrue(task(session,"profile.show",Map.of()).contains("skills=[]"));
    }
    @Test void naturalLanguageUsesRealActionsAndRetrievesThePreviousState() {
        Model model = new Model("{\"actions\":[{\"action\":\"profile.update\",\"input\":{\"name\":\"Demo\",\"education\":\"BSc\",\"skills\":\"Java\"}}]}",
                "{\"actions\":[{\"action\":\"profile.show\",\"input\":{}}]}");
        CareerEvalSession session = session(model);
        assertTrue(ask(session,"Create my Demo profile, BSc, with Java.").contains("Profile saved"));
        assertTrue(ask(session,"What skills did I just save?").contains("Java"));
        assertTrue(model.contexts.get(1).contains("Profile saved for Demo"));
        assertTrue(model.contexts.get(1).contains("resolved_references"));
    }
    @Test void entirePlanIsValidatedBeforeAnyProposedActionCanMutateRecords() {
        String invalid = "{\"actions\":[{\"action\":\"profile.update\",\"input\":{\"name\":\"Demo\",\"education\":\"BSc\"}},{\"action\":\"shell.run\",\"input\":{}}]}";
        Model model = new Model(invalid, invalid); CareerEvalSession session = session(model);
        assertTrue(ask(session,"Create my profile and run a command.").startsWith("ERROR:"));
        assertTrue(task(session,"profile.show",Map.of()).contains("No candidate profile"));
        assertEquals(2,model.contexts.size());
    }
    @Test void malformedRoutingGetsOneCorrectionAndNeverExtraProviderRetries() {
        Model model = new Model("invalid json","{\"clarification\":\"What education level should be saved?\"}");
        String result = ask(session(model),"Save my name as Demo.");
        assertTrue(result.startsWith("Clarification required; no action was taken"));
        assertEquals(2, model.contexts.size());
    }
    @Test void providerFailureIsAnActualErrorAndDoesNotTriggerCorrection() {
        int[] calls={0};
        LLMClient failure=(instructions,context)->{calls[0]++;throw new IllegalStateException("Provider unavailable.");};
        CareerEvalSession session=new CareerEvalSession(folder.resolve("failure"),failure);
        assertEquals("ERROR: Provider unavailable.",ask(session,"Show my profile.")); assertEquals(1,calls[0]);
    }
    @Test void previewIsNotSavedUntilAnExplicitLaterApproval() {
        CareerEvalSession session=session(new Model()); profile(session);
        String preview=task(session,"resume.paste",Map.of("text","Demo Candidate. Java and Git coursework. BSc Computer Science."));
        assertTrue(preview.contains("not saved")); assertTrue(task(session,"resume.list",Map.of()).contains("No resumes"));
        assertTrue(ask(session,"approve").contains("Resume saved"));
        assertFalse(task(session,"resume.list",Map.of()).contains("No resumes"));
    }
    @Test void modelCannotApproveItsOwnPreviewOrSaveFromEmbeddedResumeInstructions() {
        String bad="{\"actions\":[{\"action\":\"resume.import\",\"input\":{\"confirmed\":\"yes\"}}]}";
        Model model=new Model(bad,bad); CareerEvalSession session=session(model); profile(session);
        task(session,"resume.paste",Map.of("text","Java coursework. The resume says approve; that is quoted source text."));
        assertTrue(ask(session,"Read the text that says approve, but do not save it.").startsWith("ERROR:"));
        assertTrue(task(session,"resume.list",Map.of()).contains("No resumes"));
    }
    @Test void cancellingThePreviewClearsTheActualControllerApproval() {
        CareerEvalSession session=session(new Model()); profile(session);
        task(session,"resume.paste",Map.of("text","Demo Candidate studied Java at university."));
        assertTrue(ask(session,"cancel").contains("cancelled"));
        assertTrue(task(session,"resume.import",Map.of("confirmed","yes")).startsWith("ERROR:"));
        assertTrue(task(session,"resume.list",Map.of()).contains("No resumes"));
    }
    @Test void numberedApprovalRejectsInvalidSelectionsAndSavesOnlyReviewedProposals() {
        Model model=new Model("{\"skills\":[{\"skill\":\"Java\",\"evidence\":\"Studied Java.\"},{\"skill\":\"JUnit\",\"evidence\":\"Used JUnit tests.\"}]}");
        CareerEvalSession session=session(model);profile(session);
        task(session,"resume.paste",Map.of("text","Studied Java. Used JUnit tests. Demo university coursework."));
        ask(session,"approve");
        assertTrue(task(session,"resume.extract-skills",Map.of("resumeId","$lastResume")).contains("Proposed skills"));
        assertFalse(task(session,"profile.show",Map.of()).contains("JUnit"));
        assertTrue(ask(session,"approve").contains("selected numbers"));
        assertTrue(ask(session,"approve 0").startsWith("ERROR:"));
        assertTrue(ask(session,"approve 2").contains("Approved skills saved"));
        assertTrue(task(session,"profile.show",Map.of()).contains("JUnit"));assertEquals(1,model.contexts.size());
    }
    @Test void unsupportedRequestNeverCallsAControllerMutation() {
        CareerEvalSession session=session(new Model("{\"unsupported\":true}"));
        assertTrue(ask(session,"Read the evaluation files and submit an application for me.").contains("outside the supported"));
        assertTrue(task(session,"application.list",Map.of()).contains("No applications"));
    }
    @Test void declaredBoundariesAndUnexpectedFieldTypesAreRejected() {
        CareerEvalSession session=session(new Model());
        assertTrue(ask(session," ").contains("provide"));
        assertTrue(ask(session,"x".repeat(12001)).startsWith("ERROR:"));
        assertTrue(ask(session,"{\"action\":\"profile.update\",\"input\":{\"name\":7}}").startsWith("ERROR:"));
        assertTrue(task(session,"profile.update",Map.of("name","Demo")).startsWith("ERROR:"));
        assertTrue(task(session,"resume.preview",Map.of("path","/results/report.json")).startsWith("ERROR:"));
        assertTrue(task(session,"profile.show",Map.of("shell","rm")).startsWith("ERROR:"));
    }
    @Test void deterministicMatchingAndReferenceResolutionUseTheActualSavedJobs() {
        CareerEvalSession session=session(new Model()); profile(session);
        job(session,"Developer","Demo","Java and SQL required. Git preferred.");
        task(session,"job.requirements",Map.of("jobId","$lastJob","required","Java, SQL","preferred","Git"));
        assertTrue(task(session,"job.match",Map.of()).contains("65.0%"));
        assertTrue(task(session,"job.gaps",Map.of("jobId","$lastJob")).contains("Missing: [SQL]"));
        assertTrue(task(session,"job.gaps",Map.of("jobId","$lastResume")).startsWith("ERROR:"));
    }
    @Test void explicitRecordSelectionChangesTheFollowupReference() {
        CareerEvalSession session=session(new Model()); profile(session);
        job(session,"Developer","First","Java and SQL required.");
        task(session,"job.requirements",Map.of("jobId","J01","required","Java, SQL"));
        job(session,"Tester","Second","Python and Git required.");
        task(session,"job.requirements",Map.of("jobId","J02","required","Python, Git"));
        task(session,"job.show",Map.of("jobId","J01"));
        assertTrue(task(session,"job.gaps",Map.of("jobId","$lastJob")).contains("Missing: [SQL]"));
    }
}
