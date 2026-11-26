"""Exercise the workflow's actual release guard with mocked Git/GitHub I/O."""

import contextlib
import io
import json
import os
from pathlib import Path
import re
import tempfile
import unittest
from unittest.mock import patch


WORKFLOW = Path(__file__).resolve().parents[1] / "workflows" / "build.yml"
TEXT = WORKFLOW.read_text(encoding="utf-8")
MATCH = re.search(r"^          python3 - <<'PY'\n(.*?)^          PY$", TEXT, re.M | re.S)
if MATCH is None:
    raise RuntimeError("Release validation script not found")
GUARD = compile("\n".join(line[10:] for line in MATCH[1].splitlines()), str(WORKFLOW), "exec")


def gradle(name="1.2.0", code=3):
    return f'android {{\n  defaultConfig {{\n    versionName = "{name}"\n    versionCode = {code}\n  }}\n}}\n'


def release(tag="v1.1.0", assets=None, **extra):
    return dict(tag_name=tag, draft=False, prerelease=False, assets=assets or [], **extra)


class ReleaseGuardTest(unittest.TestCase):
    def run_guard(self, tag="v1.2.0", name="1.2.0", code=3, releases=None,
                  metadata=None, historical=None, commit="abc123"):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            (root / "app").mkdir()
            (root / "app" / "build.gradle.kts").write_text(gradle(name, code), encoding="utf-8")
            (root / "releases.json").write_text(json.dumps([releases or []]), encoding="utf-8")
            env = dict(RELEASE_TAG=tag, GITHUB_SHA="abc123", GITHUB_REPOSITORY="owner/repo",
                       RUNNER_TEMP=str(root), GITHUB_ENV=str(root / "github-env"))
            calls = []

            def check_output(args, **kwargs):
                calls.append(args)
                if args[:2] == ["git", "rev-parse"]:
                    return commit
                if args[:2] == ["git", "show"]:
                    if historical is None:
                        raise RuntimeError("Historical version file unavailable")
                    return historical
                if args[:2] == ["gh", "api"]:
                    if metadata is None:
                        raise RuntimeError("Metadata download unavailable")
                    return json.dumps(metadata).encode()
                raise AssertionError(f"Unexpected external command: {args}")

            old_cwd = Path.cwd()
            try:
                os.chdir(root)
                with patch.dict(os.environ, env), patch("subprocess.check_output", check_output):
                    with contextlib.redirect_stdout(io.StringIO()):
                        exec(GUARD, {})
                result = json.loads((root / "release-out" / "version-metadata.json").read_text())
                return result, calls
            finally:
                os.chdir(old_cwd)

    def test_initial_release_produces_metadata(self):
        result, calls = self.run_guard()
        self.assertEqual(dict(schemaVersion=1, tag="v1.2.0", versionName="1.2.0",
                              versionCode=3, commit="abc123"), result)
        self.assertEqual(1, len(calls))

    def test_tag_must_be_stable_strict_semver_and_match_gradle(self):
        for tag in ["1.2.0", "v1.2", "v01.2.0", "v1.2.0-rc.1", "v1.2.0+build", "v1.2.1"]:
            with self.subTest(tag=tag), self.assertRaises(SystemExit):
                self.run_guard(tag=tag)

    def test_existing_release_including_draft_cannot_be_overwritten(self):
        for draft in [False, True]:
            prior = release("v1.2.0")
            prior["draft"] = draft
            with self.subTest(draft=draft), self.assertRaises(SystemExit):
                self.run_guard(releases=[prior])

    def test_metadata_checks_increasing_code(self):
        previous = release(assets=[dict(id=42, name="version-metadata.json")])
        data = dict(schemaVersion=1, tag="v1.1.0", versionName="1.1.0", versionCode=2)
        result, calls = self.run_guard(releases=[previous], metadata=data)
        self.assertEqual(3, result["versionCode"])
        self.assertTrue(any(args[:2] == ["gh", "api"] for args in calls))
        for code in [2, 1]:
            with self.subTest(code=code), self.assertRaises(SystemExit):
                self.run_guard(code=code, releases=[previous], metadata=data)

    def test_legacy_release_uses_exact_historical_gradle_file(self):
        result, calls = self.run_guard(releases=[release()], historical=gradle("1.1.0", 2))
        self.assertEqual(3, result["versionCode"])
        self.assertIn(["git", "show", "refs/tags/v1.1.0:app/build.gradle.kts"], calls)
        with self.assertRaises(SystemExit):
            self.run_guard(releases=[release()], historical=gradle("1.1.0", 3))
        with self.assertRaises(SystemExit):
            self.run_guard(releases=[release()], historical=gradle("1.0.0", 2))
        with self.assertRaises(RuntimeError):
            self.run_guard(releases=[release()])

    def test_highest_stable_release_wins_over_order_drafts_and_prereleases(self):
        draft = release("v99.0.0")
        draft["draft"] = True
        prerelease = release("v98.0.0")
        prerelease["prerelease"] = True
        releases = [release("v1.0.0"), draft, prerelease, release("v1.1.0")]
        _, calls = self.run_guard(releases=releases, historical=gradle("1.1.0", 2))
        self.assertIn(["git", "show", "refs/tags/v1.1.0:app/build.gradle.kts"], calls)
        with self.assertRaises(SystemExit):
            self.run_guard(releases=[release("v2.0.0")])

    def test_bad_metadata_fails_closed_instead_of_falling_back(self):
        previous = release(assets=[dict(id=42, name="version-metadata.json")])
        base = dict(schemaVersion=1, tag="v1.1.0", versionName="1.1.0", versionCode=2)
        for change in [dict(versionCode=True), dict(versionCode=0), dict(versionCode="2"),
                       dict(tag="v0.1.0"), dict(versionName="0.1.0"), dict(schemaVersion=2)]:
            with self.subTest(change=change), self.assertRaises(SystemExit):
                self.run_guard(releases=[previous], metadata={**base, **change},
                               historical=gradle("1.1.0", 2))

    def test_moved_tag_and_invalid_android_codes_fail(self):
        with self.assertRaises(SystemExit):
            self.run_guard(commit="different-commit")
        for code in [0, -1, 2100000001]:
            with self.subTest(code=code), self.assertRaises(SystemExit):
                self.run_guard(code=code)

    def test_workflow_has_secret_free_debug_and_tag_only_release(self):
        validation, publishing = TEXT.split("\n  release:\n", 1)
        self.assertNotIn("secrets.", validation)
        self.assertNotIn("contents: write", validation)
        self.assertIn(":app:testDebugUnitTest :app:lintDebug :app:assembleDebug", validation)
        self.assertIn("github.event_name == 'push' && startsWith(github.ref, 'refs/tags/v')", publishing)
        self.assertIn("needs: validate", publishing)
        self.assertIn("environment: release", publishing)
        self.assertIn("--verify-tag", publishing)
        self.assertNotIn("uses: softprops/action-gh-release", publishing)
        self.assertNotIn("gradle-version:", TEXT)
        self.assertNotRegex(TEXT, r"^\s+gradle (?:test|assemble)")
        self.assertIn("YangshiziToDo-v${RELEASE_VERSION}.apk", publishing)


if __name__ == "__main__":
    unittest.main()
