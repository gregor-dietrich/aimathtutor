"""Exercise scripts/check_base_images.py with a local HTTP registry and fake docker and keytool executables."""

import hashlib
import http.server
import json
import os
from pathlib import Path
import re
import runpy
import shutil
import subprocess
import sys
import tempfile
import threading
import unittest

REPOSITORY = Path(__file__).resolve().parents[2]
DIGEST = "a" * 64
ALPINE_REFERENCE = f"eclipse-temurin:25.0.5.1_2-jre-alpine@sha256:{DIGEST}"
ALPINE = "src/main/docker/Dockerfile.alpine"
UBUNTU = "src/main/docker/Dockerfile.ubuntu"
REPOSITORY_URL_PATH = "/v2/library/eclipse-temurin"
TOKEN = "fake-token"
CLEAN = "no other trust store, JVM file, config key, Env, PATH, ONBUILD or /deployments finding"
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

# The fake `docker buildx build` serves the extraction: it writes the layout of a JAVA_HOME copied to /jre/
# and, per `state["build"][distro][platform]`, changes it. `files` maps a path under /jre to `file`, `dir`,
# `link` (dangling), `livelink` (the original moved to a host path, an absolute link to it left in its place)
# or `missing`; `modes` maps a path under /jre to its permission bits; `deployments` lists the files under
# /deployments (an empty list still creates the directory).
FAKE_DOCKER = r"""#!@PYTHON@
import json, os, re, shutil, sys
state = json.load(open(os.environ["FAKE_STATE"]))
args = sys.argv[1:]
if args[:2] != ["buildx", "build"]:
    sys.exit(2)
dockerfile = sys.stdin.read()
reference = re.search(r"^FROM (\S+) AS base", dockerfile, re.M).group(1)
platform = args[args.index("--platform") + 1]
distro = next(k for k in state["build"] if k in reference)
java_home = re.search(r"^COPY --from=base (\S+)/ /jre/$", dockerfile, re.M).group(1)
with open(os.environ["FAKE_BUILDS"], "a") as log:
    log.write("|".join((distro, platform, reference, java_home)) + "\n")
expected = (
    "FROM " + reference + " AS base\n"
    "FROM scratch\n"
    "COPY --from=base " + java_home + "/ /jre/\n"
    "COPY --from=base /deployment[s] /deployments/\n"
)
if dockerfile != expected:
    sys.stderr.write("unexpected generated Dockerfile: " + repr(dockerfile))
    sys.exit(3)
entry = state["build"][distro].get(platform, {})
if entry.get("exit", 0):
    sys.stderr.write(entry.get("stderr", "build failed"))
    sys.exit(entry["exit"])
destination = next(a for a in args if a.startswith("type=local,dest=")).split("dest=")[1]
jre = os.path.join(destination, "jre")
for directory in ("lib/security", "bin", "lib/server"):
    os.makedirs(os.path.join(jre, directory))
    os.chmod(os.path.join(jre, directory), 0o755)
open(os.path.join(jre, "lib/security/cacerts"), "w").write(distro + "|" + platform)
open(os.path.join(jre, "bin/java"), "w").write("java")
os.chmod(os.path.join(jre, "bin/java"), 0o755)
open(os.path.join(jre, "lib/server/libjvm.so"), "w").write("jvm")
scratch = os.path.join(os.path.dirname(os.environ["FAKE_STATE"]), "live-" + distro + platform.replace("/", "-"))
for relative, kind in entry.get("files", {}).items():
    path = os.path.join(jre, relative)
    if kind == "livelink":
        os.makedirs(scratch, exist_ok=True)
        target = os.path.join(scratch, relative.replace("/", "_"))
        os.replace(path, target)
        os.symlink(target, path)
        continue
    if os.path.lexists(path):
        shutil.rmtree(path) if os.path.isdir(path) and not os.path.islink(path) else os.remove(path)
    if kind == "file":
        open(path, "w").write("x")
    elif kind == "dir":
        os.makedirs(path)
    elif kind == "link":
        os.symlink("missing-target", path)
for relative, mode in entry.get("modes", {}).items():
    os.chmod(os.path.join(jre, relative), mode)
if "deployments" in entry:
    os.makedirs(os.path.join(destination, "deployments"), exist_ok=True)
for name in entry.get("deployments", []):
    open(os.path.join(destination, "deployments", name), "w").write("x")
sys.exit(0)
""".replace("@PYTHON@", sys.executable)

FAKE_KEYTOOL = r"""#!@PYTHON@
import json, os, sys
state = json.load(open(os.environ["FAKE_STATE"]))
with open(os.environ["FAKE_ARGS"], "a") as log:
    log.write(json.dumps(sys.argv[1:]) + "\n")
distro, platform = open(sys.argv[sys.argv.index("-keystore") + 1]).read().split("|")
entry = state["keytool"][distro][platform]
sys.stderr.write(entry.get("stderr", ""))
sys.stdout.write(entry.get("stdout", ""))
sys.exit(entry.get("exit", 0))
""".replace("@PYTHON@", sys.executable)

INDEX_TYPE = "application/vnd.oci.image.index.v1+json"
PATH_FROM_JAVA_HOME = object()  # image_config's default: a PATH that starts with JAVA_HOME/bin


def image_config(version: str = "jdk-25.0.5.1+2", java_home: str | None = "/opt/java/openjdk", extra_env: tuple[str, ...] = (),
                 path: object = PATH_FROM_JAVA_HOME, on_build: object = None) -> dict:
    path = f"{java_home or '/opt/java/openjdk'}/bin:/usr/bin" if path is PATH_FROM_JAVA_HOME else path
    env = ([f"PATH={path}"] if path is not None else []) + ([f"JAVA_HOME={java_home}"] if java_home else []) \
        + ([f"JAVA_VERSION={version}"] if version else []) + list(extra_env)
    return {"config": {"Env": env, "OnBuild": on_build}, "os": "linux", "architecture": "amd64"}


def index(**overrides: dict | None) -> list[dict]:
    """The entries of an image index: a platform (`os/architecture[/variant]`) and its image config."""
    platforms = {"linux/amd64": image_config(), "linux/arm64": image_config(), "linux/s390x": image_config()}
    for key, config in overrides.items():
        platform = key.replace("_", "/")
        if config is None:
            platforms.pop(platform, None)
        else:
            platforms[platform] = config
    return [{"platform": platform, "config": config} for platform, config in platforms.items()]


def sha256(data: bytes) -> str:
    return f"sha256:{hashlib.sha256(data).hexdigest()}"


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
        # What each distro's registry serves: index entries, or a bare image config for a single manifest (with
        # `single_manifest_type` as its media type, if any), or raw bytes for an index that is not JSON. `tamper` and `skip` name the documents ("index", "manifest",
        # "config") served with other bytes under the same digest, or not served, for the alpine image.
        self.images = {"alpine": index(), "resolute": index()}
        self.tamper, self.skip = set(), set()
        self.manifests, self.blobs, self.requests = {}, {}, []
        self.token_status, self.token_body, self.single_manifest_type = 200, None, None
        # The scheme a blob request is redirected to, if any, and the body length its redirect declares.
        self.redirect_blobs, self.redirect_declares = None, 0
        self.state = {
            "build": {"alpine": {}, "resolute": {}},
            "keytool": {
                distro: {p: {"stdout": GOOD_LISTING} for p in ("linux/amd64", "linux/arm64")}
                for distro in ("alpine", "resolute")
            },
        }
        self.args_log = base / "keytool-args.log"
        self.builds_log = base / "builds.log"
        self.path = str(self.bin)
        self.start_registry()

    def start_registry(self):
        test = self

        class Handler(http.server.BaseHTTPRequestHandler):
            def reply(self, status: int, body: bytes = b"", location: str | None = None, declares: int | None = None):
                self.send_response(status)
                self.send_header("Content-Length", str(len(body) if declares is None else declares))
                if location:
                    self.send_header("Location", location)
                self.end_headers()
                self.wfile.write(body)

            def do_GET(self):  # noqa: N802
                authorization = self.headers.get("Authorization")
                test.requests.append((self.path, authorization, self.headers.get("Accept")))
                documents = re.fullmatch(rf"{REPOSITORY_URL_PATH}/(manifests|blobs)/(sha256:[0-9a-f]{{64}})", self.path)
                cdn = re.fullmatch(r"/cdn/(sha256:[0-9a-f]{64})", self.path)
                if self.path.startswith("/token"):
                    self.reply(test.token_status, (test.token_body or json.dumps({"token": TOKEN}).encode()) if test.token_status == 200 else b"nope")
                elif cdn:  # like a CDN with signed URLs, which refuses a request that also carries a token
                    self.reply(400 if authorization else 200, b"" if authorization else test.blobs[cdn[1]])
                elif not documents or authorization != f"Bearer {TOKEN}":
                    self.reply(401 if documents else 404, b"unauthorized")
                elif documents[1] == "blobs" and test.redirect_blobs and documents[2] in test.blobs:
                    self.reply(307, location=f"{test.redirect_blobs}://127.0.0.1:{self.server.server_port}/cdn/{documents[2]}",
                               declares=test.redirect_declares)
                else:
                    data = (test.manifests if documents[1] == "manifests" else test.blobs).get(documents[2])
                    self.reply(404 if data is None else 200, b"manifest unknown" if data is None else data)

            def log_message(self, *arguments):
                pass

        server = http.server.ThreadingHTTPServer(("127.0.0.1", 0), Handler)
        server.daemon_threads = True
        threading.Thread(target=server.serve_forever, kwargs={"poll_interval": 0.01}, daemon=True).start()
        self.addCleanup(server.server_close)
        self.addCleanup(server.shutdown)
        self.url = f"http://127.0.0.1:{server.server_port}"

    def publish(self, distro: str, relative: str):
        """Serve the distro's image, and name its index digest in the Dockerfile as the check reads it."""
        def store(documents: dict, kind: str, value: object) -> str:
            data = value if isinstance(value, bytes) else json.dumps(value).encode()
            digest = sha256(data)
            if distro == "alpine" and kind in self.skip:
                return digest
            documents[digest] = data + b" " if distro == "alpine" and kind in self.tamper else data
            return digest

        def image(config: object, media_type: str | None = None) -> str:
            config = {**config, "x-distro": distro} if isinstance(config, dict) else config  # keeps the distros' digests apart
            descriptor = {"digest": store(self.blobs, "config", config), "mediaType": "application/vnd.oci.image.config.v1+json"}
            typed = {"mediaType": media_type} if media_type else {}
            return store(self.manifests, "manifest", {"schemaVersion": 2, **typed, "config": descriptor, "layers": [], "annotations": {"distro": distro}})

        spec = self.images[distro]
        if isinstance(spec, list):
            entries = []
            for entry in spec:
                platform = entry["platform"].split("/")
                digest = (
                    sha256(entry["platform"].encode()) if entry.get("unserved")
                    else store(self.manifests, "manifest", entry["manifest"]) if "manifest" in entry
                    else image(entry["config"])
                )
                entries.append({
                    "mediaType": "application/vnd.oci.image.manifest.v1+json", "digest": digest, "size": 1,
                    "platform": {"os": platform[0], "architecture": platform[1], **({"variant": platform[2]} if len(platform) > 2 else {})},
                    "annotations": entry.get("annotations", {}),
                })
            top = store(self.manifests, "index", {"schemaVersion": 2, "mediaType": "application/vnd.oci.image.index.v1+json", "manifests": entries, "annotations": {"distro": distro}})
        elif isinstance(spec, bytes):
            top = store(self.manifests, "index", spec)
        else:
            top = image(spec, self.single_manifest_type)
        path = self.root / relative
        if path.exists():
            path.write_bytes(re.sub(rb"(eclipse-temurin:[^\s@]+@sha256:)[0-9a-f]{64}", rb"\g<1>" + top.removeprefix("sha256:").encode(), path.read_bytes()))

    def write_dockerfile(self, relative: str, reference: str | None):
        lines = ["# a comment mentioning FROM nothing", "", f"FROM {reference}" if reference else "", "USER 185"]
        (self.root / relative).write_text("\n".join(lines) + "\n")

    def run_check(self, **extra_environment: str):
        self.manifests.clear()
        self.blobs.clear()
        self.requests.clear()
        self.publish("alpine", ALPINE)
        self.publish("resolute", UBUNTU)
        state = self.root.parent / "state.json"
        state.write_text(json.dumps(self.state))
        # The registry and token URLs point the check at the local server; no_proxy keeps urllib off any proxy.
        environment = {**os.environ, "PATH": self.path, "FAKE_STATE": str(state), "FAKE_ARGS": str(self.args_log),
                       "FAKE_BUILDS": str(self.builds_log), "CHECK_BASE_IMAGES_REGISTRY": self.url,
                       "CHECK_BASE_IMAGES_TOKEN_URL": f"{self.url}/token", "no_proxy": "127.0.0.1,localhost",
                       "NO_PROXY": "127.0.0.1,localhost", **extra_environment}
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

    def build_records(self) -> list[tuple[str, ...]]:
        """The (distro, platform, reference, java_home) of each extraction the fake docker ran."""
        return [tuple(line.split("|")) for line in self.builds_log.read_text().splitlines()] if self.builds_log.exists() else []

    def builds(self) -> list[str]:
        return [f"{distro}|{platform}" for distro, platform, _, _ in self.build_records()]

    def test_passes_for_matching_version_and_clean_listing(self):
        result = self.run_check()

        self.assertEqual(result.returncode, 0, result.stderr)
        for dockerfile in (ALPINE, UBUNTU):
            for platform in ("linux/amd64", "linux/arm64"):
                self.assertIn(f"{dockerfile}: {platform}: JAVA_VERSION jdk-25.0.5.1+2 matches the tag", result.stdout)
                self.assertIn(
                    f"{dockerfile}: {platform}: cacerts holds 4 certificates, none of the 4 forbidden roots; {CLEAN}", result.stdout
                )
        self.assertIn(f"{ALPINE}: linux/s390x: JAVA_VERSION jdk-25.0.5.1+2 matches the tag", result.stdout)
        # Each extraction builds the Dockerfile's FROM reference, digest included, with that platform's JAVA_HOME.
        records = self.build_records()
        self.assertEqual(len(records), 4)
        dockerfiles = {"alpine": ALPINE, "resolute": UBUNTU}
        for distro, platform, reference, java_home in records:
            self.assertEqual(reference, re.search(r"^FROM (\S+)", (self.root / dockerfiles[distro]).read_text(), re.M)[1])
            self.assertRegex(reference, r"@sha256:[0-9a-f]{64}$")
            self.assertEqual(java_home, "/opt/java/openjdk")

    def test_reads_keytool_output_as_utf_8_under_an_ascii_locale(self):
        self.state["keytool"]["alpine"]["linux/amd64"]["stdout"] = (
            GOOD_LISTING + "\nOwner: CN=NetLock Arany (Class Gold) Főtanúsítvány, O=NetLock Kft., C=HU"
        )

        # PYTHONIOENCODING lets the Python fakes write the listing; run()'s decoding ignores it.
        result = self.run_check(LC_ALL="C", PYTHONUTF8="0", PYTHONCOERCECLOCALE="0", PYTHONIOENCODING="utf-8")

        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
        self.assertIn(f"{ALPINE}: linux/amd64: cacerts holds 5 certificates, none of the 4 forbidden roots; {CLEAN}", result.stdout)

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
        self.state["build"]["alpine"]["linux/arm64"] = {"files": {"lib/security/jssecacerts": "file"}}

        result = self.assert_fails(f"{ALPINE}: linux/arm64: lib/security/jssecacerts exists, and JSSE prefers it to cacerts")
        self.assertNotIn("linux/amd64: lib/security", result.stderr)
        self.assertIn(f"{ALPINE}: linux/amd64: cacerts holds 4 certificates", result.stdout)
        self.assertIn(f"{UBUNTU}: linux/arm64: cacerts holds 4 certificates", result.stdout)
        self.assertNotIn(f"{ALPINE}: linux/arm64: cacerts holds", result.stdout)

    def test_fails_for_a_dangling_jssecacerts_link(self):
        self.state["build"]["resolute"]["linux/amd64"] = {"files": {"lib/security/jssecacerts": "link"}}

        self.assert_fails(f"{UBUNTU}: linux/amd64: lib/security/jssecacerts exists")

    def test_names_what_is_wrong_with_the_trust_store_and_the_jvm_files(self):
        cases = {
            "cacerts missing": ({"lib/security/cacerts": "missing"}, "lib/security/cacerts is missing"),
            "cacerts dangling link": ({"lib/security/cacerts": "link"}, "lib/security/cacerts is a symbolic link"),
            "cacerts live link": ({"lib/security/cacerts": "livelink"}, "lib/security/cacerts is a symbolic link"),
            "cacerts directory": ({"lib/security/cacerts": "dir"}, "lib/security/cacerts is not a regular file"),
            "lib/security live link": ({"lib/security": "livelink"}, "lib/security is a symbolic link"),
            "lib/security dangling link": ({"lib/security": "link"}, "lib/security is a symbolic link"),
            "lib/security file": ({"lib/security": "file"}, "lib/security is not a directory"),
            "lib/server link": ({"lib/server": "livelink"}, "lib/server is a symbolic link"),
            "bin link": ({"bin": "livelink"}, "bin is a symbolic link"),
            "java live link": ({"bin/java": "livelink"}, "bin/java is a symbolic link"),
            "java dangling link": ({"bin/java": "link"}, "bin/java is a symbolic link"),
            "java missing": ({"bin/java": "missing"}, "bin/java is missing"),
            "java directory": ({"bin/java": "dir"}, "bin/java is not a regular file"),
            "libjvm live link": ({"lib/server/libjvm.so": "livelink"}, "lib/server/libjvm.so is a symbolic link"),
            "libjvm missing": ({"lib/server/libjvm.so": "missing"}, "lib/server/libjvm.so is missing"),
        }
        for name, (files, message) in cases.items():
            with self.subTest(name):
                self.state["build"]["alpine"]["linux/amd64"] = {"files": files}

                result = self.assert_fails(f"{ALPINE}: linux/amd64: {message}")
                self.assertNotIn("linux/arm64: lib", result.stderr)
                self.assertNotIn(f"{ALPINE}: linux/amd64: cacerts holds", result.stdout)

    def test_fails_for_a_java_that_the_app_user_cannot_execute(self):
        cases = {
            "java 0644": ({"bin/java": 0o644}, "bin/java is not executable by other users, so the app's user 185 would run another java on PATH"),
            "java 0700": ({"bin/java": 0o700}, "bin/java is not executable by other users"),
            "bin 0700": ({"bin": 0o700}, "bin is not executable by other users"),
        }
        for name, (modes, message) in cases.items():
            with self.subTest(name):
                self.state["build"]["alpine"]["linux/amd64"] = {"modes": modes}

                result = self.assert_fails(f"{ALPINE}: linux/amd64: {message}")
                self.assertNotIn(f"{ALPINE}: linux/amd64: cacerts holds", result.stdout)

    def test_fails_for_files_under_deployments(self):
        self.state["build"]["resolute"]["linux/arm64"] = {"deployments": ["config.yaml"]}

        result = self.assert_fails(
            f"{UBUNTU}: linux/arm64: the base has /deployments, the app's working directory, where Quarkus reads .env and config/"
        )
        self.assertNotIn("linux/amd64: the base has", result.stderr)

    def test_fails_for_an_empty_deployments_directory(self):
        self.state["build"]["resolute"]["linux/arm64"] = {"deployments": []}

        self.assert_fails(f"{UBUNTU}: linux/arm64: the base has /deployments")

    def test_fails_for_an_env_name_the_check_does_not_allow(self):
        names = ("JDK_JAVA_OPTIONS", "JAVA_TOOL_OPTIONS", "_JAVA_OPTIONS", "QUARKUS_TLS_TRUST_ALL", "LD_PRELOAD", "HOME")
        for name in names:
            for value in ("-Djavax.net.ssl.trustStore=/x", ""):
                with self.subTest(name=name, value=value):
                    self.images["alpine"] = index(linux_arm64=image_config(extra_env=(f"{name}={value}",)))

                    result = self.assert_fails(
                        f"{ALPINE}: linux/arm64: the base sets {name}, which is not one of the Env names the check allows"
                    )
                    self.assertNotIn("linux/amd64: the base sets", result.stderr)

    def test_passes_the_env_names_both_bases_set(self):
        extra = tuple(f"{name}=x" for name in ALLOWED_ENV if name not in ("PATH", "JAVA_HOME", "JAVA_VERSION"))
        self.images["alpine"] = index(linux_arm64=image_config(extra_env=extra))

        result = self.run_check()

        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)

    def test_fails_for_a_config_key_the_check_does_not_allow(self):
        for key in ("Shell", "Volumes", "User", "Cmd", "shell", "entrypoint", "labels"):
            with self.subTest(key):
                config = image_config()
                config["config"][key] = ["/bin/sh"]
                self.images["alpine"] = index(linux_arm64=config)

                self.assert_fails(f"{ALPINE}: linux/arm64: the base config sets {key}, which is not one of the config keys the check allows")

    def test_passes_the_config_keys_both_bases_set(self):
        alpine, ubuntu = image_config(), image_config()
        alpine["config"].update(Entrypoint=["/__cacert_entrypoint.sh"], WorkingDir="/")
        ubuntu["config"].update(Entrypoint=["/__cacert_entrypoint.sh"], Labels={"org.opencontainers.image.version": "x"})
        self.images["alpine"], self.images["resolute"] = index(linux_arm64=alpine), index(linux_amd64=ubuntu)

        result = self.run_check()

        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)

    def test_refuses_an_index_without_the_index_media_type(self):
        entries = [{"platform": {"os": "linux", "architecture": "amd64"}, "digest": sha256(b"x")}]
        documents = {
            "missing": {"manifests": entries},
            "an image manifest": {"mediaType": "application/vnd.oci.image.manifest.v1+json", "manifests": entries},
            "no manifests": {"mediaType": INDEX_TYPE},
        }
        for name, document in documents.items():
            with self.subTest(name):
                self.images["alpine"] = json.dumps(document).encode()

                self.assert_fails(f"{ALPINE}: the pinned digest is not an image index")

    def test_accepts_a_docker_manifest_list_media_type(self):
        entries = [{"platform": {"os": "linux", "architecture": "amd64"}, "digest": "sha512:x"}]
        document = {"mediaType": "application/vnd.docker.distribution.manifest.list.v2+json", "manifests": entries}
        self.images["alpine"] = json.dumps(document).encode()

        self.assert_fails(f"{ALPINE}: the manifest of linux/amd64 is named by ")

    def test_fails_for_an_env_name_set_twice(self):
        self.images["alpine"] = index(linux_arm64=image_config(extra_env=("LANG=C", "LANG=C.UTF-8")))

        self.assert_fails(f"{ALPINE}: linux/arm64: the base sets LANG more than once")

    def test_ignores_env_and_on_build_outside_the_release_platforms(self):
        self.images["alpine"] = index(linux_s390x=image_config(extra_env=("JAVA_TOOL_OPTIONS=-Dx=y",), on_build=["RUN x"], path="/usr/bin"))

        result = self.run_check()

        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)

    def test_fails_for_on_build_triggers(self):
        for on_build in (["RUN true"], [""]):
            with self.subTest(on_build=on_build):
                self.images["alpine"] = index(linux_amd64=image_config(on_build=on_build))

                result = self.assert_fails(f"{ALPINE}: linux/amd64: the base has ONBUILD triggers, which run in the app image's build")
                self.assertNotIn("linux/arm64: the base has ONBUILD", result.stderr)

    def test_passes_null_and_empty_on_build(self):
        for on_build in (None, []):
            with self.subTest(on_build=on_build):
                self.images["alpine"] = index(linux_amd64=image_config(on_build=on_build))

                result = self.run_check()

                self.assertEqual(result.returncode, 0, result.stdout + result.stderr)

    def test_fails_for_a_path_that_does_not_start_with_the_java_home_bin(self):
        cases = {
            "other first entry": "/usr/bin:/opt/java/openjdk/bin",
            "prefix only": "/opt/java/openjdk/bin2:/usr/bin",
            "trailing slash": "/opt/java/openjdk/bin/:/usr/bin",
            "empty": "",
        }
        for name, path in cases.items():
            with self.subTest(name):
                self.images["alpine"] = index(linux_arm64=image_config(path=path))

                result = self.assert_fails(f"{ALPINE}: linux/arm64: the app images run `java` from PATH")
                self.assertNotIn("linux/amd64: the app images run", result.stderr)

    def test_fails_for_a_missing_path(self):
        self.images["alpine"] = index(linux_arm64=image_config(path=None))

        self.assert_fails(f"{ALPINE}: linux/arm64: PATH is missing from the image config")

    def test_still_checks_the_trust_store_of_a_platform_that_fails_env_and_path(self):
        self.images["alpine"] = index(linux_arm64=image_config(extra_env=("LD_PRELOAD=/x",), path="/usr/bin"))
        self.state["keytool"]["alpine"]["linux/arm64"]["stdout"] = GOOD_LISTING + "\nOwner: CN=AAA Certificate Services"

        self.assert_fails(
            f"{ALPINE}: linux/arm64: the base sets LD_PRELOAD",
            f"{ALPINE}: linux/arm64: the app images run `java` from PATH", f"{ALPINE}: linux/arm64: cacerts holds AAA Certificate Services",
        )
        self.assertIn("alpine|linux/arm64", self.builds())

    def test_does_not_run_the_on_build_triggers_of_a_base(self):
        self.images["alpine"] = index(linux_arm64=image_config(on_build=["RUN x"]))

        result = self.assert_fails(
            f"{ALPINE}: linux/arm64: the base has ONBUILD triggers",
            f"{ALPINE}: linux/arm64: trust store not checked: the extraction build would run the base's ONBUILD triggers",
        )
        self.assertNotIn("alpine|linux/arm64", self.builds())
        self.assertIn("alpine|linux/amd64", self.builds())
        self.assertNotIn(f"{ALPINE}: linux/arm64: cacerts holds", result.stdout)

    def test_prints_the_trust_store_line_of_a_platform_that_fails_env(self):
        self.images["alpine"] = index(linux_arm64=image_config(extra_env=("LD_PRELOAD=/x",)))

        result = self.assert_fails(f"{ALPINE}: linux/arm64: the base sets LD_PRELOAD")
        self.assertIn(
            f"{ALPINE}: linux/arm64: cacerts holds 4 certificates, none of the 4 forbidden roots; no other trust store, JVM file or /deployments finding",
            result.stdout,
        )

    def test_fails_when_the_version_does_not_match_the_tag(self):
        self.write_dockerfile(ALPINE, f"eclipse-temurin:25.0.6_7-jre-alpine@sha256:{DIGEST}")

        result = self.assert_fails(f"{ALPINE}: linux/amd64: JAVA_VERSION is jdk-25.0.5.1+2, the tag says jdk-25.0.6+7")
        self.assertNotIn(UBUNTU, result.stderr)

    def test_fails_when_one_platform_differs(self):
        self.images["alpine"] = index(linux_s390x=image_config("jdk-25.0.4+1"))

        result = self.assert_fails(f"{ALPINE}: linux/s390x: JAVA_VERSION is jdk-25.0.4+1")
        self.assertNotIn("linux/amd64: JAVA_VERSION", result.stderr)

    def test_fails_when_java_version_is_missing(self):
        self.images["alpine"] = index(linux_arm64=image_config(version=""))

        self.assert_fails(f"{ALPINE}: linux/arm64: JAVA_VERSION missing from the image config")

    def test_fails_when_java_home_is_missing(self):
        self.images["alpine"] = index(linux_arm64=image_config(java_home=None))

        self.assert_fails(f"{ALPINE}: linux/arm64: JAVA_HOME missing from the image config")

    def test_fails_when_arm64_is_absent_from_the_index(self):
        self.images["alpine"] = index(linux_arm64=None)

        self.assert_fails(f"{ALPINE}: linux/arm64: platform missing from the image index")

    def test_refuses_a_pinned_digest_that_is_not_an_index(self):
        self.images["alpine"] = image_config()
        for media_type in (None, "application/vnd.oci.image.manifest.v1+json", "application/vnd.docker.distribution.manifest.v2+json"):
            with self.subTest(media_type=media_type):
                self.single_manifest_type = media_type

                result = self.assert_fails(
                    f"{ALPINE}: the pinned digest is not an image index", "the check needs every release platform"
                )
                self.assertNotIn("linux/amd64", result.stderr)
                self.assertIn(f"{UBUNTU}: linux/amd64: cacerts holds 4 certificates", result.stdout)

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

    def test_fails_when_the_index_cannot_be_fetched(self):
        self.skip = {"index"}

        result = self.assert_fails(f"{ALPINE}: the image index could not be fetched from {self.url}{REPOSITORY_URL_PATH}/manifests/sha256:", "HTTP Error 404")
        self.assertIn(f"{UBUNTU}: linux/amd64: cacerts holds 4 certificates", result.stdout)

    def test_fails_when_a_config_cannot_be_fetched(self):
        self.skip = {"config"}

        self.assert_fails(f"{ALPINE}: the config of the manifest of linux/amd64 could not be fetched from {self.url}", "HTTP Error 404")

    def test_fails_when_the_registry_cannot_be_reached(self):
        result = self.run_check(CHECK_BASE_IMAGES_REGISTRY="http://127.0.0.1:1")

        self.assertEqual(result.returncode, 1, result.stdout)
        self.assertNotIn("Traceback", result.stderr)
        self.assertIn(f"{ALPINE}: the image index could not be fetched from http://127.0.0.1:1/", result.stderr)
        self.assertIn(f"{UBUNTU}: the image index could not be fetched from http://127.0.0.1:1/", result.stderr)
        self.assertEqual(self.builds(), [])

    def test_fails_when_the_token_cannot_be_fetched(self):
        self.token_status = 500

        self.assert_fails(f"{ALPINE}: the registry token could not be fetched from {self.url}/token", "HTTP Error 500")

    def test_fails_for_a_document_that_is_not_the_one_its_digest_names(self):
        for kind in ("index", "manifest", "config"):
            with self.subTest(kind):
                self.tamper = {kind}

                result = self.assert_fails(f"{ALPINE}: ", "it was requested by")
                self.assertIn(f"{UBUNTU}: linux/amd64: cacerts holds 4 certificates", result.stdout)
                self.assertNotIn(f"{ALPINE}: linux/amd64: cacerts holds", result.stdout)
                self.assertNotIn(f"{UBUNTU}: ", result.stderr)

    def test_sends_the_token_and_the_manifest_types(self):
        result = self.run_check()

        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
        reference_digest = re.search(r"@sha256:([0-9a-f]{64})", (self.root / ALPINE).read_text())[1]
        manifests = [request for request in self.requests if "/manifests/" in request[0]]
        self.assertIn(f"{REPOSITORY_URL_PATH}/manifests/sha256:{reference_digest}", [path for path, _, _ in manifests])
        # Per Dockerfile: the index and the manifests of the three platforms index() lists.
        self.assertEqual(len(manifests), 2 * (1 + 3))
        for path, authorization, accept in manifests:
            self.assertEqual(authorization, f"Bearer {TOKEN}", path)
            for media_type in ("application/vnd.oci.image.index.v1+json", "application/vnd.docker.distribution.manifest.list.v2+json",
                               "application/vnd.oci.image.manifest.v1+json", "application/vnd.docker.distribution.manifest.v2+json"):
                self.assertIn(media_type, accept)

    def test_does_not_send_the_token_to_the_host_a_blob_redirects_to(self):
        self.redirect_blobs = "http"

        result = self.run_check()

        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
        self.assertTrue([request for request in self.requests if request[0].startswith("/cdn/")])

    def test_does_not_read_the_body_of_a_redirect(self):
        # The redirect declares a body it never sends, so reading it fails; following it must not.
        self.redirect_blobs, self.redirect_declares = "http", 1024

        result = self.run_check()

        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
        self.assertTrue([request for request in self.requests if request[0].startswith("/cdn/")])

    def test_refuses_a_redirect_that_changes_the_scheme(self):
        self.redirect_blobs = "https"

        result = self.assert_fails(f"{ALPINE}: the config of the manifest of linux/amd64 could not be fetched from {self.url}",
                                   "which changes the scheme")
        self.assertFalse([request for request in self.requests if request[0].startswith("/cdn/")])

    def test_fails_for_a_duplicate_release_platform_entry(self):
        for duplicate in ("linux_arm64_v8", "linux_arm64"):
            with self.subTest(duplicate):
                self.images["alpine"] = index() + [{"platform": duplicate.replace("_", "/"), "config": image_config()}]

                result = self.assert_fails(f"{ALPINE}: the image index lists linux/arm64 more than once")
                self.assertNotIn(f"{ALPINE}: linux/amd64", result.stdout)

    def test_fails_for_a_duplicate_platform_outside_the_release_platforms(self):
        self.images["alpine"] = index() + [{"platform": "linux/s390x", "config": image_config("jdk-25.0.4+1")}]

        self.assert_fails(f"{ALPINE}: the image index lists linux/s390x more than once")

    def test_passes_the_platforms_the_pins_list(self):
        self.images["alpine"] = index(linux_arm64=None, linux_ppc64le=image_config()) + [
            {"platform": "linux/arm64/v8", "config": image_config()}
        ]

        result = self.run_check()

        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
        self.assertIn("alpine|linux/arm64", self.builds())

    def test_passes_platforms_that_cannot_be_built_for_a_release_platform(self):
        self.images["alpine"] = index() + [{"platform": name, "config": image_config()} for name in
                                           ("linux/riscv64", "windows/amd64", "linux/s390x/v8", "unknown/amd64", "linux/386", "linux/arm/v7")]
        self.images["alpine"] = [entry for entry in self.images["alpine"] if entry["platform"] != "linux/s390x"]

        result = self.run_check()

        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
        self.assertIn(f"{ALPINE}: linux/riscv64: JAVA_VERSION jdk-25.0.5.1+2 matches the tag", result.stdout)

    def test_refuses_spellings_buildkit_could_build_for_a_release_platform(self):
        digest = sha256(b"x")
        cases = {
            "aarch64": {"os": "linux", "architecture": "aarch64"},
            "x86-64": {"os": "linux", "architecture": "x86-64"},
            "empty os": {"os": "", "architecture": "amd64"},
            "x86_64": {"os": "linux", "architecture": "x86_64"},
            "upper-case os": {"os": "Linux", "architecture": "amd64"},
            "upper-case architecture": {"os": "linux", "architecture": "AMD64"},
            "no os": {"architecture": "amd64"},
            "no architecture": {"os": "linux"},
            "amd64 variant": {"os": "linux", "architecture": "amd64", "variant": "v8"},
            "arm64 v7": {"os": "linux", "architecture": "arm64", "variant": "v7"},
            "empty variant": {"os": "linux", "architecture": "amd64", "variant": ""},
        }
        for name, platform in cases.items():
            with self.subTest(name):
                entries = [{"platform": platform, "digest": digest}]
                self.images["alpine"] = json.dumps({"mediaType": INDEX_TYPE, "manifests": entries}).encode()

                self.assert_fails(f"{ALPINE}: the image index lists the platform", "which BuildKit could build for a release platform")

    def test_refuses_platform_fields_that_are_not_ascii_strings(self):
        for name, platform in {"dotted capital I": {"os": "L\u0130NUX", "architecture": "amd64"},
                               "list architecture": {"os": "linux", "architecture": []},
                               "number variant": {"os": "linux", "architecture": "arm64", "variant": 8}}.items():
            with self.subTest(name):
                entries = [{"platform": platform, "digest": sha256(b"x")}]
                self.images["alpine"] = json.dumps({"mediaType": INDEX_TYPE, "manifests": entries}).encode()

                result = self.assert_fails(f"{ALPINE}: the image index has an unexpected shape")
                self.assertIn(f"{UBUNTU}: linux/amd64: cacerts holds 4 certificates", result.stdout)

    def test_caps_the_index_entries(self):
        attestation = {"platform": "unknown/unknown", "config": {}, "unserved": True}
        self.images["alpine"] = index() + [attestation] * 13
        result = self.run_check()
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)

        self.images["alpine"] = index() + [attestation] * 14

        self.assert_fails(f"{ALPINE}: the image index lists 17 entries, more than the 16 the check reads")

    def test_refuses_a_non_sha256_entry_digest(self):
        entry = {"platform": {"os": "linux", "architecture": "amd64"}, "digest": "sha512:" + "a" * 128}
        self.images["alpine"] = json.dumps({"mediaType": INDEX_TYPE, "manifests": [entry]}).encode()

        self.assert_fails(f"{ALPINE}: the manifest of linux/amd64 is named by ", "not a sha256 digest")

    def test_refuses_a_document_over_the_size_cap(self):
        self.images["alpine"] = b" " * (8 * 1024 * 1024 + 1)

        result = self.assert_fails(f"{ALPINE}: the image index at ", "is larger than 8388608 bytes")
        self.assertIn(f"{UBUNTU}: linux/amd64: cacerts holds 4 certificates", result.stdout)

    def test_refuses_a_token_response_without_a_token(self):
        self.token_body = b'{"access_token": "x"}'

        self.assert_fails(f"{ALPINE}: the registry token response holds no token")

    def test_refuses_keys_a_case_insensitive_reader_would_read_differently(self):
        parse_json, check_error = NAMES["parse_json"], NAMES["CheckError"]
        refused = {
            "lone onbuild": (b'{"config": {"onbuild": ["RUN x"]}}', "'OnBuild' as 'onbuild'"),
            "lone upper-case Config": (b'{"Config": {}}', "'config' as 'Config'"),
            "Env and env": (b'{"config": {"Env": [], "env": []}}', "key 'env' twice"),
            "ENV alone": (b'{"config": {"ENV": []}}', "'Env' as 'ENV'"),
            "repeated config": (b'{"config": {}, "config": {}}', "key 'config' twice"),
            "digest and Digest": (b'{"manifests": [{"digest": "a", "Digest": "b"}]}', "key 'Digest' twice"),
            "long s": (b'{"\\u017f": 1}', "non-ASCII key"),
            "Kelvin sign": (b'{"a": {"\\u212a": 1}}', "non-ASCII key"),
            "unrelated case pair": (b'{"a": 1, "A": 2}', "key 'A' twice"),
        }
        for name, (document, message) in refused.items():
            with self.subTest(name):
                with self.assertRaises(check_error) as raised:
                    parse_json(document, "the test document")
                self.assertIn("the test document", str(raised.exception))
                self.assertIn(message, str(raised.exception))
        real = (b'{"manifests": [{"digest": "sha256:x", "platform": {"os": "linux", "architecture": "arm64", "variant": "v8"},'
                b' "annotations": {"a.b/C": "d"}}], "config": {"Env": ["A=b"], "OnBuild": null, "Labels": {"Version": "x"}},'
                b' "os": "linux", "architecture": "amd64"}')
        self.assertEqual(parse_json(real, "the test document")["config"]["Env"], ["A=b"])

    def test_fails_for_a_key_spelled_in_another_case_in_a_served_document(self):
        self.images["alpine"] = index(linux_arm64=b'{"config": {"Env": [], "onbuild": ["RUN x"]}}')

        self.assert_fails(f"{ALPINE}: the config of the manifest of linux/arm64 spells 'OnBuild' as 'onbuild'")
        self.assertNotIn("alpine|linux/arm64", self.builds())

    def test_ignores_attestation_entries_by_platform_only(self):
        unknown = {"platform": "unknown/unknown", "config": image_config(extra_env=("LD_PRELOAD=/x",)), "unserved": True}
        self.images["alpine"] = index() + [unknown]

        result = self.run_check()

        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
        self.assertNotIn("unknown", result.stdout)

    def test_counts_an_annotated_real_platform_entry_like_any_other(self):
        annotated = {"platform": "linux/amd64", "config": image_config(), "unserved": True,
                     "annotations": {"vnd.docker.reference.type": "attestation-manifest"}}
        self.images["alpine"] = index() + [annotated]

        self.assert_fails(f"{ALPINE}: the image index lists linux/amd64 more than once")

    def test_fails_when_the_extraction_build_fails(self):
        self.state["build"]["resolute"]["linux/arm64"] = {"exit": 1, "stderr": "build failed: out of disk"}

        self.assert_fails(f"{UBUNTU}: linux/arm64: `docker buildx build` exited 1: build failed: out of disk")

    def test_fails_when_docker_is_missing(self):
        (self.bin / "docker").unlink()

        self.assert_fails(f"{ALPINE}: linux/amd64: `docker buildx build` could not run", f"{UBUNTU}: linux/arm64: `docker buildx build` could not run")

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
        self.write_dockerfile(UBUNTU, "eclipse-temurin:25")

        self.assert_fails(f"{ALPINE}: linux/amd64: cacerts holds AAA Certificate Services", f"{UBUNTU}: FROM eclipse-temurin:25 is not")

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
        self.assertEqual(recipe, ["\t@python3 -P -B scripts/check_base_images.py"])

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

    def test_fails_for_an_index_past_the_integer_digit_limit(self):
        self.images["alpine"] = b"1" * 5000

        result = self.assert_fails(f"FAIL {ALPINE}: the image index is not JSON")
        self.assertIn(f"{UBUNTU}: linux/amd64: cacerts holds 4 certificates", result.stdout)

    def test_fails_for_an_index_nested_past_the_recursion_limit(self):
        self.images["alpine"] = b"[" * 100000

        result = self.assert_fails(f"FAIL {ALPINE}: the image index is not JSON")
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
        for java_home in ("/opt/java\nRUN touch /pwned", "/opt/java openjdk", "//", "/opt//java", "/opt/./x", "/opt/java/../evil", "/opt/java/"):
            with self.subTest(java_home=java_home):
                self.builds_log.unlink(missing_ok=True)
                self.images["alpine"] = index(linux_arm64=image_config(java_home=java_home))

                self.assert_fails(f"{ALPINE}: linux/arm64: JAVA_HOME is not a plain absolute path: {java_home!r}")
                self.assertNotIn("alpine|linux/arm64", self.builds())
                self.assertIn("alpine|linux/amd64", self.builds())

    def test_joins_the_java_home_of_each_platform(self):
        self.images["alpine"] = index(linux_arm64=image_config(java_home="/usr/lib/jvm/jdk"))

        result = self.run_check()

        self.assertEqual(result.returncode, 0, result.stderr)
        homes = {(distro, platform): java_home for distro, platform, _, java_home in self.build_records()}
        self.assertEqual(homes["alpine", "linux/arm64"], "/usr/lib/jvm/jdk")
        self.assertEqual(homes["alpine", "linux/amd64"], "/opt/java/openjdk")
        self.assertEqual(len(homes), 4)

    def test_fails_for_documents_of_the_wrong_shape(self):
        def entry(config: object) -> list[dict]:
            return [{"platform": "linux/amd64", "config": config}]

        shape = "unexpected shape for linux/amd64"
        documents = {
            "index not json": (b"not json", "the image index is not JSON"),
            "index a list": (b"[]", "the image index is not a JSON object"),
            "manifests not a list": (b'{"mediaType": "%s", "manifests": "x"}' % INDEX_TYPE.encode(), "the image index has an unexpected shape"),
            "entry without platform": (b'{"mediaType": "%s", "manifests": [{"digest": "x"}]}' % INDEX_TYPE.encode(), "the image index has an unexpected shape"),
            "manifest without config": (b'{"schemaVersion": 2}', "is not an image index"),
            "index entry that is not an image manifest": (
                [{"platform": "linux/amd64", "manifest": b'{"schemaVersion": 2}'}],
                "the manifest of linux/amd64 is not an image manifest",
            ),
            "config not json": (entry(b"not json"), "is not JSON"),
            "config a list": (entry([]), "is not a JSON object"),
            "config a string": (entry("x"), "is not a JSON object"),
            "string config": (entry({"config": "x"}), shape),
            "env not a list": (entry({"config": {"Env": "x"}}), shape),
            "env of numbers": (entry({"config": {"Env": [1]}}), shape),
            "on build a string": (entry({"config": {"OnBuild": "RUN x"}}), shape),
        }
        for name, (images, message) in documents.items():
            with self.subTest(name):
                self.images["alpine"] = images

                self.assert_fails(f"{ALPINE}: ", message)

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
        self.assertIn(f"{ALPINE}: linux/amd64: cacerts holds 4 certificates, none of the 4 forbidden roots; {CLEAN}", result.stdout)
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
ALLOWED_ENV = NAMES["ALLOWED_ENV"]


if __name__ == "__main__":
    unittest.main()
