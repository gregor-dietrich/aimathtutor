#!/usr/bin/env python3
"""Check the Temurin base image each Dockerfile pins.

For every Dockerfile, the pinned digest's index, manifests and config blobs are fetched from the registry
over HTTP and each is verified against the digest it was requested by. JAVA_VERSION must match the tag's
version on every platform in the index. For each release platform (linux/amd64, linux/arm64), `lib/security`
is copied out of the base and the check refuses: a `cacerts` that is not a regular file or holds one of the
forbidden eMudhra roots, any `jssecacerts` (JSSE prefers it to `cacerts`), a symbolic link or missing
file where the JVM's `bin/java` and `lib/server/libjvm.so` or the directories above `lib/security` should
be, any file under `/deployments`, an Env name outside ALLOWED_ENV (which keeps out the JVM options variables,
`QUARKUS_*` settings and `LD_PRELOAD`), a PATH whose first entry is not `$JAVA_HOME/bin`, and ONBUILD triggers.
The check rests on one assumption: a JRE laid out as Temurin builds it and run as `$JAVA_HOME/bin/java`. A
crafted JRE (patched modules, an edited `lib/jvm.cfg`) is beyond what it reads.
Each Dockerfile must also read the same to BuildKit and to this script: tab, LF and printable ASCII
after an optional byte order mark, no `#!` line or parser directive first, and one FROM that is the
first instruction.
One shape still reads differently: after the pinned FROM, a FROM whose keyword a line continuation
splits (`FR`, a backslash, then `OM <image>` on the next line) is a second FROM to BuildKit and none
to this script. Only devkit's `lint-pins` refuses it.
Needs Docker with buildx, keytool and network access.
"""

import hashlib
import http.client
import json
import os
import re
import subprocess
import sys
import tempfile
import urllib.parse
import urllib.request
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
# Keep in step with DOCKERFILE_* in scripts/lib/images.sh, the root Compose files' `dockerfile:` and the
# paths TemurinBasePinTest and JvmArgsParityTest read; the script tests check all three.
DOCKERFILES = ("src/main/docker/Dockerfile.alpine", "src/main/docker/Dockerfile.ubuntu")
# Keep in step with .claude/rules/docker-conventions.md, "Trusted roots come from the Temurin base".
FORBIDDEN_ROOTS = (
    "emSign ECC Root CA - G3",
    "emSign ECC Root CA - C3",
    "emSign Root CA - C1",
    "AAA Certificate Services",
)
# Keep in step with PLATFORMS in scripts/lib/images.sh.
RELEASE_PLATFORMS = ("linux/amd64", "linux/arm64")
# The Env names both bases set (measured on amd64 and arm64). Anything else, a JVM options variable
# (the script tests keep JvmArgsParityTest's three out), a `QUARKUS_*` setting or `LD_PRELOAD`, can change
# what the app image's JVM trusts or reads.
ALLOWED_ENV = ("PATH", "JAVA_HOME", "JAVA_VERSION", "LANG", "LANGUAGE", "LC_ALL")
# Every reference is `eclipse-temurin:...`, so Docker Hub's library/eclipse-temurin. The environment
# variables exist only for the script tests, which point them at a local HTTP server.
REGISTRY = "https://registry-1.docker.io"
TOKEN_URL = "https://auth.docker.io/token?service=registry.docker.io&scope=repository:library/eclipse-temurin:pull"
REPOSITORY_PATH = "/v2/library/eclipse-temurin"
MANIFEST_TYPES = (
    "application/vnd.oci.image.index.v1+json",
    "application/vnd.docker.distribution.manifest.list.v2+json",
    "application/vnd.oci.image.manifest.v1+json",
    "application/vnd.docker.distribution.manifest.v2+json",
)
MAX_DOCUMENT_BYTES = 8 * 1024 * 1024
DIGEST_FORM = re.compile(r"sha256:[0-9a-f]{64}")
# Well under the workflow's `timeout-minutes: 10`, so a single hung command fails here with its message.
COMMAND_TIMEOUT_SECONDS = 180

REFERENCE = re.compile(
    r"eclipse-temurin:(?P<version>\d+(?:\.\d+)*)_(?P<build>\d+)-jre-[a-z]+@sha256:[0-9a-f]{64}"
)
# Keep in step with TemurinBasePinTest, which applies the same Dockerfile rules.
# Every line whose first token is the keyword counts, whatever follows it. The byte allowlist leaves
# space and tab as the only whitespace before a keyword, so `^[ \t]*FROM` sees every FROM line BuildKit
# would, and the first-instruction rule catches a FROM continued across lines before the pinned one.
# A FROM after the pinned one whose keyword a continuation splits (`FR\` + `OM <image>`) is refused
# only by devkit's `lint-pins` ("a continued line"), not here.
FROM_LINE = re.compile(r"^[ \t]*FROM\b.*$", re.IGNORECASE | re.MULTILINE)
# BuildKit reads parser directives only in the leading block, after an optional `#!` line: `syntax`
# swaps the whole frontend and `escape` changes the continuation character.
PARSER_DIRECTIVE = re.compile(r"^[ \t]*#[ \t]*[A-Za-z][A-Za-z0-9_-]*[ \t]*=")
SHEBANG_LINE = re.compile(r"^[ \t]*#!")
# Any byte but tab, LF and printable ASCII: BuildKit trims other whitespace (form feed, U+0085, ...) before a keyword.
FORBIDDEN_BYTE = re.compile(rb"[^\t\n\x20-\x7e]")
BYTE_ORDER_MARK = b"\xef\xbb\xbf"
FROM_FORM = re.compile(r"FROM[ \t]+(?P<reference>\S+)(?:[ \t]+AS[ \t]+\S+)?", re.IGNORECASE)
JAVA_HOME_PATH = re.compile(r"/[A-Za-z0-9._+/-]+")


class CheckError(Exception):
    """A failed check, with the message to print."""


def run(command: list[str], stdin: str | None = None) -> str:
    """Return the command's output; a command that fails or cannot run fails the check."""
    name = " ".join(command[:3])
    try:
        result = subprocess.run(
            command, input=stdin, capture_output=True, encoding="utf-8", check=False, timeout=COMMAND_TIMEOUT_SECONDS
        )
    except (OSError, ValueError, subprocess.TimeoutExpired) as error:  # ValueError: undecodable output
        raise CheckError(f"`{name}` could not run: {error}") from error
    if result.returncode != 0:
        # keytool writes its errors to stdout, with a stack trace after the first line.
        reasons = (result.stderr.strip(), *result.stdout.strip().splitlines()[:1])
        detail = "; ".join(reason for reason in reasons if reason) or "no output"
        raise CheckError(f"`{name}` exited {result.returncode}: {detail}")
    return result.stdout


def parse_reference(dockerfile: Path) -> tuple[str, str]:
    """Return the image reference and the expected JAVA_VERSION of the single FROM."""
    data = dockerfile.read_bytes().removeprefix(BYTE_ORDER_MARK)
    offending = FORBIDDEN_BYTE.search(data)
    if offending is not None:
        line_number = data.count(b"\n", 0, offending.start()) + 1
        raise CheckError(
            f"byte 0x{data[offending.start()]:02x} on line {line_number} is not printable ASCII, tab or newline"
        )
    text = data.decode("ascii")
    first_line = text.split("\n", 1)[0]
    if SHEBANG_LINE.match(first_line) or PARSER_DIRECTIVE.match(first_line):
        raise CheckError(f"a #! line or parser directive is not allowed: {first_line!r}")
    instructions = FROM_LINE.findall(text)
    if len(instructions) != 1:
        raise CheckError(f"expected exactly one FROM, found {len(instructions)}")
    line = instructions[0].strip()
    stripped = (candidate.strip() for candidate in text.splitlines())
    first = next((candidate for candidate in stripped if candidate and candidate[0] != "#"), "")
    if first != line:
        raise CheckError(f"FROM must be the first instruction, found {first!r}")
    form = FROM_FORM.fullmatch(line)
    if form is None:
        raise CheckError(f"unsupported FROM line {line!r}: expected FROM <reference> [AS <name>]")
    reference = form["reference"]
    match = REFERENCE.fullmatch(reference)
    if match is None:
        raise CheckError(
            f"FROM {reference} is not eclipse-temurin:<version>_<build>-jre-<distro>@sha256:<digest>"
        )
    return reference, f"jdk-{match['version']}+{match['build']}"


class DropAuthorizationOnRedirect(urllib.request.HTTPRedirectHandler):
    """The registry redirects blob requests to a CDN, which must not see the token."""

    def redirect_request(self, req, fp, code, msg, headers, newurl):
        redirected = super().redirect_request(req, fp, code, msg, headers, newurl)
        if redirected is not None and urllib.parse.urlsplit(newurl).netloc != urllib.parse.urlsplit(req.full_url).netloc:
            redirected.remove_header("Authorization")
        return redirected


OPENER = urllib.request.build_opener(DropAuthorizationOnRedirect)


def fetch(url: str, what: str, headers: dict[str, str], digest: str | None = None) -> bytes:
    """Return the response body; a failed request, an oversized body or one whose sha256 is not `digest`
    fails the check."""
    try:
        with OPENER.open(urllib.request.Request(url, headers=headers), timeout=COMMAND_TIMEOUT_SECONDS) as response:
            data = response.read(MAX_DOCUMENT_BYTES + 1)
    except (OSError, http.client.HTTPException, ValueError) as error:  # URLError and HTTPError are OSErrors
        raise CheckError(f"{what} could not be fetched from {url}: {error}") from error
    if len(data) > MAX_DOCUMENT_BYTES:
        raise CheckError(f"{what} at {url} is larger than {MAX_DOCUMENT_BYTES} bytes")
    actual = f"sha256:{hashlib.sha256(data).hexdigest()}"
    if digest is not None and actual != digest:
        raise CheckError(f"{what} at {url} hashes to {actual}, not the {digest} it was requested by")
    return data


def parse_json(data: bytes, what: str) -> object:
    try:
        return json.loads(data)
    except (ValueError, RecursionError) as error:  # bad JSON, an integer past the digit limit, or nesting past the recursion limit
        raise CheckError(f"{what} is not JSON: {error}") from error


def fetch_object(path: str, digest: str, what: str, headers: dict[str, str]) -> dict:
    """Fetch the repository's manifest or blob `digest` as a JSON object, verified against it."""
    if DIGEST_FORM.fullmatch(digest) is None:
        raise CheckError(f"{what} is named by {digest!r}, not a sha256 digest")
    url = f"{os.environ.get('CHECK_BASE_IMAGES_REGISTRY', REGISTRY).rstrip('/')}{REPOSITORY_PATH}/{path}/{digest}"
    document = parse_json(fetch(url, what, headers, digest), what)
    if not isinstance(document, dict):
        raise CheckError(f"{what} is not a JSON object")
    return document


def fetch_token() -> str:
    url = os.environ.get("CHECK_BASE_IMAGES_TOKEN_URL", TOKEN_URL)
    document = parse_json(fetch(url, "the registry token", {}), "the registry token response")
    token = document.get("token") or document.get("access_token") if isinstance(document, dict) else None
    if not isinstance(token, str) or not token:
        raise CheckError("the registry token response holds no token")
    return token


def index_platforms(index: dict) -> dict[str, str]:
    """Return each image's manifest digest by `os/architecture`, attestations left out."""
    entries = index["manifests"]
    if not isinstance(entries, list) or not all(isinstance(entry, dict) for entry in entries):
        raise CheckError("the image index has an unexpected shape")
    found: dict[str, list[str]] = {}
    for entry in entries:
        platform, annotations = entry.get("platform"), entry.get("annotations") or {}
        if not isinstance(platform, dict) or not isinstance(annotations, dict) or not isinstance(entry.get("digest"), str):
            raise CheckError("the image index has an unexpected shape")
        if (platform.get("os"), platform.get("architecture")) == ("unknown", "unknown") or (
            annotations.get("vnd.docker.reference.type") == "attestation-manifest"
        ):
            continue
        found.setdefault(f"{platform.get('os', '?')}/{platform.get('architecture', '?')}", []).append(entry["digest"])
    duplicated = [platform for platform in RELEASE_PLATFORMS if len(found.get(platform, ())) > 1]
    if duplicated:
        raise CheckError(
            f"the image index lists {duplicated[0]} more than once, so the check cannot know which one BuildKit builds"
        )
    return {
        (platform if len(digests) == 1 else f"{platform}[{position}]"): digest
        for platform, digests in found.items()
        for position, digest in enumerate(digests)
    }


def platform_configs(reference: str) -> dict[str, dict]:
    """Return each platform's raw image config, read from the registry and verified by digest."""
    headers = {"Authorization": f"Bearer {fetch_token()}"}
    digest = reference.rpartition("@")[2]
    document = fetch_object("manifests", digest, "the image index", {**headers, "Accept": ", ".join(MANIFEST_TYPES)})

    def config_of(manifest: dict, what: str) -> dict:
        descriptor = manifest.get("config")
        if not isinstance(descriptor, dict) or not isinstance(descriptor.get("digest"), str):
            raise CheckError(f"{what} is not an image manifest")
        return fetch_object("blobs", descriptor["digest"], f"the config of {what}", headers)

    if "manifests" in document:
        configs = {
            platform: config_of(
                fetch_object("manifests", manifest, f"the manifest of {platform}", {**headers, "Accept": ", ".join(MANIFEST_TYPES)}),
                f"the manifest of {platform}",
            )
            for platform, manifest in index_platforms(document).items()
        }
    else:
        config = config_of(document, "the image manifest")
        configs = {f"{config.get('os', '?')}/{config.get('architecture', '?')}": config}
    for platform, config in configs.items():
        if not has_expected_shape(config):
            raise CheckError(f"the image config has an unexpected shape for {platform}")
    return configs


def has_expected_shape(config: object) -> bool:
    """Whether the config is an object whose `config`, where present, is an object whose `Env` is a list of
    strings and `OnBuild` null or a list."""
    if not isinstance(config, dict):
        return False
    inner = config.get("config")
    if inner is None:
        return True
    if not isinstance(inner, dict):
        return False
    environment, on_build = inner.get("Env"), inner.get("OnBuild")
    return (environment is None or (isinstance(environment, list) and all(isinstance(entry, str) for entry in environment))) and (
        on_build is None or isinstance(on_build, list)
    )


def env_value(config: dict, name: str) -> str | None:
    environment = (config.get("config") or {}).get("Env") or []
    prefix = f"{name}="
    return next(
        (entry.removeprefix(prefix) for entry in environment if entry.startswith(prefix)), None
    )


def check_versions(configs: dict[str, dict], expected: str) -> tuple[dict[str, str], list[str]]:
    """Return the JAVA_VERSION of each platform that matches the tag, and the failures."""
    matched: dict[str, str] = {}
    failures = [
        f"{platform}: platform missing from the image index"
        for platform in RELEASE_PLATFORMS
        if platform not in configs
    ]
    for platform, config in configs.items():
        found = env_value(config, "JAVA_VERSION")
        if found is None:
            failures.append(f"{platform}: JAVA_VERSION missing from the image config")
        elif found != expected:
            failures.append(f"{platform}: JAVA_VERSION is {found}, the tag says {expected}")
        else:
            matched[platform] = found
    return matched, failures


def check_base_config(config: dict) -> list[str]:
    """Return the failures of a release platform's Env, PATH and ONBUILD triggers."""
    inner = config.get("config") or {}
    names = [entry.partition("=")[0] for entry in inner.get("Env") or []]
    failures = [
        f"the base sets {name}, which is not one of the Env names the check allows"
        if name not in ALLOWED_ENV
        else f"the base sets {name} more than once"
        for name in dict.fromkeys(names)
        if name not in ALLOWED_ENV or names.count(name) > 1
    ]
    if inner.get("OnBuild"):
        failures.append("the base has ONBUILD triggers, which run in the app image's build")
    path, java_home = env_value(config, "PATH"), env_value(config, "JAVA_HOME")
    if path is None:
        failures.append("PATH is missing from the image config, and the app images run `java` from PATH")
    elif java_home is not None and path.split(":")[0] != f"{java_home}/bin":
        failures.append(f"the app images run `java` from PATH, whose first entry must be {java_home}/bin, not {path.split(':')[0]!r}")
    return failures


def extract_java_home(reference: str, platform: str, java_home: str, directory: Path) -> Path:
    """Copy the platform's JAVA_HOME and /deployments out of the image without emulation or a container.

    A directory copy keeps the links inside it as links; a copy of a single path, wildcard or not, follows
    one (measured), so `bin/java` and `lib/security` come from the whole of JAVA_HOME. A wildcard that
    matches nothing copies nothing, so a base without /deployments leaves no `deployments` directory.
    """
    context = directory / "context"
    context.mkdir()
    dockerfile = (
        f"FROM {reference} AS base\n"
        "FROM scratch\n"
        f"COPY --from=base {java_home}/ /jre/\n"
        "COPY --from=base /deployment[s] /deployments/\n"
    )
    output = directory / "out"
    run(
        ["docker", "buildx", "build", "--platform", platform, "--output", f"type=local,dest={output}", "-f", "-", str(context)],
        stdin=dockerfile,
    )
    return output


def require_entry(path: Path, relative: str, directory: bool) -> None:
    """Refuse an entry of the copied JAVA_HOME that is missing, a symbolic link or the wrong kind."""
    if path.is_symlink():
        raise CheckError(f"{relative} is a symbolic link")
    if not os.path.lexists(path):
        raise CheckError(f"{relative} is missing")
    if not (path.is_dir() if directory else path.is_file()):
        raise CheckError(f"{relative} is not a {'directory' if directory else 'regular file'}")


def owners(cacerts: Path) -> list[str]:
    """Return each certificate's subject. Any other language's keytool prints no `Owner:` line."""
    output = run(
        ["keytool", "-J-Duser.language=en", "-list", "-v", "-keystore", str(cacerts), "-storepass", "changeit"]
    )
    lines = [
        line.removeprefix("Owner: ") for line in output.splitlines() if line.startswith("Owner: ")
    ]
    if not lines:
        raise CheckError("keytool listed no `Owner:` line, so nothing was checked")
    return lines


def common_names(owner: str) -> set[str]:
    return {match.group(1) for match in re.finditer(r"CN=([^,]*)(?:,|$)", owner)}


def check_trust_store(reference: str, platform: str, config: dict) -> int:
    """Return the number of certificates in the platform's cacerts, or raise CheckError for a forbidden
    root, a second trust store, a JVM file that is not what the check read, or a file under /deployments."""
    java_home = env_value(config, "JAVA_HOME")
    if java_home is None:
        raise CheckError("JAVA_HOME missing from the image config")
    if JAVA_HOME_PATH.fullmatch(java_home) is None:
        raise CheckError(f"JAVA_HOME is not a plain absolute path: {java_home!r}")
    with tempfile.TemporaryDirectory() as directory:
        output = extract_java_home(reference, platform, java_home, Path(directory))
        jre = output / "jre"
        for relative in ("lib", "lib/security", "bin", "lib/server"):
            require_entry(jre / relative, relative, directory=True)
        for relative in ("bin/java", "lib/server/libjvm.so"):
            require_entry(jre / relative, relative, directory=False)
        security = jre / "lib/security"
        # A directory copy keeps links as links, so lexists also sees a dangling jssecacerts.
        if os.path.lexists(security / "jssecacerts"):
            raise CheckError("lib/security/jssecacerts exists, and JSSE prefers it to cacerts")
        require_entry(security / "cacerts", "lib/security/cacerts", directory=False)
        deployments = output / "deployments"
        if os.path.lexists(deployments) and (not deployments.is_dir() or any(deployments.iterdir())):
            raise CheckError(
                "the base ships files under /deployments, the app's working directory, where Quarkus reads .env and config/"
            )
        subjects = owners(security / "cacerts")
    names = {name for subject in subjects for name in common_names(subject)}
    found = sorted(set(FORBIDDEN_ROOTS) & names)
    if found:
        raise CheckError(f"cacerts holds {', '.join(found)}")
    return len(subjects)


def check_dockerfile(relative: str) -> tuple[list[str], list[str]]:
    """Return the success lines and the failures for one Dockerfile."""
    try:
        reference, expected = parse_reference(ROOT / relative)
        configs = platform_configs(reference)
    except (CheckError, OSError) as error:
        return [], [f"{relative}: {error}"]
    matched, version_failures = check_versions(configs, expected)
    successes = [
        f"{relative}: {platform}: JAVA_VERSION {found} matches the tag"
        for platform, found in matched.items()
    ]
    failures = [f"{relative}: {failure}" for failure in version_failures]
    for platform in RELEASE_PLATFORMS:
        if platform not in configs:
            continue
        config_failures = check_base_config(configs[platform])
        failures.extend(f"{relative}: {platform}: {failure}" for failure in config_failures)
        try:
            count = check_trust_store(reference, platform, configs[platform])
        except (CheckError, OSError) as error:
            failures.append(f"{relative}: {platform}: {error}")
        else:
            findings = ["other trust store", "JVM file", *([] if config_failures else ["Env", "PATH", "ONBUILD"]), "/deployments"]
            successes.append(
                f"{relative}: {platform}: cacerts holds {count} certificates, "
                f"none of the {len(FORBIDDEN_ROOTS)} forbidden roots; no {', '.join(findings[:-1])} or {findings[-1]} finding"
            )
    return successes, failures


def main() -> int:
    failed = False
    for relative in DOCKERFILES:
        # Printed per Dockerfile and flushed, so a run that is killed later still shows them.
        successes, failures = check_dockerfile(relative)
        for line in successes:
            print(line, flush=True)
        for failure in failures:
            print(f"FAIL {failure}", file=sys.stderr, flush=True)
        failed = failed or bool(failures)
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
