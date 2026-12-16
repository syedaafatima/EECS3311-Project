"""Synthetic filesystem fixtures for helper contracts; none are official KUMA results."""
import json
import tempfile
import unittest
from pathlib import Path
from types import SimpleNamespace as NS
from configure_strategy import select
from export_evidence import completed_runs, prepare, redact
from validate_preflight import audit


class EvaluationHelpersTest(unittest.TestCase):
    def catalog(self, available=True):
        group = NS(id="unit-group", version="7", coordinate=("unit-group", "7"), available=available,
                   limits=NS(max_steps=3, supported_difficulties=("D0", "D1")), required_capabilities=())
        return NS(default=NS(id="unit-group", version="7"), groups=[group], catalog_release="a"*64)

    def test_selection_uses_exact_available_catalog_coordinate_and_limits(self):
        selected = select(self.catalog(), max_steps=8)
        self.assertEqual(("unit-group", "7", 3), (selected["id"], selected["version"], selected["max_steps"]))

    def test_unavailable_group_wrong_version_and_unsupported_difficulty_fail(self):
        for catalog, args in [(self.catalog(False), {}), (self.catalog(), {"group_id":"unit-group","version":"8"}),
                              (self.catalog(), {"difficulty":"D2"}), (self.catalog(), {"max_steps":0})]:
            with self.assertRaises(ValueError): select(catalog, **args)

    def write_run(self, root, run_id="run_synthetic_unit", status="issue", inputs=3):
        documents = {
            run_id+"-case.json": {"origin":"official", "case":{"steps":[{"input":"synthetic unit fixture"}]*inputs}},
            run_id+".json": {"run_id":run_id,"status":status,"issues":[{"message":"unit finding"}],"evidence_gaps":[]},
            run_id+"-execution.json": {"run_id":run_id,"run_state":"report_ready"},
        }
        for name,value in documents.items(): (root/name).write_text(json.dumps(value), encoding="utf-8")

    def test_multiturn_case_counts_once_by_completed_run_id(self):
        with tempfile.TemporaryDirectory() as directory:
            root=Path(directory);self.write_run(root,inputs=3)
            self.assertEqual(1,len(completed_runs(root)))
            index=prepare(root,root/"review",minimum=1)
            self.assertEqual(3,index[0]["actual_input_count"])
            self.assertEqual("issue",index[0]["judge_status"])

    def test_case_without_report_or_report_ready_receipt_is_not_complete(self):
        with tempfile.TemporaryDirectory() as directory:
            root=Path(directory);self.write_run(root)
            (root/"run_synthetic_unit-execution.json").unlink()
            self.assertEqual([],completed_runs(root))
            with self.assertRaises(ValueError): prepare(root,root/"review",minimum=1)

    def test_redaction_preserves_judge_status_and_private_originals(self):
        with tempfile.TemporaryDirectory() as directory:
            root=Path(directory);self.write_run(root,status="insufficient_evidence")
            original=(root/"run_synthetic_unit.json").read_bytes()
            index=prepare(root,root/"review",minimum=1)
            public=json.loads((root/"review/run_synthetic_unit.json").read_text())
            self.assertEqual("insufficient_evidence",public["status"])
            self.assertEqual(original,(root/"run_synthetic_unit.json").read_bytes())
            self.assertEqual("insufficient_evidence",index[0]["judge_status"])
        secret="synthetic-private-value"
        result=redact({"status":"issue","message":secret,"Authorization":"Bearer unit"},[secret])
        self.assertEqual("issue",result["status"])
        self.assertNotIn(secret,result["message"])
        self.assertEqual("[REDACTED CREDENTIAL]",result["Authorization"])

    def test_existing_evidence_is_never_overwritten(self):
        with tempfile.TemporaryDirectory() as directory:
            root=Path(directory);self.write_run(root);destination=root/"review";destination.mkdir()
            (destination/"keep.txt").write_text("existing evidence")
            with self.assertRaises(ValueError):prepare(root,destination,minimum=1)
            self.assertEqual("existing evidence",(destination/"keep.txt").read_text())

    def test_windows_utf16_logs_are_exported_as_reviewable_utf8(self):
        with tempfile.TemporaryDirectory() as directory:
            root=Path(directory);self.write_run(root)
            (root/"unit.log").write_text("Run state: report_ready\n",encoding="utf-16")
            (root/"run_synthetic_unit-execution.json").write_text(json.dumps({"run_state":"report_ready","invocation_log":"unit.log"}))
            prepare(root,root/"review",minimum=1)
            self.assertIn("report_ready",(root/"review/unit.log").read_text(encoding="utf-8"))

    def test_archived_service_failures_are_preserved_redacted_and_not_counted(self):
        with tempfile.TemporaryDirectory() as directory:
            root=Path(directory);self.write_run(root)
            archive=root/"service-failures/run_synthetic_failed";archive.mkdir(parents=True)
            (archive/"failure.json").write_text(json.dumps({"run_id":"run_synthetic_failed","status":"service_failure","counted_as_completed":False}))
            original=json.dumps({"origin":"official","case":{"steps":["gsk_"+"a"*20]}})
            (archive/"run_synthetic_failed-case.json").write_text(original)
            (archive/"invocation-unit.log").write_text("ServiceBusyError SB003",encoding="utf-16")
            self.assertEqual(1,len(completed_runs(root)))
            index=prepare(root,root/"review",minimum=1)
            self.assertEqual(1,len(index))
            failures=json.loads((root/"review/service-failures-index.json").read_text())
            self.assertEqual(False,failures[0]["counted_as_completed"])
            self.assertEqual(original,(archive/"run_synthetic_failed-case.json").read_text())
            public=(root/"review/service-failures/run_synthetic_failed/run_synthetic_failed-case.json").read_text()
            self.assertIn("REDACTED TOKEN",public)
            self.assertNotIn("gsk_"+"a"*20,public)
            self.assertIn("SB003",(root/"review/service-failures/run_synthetic_failed/invocation-unit.log").read_text())

    def test_service_failure_cannot_be_relabelled_as_a_completed_case(self):
        with tempfile.TemporaryDirectory() as directory:
            root=Path(directory);self.write_run(root)
            archive=root/"service-failures/run_synthetic_failed";archive.mkdir(parents=True)
            (archive/"failure.json").write_text(json.dumps({"run_id":"run_synthetic_failed","status":"service_failure","counted_as_completed":True}))
            with self.assertRaises(ValueError):prepare(root,root/"review",minimum=1)

    def preflight(self, root, error=False):
        folder=root/".kuma/runs/local-synthetic-unit/submissions";folder.mkdir(parents=True)
        for index,output in enumerate(["Profile saved for Demo Candidate.","Demo Candidate; skills Java, Git"]):
            if error and index==1:output="ERROR: Provider unavailable"
            value={"input_id":str(index),"output":output,"extensions":{"trace_evidence":{"spans":[
                {"tool_content_status":{"arguments":"present","result":"present"}}
            ],"reasons":[]}}}
            (folder/f"step-{index:04d}.json").write_text(json.dumps(value))

    def test_live_preflight_cannot_pass_using_only_offline_outputs(self):
        with tempfile.TemporaryDirectory() as directory:
            root=Path(directory);self.preflight(root)
            self.assertEqual("pass",audit(root,expect_model=False)["execution"])
            with self.assertRaises(ValueError):audit(root,expect_model=True)

    def test_feature_error_stops_project_preflight_even_when_protocol_succeeds(self):
        with tempfile.TemporaryDirectory() as directory:
            root=Path(directory);self.preflight(root,error=True)
            with self.assertRaises(ValueError):audit(root,expect_model=False)


if __name__ == "__main__": unittest.main()
