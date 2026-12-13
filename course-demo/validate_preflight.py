"""Check saved project-specific preflight answers before buying official Cases."""
import argparse
import json
from pathlib import Path


def audit(root, expect_model=True):
    run_dirs = [p for p in (root / ".kuma" / "runs").glob("*") if p.is_dir()]
    if not run_dirs:
        raise ValueError("No saved local preflight run exists")
    latest = max(run_dirs, key=lambda p: p.stat().st_mtime_ns)
    paths = sorted((latest / "submissions").glob("step-*.json"))
    if len(paths) != 2:
        raise ValueError("The project preflight requires exactly two saved Inputs")
    notes = []
    for index, path in enumerate(paths):
        step = json.loads(path.read_text(encoding="utf-8"))
        output = step.get("output")
        if not isinstance(output, str) or output.startswith("ERROR:"):
            raise ValueError("Preflight returned a feature/provider error; stop before official generation")
        if index == 0 and "Profile saved for Demo Candidate" not in output:
            raise ValueError("Preflight did not create the expected fictional profile")
        if index == 1 and not all(word in output for word in ["Demo Candidate", "Java", "Git"]):
            raise ValueError("Preflight follow-up did not retrieve the actual saved profile")
        trace = step.get("extensions", {}).get("trace_evidence", {})
        spans = trace.get("spans", [])
        models = [s for s in spans if "model_content" in s]
        tools = [s for s in spans if "tool_content_status" in s]
        accepted = {"present", "redacted"}
        model_ok = any(all(s["model_content"].get(k, {}).get("status") in accepted for k in ["input", "output"]) for s in models)
        tool_ok = any(all(s["tool_content_status"].get(k) in accepted for k in ["arguments", "result"]) for s in tools)
        notes.append({"input_id": step.get("input_id"), "model_content_present_or_redacted": model_ok,
                      "tool_content_present_or_redacted": tool_ok, "trace_reasons": trace.get("reasons", [])})
        if not tool_ok or expect_model and not model_ok:
            raise ValueError("Project preflight execution worked but expected capture is missing; inspect the saved evidence")
    return {"execution": "pass", "saved_input_count": len(paths), "local_run_directory": latest.name,
            "scope": "Local project preflight only; not an official KUMA Case or grade", "steps": notes}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("results", type=Path)
    parser.add_argument("--deterministic-only", action="store_true")
    args = parser.parse_args()
    summary = audit(args.results, not args.deterministic_only)
    (args.results / "preflight-summary.json").write_text(json.dumps(summary, indent=2) + "\n", encoding="utf-8")
    print("Project preflight verified: real profile save/read, two Inputs, retained tool evidence.")
    if not args.deterministic_only:
        print("Model request/response observations are present or explicitly redacted on both Inputs.")
    print("Any partial/redacted capture reasons remain in preflight-summary.json.")


if __name__ == "__main__":
    main()
