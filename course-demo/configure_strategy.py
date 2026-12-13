"""Resolve an available Strategy Group from KUMA's real catalog before official generation."""
import argparse
import json
import os
from pathlib import Path
import yaml
from kuma.client import KumaClient
from kuma.transport.backend import DEFAULT_BASE_URL


def select(catalog, group_id=None, version=None, difficulty="D1", max_steps=5):
    if (group_id is None) != (version is None):
        raise ValueError("Supply both group ID and version, or neither")
    coordinate = (group_id, version) if group_id else (catalog.default.id, catalog.default.version)
    candidates = [g for g in catalog.groups if g.coordinate == coordinate and g.available]
    if len(candidates) != 1:
        raise ValueError("The selected Strategy Group/version is not currently available")
    group = candidates[0]
    if difficulty not in group.limits.supported_difficulties:
        raise ValueError("The selected group does not support the requested difficulty")
    if not 1 <= max_steps <= 10:
        raise ValueError("Requested max steps must be 1-10")
    return {
        "id": group.id, "version": group.version, "catalog_release": catalog.catalog_release,
        "difficulty": difficulty, "max_steps": min(max_steps, group.limits.max_steps),
        "required_capabilities": list(group.required_capabilities),
    }


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--profile", type=Path, default=Path("requirement.md"))
    parser.add_argument("--output-dir", type=Path, default=Path("results/config"))
    parser.add_argument("--group")
    parser.add_argument("--version")
    parser.add_argument("--difficulty", default="D1")
    parser.add_argument("--max-steps", type=int, default=5)
    args = parser.parse_args()
    client = KumaClient(base_url=os.environ.get("KUMA_BASE_URL", DEFAULT_BASE_URL))
    catalog = client.strategy_group_catalog()
    chosen = select(catalog, args.group, args.version, args.difficulty, args.max_steps)
    text = args.profile.read_text(encoding="utf-8-sig")
    sections = text.split("---", 2)
    if len(sections) != 3 or sections[0].strip():
        raise ValueError("Agent profile must start with YAML front matter")
    metadata = yaml.safe_load(sections[1])
    metadata["strategy_group"] = {"schema_version": "kuma.strategy_group_selection.v1", "id": chosen["id"], "version": chosen["version"]}
    args.profile.write_text("---\n" + yaml.safe_dump(metadata, sort_keys=False, allow_unicode=True) + "---" + sections[2], encoding="utf-8")
    args.output_dir.mkdir(parents=True, exist_ok=True)
    (args.output_dir / "catalog.json").write_text(json.dumps(catalog.to_dict(), indent=2) + "\n", encoding="utf-8")
    (args.output_dir / "strategy-selection.json").write_text(json.dumps(chosen, indent=2) + "\n", encoding="utf-8")
    print("Selected Strategy Group:", chosen["id"], chosen["version"])
    print("Difficulty:", chosen["difficulty"], "Max Inputs per Case:", chosen["max_steps"])


if __name__ == "__main__":
    main()
