#!/usr/bin/env python3
"""Verify fixture failures remain visible after evidence collection."""
import os
from pathlib import Path
import subprocess
import tempfile
import unittest

SCRIPT = Path(__file__).resolve().parent / "run-live-tv-emulator.sh"


class EmulatorRunnerTest(unittest.TestCase):
    def run_fixture(self, status, evidence=False, provider=""):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            (root / "gradlew").write_text(
                "#!/bin/sh\necho 'e: file:/repo/Fixture.kt:3: unresolved reference'\n"
                f"exit {status}\n", encoding="utf-8")
            (root / "gradlew").chmod(0o755)
            verifier = root / "scripts/tests/verify-live-tv-instrumentation.py"
            verifier.parent.mkdir(parents=True)
            verifier.write_text("import sys; sys.exit(0)\n", encoding="utf-8")
            (root / "adb").write_text(
                "#!/bin/sh\n" + (
                    "for name in channels player-news player-sport sports-settings recording-hls guide-programme-details multiview-audio-layout addon-channel-player; do echo fake > emulator-evidence/$name.png; done\nexit 0\n"
                    if evidence else "exit 1\n"
                ), encoding="utf-8")
            (root / "adb").chmod(0o755)
            return subprocess.run(["bash", str(SCRIPT)], cwd=root, text=True,
                                  capture_output=True, env={**os.environ, "RUNNER_TEMP": tmp,
                                                            "PATH": f"{tmp}:{os.environ['PATH']}",
                                                            "LIVE_TV_PROVIDER_URL": provider})

    def test_failure_status_survives_failed_evidence_pull(self):
        result = self.run_fixture(17)
        self.assertEqual(result.returncode, 17)
        self.assertIn("::error title=Live TV fixture::e: file:/repo/Fixture.kt:3", result.stdout)

    def test_missing_evidence_fails_a_successful_gradle_run(self):
        result = self.run_fixture(0)
        self.assertEqual(result.returncode, 1)
        self.assertIn("Missing screenshot", result.stdout)

    def test_success_with_evidence(self):
        result = self.run_fixture(0, evidence=True)
        self.assertEqual(result.returncode, 0)
        self.assertNotIn("::error title=Live TV fixture", result.stdout)

    def test_provider_uses_separate_run_and_rejects_credentials(self):
        self.assertEqual(self.run_fixture(0, provider="https://example.test/").returncode, 0)
        self.assertEqual(self.run_fixture(17, provider="https://example.test/").returncode, 17)
        self.assertEqual(self.run_fixture(0, provider="https://user:secret@example.test/").returncode, 2)


if __name__ == "__main__":
    unittest.main()
