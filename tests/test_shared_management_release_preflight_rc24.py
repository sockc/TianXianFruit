"""RC24 release-blocker audit regression. Read only; no DB/network operations."""
import importlib.util
import pathlib
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[1]
PATH = ROOT / "server-tools/shared-management-rc13/release_preflight_rc24.py"
spec = importlib.util.spec_from_file_location("release_preflight_rc24", PATH)
mod = importlib.util.module_from_spec(spec)
spec.loader.exec_module(mod)

class ReleasePreflightRC24Test(unittest.TestCase):
    def test_no_activation_without_proofs(self):
        report = mod.check()
        self.assertTrue(report["static_checks_passed"], report["blockers"])
        self.assertFalse(report["activation_permitted"])
        self.assertFalse(report["production_writes"])
        self.assertEqual(report["details"]["exact_native_source_files"], 168)
        self.assertEqual(len(report["details"]["reviewed_patch_modules"]), 13)
        self.assertIn("PRODUCTION_NATIVE_LEGACY_ROUTE_COVERAGE_NOT_PROVEN", report["blockers"])
        self.assertIn("BUSINESS_MONEY_AND_0500_DEVICE_REGRESSION_NOT_PROVEN", report["blockers"])

    def test_modified_activation_constant_fails_closed(self):
        from tempfile import TemporaryDirectory
        import shutil
        with TemporaryDirectory() as directory:
            target = pathlib.Path(directory)
            for path in mod.ROOT.iterdir():
                if path.is_file() and path.name.endswith((".py", ".json", ".sql")):
                    shutil.copyfile(path, target / path.name)
            binding = target / "native_management_binding.py"
            binding.write_text(binding.read_text().replace(
                "FULL_NATIVE_COVERAGE = False", "FULL_NATIVE_COVERAGE = True", 1))
            report = mod.check(target)
            self.assertFalse(report["static_checks_passed"])
            self.assertIn("UNREVIEWED_FULL_NATIVE_COVERAGE_CHANGE", report["blockers"])
            self.assertFalse(report["activation_permitted"])

if __name__ == "__main__":
    unittest.main()
