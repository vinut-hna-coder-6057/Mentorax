import importlib.util
import sys
import unittest
from pathlib import Path


ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "scripts"))
GENERATOR_PATH = ROOT / "scripts" / "generate_dataset_v2.py"
GENERATOR_SPEC = importlib.util.spec_from_file_location("dataset_v2_generator_for_eval", GENERATOR_PATH)
GENERATOR = importlib.util.module_from_spec(GENERATOR_SPEC)
sys.modules[GENERATOR_SPEC.name] = GENERATOR
GENERATOR_SPEC.loader.exec_module(GENERATOR)

EVALUATION_PATH = ROOT / "scripts" / "generate_dataset_v2_evaluation.py"
EVALUATION_SPEC = importlib.util.spec_from_file_location("dataset_v2_eval_generator", EVALUATION_PATH)
EVALUATION = importlib.util.module_from_spec(EVALUATION_SPEC)
sys.modules[EVALUATION_SPEC.name] = EVALUATION
EVALUATION_SPEC.loader.exec_module(EVALUATION)


class DatasetV2EvaluationTests(unittest.TestCase):
    def setUp(self):
        account_ids = [f"SYN_ALUMNI_{number:03d}" for number in range(1, 51)]
        self.corpus = GENERATOR.generate_document(account_ids)
        self.cases = EVALUATION.build_evaluation(self.corpus)

    def test_evaluation_has_88_separate_cases_and_required_coverage(self):
        report = EVALUATION.validate_evaluation(self.cases, self.corpus)
        self.assertEqual(report["case_count"], 88)
        self.assertEqual(report["answerable_count"], 72)
        self.assertEqual(report["abstention_count"], 16)
        self.assertEqual(report["split_counts"], {"dev": 40, "test": 48})
        self.assertEqual(report["query_type_counts"], EVALUATION.EXPECTED_QUERY_COUNTS)
        self.assertTrue(report["all_evidence_ids_exist"])
        self.assertTrue(report["unanswerable_have_no_evidence"])
        self.assertTrue(report["follow_up_links_valid"])

    def test_unanswerable_cases_have_no_evidence_and_followups_link(self):
        by_id = {case["case_id"]: case for case in self.cases}
        abstentions = [case for case in self.cases if not case["answerable"]]
        followups = [case for case in self.cases if case["query_type"] == "follow_up"]
        self.assertEqual(len(abstentions), 16)
        self.assertTrue(all(case["expected_evidence_contribution_ids"] == []
                            for case in abstentions))
        self.assertEqual(len(followups), 8)
        self.assertTrue(all(by_id[case["follow_up_to"]]["query_type"] in {"direct", "paraphrase"}
                            for case in followups))

    def test_validator_rejects_leaked_or_dangling_evidence(self):
        broken = [dict(case) for case in self.cases]
        broken[0] = dict(broken[0])
        broken[0]["expected_evidence_contribution_ids"] = ["UNKNOWN_SOURCE_ID"]
        with self.assertRaisesRegex(EVALUATION.candidate_validator.CandidateValidationError,
                                    "EVIDENCE_IDS"):
            EVALUATION.validate_evaluation(broken, self.corpus)
        broken = [dict(case) for case in self.cases]
        abstention_index = next(index for index, case in enumerate(broken) if not case["answerable"])
        broken[abstention_index] = dict(broken[abstention_index])
        broken[abstention_index]["expected_evidence_contribution_ids"] = [
            self.corpus["contributions"][0]["synthetic_contribution_id"]
        ]
        with self.assertRaisesRegex(EVALUATION.candidate_validator.CandidateValidationError,
                                    "ABSTENTION_EVIDENCE"):
            EVALUATION.validate_evaluation(broken, self.corpus)


if __name__ == "__main__":
    unittest.main()
