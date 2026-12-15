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
MIRROR = "https://npm.example.org/repository/npm/"


def lockfile_text(packages):
    """The lockfile as npm writes it: 2 spaces, non-ASCII text kept, final newline."""
    return json.dumps({"name": "no-name", "packages": packages}, indent=2, ensure_ascii=False) + "\n"


class NormaliseLockfileTest(unittest.TestCase):
    def setUp(self):
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.root = Path(directory.name)
        self.lockfile = self.root / "package-lock.json"

    def run_script(self, registry=MIRROR):
        return subprocess.run(
            [sys.executable, "-B", SCRIPTS / "normalise_lockfile.py", registry],
            cwd=self.root,
            capture_output=True,
            text=True,
            check=False,
        )

    def normalise(self, packages, registry=MIRROR):
        self.lockfile.write_text(lockfile_text(packages), encoding="utf-8")
        result = self.run_script(registry)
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

    def test_rewrites_configured_registry(self):
        path = "@scope/a/-/a-1.0.0.tgz"
        entry = {"version": "1.0.0", "resolved": MIRROR + path, "integrity": "sha512-a"}
        for registry in (MIRROR, MIRROR.rstrip("/")):
            with self.subTest(registry=registry):
                text = self.normalise({"node_modules/@scope/a": entry}, registry)
                self.assertEqual(text, lockfile_text({"node_modules/@scope/a": {**entry, "resolved": PUBLIC + path}}))

    def test_leaves_other_entries_and_formatting(self):
        packages = {
            "": {"name": "no-name", "dependencies": {}, "author": "Jörg"},
            "node_modules/public": {"version": "1.0.0", "resolved": f"{PUBLIC}public/-/public-1.0.0.tgz"},
            "node_modules/git": {"version": "1.0.0", "resolved": "git+ssh://git@example.com/a/git.git#0a1b"},
            "node_modules/tarball": {
                "version": "1.0.0",
                "resolved": "https://npm.example.org/repository/npm-other/tarball-1.0.0.tgz",
                "integrity": "sha512-a",
            },
            "node_modules/link": {"resolved": "packages/link", "link": True},
            "node_modules/bundled": {"version": "1.0.0", "inBundle": True, "os": []},
        }
        for registry in (MIRROR, PUBLIC):
            with self.subTest(registry=registry):
                self.assertEqual(self.normalise(packages, registry), lockfile_text(packages))

    def test_second_run_changes_nothing(self):
        first = self.normalise(
            {
                "node_modules/a": {"version": "1.0.0", "integrity": "sha512-a"},
                "node_modules/b": {"version": "1.0.0", "resolved": f"{MIRROR}b/-/b-1.0.0.tgz", "integrity": "sha512-b"},
            }
        )
        self.assertEqual(first.count(PUBLIC), 2)

        result = self.run_script()

        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(self.lockfile.read_text(encoding="utf-8"), first)

    def run_regen(self, npm_output):
        """Run regen-frontend.sh with a fake Maven that writes the manifest and a fake Vaadin Node.js."""
        shutil.copytree(SCRIPTS, self.root / "scripts", ignore=shutil.ignore_patterns("tests", "__pycache__"))
        devkit = self.root / "devkit"
        (devkit / "scripts/lib").mkdir(parents=True)
        (devkit / "scripts/lib/get_maven.sh").write_text('MVN_CMD="$PROJECT_ROOT/mvn"\n')
        (devkit / "java/vaadin").mkdir(parents=True)
        (devkit / "java/vaadin/pom.xml").write_text("<vaadin.node.version>v24.0.1</vaadin.node.version>\n")
        (self.root / "generated.json").write_text(
            lockfile_text({"node_modules/a": {"version": "1.0.0", "integrity": "sha512-a"}})
        )
        node = self.root / ".vaadin/node-v24.0.1/bin/node"
        node.parent.mkdir(parents=True)
        npm_cli = node.parents[1] / "lib/node_modules/npm/bin/npm-cli.js"
        for path, script in (
            (self.root / "mvn", "echo '{}' > package.json && cp generated.json package-lock.json"),
            (node, f"[ \"$*\" = '{npm_cli} config get registry' ] && echo '{npm_output}'"),
        ):
            path.write_text(f"#!/bin/sh\n{script}\n")
            path.chmod(0o755)
        return subprocess.run(
            ["bash", "scripts/regen-frontend.sh"],
            cwd=self.root,
            env={**os.environ, "PROJECT_ROOT": str(self.root), "DEVKIT": str(devkit), "HOME": str(self.root)},
            capture_output=True,
            text=True,
            check=False,
        )

    def test_regen_normalises_the_generated_lockfile(self):
        result = self.run_regen(MIRROR)

        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertIn(f"{PUBLIC}a/-/a-1.0.0.tgz", self.lockfile.read_text())

    def test_regen_fails_when_npm_prints_no_registry(self):
        result = self.run_regen("")

        self.assertNotEqual(result.returncode, 0)
        self.assertIn("no usable registry URL", result.stderr)


if __name__ == "__main__":
    unittest.main()
