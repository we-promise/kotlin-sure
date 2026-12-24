"""Exercise the manual reviewer against a throwaway history, with no GitHub access."""

import json
import runpy
import subprocess
import tempfile
import unittest
from pathlib import Path

SCRIPT = Path(__file__).with_name("compare-swift").resolve()


class ComparisonTests(unittest.TestCase):
    def setUp(self):
        temporary = tempfile.TemporaryDirectory()
        self.addCleanup(temporary.cleanup)
        self.repo = Path(temporary.name)
        self.git("init", "-b", "main")
        self.git("config", "user.name", "Test")
        self.git("config", "user.email", "test@example.invalid")
        self.git("config", "commit.gpgsign", "false")
        self.commit("README.md", "Baseline")
        self.base = self.git("rev-parse", "HEAD")

    def git(self, *args):
        return subprocess.check_output(["git", "-C", str(self.repo), *args], text=True, stderr=subprocess.PIPE).strip()

    def commit(self, file, title):
        target = self.repo / file
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_text(title)
        self.git("add", file)
        self.git("commit", "-m", title)

    def compare(self, *args):
        return subprocess.run([str(SCRIPT), "--repo", str(self.repo), "--base", self.base, "--json", "--check", *args],
                              capture_output=True, text=True, check=False)

    def test_unchanged(self):
        result = self.compare()
        self.assertEqual(0, result.returncode)
        self.assertEqual([], json.loads(result.stdout)["changes"])

    def test_each_merge_once_including_squashes_and_direct_commits(self):
        self.git("switch", "-c", "test-topic")
        self.commit("App/Features/Activity/File.swift", "Part one")
        self.commit("App/Features/Chat/New File.swift", "Part two")
        self.git("switch", "main")
        self.git("merge", "--no-ff", "test-topic", "-m", "Merge pull request #42 from org/test-topic",
                 "-m", "Activity and Chat")
        self.commit("Docs/SureContractBaseline.md", "Adopt server changes (#45)")
        self.commit("README.md", "Small change")
        result = self.compare()
        self.assertEqual(1, result.returncode)
        entries = json.loads(result.stdout)["changes"]
        self.assertEqual([42, 45, None], [row["pull_request"] for row in entries])
        self.assertEqual("Activity and Chat", entries[0]["title"])
        self.assertEqual("https://github.com/we-promise/swift-sure/pull/42", entries[0]["pull_request_url"])
        self.assertIsNone(entries[2]["pull_request_url"])
        self.assertEqual(2, len(entries[0]["review"]))
        self.assertIn("App/Features/Chat/New File.swift", entries[0]["files"])
        self.assertEqual("", self.git("status", "--porcelain"))

    def test_verifies_pinned_fixture_bytes_and_sure_revision_even_with_a_newer_head(self):
        verify = runpy.run_path(str(SCRIPT))["verify_baseline"]
        sure = "a" * 40
        self.commit("Docs/SureContractBaseline.md", "- Commit: `" + sure + "`")
        source = "Tests/SureTests/Infrastructure/API/Fixtures/"
        self.commit(source + "financekit-receipt.json", "{}")
        self.commit(source + "push-subscription-success.json", "{}")
        self.commit(source + "accounts-empty.json", "{}")
        pins = {"swift_sure": self.git("rev-parse", "HEAD"), "sure": sure}
        self.commit(source + "accounts-empty.json", "[]")
        local = self.repo / "android"
        local.mkdir()
        copy = local / "accounts-empty.json"
        with self.assertRaisesRegex(ValueError, "Missing accounts-empty"):
            verify(self.repo, pins, local)
        copy.write_text("{}")
        self.assertEqual({"sure": sure, "fixtures": 1}, verify(self.repo, pins, local))
        copy.write_text("{}\n")
        with self.assertRaisesRegex(ValueError, "Changed accounts-empty"):
            verify(self.repo, pins, local)
        with self.assertRaisesRegex(ValueError, "Sure commit"):
            verify(self.repo, {**pins, "sure": "b" * 40}, local)

    def test_flags_domain_and_wallet_for_separate_review(self):
        self.commit("App/Domain/Finance/Amount.swift", "A domain change")
        self.commit("Tests/SureTests/Domain/WalletTests.swift", "Wallet-specific changes")
        result = self.compare()
        self.assertEqual(1, result.returncode)
        entries = json.loads(result.stdout)["changes"]
        self.assertEqual(["Kotlin domain rules and JVM tests"], entries[0]["review"])
        self.assertEqual(["Wallet availability and server support"], entries[1]["review"])

    def test_refuses_divergent_history(self):
        self.git("switch", "-c", "other")
        self.commit("Docs/Spec.md", "Side branch")
        self.base = self.git("rev-parse", "HEAD")
        result = self.compare("--head", "main")
        self.assertEqual(2, result.returncode)
        self.assertIn("first-parent", result.stderr)


if __name__ == "__main__":
    unittest.main()
