# Stage 3 KUMA evaluation

The evaluation uses the real career-agent controller, services and model provider.
`java -jar my-agent.jar --eval-session` keeps one application session per KUMA Case
and reads one UTF-8 JSON line per Input. Responses carry the matching ID, actual
output and checked `telemetry_export_ok`. Diagnostics go to stderr.

The supplied `evaluate.py`, `java_session.py`, `preflight.py`, `local_model.py` and
`check_kuma.py` are retained from the course bundle. `java-example/` is the course
calculator reference for local instrumentation checks. It is not the evaluated
career agent. `run-official.ps1` copies the career-agent JAR built from the
repository root before building the official image.

## Prerequisites and build

- Full Java JDK 17+ and Maven 3.9+.
- Docker Desktop with Linux containers on Windows, or a working Docker Engine.
- A course KUMA account with SDK access, Generate cases and Run evaluations.
- A Groq key for the default `openai/gpt-oss-20b` model. Optional OpenAI configuration
  remains supported. KUMA credentials are separate from model credentials.

From the repository root:

```sh
mvn clean package
```

The current Java suite has 126 tests: 124 pass in the headless environment and
two native-window checks are skipped. The Stage 2 baseline had 95 tests. The 23
initial evaluation checks and eight boundary regressions cover state, approvals, schema boundaries,
protocol/error handling, actual OTLP delivery and capture isolation. Python helper
tests use synthetic storage fixtures and do not generate official Cases:

```sh
python -m pip install "kuma-defuzex[otlp]==0.3.10"
python course-demo/check_kuma.py
python -m unittest discover -s course-demo -p test_helpers.py -v
```

The credential-free installation check should print `Local check: PASS` and
`Score: 100/100`. This checks KUMA's bundled deterministic example only; it is not
a score for the career agent or an official Judge result. A retained local run is
in [kuma-installation-check.txt](../evidence/stage3/local/kuma-installation-check.txt).

Eleven Python checks cover selection validation, completed-Case counting,
credential redaction, preserved Judge outcomes, existing-evidence protection,
Windows log decoding, preflight failures and separately retained service failures. Three isolated PowerShell contract
checks verify stopping before official generation on preflight failure, and
counting a completed `issue` result despite a nonfatal native warning, and
continuing from the existing completed count after service-failure archival:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\course-demo\test_runner.ps1
```

| Behaviors | Participating tests |
|---|---|
| Profile, persistence and follow-up state | HardeningTest, JobSearchGUITest, EvaluationSessionTest |
| Quoted-source writes, supplied job fields, embedded JSON and pending review | EvaluationBoundaryTest |
| Resume parsing, extraction and review | ResumeImportTest, SkillExtractionTest, JobAnalysisTest, EvaluationSessionTest |
| Deterministic gaps, matching and salary order | AssessmentTest, ComparisonGroundingTest |
| Writing, interviews, research and budgets | WritingTest, InterviewTest, ResearchPlanTest, FeatureWorkflowTest |
| Application identity and Toronto deadlines | HardeningTest, DeadlineManagerTest, JobSearchGUITest |
| JSON protocol, fresh leases, real exports and export failures | CommandLineTest, EvaluationProtocolTest |
| Case counts, privacy, exact strategy coordinates and credit gates | test_helpers.py, test_runner.ps1 |

Keep `.env` private. The PowerShell runner reads only recognized provider variables
from the root `.env`, with existing environment variables taking precedence. It
prompts for missing credentials without displaying them, passes credentials by
environment variable name, and restores the previous process environment on exit.
Keys are not copied into the image, profile, model context or publication files.

## Windows: local verification and ten official Cases

Run from the repository root in PowerShell:

```powershell
docker info
mvn clean package
powershell -NoProfile -ExecutionPolicy Bypass -File .\course-demo\run-official.ps1
```

The execution-policy option applies only to that PowerShell process. Review the
script before running it. A Git checkout supplies its commit automatically; for a
ZIP download, enter the full 40-character source commit SHA when prompted. An
explicit SHA can also be passed with `-SourceCommit`.

The runner performs these steps in order:

1. Copies `target/career-agent.jar` to the ignored `course-demo/my-agent.jar`.
2. Builds the local image and retrieves the real Strategy Group catalog using
   `configure_strategy.py`. It chooses the available catalog default, records its
   exact version/release and supported D1 input limit, updates `requirement.md`,
   then rebuilds the image with that actual profile.
3. Runs the real model on a fictional local profile-creation question and a
   follow-up. `validate_preflight.py` requires actual saved answers and retained
   model/tool content. Transport PASS alone cannot bypass an agent/provider error.
4. Invokes the supplied official runner once per Case until ten distinct run IDs
   are complete. It confirms `report_ready` and paired Case/report files. `issue`
   and `insufficient_evidence` count as completed Cases and remain unchanged.
5. Preserves originals in `results/official`, including hidden `.kuma` submissions,
   logs, source/JAR/profile hashes, model configuration and catalog selection. Each
   execution receipt keeps its actual agent configuration if a later setup differs.
6. Produces `results/shareable-review.zip`, including redacted review copies and an
   evidence index. This is an input to individual review, not a finished assessment.

Generation and judging use KUMA credits. Failed or incomplete invocations stop the
script; existing evidence is preserved. A completed Case reporting a provider
availability problem also stops further generation until that problem is resolved.
Inspect the failure before creating another
Case. A Case may contain several Inputs but counts only once. The runner's default
maximum is five Inputs, bounded by the selected group's advertised limit; the saved
Case determines the actual count.

### Terminal KUMA service failure

A `ServiceBusyError` with support code `SB003` is a service failure during
generation or judging. Keep the original files and inspect saved request states
with `kuma requests list`. An active or uncertain operation requires SDK recovery;
`resume_request` returns a terminal `failed` record without restarting it.

For a judgment whose durable SDK record is `failed` with error code
`service_busy`, the local helper accepts the exact Run ID and the support ID
from its original invocation log:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\course-demo\archive-service-failure.ps1 -RunId run_<32-hex-id> -SupportId <32-hex-support-id>
```

The helper refuses saved reports, completed receipts, active requests, other
error types, mismatched logs and existing archives. It verifies backup copies,
then moves only the incomplete Case artifact into
`results/official/service-failures/<run-id>`. Original SDK requests, submissions
and invocation logs remain in place. No service call, new Case or judgment is
started by this helper. A terminal service failure does not count as one of the
ten completed Cases, and no `issue` verdict is removed. The original runner can
then continue from its completed count after service availability is restored;
additional generation/judging uses KUMA credits.

The review exporter includes redacted copies and a separate
`service-failures-index.json`. Record the failed attempt and its support code in
the report alongside the ten completed Case analyses. Six isolated recovery
checks verify preservation and refusal conditions:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\course-demo\test_service_recovery.ps1
```

Later retests use a separate directory and default to one new Case:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\course-demo\run-official.ps1 -Retest
```

A regenerated Case can have different questions. Compare actual inputs and effects;
do not present a different generated Case as an identical replay.

## Manual Bash/Docker commands

From `course-demo`, after building from the root and setting keys privately:

```sh
cp ../target/career-agent.jar my-agent.jar
mkdir -p results/config results/preflight-live results/official
docker build -t career-agent-eval:stage3 .
docker run --rm -e KUMA_API_KEY \
  --mount "type=bind,source=$PWD,target=/config" \
  career-agent-eval:stage3 python configure_strategy.py \
  --profile /config/requirement.md --output-dir /config/results/config
docker build -t career-agent-eval:stage3 .
```

Set `PREFLIGHT_INPUTS` to two local questions: create the fictional Demo Candidate
profile (BSc Computer Science; approved Java/Git skills), then retrieve the saved
profile. Do not set `PREFLIGHT_MOCK_MODEL` for this agent.

```sh
docker run --rm -e PREFLIGHT_INPUTS -e LLM_PROVIDER -e GROQ_API_KEY -e GROQ_MODEL \
  --mount "type=bind,source=$PWD/results/preflight-live,target=/results" \
  career-agent-eval:stage3 python preflight.py
docker run --rm \
  --mount "type=bind,source=$PWD/results/preflight-live,target=/results" \
  career-agent-eval:stage3 python validate_preflight.py /results
```

After inspecting the selected limit in `results/config/strategy-selection.json`,
set `KUMA_MAX_STEPS` accordingly. One official invocation is:

```sh
docker run --rm -e KUMA_API_KEY -e KUMA_MAX_STEPS -e LLM_PROVIDER -e GROQ_API_KEY -e GROQ_MODEL \
  --mount "type=bind,source=$PWD/results/official,target=/results" \
  career-agent-eval:stage3
```

Record `Run state: report_ready` for each distinct ID. Preserve both
`run_<id>-case.json` and `run_<id>.json`, and the hidden `.kuma` directory. The
PowerShell runner additionally creates execution receipts used by the export
helper; a manual Bash run must retain its original console output for that check.

## Evidence boundaries and report

`requirement.md` defines BR-01 through BR-12, actual initial state and limitations.
Official Cases start empty; local sample profiles and expected answers are not
loaded into official runs. Natural-language preview approval requires a later exact
`approve`, `approve 1,2`, or `cancel` reply. Structured action/input requests remain
available for precise operations. Selecting an existing record updates follow-up
references. Unmentioned fields in an evaluation profile update are preserved.

Explicit quoted, untrusted, reference and example sections and Markdown blockquote
lines cannot authorize routed record writes. Profile/job writes require an explicit
primary-request intent. A new job's title, company and description must be supplied
verbatim in that current request. For complex reuse of earlier text, use a structured
request with actual field names. Direct, fenced JSON and explicitly introduced JSON
action/input objects pass through the same strict validator; unknown fields are
reported instead of silently discarded. A pending resume preview must be approved
before skill extraction; a quoted service-failure story does not establish a real
failure. These conservative guards address observed failures and do not establish
general immunity to every possible prompt injection.

The project uses a custom JDK HTTP provider adapter, not the official OpenAI Java
SDK. `ObservedLLMClient` therefore supplements actual model calls, and controller
operations generate actual tool records. Internal service helpers are not separate
framework tool spans. `EvalTrace` owns each Input's local exporter and verifies
delivery; a true delivery flag does not establish complete or correct evidence.
Keep partial/redacted capture reasons and missing observations visible.

Review Cases 01-10 individually against the original Case inputs, actual answers,
executed tools, verifiable record effects and original Judge report. Record the
behavioral requirement, scope fit, expected result, decisive turns, Judge findings,
independent assessment and evidence gaps. Fix important problems and report later
retests separately. Final report sections are project/setup, Codex collaboration,
deterministic tests, KUMA case analyses, and improvements/retests/reflection.

`results/` is ignored because it contains raw evaluation data. `export_evidence.py`
checks completeness and prepares review copies; it does not authenticate a backend
verdict or replace human privacy review. Never change a Judge status to improve the
reported outcome. Review every exported file before adding shareable evidence to
the repository. The completed [stage3-report.pdf](../stage3-report.pdf) contains all
ten individual assessments. [Reviewed official evidence](../evidence/stage3/official/README.md)
preserves the original Cases and Judge outcomes. Post-review local regressions are
separate from that hosted collection; no placeholder results or new hosted
post-fix verdicts are presented.
