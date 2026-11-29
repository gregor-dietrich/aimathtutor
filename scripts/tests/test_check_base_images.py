"""Exercise scripts/check_base_images.py with fake docker and keytool executables."""

import json
import os
from pathlib import Path
import re
import runpy
import shutil
import subprocess
import sys
import tempfile
import unittest

REPOSITORY = Path(__file__).resolve().parents[2]
DIGEST = "a" * 64
ALPINE_REFERENCE = f"eclipse-temurin:25.0.5.1_2-jre-alpine@sha256:{DIGEST}"
ALPINE = "src/main/docker/Dockerfile.alpine"
UBUNTU = "src/main/docker/Dockerfile.ubuntu"
GOOD_LISTING = "\n".join(
    [
        "Keystore type: PKCS12",
        "Owner: CN=emSign Root CA - G1, O=eMudhra Technologies Limited, OU=emSign PKI, C=IN",
        "Issuer: CN=emSign Root CA - G1, O=eMudhra Technologies Limited, OU=emSign PKI, C=IN",
        "Owner: OU=No Common Name Root, O=Example, C=US",
        "Owner: CN=emSign Root CA - C1X, O=Example, C=US",
        "Owner: CN=Example Root, O=Example, C=US",
    ]
)

FAKE_DOCKER = f"""#!{sys.executable}
import json, os, re, sys
state = json.load(open(os.environ["FAKE_STATE"]))
args = sys.argv[1:]
if args[:3] == ["buildx", "imagetools", "inspect"]:
    reference = args[3]
    with open(os.environ["FAKE_REFERENCES"], "a") as log:
        log.write(reference + "\\n")
    if args[4:] != ["--format", "{{{{json .Image}}}}"]:
        sys.stderr.write("unexpected inspect arguments: " + repr(args))
        sys.exit(3)
    entry = next(v for k, v in state["inspect"].items() if k in reference)
    sys.stderr.write(entry.get("stderr", ""))
    sys.stdout.write(entry.get("stdout", ""))
    sys.exit(entry.get("exit", 0))
if args[:2] == ["buildx", "build"]:
    dockerfile = sys.stdin.read()
    reference = re.search(r"^FROM (\\S+) AS base", dockerfile, re.M).group(1)
    platform = args[args.index("--platform") + 1]
    distro = next(k for k in state["build"] if k in reference)
    if reference not in open(os.environ["FAKE_REFERENCES"]).read().splitlines():
        sys.stderr.write("the build's reference was never inspected: " + reference)
        sys.exit(3)
    with open(os.environ["FAKE_BUILDS"], "a") as log:
        log.write(distro + "|" + platform + "\\n")
    image = json.loads(next(v for k, v in state["inspect"].items() if k in reference)["stdout"])
    if "config" in image:
        image = {{image["os"] + "/" + image["architecture"]: image}}
    env = image[platform]["config"]["Env"]
    java_home = next(e for e in env if e.startswith("JAVA_HOME=")).split("=", 1)[1]
    expected = (
        "FROM " + reference + " AS base\\n"
        "FROM scratch\\n"
        "COPY --from=base " + java_home + "/lib/security/ /security/\\n"
    )
    if dockerfile != expected:
        sys.stderr.write("unexpected generated Dockerfile: " + repr(dockerfile))
        sys.exit(3)
    entry = state["build"][distro].get(platform, {{}})
    if entry.get("exit", 0):
        sys.stderr.write(entry.get("stderr", "build failed"))
        sys.exit(entry["exit"])
    destination = next(a for a in args if a.startswith("type=local,dest=")).split("dest=")[1]
    security = os.path.join(destination, "security")
    os.makedirs(security)
    open(os.path.join(security, "cacerts"), "w").write(distro + "|" + platform)
    for name, kind in entry.get("files", {{}}).items():
        path = os.path.join(security, name)
        if kind == "link":
            if os.path.lexists(path):
                os.remove(path)
            os.symlink("missing-target", path)
        else:
            open(path, "w").write("x")
    sys.exit(0)
sys.exit(2)
"""

FAKE_KEYTOOL = f"""#!{sys.executable}
import json, os, sys
state = json.load(open(os.environ["FAKE_STATE"]))
with open(os.environ["FAKE_ARGS"], "a") as log:
    log.write(json.dumps(sys.argv[1:]) + "\\n")
distro, platform = open(sys.argv[sys.argv.index("-keystore") + 1]).read().split("|")
entry = state["keytool"][distro][platform]
sys.stderr.write(entry.get("stderr", ""))
sys.stdout.write(entry.get("stdout", ""))
sys.exit(entry.get("exit", 0))
"""


def image_config(version: str = "jdk-25.0.5.1+2", java_home: str | None = "/opt/java/openjdk", extra_env: tuple[str, ...] = ()) -> dict:
    env = ([f"JAVA_HOME={java_home}"] if java_home else []) + ([f"JAVA_VERSION={version}"] if version else []) + list(extra_env)
    return {"config": {"Env": env}, "os": "linux", "architecture": "amd64"}


def index(**overrides: dict | None) -> str:
    platforms = {"linux/amd64": image_config(), "linux/arm64": image_config(), "linux/s390x": image_config()}
    for key, config in overrides.items():
        platform = key.replace("_", "/")
        if config is None:
            platforms.pop(platform, None)
        else:
            platforms[platform] = config
    return json.dumps(platforms)


class CheckBaseImagesTest(unittest.TestCase):
    def setUp(self):
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        base = Path(directory.name)
        self.root = base / "root"
        self.bin = base / "bin"
        self.bin.mkdir()
        shutil.copytree(REPOSITORY / "scripts", self.root / "scripts", ignore=shutil.ignore_patterns("__pycache__"))
        (self.root / "src/main/docker").mkdir(parents=True)
        self.write_dockerfile(ALPINE, ALPINE_REFERENCE)
        self.write_dockerfile(UBUNTU, f"eclipse-temurin:25.0.5.1_2-jre-resolute@sha256:{DIGEST}")
        for name, source in (("docker", FAKE_DOCKER), ("keytool", FAKE_KEYTOOL)):
            (self.bin / name).write_text(source)
            (self.bin / name).chmod(0o755)
        self.state = {
            "inspect": {"alpine": {"stdout": index()}, "resolute": {"stdout": index()}},
            "build": {"alpine": {}, "resolute": {}},
            "keytool": {
                distro: {p: {"stdout": GOOD_LISTING} for p in ("linux/amd64", "linux/arm64")}
                for distro in ("alpine", "resolute")
            },
        }
        self.args_log = base / "keytool-args.log"
        self.builds_log = base / "builds.log"
        self.path = str(self.bin)

    def write_dockerfile(self, relative: str, reference: str | None):
        lines = ["# a comment mentioning FROM nothing", "", f"FROM {reference}" if reference else "", "USER 185"]
        (self.root / relative).write_text("\n".join(lines) + "\n")

    def run_check(self, **extra_environment: str):
        state = self.root.parent / "state.json"
        state.write_text(json.dumps(self.state))
        environment = {**os.environ, "PATH": self.path, "FAKE_STATE": str(state), "FAKE_ARGS": str(self.args_log),
                       "FAKE_BUILDS": str(self.builds_log), "FAKE_REFERENCES": str(self.root.parent / "references.log"),
                       **extra_environment}
        return subprocess.run(
            [sys.executable, "-B", "scripts/check_base_images.py"],
            cwd=self.root, env=environment, capture_output=True, text=True, check=False,
        )

    def assert_fails(self, *fragments: str):
        result = self.run_check()
        self.assertEqual(result.returncode, 1, result.stdout + result.stderr)
        self.assertNotIn("Traceback", result.stderr)
        for fragment in fragments:
            self.assertIn(fragment, result.stderr)
        return result

    def builds(self) -> list[str]:
        return self.builds_log.read_text().splitlines() if self.builds_log.exists() else []

    def test_passes_for_matching_version_and_clean_listing(self):
        result = self.run_check()

        self.assertEqual(result.returncode, 0, result.stderr)
        for dockerfile in (ALPINE, UBUNTU):
            for platform in ("linux/amd64", "linux/arm64"):
                self.assertIn(f"{dockerfile}: {platform}: JAVA_VERSION jdk-25.0.5.1+2 matches the tag", result.stdout)
                self.assertIn(
                    f"{dockerfile}: {platform}: cacerts holds 4 certificates, none of the 4 forbidden roots; no jssecacerts", result.stdout
                )
        self.assertIn(f"{ALPINE}: linux/s390x: JAVA_VERSION jdk-25.0.5.1+2 matches the tag", result.stdout)

    def test_reads_keytool_output_as_utf_8_under_an_ascii_locale(self):
        self.state["keytool"]["alpine"]["linux/amd64"]["stdout"] = (
            GOOD_LISTING + "\nOwner: CN=NetLock Arany (Class Gold) Főtanúsítvány, O=NetLock Kft., C=HU"
        )

        # PYTHONIOENCODING lets the Python fakes write the listing; run()'s decoding ignores it.
        result = self.run_check(LC_ALL="C", PYTHONUTF8="0", PYTHONCOERCECLOCALE="0", PYTHONIOENCODING="utf-8")

        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
        self.assertIn(f"{ALPINE}: linux/amd64: cacerts holds 5 certificates, none of the 4 forbidden roots; no jssecacerts", result.stdout)

    def test_passes_the_listing_through_english_keytool(self):
        self.run_check()

        calls = [json.loads(line) for line in self.args_log.read_text().splitlines()]
        self.assertEqual(len(calls), 4)
        for call in calls:
            self.assertIn("-J-Duser.language=en", call)
            self.assertIn("-list", call)
            self.assertIn("-v", call)
            self.assertEqual(call[call.index("-storepass") + 1], "changeit")

    def test_fails_for_each_forbidden_root(self):
        for root in FORBIDDEN_ROOTS:
            with self.subTest(root=root):
                self.state["keytool"]["alpine"]["linux/amd64"]["stdout"] = (
                    GOOD_LISTING + f"\nOwner: CN={root}, O=eMudhra Technologies Limited, C=IN"
                )
                self.assert_fails(f"{ALPINE}: linux/amd64: cacerts holds {root}")

    def test_fails_for_a_root_that_ends_the_line(self):
        self.state["keytool"]["resolute"]["linux/arm64"]["stdout"] = GOOD_LISTING + "\nOwner: CN=AAA Certificate Services"

        self.assert_fails(f"{UBUNTU}: linux/arm64: cacerts holds AAA Certificate Services")

    def test_fails_when_the_root_is_on_arm64_only(self):
        self.state["keytool"]["alpine"]["linux/arm64"]["stdout"] = GOOD_LISTING + "\nOwner: CN=emSign Root CA - C1, C=IN"

        result = self.assert_fails(f"{ALPINE}: linux/arm64: cacerts holds emSign Root CA - C1")
        self.assertNotIn("linux/amd64: cacerts holds", result.stderr)

    def test_fails_when_the_base_has_a_jssecacerts_on_one_platform(self):
        self.state["build"]["alpine"]["linux/arm64"] = {"files": {"jssecacerts": "file"}}

        result = self.assert_fails(f"{ALPINE}: linux/arm64: lib/security/jssecacerts exists, and JSSE reads it instead of cacerts")
        self.assertNotIn("linux/amd64: lib/security", result.stderr)
        self.assertIn(f"{ALPINE}: linux/amd64: cacerts holds 4 certificates", result.stdout)
        self.assertIn(f"{UBUNTU}: linux/arm64: cacerts holds 4 certificates", result.stdout)
        self.assertNotIn(f"{ALPINE}: linux/arm64: cacerts holds", result.stdout)

    def test_fails_for_a_dangling_jssecacerts_link(self):
        self.state["build"]["resolute"]["linux/amd64"] = {"files": {"jssecacerts": "link"}}

        self.assert_fails(f"{UBUNTU}: linux/amd64: lib/security/jssecacerts exists")

    def test_fails_for_a_cacerts_link(self):
        self.state["build"]["alpine"]["linux/amd64"] = {"files": {"cacerts": "link"}}

        self.assert_fails(f"{ALPINE}: linux/amd64: the check reads only a regular lib/security/cacerts file")

    def test_fails_for_each_jvm_options_variable_on_a_release_platform(self):
        for name in OPTIONS_VARIABLES:
            for value in ("-Djavax.net.ssl.trustStore=/x", ""):
                with self.subTest(name=name, value=value):
                    self.state["inspect"]["alpine"]["stdout"] = index(linux_arm64=image_config(extra_env=(f"{name}={value}",)))

                    result = self.assert_fails(
                        f"{ALPINE}: linux/arm64: the base sets {name}, which can point the JVM at another trust store"
                    )
                    self.assertNotIn("linux/amd64: the base sets", result.stderr)

    def test_ignores_a_jvm_options_variable_outside_the_release_platforms(self):
        self.state["inspect"]["alpine"]["stdout"] = index(linux_s390x=image_config(extra_env=("JAVA_TOOL_OPTIONS=-Dx=y",)))

        result = self.run_check()

        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)

    def test_options_variables_match_jvm_args_parity_test(self):
        source = (REPOSITORY / "src/test/java/de/vptr/aimathtutor/JvmArgsParityTest.java").read_text()
        pattern = re.search(r'OPTIONS_VARIABLE\s*=\s*Pattern\.compile\("[^"]*\(\?:([A-Z_|]+)\)', source)

        self.assertIsNotNone(pattern)
        self.assertEqual(set(OPTIONS_VARIABLES), set(pattern.group(1).split("|")))
        self.assertEqual(len(OPTIONS_VARIABLES), 3)

    def test_fails_when_the_version_does_not_match_the_tag(self):
        self.write_dockerfile(ALPINE, f"eclipse-temurin:25.0.6_7-jre-alpine@sha256:{DIGEST}")

        result = self.assert_fails(f"{ALPINE}: linux/amd64: JAVA_VERSION is jdk-25.0.5.1+2, the tag says jdk-25.0.6+7")
        self.assertNotIn(UBUNTU, result.stderr)

    def test_fails_when_one_platform_differs(self):
        self.state["inspect"]["alpine"]["stdout"] = index(linux_s390x=image_config("jdk-25.0.4+1"))

        result = self.assert_fails(f"{ALPINE}: linux/s390x: JAVA_VERSION is jdk-25.0.4+1")
        self.assertNotIn("linux/amd64: JAVA_VERSION", result.stderr)

    def test_fails_when_java_version_is_missing(self):
        self.state["inspect"]["alpine"]["stdout"] = index(linux_arm64=image_config(version=""))

        self.assert_fails(f"{ALPINE}: linux/arm64: JAVA_VERSION missing from the image config")

    def test_fails_when_java_home_is_missing(self):
        self.state["inspect"]["alpine"]["stdout"] = index(linux_arm64=image_config(java_home=None))

        self.assert_fails(f"{ALPINE}: linux/arm64: JAVA_HOME missing from the image config")

    def test_fails_when_arm64_is_absent_from_the_index(self):
        self.state["inspect"]["alpine"]["stdout"] = index(linux_arm64=None)

        self.assert_fails(f"{ALPINE}: linux/arm64: platform missing from the image index")

    def test_single_platform_manifest_lacks_a_release_platform(self):
        self.state["inspect"]["alpine"]["stdout"] = json.dumps(image_config())

        result = self.assert_fails(f"{ALPINE}: linux/arm64: platform missing from the image index")
        self.assertNotIn("JAVA_VERSION is", result.stderr)
        self.assertIn(f"{ALPINE}: linux/amd64: cacerts holds 4 certificates", result.stdout)

    def test_single_platform_manifest_still_checks_its_cacerts(self):
        self.state["inspect"]["alpine"]["stdout"] = json.dumps(image_config())
        self.state["keytool"]["alpine"]["linux/amd64"]["stdout"] = GOOD_LISTING + "\nOwner: CN=AAA Certificate Services"

        self.assert_fails(f"{ALPINE}: linux/amd64: cacerts holds AAA Certificate Services")

    def test_fails_when_keytool_exits_non_zero(self):
        self.state["keytool"]["alpine"]["linux/amd64"] = {
            "exit": 3,
            "stdout": "keytool error: java.io.IOException: keystore password was incorrect\n\tat sun.security.Stack.line\n",
        }

        result = self.assert_fails(
            f"{ALPINE}: linux/amd64: `keytool -J-Duser.language=en -list` exited 3: "
            "keytool error: java.io.IOException: keystore password was incorrect"
        )
        self.assertNotIn("sun.security.Stack", result.stderr)

    def test_reports_keytool_stderr_when_it_has_any(self):
        self.state["keytool"]["alpine"]["linux/amd64"] = {"exit": 3, "stderr": "keystore was tampered with"}

        self.assert_fails(f"{ALPINE}: linux/amd64: `keytool -J-Duser.language=en -list` exited 3: keystore was tampered with")

    def test_fails_when_keytool_prints_no_owner_line(self):
        self.state["keytool"]["alpine"]["linux/amd64"] = {"stdout": "Eigentuemer: CN=Example\n"}

        self.assert_fails(f"{ALPINE}: linux/amd64: keytool listed no `Owner:` line")

    def test_fails_when_inspect_fails(self):
        self.state["inspect"]["alpine"] = {"exit": 1, "stderr": "manifest unknown"}

        self.assert_fails(f"{ALPINE}: `docker buildx imagetools` exited 1: manifest unknown")

    def test_fails_when_the_extraction_build_fails(self):
        self.state["build"]["resolute"]["linux/arm64"] = {"exit": 1, "stderr": "no such file cacerts"}

        self.assert_fails(f"{UBUNTU}: linux/arm64: `docker buildx build` exited 1: no such file cacerts")

    def test_fails_when_docker_is_missing(self):
        (self.bin / "docker").unlink()

        self.assert_fails(f"{ALPINE}: `docker buildx imagetools` could not run", f"{UBUNTU}: `docker buildx imagetools` could not run")

    def test_fails_for_a_dockerfile_without_from(self):
        self.write_dockerfile(ALPINE, None)

        self.assert_fails(f"{ALPINE}: expected exactly one FROM, found 0")

    def test_fails_for_two_froms(self):
        (self.root / ALPINE).write_text(f"FROM {ALPINE_REFERENCE}\nFROM {ALPINE_REFERENCE}\n")

        self.assert_fails(f"{ALPINE}: expected exactly one FROM, found 2")

    def test_fails_for_a_reference_without_a_digest(self):
        self.write_dockerfile(ALPINE, "eclipse-temurin:25.0.5.1_2-jre-alpine")

        self.assert_fails(f"{ALPINE}: FROM eclipse-temurin:25.0.5.1_2-jre-alpine is not eclipse-temurin:")

    def test_reports_both_dockerfiles_in_one_run(self):
        self.state["keytool"]["alpine"]["linux/amd64"]["stdout"] = GOOD_LISTING + "\nOwner: CN=AAA Certificate Services"
        self.state["inspect"]["resolute"] = {"exit": 1, "stderr": "boom"}

        self.assert_fails(f"{ALPINE}: linux/amd64: cacerts holds AAA Certificate Services", f"{UBUNTU}: `docker buildx imagetools` exited 1: boom")

    def test_names_match_the_trusted_roots_rule(self):
        rule = " ".join((REPOSITORY / ".claude/rules/docker-conventions.md").read_text().split())
        sentence = re.search(r"`cacerts` lacks (.*?); its ", rule)

        self.assertIsNotNone(sentence)
        names = set(re.findall(r"`([^`]+)`", sentence.group(1)))
        self.assertTrue(names)
        self.assertEqual(names, set(FORBIDDEN_ROOTS))

    def test_platforms_match_the_release_script(self):
        literal = re.search(r'^PLATFORMS="([^"]+)"', (REPOSITORY / "scripts/lib/images.sh").read_text(), re.M)

        self.assertIsNotNone(literal)
        self.assertEqual(list(NAMES["RELEASE_PLATFORMS"]), literal.group(1).split(","))

    def test_dockerfiles_match_the_release_script(self):
        found = re.findall(r'^DOCKERFILE_[A-Z]+="([^"]+)"', (REPOSITORY / "scripts/lib/images.sh").read_text(), re.M)

        self.assertTrue(found)
        self.assertEqual(set(DOCKERFILES), set(found))

    def test_root_compose_files_build_only_the_checked_dockerfiles(self):
        # Every root Compose build is the app image: `build:` with `context: .`, `dockerfile: <checked>` and
        # optionally `target:` and `args:`, read by line because there is no YAML parser here. `include:` and
        # `extends:` are refused: they would load files this test never reads. Compose merges an override file,
        # hence every tracked root Compose file; an untracked one is the developer's own.
        listed = subprocess.run(["git", "ls-files", "-z", "--", ":(glob)*compose*.y*ml"], cwd=REPOSITORY,
                                capture_output=True, text=True, check=True).stdout
        files = sorted(REPOSITORY / name for name in listed.split("\0") if name)
        self.assertIn(REPOSITORY / "docker-compose.yml", files)
        for compose in files:
            with self.subTest(compose=compose.name):
                self.assertEqual(compose_build_problems(compose.read_text(), compose.name), [])
        # Compose reads COMPOSE_FILE from .env, which would load files this test never reads.
        tracked = subprocess.run(["git", "ls-files", "--", ".env"], cwd=REPOSITORY, capture_output=True, text=True, check=True)
        self.assertEqual(tracked.stdout, "")

    def test_compose_build_problems_flag_each_shape(self):
        good = f"    build:\n      context: .\n      dockerfile: {ALPINE}\n"
        cases = {
            "good": (good, False),
            "good, reversed and commented": (f"b:\n  build:  # c\n    # x\n\n    dockerfile: {UBUNTU}\n    context: .\n", False),
            "pull_policy and image are not keys": ("    pull_policy: build\n    image: a/build:1\n    x-build: 1\n" + good, False),
            "commented-out key": ("# build: ./x\n  # include: y\n" + good, False),
            "quoted key": ('    "build": ./x\n', True),
            "single-quoted key": ("    'build': ./x\n", True),
            "spaced key": ("    build : ./x\n", True),
            "short form": ("    build: .\n", True),
            "flow map": ("x-b: &b {build: ./x}\n", True),
            "include": ("include:\n  - other.yml\n", True),
            "extends": ("    extends:\n      file: other.yml\n", True),
            "context with words": (f"    build:\n      context: . /../x\n      dockerfile: {ALPINE}\n", True),
            "dockerfile with words": (f"    build:\n      context: .\n      dockerfile: {ALPINE} x\n", True),
            "quoted value": (f'    build:\n      context: "."\n      dockerfile: {ALPINE}\n', True),
            "unchecked dockerfile": ("    build:\n      context: .\n      dockerfile: src/main/docker/Dockerfile.debian\n", True),
            "stray dockerfile under labels": (
                f"    build:\n      context: .\n    labels:\n      dockerfile: {ALPINE}\n", True),
            "target and args": (f"{good}      target: app\n      args:\n        X: 1\n        - Y=2\n", False),
            "extra key": (f"{good}      network: host\n", True),
            "flow-map args": (f"{good}      args: {{X: 1}}\n", True),
            "build key under args": (f"{good}      args:\n        dockerfile: {UBUNTU}\n", True),
            "second target": (f"{good}      target: a\n      target: b\n", True),
            "second dockerfile": (f"{good}      dockerfile: {UBUNTU}\n", True),
            "empty block": ("    build:\n    image: x\n", True),
            "hash inside a quoted value": ('  app: {image: "x #", build: ./x}\n', True),
            "escaped key": ('    "bu\\x69ld": ./x\n', True),
            "explicit key": ("    ? build\n    : ./x\n", True),
            "alias key": ("x-k: &k build\n    *k : ./x\n", True),
            "alias key in a flow map": ("{x-key: &k include, *k : [other.yml]}\n", True),
            "alias key in a flow sequence": ("x-k: &k include\nx: [*k : other.yml]\n", True),
            "explicit key in a flow map": ("x: {? include\n  : other.yml}\n", True),
            "alias value": (f"x-i: &i a/b:1\n{good}    image: *i\n", False),
        }
        for name, (text, flagged) in cases.items():
            with self.subTest(name):
                self.assertEqual(bool(compose_build_problems(text, "c.yml")), flagged, text)

    def test_java_pin_tests_read_the_checked_dockerfiles(self):
        literal = re.compile(r'"(src/main/docker/[^"]*)"')
        for test in ("TemurinBasePinTest", "JvmArgsParityTest"):
            source = (REPOSITORY / f"src/test/java/de/vptr/aimathtutor/{test}.java").read_text()
            with self.subTest(test=test):
                self.assertEqual(set(literal.findall(source)), set(DOCKERFILES))
        for java in sorted((REPOSITORY / "src/test/java").rglob("*.java")):
            with self.subTest(java=java.name):
                source = java.read_text()
                self.assertLessEqual(set(literal.findall(source)), set(DOCKERFILES))
                self.assertNotIn('"src/main/docker"', source, "join no Dockerfile path the tie cannot read")

    def test_check_base_images_target_runs_only_the_check(self):
        lines = (REPOSITORY / "Makefile").read_text().splitlines()
        rules = [i for i, line in enumerate(lines) if line.startswith("check-base-images:")]
        self.assertEqual(len(rules), 1, "a later rule would replace the recipe")
        self.assertEqual([line for line in lines if re.match(r"[ \t]*(?:override[ \t]+)?(?:MAKEFLAGS\b|\.IGNORE\b)", line)], [])
        start = rules[0]
        recipe = []
        for line in lines[start + 1:]:
            if not line.startswith("\t"):
                break
            recipe.append(line)
        # A `-` prefix or `|| true` would let the release's `make check-base-images || abort_untagged` pass.
        self.assertEqual(recipe, ["\t@python3 -B scripts/check_base_images.py"])

    def test_fails_for_a_from_hidden_by_a_line_continuation(self):
        (self.root / ALPINE).write_text(f"FROM\\\n busybox:1.36\nRUN echo \\\nFROM {ALPINE_REFERENCE}\n")

        self.assert_fails(f"{ALPINE}: expected exactly one FROM, found 2")

    def test_fails_for_a_from_keyword_split_by_a_line_continuation(self):
        (self.root / ALPINE).write_text(f"FR\\\nOM busybox:1.36\nRUN echo \\\nFROM {ALPINE_REFERENCE}\n")

        self.assert_fails(f"{ALPINE}: FROM must be the first instruction, found 'FR\\\\'")

    def test_fails_for_a_from_behind_a_byte_order_mark(self):
        (self.root / ALPINE).write_bytes(b"\xef\xbb\xbf" + f"FROM busybox:1.36\nRUN echo \\\nFROM {ALPINE_REFERENCE}\n".encode())

        self.assert_fails(f"{ALPINE}: expected exactly one FROM, found 2")

    def test_accepts_a_byte_order_mark_before_a_valid_dockerfile(self):
        (self.root / ALPINE).write_bytes(b"\xef\xbb\xbf" + f"# comment\nFROM {ALPINE_REFERENCE}\nUSER 185\n".encode())

        result = self.run_check()

        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)

    def test_fails_for_a_directive_behind_a_byte_order_mark(self):
        (self.root / ALPINE).write_bytes(b"\xef\xbb\xbf" + f"# syntax=x\nFROM {ALPINE_REFERENCE}\n".encode())

        self.assert_fails(f"{ALPINE}: a #! line or parser directive is not allowed: '# syntax=x'")

    def test_fails_for_a_from_led_by_a_form_feed_or_vertical_tab(self):
        for byte in ("\x0c", "\x0b"):
            with self.subTest(byte=repr(byte)):
                (self.root / ALPINE).write_bytes(f"FROM {ALPINE_REFERENCE}\nRUN true\n{byte}FROM busybox:1.36\n".encode())

                self.assert_fails(f"{ALPINE}: byte 0x{ord(byte):02x} on line 3 is not printable ASCII, tab or newline")

    def test_fails_for_a_non_ascii_whitespace_byte(self):
        (self.root / ALPINE).write_bytes(f"FROM {ALPINE_REFERENCE}\n".encode() + b"\xc2\x85FROM busybox:1.36\n")

        self.assert_fails(f"{ALPINE}: byte 0xc2 on line 2 is not printable ASCII, tab or newline")

    def test_fails_for_a_carriage_return(self):
        (self.root / ALPINE).write_bytes(f"FROM {ALPINE_REFERENCE}\r\nUSER 185\r\n".encode())

        self.assert_fails(f"{ALPINE}: byte 0x0d on line 1 is not printable ASCII, tab or newline")

    def test_fails_for_a_parser_directive(self):
        for directive in (f"# syntax=docker/dockerfile:1@sha256:{DIGEST}", "#syntax = x", "# escape=`", "# check=skip=all"):
            with self.subTest(directive=directive):
                (self.root / ALPINE).write_text(f"{directive}\nFROM {ALPINE_REFERENCE}\n")

                self.assert_fails(f"{ALPINE}: a #! line or parser directive is not allowed: {directive!r}")

    def test_fails_for_a_shebang_line_before_a_directive(self):
        bom = b"\xef\xbb\xbf"
        for first in (f"#!x\n# syntax=docker/dockerfile:1@sha256:{DIGEST}", "#!x\n# escape=`", "#!x"):
            for prefix in (b"", bom):
                with self.subTest(first=first, bom=bool(prefix)):
                    (self.root / ALPINE).write_bytes(prefix + f"{first}\nFROM {ALPINE_REFERENCE}\n".encode())

                    self.assert_fails(f"{ALPINE}: a #! line or parser directive is not allowed: '#!x'")

    def test_fails_for_a_second_byte_order_mark(self):
        (self.root / ALPINE).write_bytes(b"\xef\xbb\xbf\xef\xbb\xbf" + f"FROM {ALPINE_REFERENCE}\n".encode())

        self.assert_fails(f"{ALPINE}: byte 0xef on line 1 is not printable ASCII, tab or newline")

    def test_fails_for_a_tab_led_second_from(self):
        (self.root / ALPINE).write_text(f"FROM {ALPINE_REFERENCE}\n\tFROM busybox:1.36\n")

        self.assert_fails(f"{ALPINE}: expected exactly one FROM, found 2")

    def test_fails_for_a_slash_slash_syntax_first_line(self):
        (self.root / ALPINE).write_text(f"// syntax=docker/dockerfile:1\nFROM {ALPINE_REFERENCE}\n")

        self.assert_fails(f"{ALPINE}: FROM must be the first instruction, found '// syntax=docker/dockerfile:1'")

    def test_fails_for_an_empty_dockerfile(self):
        (self.root / ALPINE).write_bytes(b"")

        self.assert_fails(f"{ALPINE}: expected exactly one FROM, found 0")

    def test_fails_for_a_leading_space_directive(self):
        (self.root / ALPINE).write_text(f"  # check=skip=all\nFROM {ALPINE_REFERENCE}\n")

        self.assert_fails(f"{ALPINE}: a #! line or parser directive is not allowed: '  # check=skip=all'")

    def test_fails_for_inspect_output_past_the_integer_digit_limit(self):
        self.state["inspect"]["alpine"]["stdout"] = "1" * 5000

        result = self.assert_fails(f"FAIL {ALPINE}: image inspect output is not JSON")
        self.assertIn(f"{UBUNTU}: linux/amd64: cacerts holds 4 certificates", result.stdout)

    def test_fails_for_inspect_output_nested_past_the_recursion_limit(self):
        self.state["inspect"]["alpine"]["stdout"] = "[" * 100000

        result = self.assert_fails(f"FAIL {ALPINE}: image inspect output is not JSON")
        self.assertIn(f"{UBUNTU}: linux/amd64: cacerts holds 4 certificates", result.stdout)

    def test_accepts_a_banner_comment_first_line(self):
        for first in ("####", "# This Dockerfile is used by the build"):
            with self.subTest(first=first):
                (self.root / ALPINE).write_text(f"{first}\nFROM {ALPINE_REFERENCE}\n")

                result = self.run_check()

                self.assertEqual(result.returncode, 0, result.stdout + result.stderr)

    def test_fails_for_an_instruction_before_from(self):
        (self.root / ALPINE).write_text(f"ARG X=1\nFROM {ALPINE_REFERENCE}\n")

        self.assert_fails(f"{ALPINE}: FROM must be the first instruction, found 'ARG X=1'")

    def test_fails_for_a_dockerfile_with_a_non_ascii_byte(self):
        (self.root / ALPINE).write_bytes(b"# caf\xe9\nFROM x\n")

        self.assert_fails(f"FAIL {ALPINE}: byte 0xe9 on line 1 is not printable ASCII, tab or newline")

    def test_reports_both_streams_of_a_failed_command(self):
        self.state["keytool"]["alpine"]["linux/amd64"] = {
            "exit": 1,
            "stderr": "Picked up JAVA_TOOL_OPTIONS: -Dx=y\n",
            "stdout": "keytool error: java.io.IOException: keystore password was incorrect\n",
        }

        self.assert_fails("exited 1: Picked up JAVA_TOOL_OPTIONS: -Dx=y; keytool error: java.io.IOException")

    def test_says_so_when_a_failed_command_printed_nothing(self):
        self.state["keytool"]["alpine"]["linux/amd64"] = {"exit": 1}

        self.assert_fails(f"{ALPINE}: linux/amd64: `keytool -J-Duser.language=en -list` exited 1: no output")

    def test_fails_for_a_bare_from_at_the_end_of_the_file(self):
        (self.root / ALPINE).write_text("# a comment\nFROM")

        self.assert_fails(f"{ALPINE}: unsupported FROM line 'FROM'")

    def test_fails_for_a_bare_from_before_another_instruction(self):
        (self.root / ALPINE).write_text("FROM\nUSER 185\n")

        self.assert_fails(f"{ALPINE}: unsupported FROM line 'FROM'")

    def test_fails_for_a_from_with_a_flag(self):
        (self.root / ALPINE).write_text(f"FROM --platform=linux/amd64 {ALPINE_REFERENCE}\n")

        self.assert_fails(f"{ALPINE}: unsupported FROM line")

    def test_accepts_a_lower_case_from_with_a_tab_and_a_stage_name(self):
        (self.root / ALPINE).write_text(f"from\t{ALPINE_REFERENCE} AS runtime\n")

        result = self.run_check()

        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertIn(f"{ALPINE}: linux/amd64: cacerts holds 4 certificates", result.stdout)

    def test_fails_for_a_forbidden_name_that_is_not_the_first_rdn(self):
        self.state["keytool"]["alpine"]["linux/amd64"]["stdout"] = (
            GOOD_LISTING + "\nOwner: O=Comodo CA Limited, CN=AAA Certificate Services, C=GB"
        )

        self.assert_fails(f"{ALPINE}: linux/amd64: cacerts holds AAA Certificate Services")

    def test_ignores_a_forbidden_name_in_an_issuer_line(self):
        self.state["keytool"]["alpine"]["linux/amd64"]["stdout"] = (
            GOOD_LISTING + "\nOwner: CN=Example Two, O=Example\nIssuer: CN=AAA Certificate Services, O=Comodo CA Limited"
        )

        result = self.run_check()

        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertIn(f"{ALPINE}: linux/amd64: cacerts holds 5 certificates", result.stdout)

    def test_fails_for_a_java_home_that_is_not_a_plain_path(self):
        for java_home in ("/opt/java\nRUN touch /pwned", "/opt/java openjdk"):
            with self.subTest(java_home=java_home):
                self.builds_log.unlink(missing_ok=True)
                self.state["inspect"]["alpine"]["stdout"] = index(linux_arm64=image_config(java_home=java_home))

                self.assert_fails(f"{ALPINE}: linux/arm64: JAVA_HOME is not a plain absolute path: {java_home!r}")
                self.assertNotIn("alpine|linux/arm64", self.builds())
                self.assertIn("alpine|linux/amd64", self.builds())

    def test_joins_the_java_home_of_each_platform(self):
        self.state["inspect"]["alpine"]["stdout"] = index(linux_arm64=image_config(java_home="/usr/lib/jvm/jdk"))

        result = self.run_check()

        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(len(self.builds()), 4)

    def test_fails_for_inspect_output_of_the_wrong_shape(self):
        outputs = {
            "not json": ("not json", "is not JSON"),
            "list": ("[]", "is not a JSON object"),
            "string platform": (json.dumps({"linux/amd64": "x"}), "unexpected shape for linux/amd64"),
            "string config": (json.dumps({"linux/amd64": {"config": "x"}}), "unexpected shape for linux/amd64"),
            "env not a list": (json.dumps({"linux/amd64": {"config": {"Env": "x"}}}), "unexpected shape for linux/amd64"),
            "env of numbers": (json.dumps({"linux/amd64": {"config": {"Env": [1]}}}), "unexpected shape for linux/amd64"),
        }
        for name, (stdout, message) in outputs.items():
            with self.subTest(name):
                self.state["inspect"]["alpine"]["stdout"] = stdout

                self.assert_fails(f"{ALPINE}: image inspect output", message)

    def test_reports_a_version_mismatch_and_a_forbidden_root_together(self):
        self.write_dockerfile(ALPINE, f"eclipse-temurin:25.0.6_7-jre-alpine@sha256:{DIGEST}")
        self.state["keytool"]["alpine"]["linux/amd64"]["stdout"] = GOOD_LISTING + "\nOwner: CN=emSign Root CA - C1"

        self.assert_fails(
            f"{ALPINE}: linux/amd64: JAVA_VERSION is jdk-25.0.5.1+2, the tag says jdk-25.0.6+7",
            f"{ALPINE}: linux/amd64: cacerts holds emSign Root CA - C1",
        )

    def test_prints_the_cacerts_line_on_a_version_mismatch(self):
        self.write_dockerfile(ALPINE, f"eclipse-temurin:25.0.6_7-jre-alpine@sha256:{DIGEST}")

        result = self.assert_fails(f"{ALPINE}: linux/amd64: JAVA_VERSION is")
        self.assertIn(f"{ALPINE}: linux/amd64: cacerts holds 4 certificates, none of the 4 forbidden roots; no jssecacerts", result.stdout)
        self.assertNotIn(f"{ALPINE}: linux/amd64: JAVA_VERSION jdk", result.stdout)

    def test_fails_for_a_missing_dockerfile(self):
        (self.root / ALPINE).unlink()

        self.assert_fails(f"FAIL {ALPINE}: ", "No such file or directory")


COMPOSE_KEY = re.compile(r"""(?<![\w./-])["']?(build|context|dockerfile|include|extends)["']?[ \t]*:""")
COMPOSE_BUILD = re.compile(r"(?P<indent>[ \t]*)build:")
COMPOSE_CONTEXT = re.compile(r"[ \t]*context: \.")
COMPOSE_DOCKERFILE = re.compile(r"[ \t]*dockerfile: (?P<path>\S+)")
# `target:` picks a stage, and each checked Dockerfile has one; an argument cannot move its digest-pinned FROM.
COMPOSE_BUILD_CHILD = re.compile(r"(?:context: \.|dockerfile: \S+|target: [\w.-]+|args:)")


def compose_build_problems(text: str, name: str = "compose") -> list[str]:
    """Return what keeps a Compose file's builds from being `build:` / `context: .` / `dockerfile: <checked>`,
    with an optional `target:` and `args:`."""
    lines = []
    for number, raw in enumerate(text.splitlines(), 1):
        if raw.lstrip().startswith("#"):
            continue
        comment = re.search(r"[ \t]+#", raw)
        # A `#` after a quote may sit inside a quoted value, which YAML does not end there.
        lines.append((number, (raw if comment is None or re.search("[\"']", raw[: comment.start()]) else raw[: comment.start()]).rstrip()))
    problems, covered = [], set()
    for number, line in lines:
        # An escape, an explicit `?` key or an alias key can spell any key without its letters on the line.
        # A key starts a line (after any `- `) or follows a flow collection's `{`, `[` or `,`.
        if "\\" in line or re.search(r"(?:^[ \t]*(?:-[ \t]+)*|[{\[,][ \t]*)(?:\?(?:[ \t]|$)|\*)", line):
            problems.append(f"{name}:{number}: unreadable line: {line!r}")
    for position, (number, line) in enumerate(lines):
        if not COMPOSE_KEY.search(line):
            continue
        opening = COMPOSE_BUILD.fullmatch(line)
        if not (opening or COMPOSE_CONTEXT.fullmatch(line) or COMPOSE_DOCKERFILE.fullmatch(line)):
            problems.append(f"{name}:{number}: unsupported build key: {line!r}")
        if not opening:
            continue
        depth = len(opening["indent"])
        block = []
        for later_number, later_line in lines[position + 1:]:
            if later_line and len(later_line) - len(later_line.lstrip()) <= depth:
                break
            if later_line:
                block.append((later_number, later_line))
        covered.update(n for n, _ in block)
        children, child_depth, in_args = [], None, False
        for block_number, block_line in block:
            indent = len(block_line) - len(block_line.lstrip())
            child_depth = indent if child_depth is None else child_depth
            if in_args and indent > child_depth and not COMPOSE_KEY.search(block_line):
                continue  # one of the `args:` entries
            child = block_line.strip()
            if indent != child_depth or not COMPOSE_BUILD_CHILD.fullmatch(child):
                problems.append(f"{name}:{block_number}: a build block holds only `context: .`, `dockerfile:`, "
                                f"`target:` and `args:`, found {block_line!r}")
            children.append(child)
            in_args = child == "args:"
        keys = [child.split(":", 1)[0] for child in children]
        paths = [m["path"] for child in children if (m := COMPOSE_DOCKERFILE.fullmatch(child))]
        if "context: ." not in children or len(paths) != 1 or not set(paths) <= set(DOCKERFILES) or len(keys) != len(set(keys)):
            problems.append(
                f"{name}:{number}: a build block needs `context: .` and one `dockerfile: <one of {sorted(DOCKERFILES)}>`, "
                f"each key once, found {children!r}"
            )
    for number, line in lines:
        if number not in covered and (COMPOSE_CONTEXT.fullmatch(line) or COMPOSE_DOCKERFILE.fullmatch(line)):
            problems.append(f"{name}:{number}: {line!r} is outside a build block")
    return problems


class ReleaseRunsTheBaseImageCheckTest(unittest.TestCase):
    def test_release_checks_the_bases_before_login_and_other_targets(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            shutil.copytree(REPOSITORY / "scripts", root / "scripts", ignore=shutil.ignore_patterns("__pycache__"))
            (root / "devkit/scripts/lib").mkdir(parents=True)
            (root / "devkit/scripts/lib/get_maven.sh").write_text("")
            (root / "bin").mkdir()
            stubs = {
                "git": 'echo "$@" >> "$STUB_LOG/git.log"\n',
                "docker": (
                    'echo "$@" >> "$STUB_LOG/docker.log"\n'
                    'if [ "$1 $2 $3" = "buildx inspect --bootstrap" ]; then\n'
                    "  echo 'Driver: docker-container'; echo 'Platforms: linux/amd64, linux/arm64'\n"
                    "fi\n"
                ),
                "make": 'echo "$@ ${MAKEFLAGS-unset} ${GNUMAKEFLAGS-unset}" >> "$STUB_LOG/make.log"\nexit 1\n',
            }
            for name, body in stubs.items():
                (root / "bin" / name).write_text("#!/bin/sh\n" + body)
                (root / "bin" / name).chmod(0o755)
            environment = {**os.environ, "PATH": f"{root / 'bin'}:{os.environ['PATH']}", "STUB_LOG": str(root),
                           "PROJECT_ROOT": str(root), "DEVKIT": str(root / "devkit"), "REVISION": "1.2.3",
                           "MAKEFLAGS": "i", "GNUMAKEFLAGS": "-i"}

            result = subprocess.run(["bash", "scripts/release.sh", "--pulled"], cwd=root, env=environment,
                                    capture_output=True, text=True, check=False)

            self.assertNotEqual(result.returncode, 0, result.stdout)
            self.assertIn("nothing was tagged or pushed", result.stderr)
            self.assertEqual((root / "make.log").read_text().splitlines(), ["check-base-images unset unset"])
            self.assertNotIn("login", (root / "docker.log").read_text())


def runpy_names() -> dict:
    return runpy.run_path(str(REPOSITORY / "scripts/check_base_images.py"))


NAMES = runpy_names()
FORBIDDEN_ROOTS = NAMES["FORBIDDEN_ROOTS"]
DOCKERFILES = NAMES["DOCKERFILES"]
OPTIONS_VARIABLES = NAMES["OPTIONS_VARIABLES"]


if __name__ == "__main__":
    unittest.main()
