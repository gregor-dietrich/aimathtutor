"""Exercise scripts/normalise_lockfile.py and its call in regen-frontend.sh without Maven, npm or network access."""

import json
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import unittest

SCRIPTS = Path(__file__).resolve().parents[1]
PUBLIC = "https://registry.npmjs.org/"


def lockfile_text(packages):
    """The lockfile as npm writes it: 2 spaces, non-ASCII text kept, final newline."""
    return json.dumps({"name": "no-name", "packages": packages}, indent=2, ensure_ascii=False) + "\n"


class NormaliseLockfileTest(unittest.TestCase):
    def setUp(self):
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.root = Path(directory.name)
        self.lockfile = self.root / "package-lock.json"

    def run_script(self):
        return subprocess.run(
            [sys.executable, "-B", SCRIPTS / "normalise_lockfile.py"],
            cwd=self.root,
            capture_output=True,
            text=True,
            check=False,
        )

    def normalise(self, packages):
        self.lockfile.write_text(lockfile_text(packages), encoding="utf-8")
        result = self.run_script()
        self.assertEqual(result.returncode, 0, result.stderr)
        return self.lockfile.read_text(encoding="utf-8")

    def assert_added(self, key, entry, url):
        """Only `resolved` is added, right after `version`."""
        fields = list(entry.items())
        position = list(entry).index("version") + 1
        expected = dict([*fields[:position], ("resolved", url), *fields[position:]])
        self.assertEqual(self.normalise({key: entry}), lockfile_text({key: expected}))

    def test_adds_missing_url(self):
        entry = {"version": "19.2.0", "integrity": "sha512-a", "license": "MIT"}
        self.assert_added("node_modules/react", entry, f"{PUBLIC}react/-/react-19.2.0.tgz")

    def test_adds_missing_url_of_scoped_package(self):
        entry = {"version": "25.3.9", "integrity": "sha512-a"}
        self.assert_added("node_modules/@vaadin/aura", entry, f"{PUBLIC}@vaadin/aura/-/aura-25.3.9.tgz")

    def test_adds_missing_url_of_nested_package(self):
        entry = {"version": "1.0.0-rc.1", "integrity": "sha512-a"}
        for name, file in (("b", "b"), ("@scope/b", "b")):
            with self.subTest(name=name):
                url = f"{PUBLIC}{name}/-/{file}-1.0.0-rc.1.tgz"
                self.assert_added(f"node_modules/@scope/a/node_modules/{name}", entry, url)

    def test_adds_missing_url_of_aliased_package_under_its_real_name(self):
        entry = {"name": "@scope/real", "version": "7.0.2", "integrity": "sha512-a"}
        self.assert_added("node_modules/alias", entry, f"{PUBLIC}@scope/real/-/real-7.0.2.tgz")

    def test_leaves_other_entries_and_formatting(self):
        packages = {
            "": {"name": "no-name", "dependencies": {}, "author": "Jörg"},
            "node_modules/public": {"version": "1.0.0", "resolved": f"{PUBLIC}public/-/public-1.0.0.tgz"},
            "node_modules/git": {"version": "1.0.0", "resolved": "git+ssh://git@example.com/a/git.git#0a1b"},
            "node_modules/tarball": {
                "version": "1.0.0",
                "resolved": "https://example.org/tarball-1.0.0.tgz",
                "integrity": "sha512-a",
            },
            "node_modules/link": {"resolved": "packages/link", "link": True},
            "node_modules/bundled": {"version": "1.0.0", "inBundle": True, "os": []},
        }
        self.assertEqual(self.normalise(packages), lockfile_text(packages))

    def test_second_run_changes_nothing(self):
        first = self.normalise({"node_modules/a": {"version": "1.0.0", "integrity": "sha512-a"}})
        self.assertEqual(first.count(PUBLIC), 1)

        result = self.run_script()

        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(self.lockfile.read_text(encoding="utf-8"), first)

    def test_committed_lockfile_names_only_the_public_registry(self):
        packages = json.loads((SCRIPTS.parent / "package-lock.json").read_text(encoding="utf-8"))["packages"]
        others = [
            key
            for key, entry in packages.items()
            if "integrity" in entry and not entry.get("resolved", "").startswith(PUBLIC)
        ]
        self.assertEqual(others, [])

    def test_regen_makes_npm_omit_registry_urls_and_normalises_the_lockfile(self):
        """The fake Maven writes the manifest only when npm is told to record no registry URL."""
        shutil.copytree(SCRIPTS, self.root / "scripts", ignore=shutil.ignore_patterns("tests", "__pycache__"))
        devkit = self.root / "devkit"
        (devkit / "scripts/lib").mkdir(parents=True)
        (devkit / "scripts/lib/get_maven.sh").write_text('MVN_CMD="$PROJECT_ROOT/mvn"\n')
        (self.root / "generated.json").write_text(
            lockfile_text({"node_modules/a": {"version": "1.0.0", "integrity": "sha512-a"}})
        )
        mvn = self.root / "mvn"
        mvn.write_text(
            '#!/bin/sh\n[ "$npm_config_omit_lockfile_registry_resolved" = true ] &&'
            " echo '{}' > package.json && cp generated.json package-lock.json\n"
        )
        mvn.chmod(0o755)

        result = subprocess.run(
            ["bash", "scripts/regen-frontend.sh"],
            cwd=self.root,
            env={**os.environ, "PROJECT_ROOT": str(self.root), "DEVKIT": str(devkit)},
            capture_output=True,
            text=True,
            check=False,
        )

        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertIn(f"{PUBLIC}a/-/a-1.0.0.tgz", self.lockfile.read_text())


if __name__ == "__main__":
    unittest.main()
