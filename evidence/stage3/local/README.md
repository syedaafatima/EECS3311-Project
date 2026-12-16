# Local Stage 3 verification

These are local checks of the fresh integration, not the ten official KUMA Cases.

- `verification.json`: test totals, scope, remaining live checks and per-class counts.
- `source-manifest.json`: hashes of the tested source and build/profile files.
- `maven-package.log`: 115 checks; 113 passed, zero failures/errors, two optional native-window skips.
- `reference-automatic.log`: original calculator, two Inputs through automatic OpenAI SDK instrumentation.
- `reference-tool-capture.log`: original calculator with its optional actual-tool record enabled.
- `project-protocol-preflight.log`: actual packaged career JAR, two structured Inputs; model calls deliberately absent.
- `capture-verification.json`: the final career JAR with an injected local routing-model fixture in Docker; real controller/persistence/tool execution and the KUMA receiver; both Inputs retained model and tool bodies as present.
- `normal-cli-regression.json`: the original five-action standalone example still completes at 65%.
- `reading-checkpoint.json`: actual repository-reading request and reviewed entry/state/configuration/build findings.

The capture fixture is test-only and is not included in the production JAR.
Its model replies are scripted. No hosted model, Case generation or Judge call was
made for these checks. Live preflight, authenticated strategy selection, ten official
Cases, individual assessments, authentic screenshots and the final report remain.
The original supplied Python runners are unchanged. Keep their diagnostics and
interpret actual capture statuses; do not equate a generic note with missing data.
