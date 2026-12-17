"""Exercise the frontend manifest checks without Maven or network access."""

import os
from pathlib import Path
import shutil
import subprocess
import tempfile
import unittest

MANIFESTS = ("package.json", "pnpm-lock.yaml", "pnpm-workspace.yaml")


class FrontendLifecycleTest(unittest.TestCase):
    def setUp(self):
        self.directory = tempfile.TemporaryDirectory()
        self.addCleanup(self.directory.cleanup)
        self.root = Path(self.directory.name)
        source = Path(__file__).resolve().parents[1]
        shutil.copytree(source, self.root / "scripts")
        self.environment = dict(os.environ)

    def run_check(self, function):
        return subprocess.run(
            ["bash", "-c", f". scripts/lib/frontend.sh && {function}"],
            cwd=self.root,
            env=self.environment,
            capture_output=True,
            text=True,
            check=False,
        )

    def test_install_accepts_committed_manifests(self):
        for name in MANIFESTS:
            (self.root / name).write_text("committed contents\n")

        result = self.run_check("require_frontend_manifest")

        self.assertEqual(result.returncode, 0, result.stderr)

    def test_install_refuses_missing_manifests(self):
        result = self.run_check("require_frontend_manifest")

        self.assertNotEqual(result.returncode, 0)
        self.assertIn("make regen-frontend", result.stderr)

    def run_makefile_recipe(self, makefile):
        """Run the frontend-manifest recipe line as make does: through /bin/sh."""
        lines = makefile.read_text().splitlines()
        recipe = lines[lines.index("frontend-manifest:") + 1]
        return subprocess.run(
            ["/bin/sh", "-c", recipe.removeprefix("\t").removeprefix("@")],
            cwd=self.root,
            env=self.environment,
            capture_output=True,
            text=True,
            check=False,
        )

    def test_install_refuses_missing_workspace(self):
        for name in ("package.json", "pnpm-lock.yaml"):
            (self.root / name).write_text("committed contents\n")

        result = self.run_check("require_frontend_manifest")

        self.assertNotEqual(result.returncode, 0)
        self.assertIn("pnpm-workspace.yaml", result.stderr)

    def test_makefile_recipe_accepts_committed_manifests(self):
        for name in MANIFESTS:
            (self.root / name).write_text("committed contents\n")

        result = self.run_makefile_recipe(Path(__file__).resolve().parents[2] / "Makefile")

        self.assertEqual(result.returncode, 0, result.stderr)

    def test_makefile_recipe_refuses_missing_manifests(self):
        result = self.run_makefile_recipe(Path(__file__).resolve().parents[2] / "Makefile")

        self.assertNotEqual(result.returncode, 0)
        self.assertIn("make regen-frontend", result.stderr)

    def check_committed_manifest(self):
        return self.run_check("require_committed_frontend_manifest")

    def commit_manifests(self):
        for name in MANIFESTS:
            (self.root / name).write_text("committed contents\n")
        git = ["git", "-c", "user.name=test", "-c", "user.email=test@example.com", "-c", "commit.gpgsign=false"]
        subprocess.run(["git", "init", "-q"], cwd=self.root, check=True)
        subprocess.run(["git", "add", *MANIFESTS], cwd=self.root, check=True)
        subprocess.run([*git, "commit", "-q", "-m", "manifests"], cwd=self.root, check=True)

    def test_release_accepts_committed_manifests(self):
        self.commit_manifests()

        result = self.check_committed_manifest()

        self.assertEqual(result.returncode, 0, result.stderr)

    def test_release_refuses_changed_lockfile(self):
        self.commit_manifests()
        (self.root / "pnpm-lock.yaml").write_text("regenerated contents\n")

        result = self.check_committed_manifest()

        self.assertNotEqual(result.returncode, 0)
        self.assertIn("committed lockfile", result.stderr)

    def test_release_refuses_changed_workspace(self):
        self.commit_manifests()
        (self.root / "pnpm-workspace.yaml").write_text("regenerated contents\n")

        result = self.check_committed_manifest()

        self.assertNotEqual(result.returncode, 0)

    def test_release_refuses_missing_lockfile(self):
        self.commit_manifests()
        (self.root / "pnpm-lock.yaml").unlink()

        result = self.check_committed_manifest()

        self.assertNotEqual(result.returncode, 0)

    def test_release_refuses_untaggable_versions_before_anything_runs(self):
        devkit = self.root / "devkit"
        (devkit / "scripts" / "lib").mkdir(parents=True)
        (devkit / "scripts" / "lib" / "get_maven.sh").write_text("")
        bin_dir = self.root / "bin"
        bin_dir.mkdir()
        git = bin_dir / "git"
        git.write_text(f"#!/bin/sh\necho \"$@\" >> '{self.root}/git.log'\n")
        git.chmod(0o755)
        self.environment.update(PROJECT_ROOT=str(self.root), DEVKIT=str(devkit), PATH=f"{bin_dir}:{os.environ['PATH']}")

        for version in ("5.1.0-beta1", "5.1.0-SNAPSHOT", "05.1.0"):
            with self.subTest(version=version):
                result = subprocess.run(
                    ["bash", "scripts/release.sh"],
                    cwd=self.root,
                    env={**self.environment, "REVISION": version},
                    capture_output=True,
                    text=True,
                    check=False,
                )

                self.assertNotEqual(result.returncode, 0)
                self.assertIn(f"not '{version}'", result.stderr)
                self.assertIn("nothing was tagged or pushed", result.stderr)
                # Only require_valid_revision's check-ref-format may have run, no switch or pull.
                calls = (self.root / "git.log").read_text().split("\n")
                self.assertTrue(all(call.startswith("check-ref-format") for call in calls if call), calls)

    def test_committed_workspace_holds_release_age_settings(self):
        lines = (Path(__file__).resolve().parents[2] / "pnpm-workspace.yaml").read_text().splitlines()

        self.assertIn("overrides:", lines)
        # Vaadin writes the file in its own YAML style: a leading "---", list items not indented.
        self.assertEqual(
            lines[: lines.index("overrides:")],
            ["---", "minimumReleaseAge: 1440", "minimumReleaseAgeExclude:", '- "@vaadin/*"'],
        )
        # Nothing follows the overrides at the top level.
        self.assertTrue(all(line.startswith("  ") for line in lines[lines.index("overrides:") + 1 :]))

    def test_committed_lockfile_records_no_registry_url(self):
        text = (Path(__file__).resolve().parents[2] / "pnpm-lock.yaml").read_text()

        self.assertNotIn("tarball:", text)
        self.assertNotIn("://", text)

    def run_regen(self, generated, fail=False, npmrc=None):
        """Run regen-frontend.sh with a fake Maven that writes the given manifest files, as Vaadin would.

        The fake Maven refuses to run while package.json or pnpm-lock.yaml exists, and exits 1 when `fail`;
        `npmrc` is the content of an .npmrc that exists before the run."""
        devkit = self.root / "devkit"
        (devkit / "scripts" / "lib").mkdir(parents=True)
        fake_mvn = self.root / "fake-mvn"
        (devkit / "scripts" / "lib" / "get_maven.sh").write_text(f"MVN_CMD='{fake_mvn}'\n")
        writes = "".join(f"echo generated > {name}\n" for name in generated)
        fake_mvn.write_text(
            "#!/bin/sh\n"
            f"echo \"$@\" > '{self.root}/mvn.args'\n"
            "if [ -e package.json ] || [ -e pnpm-lock.yaml ]; then echo 'stale manifest present' >&2; exit 1; fi\n"
            f"cp pnpm-workspace.yaml '{self.root}/workspace.seen'\n"
            "printf 'overrides:\\n  x: 1\\n' >> pnpm-workspace.yaml\n"
            "echo generated > .npmrc\n" + writes + ("exit 1\n" if fail else "")
        )
        fake_mvn.chmod(0o755)
        for name in MANIFESTS:
            (self.root / name).write_text("stale\n")
        if npmrc is not None:
            (self.root / ".npmrc").write_text(npmrc)
        (self.root / "node_modules").mkdir()
        (self.root / "node_modules" / "stale.txt").write_text("stale\n")
        self.environment.update(PROJECT_ROOT=str(self.root), DEVKIT=str(devkit))
        return subprocess.run(
            ["bash", "scripts/regen-frontend.sh"],
            cwd=self.root,
            env=self.environment,
            capture_output=True,
            text=True,
            check=False,
        )

    def test_regen_recreates_manifests_from_scratch(self):
        result = self.run_regen(("package.json", "pnpm-lock.yaml"))

        self.assertEqual(result.returncode, 0, result.stderr)
        seeded = 'minimumReleaseAge: 1440\nminimumReleaseAgeExclude:\n  - "@vaadin/*"\n'
        self.assertEqual((self.root / "workspace.seen").read_text(), seeded)
        arguments = (self.root / "mvn.args").read_text().split()
        for argument in (
            "clean",
            "compile",
            "-Pproduction",
            "-Dvaadin.ci.build=false",
            "-Dvaadin.force.production.build=true",
            "-Dvaadin.clean.build.frontend.files=false",
        ):
            self.assertIn(argument, arguments)
        self.assertFalse((self.root / "node_modules").exists())
        self.assertFalse((self.root / ".npmrc").exists())
        for name in MANIFESTS:
            self.assertTrue((self.root / name).is_file(), name)
        self.assertEqual((self.root / "package.json").read_text(), "generated\n")
        self.assertEqual((self.root / "pnpm-workspace.yaml").read_text(), seeded + "overrides:\n  x: 1\n")

    def test_regen_removes_npmrc_when_maven_fails(self):
        result = self.run_regen(("package.json", "pnpm-lock.yaml"), fail=True)

        self.assertNotEqual(result.returncode, 0)
        self.assertTrue((self.root / "mvn.args").is_file())
        self.assertFalse((self.root / ".npmrc").exists())

    def test_regen_refuses_an_existing_npmrc(self):
        result = self.run_regen(("package.json", "pnpm-lock.yaml"), npmrc="registry=https://example.invalid\n")

        self.assertNotEqual(result.returncode, 0)
        self.assertFalse((self.root / "mvn.args").exists())
        self.assertEqual((self.root / ".npmrc").read_text(), "registry=https://example.invalid\n")
        for name in MANIFESTS:
            self.assertEqual((self.root / name).read_text(), "stale\n", name)
        self.assertTrue((self.root / "node_modules" / "stale.txt").is_file())

    def test_regen_fails_when_a_manifest_is_not_generated(self):
        result = self.run_regen(("package.json",))

        self.assertNotEqual(result.returncode, 0)
        self.assertIn("pnpm-lock.yaml", result.stderr)


if __name__ == "__main__":
    unittest.main()
