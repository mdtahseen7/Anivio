import importlib.util
from pathlib import Path
import os
import subprocess
import tempfile
import unittest

spec = importlib.util.spec_from_file_location("release", Path(__file__).with_name("prepare-android-release.py"))
release = importlib.util.module_from_spec(spec)
spec.loader.exec_module(release)


class ReleaseVersionsTest(unittest.TestCase):
    def test_first_release_increments_source(self):
        self.assertEqual(("2.1.3-beta.1", 208), release.allocate("2.1.2", 207, [], "patch", True))

    def test_beta_train_and_stable_promotion_use_new_codes(self):
        existing = [{"tag_name": "v2.1.3-beta.2", "body": "<!-- anivio-version-code:209 -->"}]
        self.assertEqual(("2.1.3-beta.3", 210), release.allocate("2.1.2", 207, existing, "patch", True))
        self.assertEqual(("2.1.3", 210), release.allocate("2.1.2", 207, existing, "patch", False))

    def test_drafts_reserve_versions_and_unrelated_tags_do_not_break_it(self):
        existing = [{"tag_name": "ci-arm64-123", "body": ""}, {"tag_name": "v2.2.0", "draft": True, "body": "<!-- anivio-version-code:300 -->"}]
        self.assertEqual(("2.2.1", 301), release.allocate("2.1.2", 207, existing, "patch", False))

    def test_minor_and_major_reset_lower_components(self):
        self.assertEqual(("2.2.0", 208), release.allocate("2.1.2", 207, [], "minor", False))
        self.assertEqual(("3.0.0", 208), release.allocate("2.1.2", 207, [], "major", False))


class ChangelogTest(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.addCleanup(os.chdir, os.getcwd())
        os.chdir(folder.name)
        self.git("init", "-q", "-b", "main")
        self.commit("feat: before the release")
        self.git("tag", "v1.0.0")

    def git(self, *args):
        identity = ["-c", "user.name=Test", "-c", "user.email=test@example.com", "-c", "commit.gpgsign=false"]
        subprocess.run(["git", *identity, *args], check=True, capture_output=True)

    def commit(self, message):
        self.git("commit", "--allow-empty", "-m", message)

    def merge(self, branch, *message):
        self.git("checkout", "-q", "-b", branch)
        self.commit(f"work on {branch}")
        self.git("checkout", "-q", "main")
        self.git("merge", "--no-ff", branch, *(part for text in message for part in ("-m", text)))

    def notes(self, previous="v1.0.0"):
        return release.changelog(previous, "HEAD", "o/r").split("\n\n[Full changelog]")[0]

    def test_merged_pull_requests_show_their_title(self):
        self.merge("feat/a", "Merge pull request #1 from o/feat/a", "A new look for Settings")
        self.merge("fix/b", "Merge pull request #2 from o/fix/b", "List every season")
        self.merge("feat/c", "Merge pull request #3 from o/feat/c", "docs: Explain releases")
        self.merge("feat/d", "Merge pull request #4 from o/feat/d", "Hidden [skip release notes]")
        self.assertEqual(
            "### New features\n\n- A new look for Settings (#1)\n\n"
            "### Fixes\n\n- List every season (#2)\n\n"
            "### Maintenance\n\n- Explain releases (#3)", self.notes())

    def test_squash_merges_and_direct_commits(self):
        self.commit("fix(player): stop the stall (#5)")
        self.commit("Player: quality picker")
        self.commit("chore(release): 1.0.1")
        self.commit("tidy [skip release notes]")
        notes = self.notes()
        self.assertIn("### Fixes\n\n- stop the stall (#5)", notes)
        self.assertRegex(notes, r"### Improvements\n\n- Player: quality picker \(\[\w{7}\]\(https://github.com/o/r/commit/\w{40}\)\)$")
        self.assertEqual(2, notes.count("\n- "))

    def test_plain_branch_merges_list_what_they_brought_in(self):
        self.git("checkout", "-q", "-b", "remote")
        self.commit("feat: from the other side (#6)")
        self.git("checkout", "-q", "main")
        self.commit("fix: made here (#7)")
        self.git("merge", "--no-ff", "remote", "-m", "Merge branch 'main' of https://github.com/o/r")
        self.assertEqual("### New features\n\n- from the other side (#6)\n\n### Fixes\n\n- made here (#7)", self.notes())
        self.assertIn("before the release", self.notes(previous=None))


if __name__ == "__main__":
    unittest.main()
