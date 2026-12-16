# AI Job Search and Career Agent — EECS3311

A Java application with a Swing GUI and CLI for profiles, resumes, jobs, matching,
applications, writing, interviews, company research and career plans. Both
interfaces use the same application services and local JSON records.

## 1. Prerequisites and build

- A full **JDK 17+** (Java 21 is also supported), such as [Eclipse Temurin](https://adoptium.net/temurin/releases/).
- **Maven 3.9+**, installed using the [Maven instructions](https://maven.apache.org/install.html).
- Internet access for dependency downloads and live AI features.
- A Groq API key for AI features; manual records, parsing and matching work without it.

Open a terminal in the project root, containing `pom.xml`, `src` and `.env.example`:

```sh
java -version
javac -version
mvn -version
mvn clean package
```

Maven installs the dependencies declared in [pom.xml](pom.xml), runs the tests and
builds **`target/career-agent.jar`** with its runtime libraries. No separate database
server is required. Use `mvn test` to run tests alone; no real API key is needed.
Two native-window checks are skipped when a graphical display is unavailable.

## 2. Local configuration

Create a private **`.env`** in the project root by copying `.env.example`. Set:

```dotenv
LLM_PROVIDER=groq
GROQ_API_KEY=YOUR_LOCAL_API_KEY_HERE
GROQ_MODEL=openai/gpt-oss-20b
```

Create your key at [Groq Console](https://console.groq.com/keys). Edit only the
private `.env`; never commit real keys. Environment variables override `.env`.
Optional OpenAI settings are shown in [.env.example](.env.example).

Records are saved in the ignored `data/` directory. Keep both `.env` and `data/`
when updating from a ZIP, and run one interface at a time because they share records.

## 3. Launch the GUI or CLI

### GUI

```sh
java -cp target/career-agent.jar ca.yorku.careeragent.ui.JobSearchGUI
```

Use the sidebar to select a workflow. Start in **Skills profile**, enter candidate
details and click **Save profile**. **Clear profile** clears the editor;
**Reload profile** restores the last saved profile.

### Interactive CLI

```sh
java -jar target/career-agent.jar
```

At `career-agent>`, use `help` to list commands and `exit` to quit. Run `ai status`
and then `ai verify` to check live access; verification asks for consent first.

### Standalone CLI options

| Option | Meaning |
|---|---|
| No options | Interactive CLI reading commands and answers from standard input |
| `--input FILE` or `-input FILE` | Execute a UTF-8 JSON task file |
| `--input -` | Read one complete JSON task from standard input until EOF |
| `--data-dir DIR` | Use a separate record directory; default `data` |
| `--allow-ai` | Consent to send relevant records for batch AI requests |
| `--help` or `-h` | Show options and task format |
| `--eval-session` | KUMA JSON-line session; use without other options |

Tasks use `{"action":"profile.show","input":{}}`, or
`{"requests":[...]}` for multiple actions. Input values are strings. Batch output
is JSON; exit codes are **0** success, **1** failed request and **2** invalid input.
A failed batch stops without undoing earlier successful actions.

## 4. Example usage

### CLI task file

This included example needs no API key:

```sh
java -jar target/career-agent.jar --input examples/cli-demo.json --data-dir data/cli-demo
```

It creates a fictional profile and posting, saves reviewed requirements, identifies
**Java matched / SQL missing**, and returns a **65%** weighted match. Use a fresh
`data/cli-demo` directory for the first run. See [the task file](examples/cli-demo.json).

After configuring your key, use the same records for an AI explanation:

```sh
java -jar target/career-agent.jar --input examples/cli-ai-task.json --data-dir data/cli-demo --allow-ai
```

For standard input in PowerShell:

```powershell
Get-Content -Raw examples/cli-ai-task.json | java -jar target/career-agent.jar --input - --data-dir data/cli-demo --allow-ai
```

AI consent permits sending records; generated skills, requirements and documents
still require their separate review/approval steps.

### Equivalent GUI workflow

1. Save a profile with skills **Java, Git**.
2. In **Resumes**, import `examples/demo-resume.pdf`, review the preview and save.
3. In **Jobs & matching**, add a posting and save it. Set **Manual requirements…**
   to required **Java, SQL** and preferred **Git**.
4. Select **Skill gaps** or **Rank jobs**. With a key, **Analyze…** and **Extract skills…**
   generate proposals for review before saving.

## 5. Feature demonstrations

Each feature has a **GUI Link** followed by a **CLI Link**, starting at 00:00.
The [Stage 2 report](stage2-report.pdf) includes the original requirements,
implementation explanations and screenshots for all seventeen features.

| Feature | Demonstrations | Screenshot |
|---|---|---|
| F01 — Candidate Profile Management | [GUI Link](https://youtu.be/a_7-OBFc5FA?t=0)<br>[CLI Link](https://youtu.be/rSdcdK7djJc?t=0) | [F01 screenshot](docs/screenshots/F01.png) |
| F02 — Resume Import | [GUI Link](https://youtu.be/rag1yg8JqYM?t=0)<br>[CLI Link](https://youtu.be/rXKyAUBPfZk?t=0) | [F02 screenshot](docs/screenshots/F02.png) |
| F03 — Resume Skill Extraction | [GUI Link](https://youtu.be/uXXMgsYg68I?t=0)<br>[CLI Link](https://youtu.be/pxfFihLwaPE?t=0) | [F03 screenshot](docs/screenshots/F03.png) |
| F04 — Job Import | [GUI Link](https://youtu.be/dseg56TGSqo?t=0)<br>[CLI Link](https://youtu.be/gdHN0RPydpg?t=0) | [F04 screenshot](docs/screenshots/F04.png) |
| F05 — Job Description Analysis | [GUI Link](https://youtu.be/cmS2x1T1Tc8?t=0)<br>[CLI Link](https://youtu.be/q9q5eHOaXto?t=0) | [F05 screenshot](docs/screenshots/F05.png) |
| F06 — Skill Gap Identification | [GUI Link](https://youtu.be/94zQE5TPGRs?t=0)<br>[CLI Link](https://youtu.be/Ad5xzEYVtz4?t=0) | [F06 screenshot](docs/screenshots/F06.png) |
| F07 — Job Matching | [GUI Link](https://youtu.be/2SiS0G3_02M?t=0)<br>[CLI Link](https://youtu.be/2RrhQOMezEk?t=0) | [F07 screenshot](docs/screenshots/F07.png) |
| F08 — Job Comparison | [GUI Link](https://youtu.be/kudm4QjJyPc?t=0)<br>[CLI Link](https://youtu.be/WrjT-NVL-zU?t=0) | [F08 screenshot](docs/screenshots/F08.png) |
| F09 — Customized Resume Suggestions | [GUI Link](https://youtu.be/xvG0E3s51CQ?t=0)<br>[CLI Link](https://youtu.be/S7BvsngTCUs?t=0) | [F09 screenshot](docs/screenshots/F09.jpg) |
| F10 — Cover Letter Drafting | [GUI Link](https://youtu.be/LDz5NG0jGC4?t=0)<br>[CLI Link](https://youtu.be/A9ayRYTmc9Y?t=0) | [F10 screenshot](docs/screenshots/F10.png) |
| F11 — Interview Question Generation | [GUI Link](https://youtu.be/nh1YAB0DnqA?t=0)<br>[CLI Link](https://youtu.be/WMgN_87MDAQ?t=0) | [F11 screenshot](docs/screenshots/F11.png) |
| F12 — Mock Interview | [GUI Link](https://youtu.be/bmaXwKWqH-A?t=0)<br>[CLI Link](https://youtu.be/4k0ZOYJNH1Y?t=0) | [F12 screenshot](docs/screenshots/F12.png) |
| F13 — Interview Answer Feedback | [GUI Link](https://youtu.be/cROrSsUEbSQ?t=0)<br>[CLI Link](https://youtu.be/RddPFQT3lUM?t=0) | [F13 screenshot](docs/screenshots/F13.png) |
| F14 — Application Tracking | [GUI Link](https://youtu.be/nMa3M06CLVc?t=0)<br>[CLI Link](https://youtu.be/THbXWWsypno?t=0) | [F14 screenshot](docs/screenshots/F14.jpg) |
| F15 — Deadline Tracking | [GUI Link](https://youtu.be/dCIjHg0C6sQ?t=0)<br>[CLI Link](https://youtu.be/0ysiJabqwNU?t=0) | [F15 screenshot](docs/screenshots/F15.jpg) |
| F16 — Company Research Notes | [GUI Link](https://youtu.be/71LjEAsCVNE?t=0)<br>[CLI Link](https://youtu.be/jx_wRE3DoWg?t=0) | [F16 screenshot](docs/screenshots/F16.jpg) |
| F17 — Career Development Plan | [GUI Link](https://youtu.be/QQYZjPArcyo?t=0)<br>[CLI Link](https://youtu.be/7acJ_UHYX7Q?t=0) | [F17 screenshot](docs/screenshots/F17.jpg) |

## 6. Stage 3: KUMA evaluation

Additional prerequisites: Docker with Linux containers, course KUMA access and
private KUMA/model-provider keys. Build from the project root with `mvn clean package`.

The persistent evaluation entry point is:

```sh
java -jar target/career-agent.jar --eval-session
```

It accepts UTF-8 JSON lines with `id`, `input` and `otlp`, retains state across
Inputs in one Case, and returns one JSON response with the matching ID. A new
Case starts empty. Diagnostics go to stderr.

To build the image, verify a real-model preflight and collect the official Cases
from PowerShell:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\course-demo\run-official.ps1
```

The script copies the built JAR, records the catalog selection, prompts privately
for missing credentials, checks preflight and collects ten completed Cases.
**Official generation and judging consume KUMA credits.** A ZIP download prompts
for the full source commit SHA. Results remain in ignored `course-demo/results/`.

See the [evaluation README](course-demo/README.md) for preflight-only Docker
commands, Bash instructions, recovery and separate retests, and
[requirement.md](course-demo/requirement.md) for BR-01–BR-12 and agent limitations.

## 7. Reports and evidence

- [Stage 1 report](<Stage 1 Project Report.pdf>)
- [Stage 2 report](stage2-report.pdf) · [Implemented UML](Diagrams/stage2_class_diagram.png)
- Stage 3 report PDF: prepared for separate publication; covers setup, Codex collaboration, tests, ten Case assessments and retests.
- [Official KUMA evidence](evidence/stage3/official/README.md) · [Evaluation screenshots](evidence/stage3/screenshots/README.md)
- [Local test and preflight evidence](evidence/stage3/local) · [Feature verification](docs/feature-verification.md)
- [Implementation status and limitations](docs/stage2-progress.md) · [Commit summary](docs/weekly-commit-summary.md)
