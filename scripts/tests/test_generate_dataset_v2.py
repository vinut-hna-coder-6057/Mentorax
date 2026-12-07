import copy
import importlib.util
import json
import sys
import tempfile
import unittest
from pathlib import Path
from unittest import mock


ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "scripts"))
GENERATOR_PATH = ROOT / "scripts" / "generate_dataset_v2.py"
GENERATOR_SPEC = importlib.util.spec_from_file_location("dataset_v2_generator", GENERATOR_PATH)
GENERATOR = importlib.util.module_from_spec(GENERATOR_SPEC)
sys.modules[GENERATOR_SPEC.name] = GENERATOR
GENERATOR_SPEC.loader.exec_module(GENERATOR)

VALIDATOR_PATH = ROOT / "scripts" / "validate_dataset_v2_candidate.py"
VALIDATOR_SPEC = importlib.util.spec_from_file_location("dataset_v2_candidate_validator", VALIDATOR_PATH)
VALIDATOR = importlib.util.module_from_spec(VALIDATOR_SPEC)
sys.modules[VALIDATOR_SPEC.name] = VALIDATOR
VALIDATOR_SPEC.loader.exec_module(VALIDATOR)


class DatasetV2GenerationTests(unittest.TestCase):
    def setUp(self):
        self.allowlist = GENERATOR.load_allowlist()
        self.account_ids = [f"SYN_ALUMNI_{number:03d}" for number in range(1, 51)]
        self.document = GENERATOR.generate_document(self.account_ids, self.allowlist)

    def test_exact_four_per_existing_identity_and_safe_metadata(self):
        report = VALIDATOR.validate_candidate(self.document, self.account_ids, self.allowlist)
        self.assertEqual(report["contribution_count"], 200)
        self.assertEqual(report["unique_synthetic_alumni"], 50)
        self.assertEqual(report["contributions_per_alumnus"], 4)
        self.assertEqual(report["category_counts"]["INTERVIEW_EXPERIENCE"], 50)
        self.assertEqual(report["category_counts"]["PREPARATION_STRATEGY"], 50)
        self.assertEqual(report["category_counts"]["PROJECT_EXPERIENCE"], 50)
        self.assertEqual(report["category_counts"]["CAREER_JOURNEY"], 25)
        self.assertEqual(report["category_counts"]["PROFESSIONAL_ADVICE"], 25)
        self.assertTrue(report["all_synthetic"])
        self.assertTrue(report["all_draft_only"])
        self.assertTrue(report["all_consents_false"])
        self.assertGreaterEqual(report["company_count"], 20)
        self.assertEqual(report["evaluation_cases_included"], False)

    def test_generation_is_deterministic(self):
        self.assertEqual(
            self.document,
            GENERATOR.generate_document(list(reversed(self.account_ids)), self.allowlist),
        )

    def test_each_owner_has_one_consistent_company_and_swe_role(self):
        by_owner = {}
        for row in self.document["contributions"]:
            request = row["request"]
            profile = (request["companyName"], request["jobRole"])
            by_owner.setdefault(row["synthetic_alumni_id"], set()).add(profile)
        self.assertEqual(len(by_owner), 50)
        self.assertTrue(all(len(profiles) == 1 for profiles in by_owner.values()))
        self.assertTrue(all(role in self.allowlist["roles"]
                            for profiles in by_owner.values()
                            for _, role in profiles))

    def test_validator_rejects_duplicate_narrative(self):
        changed = copy.deepcopy(self.document)
        changed["contributions"][1]["request"]["narrative"] = \
            changed["contributions"][0]["request"]["narrative"]
        with self.assertRaisesRegex(VALIDATOR.CandidateValidationError, "DUPLICATE_NARRATIVE"):
            VALIDATOR.validate_candidate(changed, self.account_ids, self.allowlist)

    def test_validator_rejects_inconsistent_owner_persona(self):
        changed = copy.deepcopy(self.document)
        changed["contributions"][1]["request"]["companyName"] = "Unapproved Services Ltd."
        with self.assertRaisesRegex(VALIDATOR.CandidateValidationError, "COMPANY_ALLOWLIST"):
            VALIDATOR.validate_candidate(changed, self.account_ids, self.allowlist)
        changed = copy.deepcopy(self.document)
        current_company = changed["contributions"][0]["request"]["companyName"]
        changed["contributions"][1]["request"]["companyName"] = next(
            item["name"] for item in self.allowlist["companies"]
            if item["name"] != current_company
        )
        with self.assertRaisesRegex(VALIDATOR.CandidateValidationError, "OWNER_PROFILE_INCONSISTENT"):
            VALIDATOR.validate_candidate(changed, self.account_ids, self.allowlist)
        changed = copy.deepcopy(self.document)
        changed["contributions"][1]["request"]["jobRole"] = "Data Analyst"
        with self.assertRaisesRegex(VALIDATOR.CandidateValidationError, "ROLE_ALLOWLIST"):
            VALIDATOR.validate_candidate(changed, self.account_ids, self.allowlist)

    def test_validator_rejects_consent_or_non_synthetic_content(self):
        changed = copy.deepcopy(self.document)
        changed["contributions"][0]["ai_retrieval_consent"] = True
        with self.assertRaisesRegex(VALIDATOR.CandidateValidationError, "CONSENT"):
            VALIDATOR.validate_candidate(changed, self.account_ids, self.allowlist)
        changed = copy.deepcopy(self.document)
        changed["contributions"][0]["request"]["narrative"] = "A real company interview."
        with self.assertRaisesRegex(VALIDATOR.CandidateValidationError, "NARRATIVE_SYNTHETIC_NOTICE"):
            VALIDATOR.validate_candidate(changed, self.account_ids, self.allowlist)

    def test_validator_rejects_unapproved_or_non_https_resource_url(self):
        changed = copy.deepcopy(self.document)
        resource = next(entry for entry in changed["contributions"][0]["request"]["entries"]
                        if entry["type"] == "RESOURCE")
        resource["url"] = "http://docs.oracle.com/en/java/javase/21/docs/api/"
        with self.assertRaisesRegex(VALIDATOR.CandidateValidationError, "RESOURCE_URL"):
            VALIDATOR.validate_candidate(changed, self.account_ids, self.allowlist)

    def test_validator_rejects_missing_owner_or_contribution(self):
        changed = copy.deepcopy(self.document)
        changed["contributions"].pop()
        with self.assertRaisesRegex(VALIDATOR.CandidateValidationError, "CONTRIBUTION_COUNT"):
            VALIDATOR.validate_candidate(changed, self.account_ids, self.allowlist)
        with self.assertRaisesRegex(ValueError, "50 unique"):
            GENERATOR.generate_document(self.account_ids[:-1], self.allowlist)

    def test_candidate_writer_refuses_to_overwrite_an_existing_file(self):
        with tempfile.TemporaryDirectory() as temporary:
            home = Path(temporary)
            (home / "Downloads").mkdir()
            with mock.patch.object(GENERATOR.Path, "home", return_value=home):
                output = GENERATOR.write_candidate(self.document)
                original = output.read_bytes()
                self.assertEqual(json.loads(original), self.document)
                with self.assertRaisesRegex(ValueError, "not overwritten"):
                    GENERATOR.write_candidate(self.document)
                self.assertEqual(output.read_bytes(), original)


if __name__ == "__main__":
    unittest.main()
