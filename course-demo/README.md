# Stage 3 evaluation

The supplied KUMA runner targets version 0.3.10. Read `KUMA-Guide.pdf` and
`READ-ME-FIRST.txt` for its original walkthrough. The calculator in `java-example/`
is a reference, separate from the actual career agent.

## Build

With JDK 17+, Maven 3.9+ and Docker running, use PowerShell from the project root:

```powershell
mvn clean package
Copy-Item .\target\career-agent.jar .\course-demo\my-agent.jar
Set-Location .\course-demo
New-Item -ItemType Directory -Path results -Force | Out-Null
docker build -t career-agent-eval:stage3 .
docker run --rm career-agent-eval:stage3 python check_kuma.py
```

The installation check's 100/100 score measures KUMA's bundled deterministic
example, not the career agent or hosted Judge. The Docker build excludes `.env`
and saved application records.

## Live project preflight

Configure model credentials privately in this terminal:

```powershell
$env:LLM_PROVIDER = 'groq'
$env:GROQ_MODEL = 'openai/gpt-oss-20b'
$careerGroqSecret = Read-Host 'Groq API key' -AsSecureString
$env:GROQ_API_KEY = [System.Net.NetworkCredential]::new('', $careerGroqSecret).Password
$env:PREFLIGHT_INPUTS = '["Create a candidate profile. Name: Demo Candidate. Education: BSc Computer Science. Skills: Java, Git. Location: Toronto.","Show the candidate profile saved in the previous input."]'
docker run --rm -e LLM_PROVIDER -e GROQ_MODEL -e GROQ_API_KEY -e PREFLIGHT_INPUTS --mount "type=bind,source=$($PWD.Path)/results,target=/results" career-agent-eval:stage3 python preflight.py
```

Verify that the first output saved the supplied profile and the second returned
the same facts. Inspect submissions under `results/.kuma/runs/` for actual model
inputs/outputs and executed tool arguments/results. Save the console output and
authentic screenshots. This uses the model provider but makes no hosted KUMA
generation or Judge call. Execution PASS alone does not prove correct business
results or complete capture.

Do not set `PREFLIGHT_MOCK_MODEL=1` for this project: that supplied mock supports
only the calculator. Launching evaluation mode allows its current conversation
and relevant Case records to be sent to the selected model. It does not waive
separate approval of saved proposals/documents. Keep real keys out of files,
reports, Git and screenshots.

## Select a strategy and evaluate one Case

```powershell
$careerKumaSecret = Read-Host 'KUMA API key' -AsSecureString
$env:KUMA_API_KEY = [System.Net.NetworkCredential]::new('', $careerKumaSecret).Password
docker run --rm -e KUMA_API_KEY --mount "type=bind,source=$($PWD.Path)/results,target=/results" career-agent-eval:stage3 kuma strategies list --output /results/catalog.json
```

Open `results/catalog.json`. Choose an available group that fits the actual career
workflows, checking required capabilities and supported difficulty. Replace both
placeholders in `requirement.md` with its exact advertised ID and quoted version.
Rebuild after editing the profile, then run one official Case:

```powershell
docker build -t career-agent-eval:stage3 .
$env:KUMA_MAX_STEPS = '3'
docker run --rm -e KUMA_API_KEY -e LLM_PROVIDER -e GROQ_MODEL -e GROQ_API_KEY -e KUMA_MAX_STEPS --mount "type=bind,source=$($PWD.Path)/results,target=/results" career-agent-eval:stage3
```

Each invocation generates and evaluates **one Case**. After preserving its result,
repeat until there are **10 distinct completed run IDs**. `KUMA_MAX_STEPS` limits
Inputs inside each Case; it does not request ten Cases. Official generation and
judging consume KUMA credits. Formal Inputs come from KUMA, not student fixtures.

For each run confirm `Run state: report_ready` and retain:

- `run_<id>-case.json`: generated Case;
- `run_<id>.json`: original Judge report;
- `.kuma/`: available submissions and trace/file evidence;
- console output, source/JAR identifier and authentic screenshots.

Keep `issue` and `insufficient_evidence` outcomes as well as passes. On service
failure or timeout, preserve existing artifacts and safe support IDs before
retrying; do not blindly generate replacement Cases.

The provided `check_trace()` always prints its partial/redacted-capture reminder.
A no-tool note can be legitimate for clarification/refusal. Inspect actual actions
and capture statuses. The project supplements its custom JDK HTTP model calls and
executed career operations; it does not claim automatic OpenAI Java SDK capture.
Receiver tokens are used only by the exporter, never in model prompts.

## Tests and report evidence

From the project root:

```powershell
mvn test
mvn "-Dtest=CareerEvaluationTest,EvaluationTransportTest" test
```

New checks cover persistent state, exact IDs, UTF-8/JSON protocol, isolation and
cleanup, real tool effects, approval/source boundaries, unknown fields, per-Input
receiver settings and truthful export failures. Existing tests cover F01-F17.

Keep local checks separate from official Cases. Each final analysis must identify
the Case/run IDs, behavioral requirement, capability fit, decisive Inputs, actual
outputs/actions, Judge findings, independent assessment and evidence limits.
Keep improvements/retests separate from the original ten analyses. The final
report is prepared once official evidence is available. Review publication copies
and obtain approval before pushing.

Clear terminal credentials when finished:

```powershell
Remove-Item Env:KUMA_API_KEY -ErrorAction SilentlyContinue
Remove-Item Env:GROQ_API_KEY -ErrorAction SilentlyContinue
```
