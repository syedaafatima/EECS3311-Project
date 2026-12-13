"""Prepare review copies of completed official runs; never change Judge outcomes."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re

TOKEN = re.compile(r"(?:dfx_[A-Za-z0-9._-]{12,}|gsk_[A-Za-z0-9_-]{12,}|sk-(?:proj-)?[A-Za-z0-9_-]{16,}|github_pat_[A-Za-z0-9_]{16,}|gh[pousr]_[A-Za-z0-9]{16,})")


def redact(value, secrets):
    if isinstance(value, dict):
        sensitive = {"authorization", "api_key", "kuma_api_key", "groq_api_key", "openai_api_key", "access_token"}
        return {k: "[REDACTED CREDENTIAL]" if k.lower() in sensitive else redact(v, secrets) for k, v in value.items()}
    if isinstance(value, list):
        return [redact(v, secrets) for v in value]
    if isinstance(value, str):
        for secret in secrets:
            if len(secret) >= 8:
                value = value.replace(secret, "[REDACTED CREDENTIAL]")
        return TOKEN.sub("[REDACTED TOKEN]", value)
    return value


def completed_runs(root):
    runs = []
    for case_path in sorted(root.glob("*-case.json")):
        run_id = case_path.name[:-len("-case.json")]
        report_path = root / (run_id + ".json")
        log_path = root / (run_id + "-execution.json")
        if not report_path.is_file() or not log_path.is_file():
            continue
        report = json.loads(report_path.read_text(encoding="utf-8-sig"))
        case = json.loads(case_path.read_text(encoding="utf-8-sig"))
        execution = json.loads(log_path.read_text(encoding="utf-8-sig"))
        if report.get("run_id") != run_id or execution.get("run_state") != "report_ready":
            continue
        if case.get("origin") != "official" or report.get("status") not in {"pass", "issue", "insufficient_evidence"}:
            continue
        runs.append((run_id, case_path, report_path, log_path, case, report))
    return runs


def review_file(root, destination, path, secrets):
    relative = path.relative_to(root)
    if path.is_symlink() or not re.fullmatch(r"[A-Za-z0-9_.\-/]+", str(relative)):
        raise ValueError("Unexpected evidence path")
    original = path.read_bytes()
    encoding = "utf-16" if original.startswith((b"\xff\xfe", b"\xfe\xff")) else "utf-8-sig"
    value = json.loads(original.decode(encoding)) if path.suffix == ".json" else original.decode(encoding)
    cleaned = redact(value, secrets)
    target = destination / relative
    target.parent.mkdir(parents=True, exist_ok=True)
    target.write_text(json.dumps(cleaned, ensure_ascii=False, indent=2) + "\n" if path.suffix == ".json" else cleaned, encoding="utf-8")
    return {"path": str(relative), "source_sha256": hashlib.sha256(original).hexdigest(),
            "published_sha256": hashlib.sha256(target.read_bytes()).hexdigest(), "redacted": cleaned != value}


def prepare(root, destination, minimum=10):
    runs = completed_runs(root)
    if len(runs) != minimum:
        raise ValueError(f"Expected {minimum} distinct completed official run IDs; found {len(runs)}. Retests belong in another directory.")
    if destination.exists() and any(destination.iterdir()):
        raise ValueError("Evidence destination must be empty; preserve existing review copies")
    destination.mkdir(parents=True, exist_ok=True)
    secrets = [value for name, value in os.environ.items() if name in {"KUMA_API_KEY", "GROQ_API_KEY", "OPENAI_API_KEY", "GH_TOKEN", "GITHUB_TOKEN"}]
    index = []
    for number, (run_id, case_path, report_path, log_path, case, report) in enumerate(runs, 1):
        local = root / ".kuma" / "runs" / run_id
        paths = [case_path, report_path, log_path] + sorted(local.rglob("*.json")) if local.exists() else [case_path, report_path, log_path]
        receipt = json.loads(log_path.read_text(encoding="utf-8-sig"))
        invocation = receipt.get("invocation_log")
        if isinstance(invocation, str) and Path(invocation).name == invocation and (root / invocation).is_file():
            paths.append(root / invocation)
        files = []
        for path in paths:
            files.append(review_file(root, destination, path, secrets))
        steps = case.get("case", {}).get("steps", case.get("case", {}).get("inputs", []))
        index.append({"analysis_number": f"{number:02d}", "run_id": run_id, "actual_input_count": len(steps),
                      "judge_status": report["status"], "issues": len(report.get("issues", [])),
                      "evidence_gaps": len(report.get("evidence_gaps", [])), "files": files})
    failures = []
    failure_root = root / "service-failures"
    if failure_root.exists():
        for archive in sorted(failure_root.iterdir()):
            if not archive.is_dir() or archive.is_symlink():
                raise ValueError("Unexpected service-failure archive")
            summary_path = archive / "failure.json"
            summary = json.loads(summary_path.read_text(encoding="utf-8-sig"))
            if summary.get("status") != "service_failure" or summary.get("counted_as_completed") is not False:
                raise ValueError("Service failures must remain separate from completed Cases")
            files = []
            for path in sorted(archive.rglob("*")):
                if path.is_symlink():
                    raise ValueError("Unexpected service-failure evidence link")
                if path.is_file():
                    if path.suffix not in {".json", ".log", ".md", ".txt"}:
                        raise ValueError("Unexpected service-failure evidence format")
                    files.append(review_file(root, destination, path, secrets))
            failures.append({"run_id": summary["run_id"], "status": "service_failure",
                             "counted_as_completed": False, "files": files})
    (destination / "service-failures-index.json").write_text(json.dumps(failures, indent=2) + "\n", encoding="utf-8")
    for name in ["run-manifest.json", "catalog.json", "agent-profile.md"]:
        path = root / name
        if path.is_file():
            value = json.loads(path.read_text(encoding="utf-8-sig")) if path.suffix == ".json" else path.read_text(encoding="utf-8-sig")
            cleaned = redact(value, secrets)
            (destination / name).write_text(json.dumps(cleaned, indent=2) + "\n" if path.suffix == ".json" else cleaned, encoding="utf-8")
    (destination / "evidence-index.json").write_text(json.dumps(index, indent=2) + "\n", encoding="utf-8")
    (destination / "REVIEW-BEFORE-PUBLISHING.txt").write_text(
        "These are review copies. Original Judge statuses are preserved. Review all Case text, model/tool content, "
        "personal data, paths and omissions before publication. Redaction changes artifact hashes; retain the private originals. "
        "The index does not substitute for individual student assessments of Cases 01-10.\n", encoding="utf-8")
    return index


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("results", type=Path)
    parser.add_argument("destination", type=Path)
    parser.add_argument("--count", type=int, default=10)
    args = parser.parse_args()
    index = prepare(args.results, args.destination, args.count)
    print("Prepared review copies for", len(index), "completed official Cases; Judge outcomes preserved.")


if __name__ == "__main__":
    main()
