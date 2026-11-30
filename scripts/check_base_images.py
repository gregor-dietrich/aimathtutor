#!/usr/bin/env python3
"""Check the Temurin base image each Dockerfile pins. What is checked:

Per Dockerfile: the file reads the same to BuildKit and to this script (tab, LF and printable ASCII after
an optional byte order mark, no `#!` line or parser directive first, one FROM that is the first
instruction, naming `eclipse-temurin:<version>_<build>-jre-<distro>@sha256:<digest>`). One shape still
reads differently: after the pinned FROM, a FROM whose keyword a line continuation splits (`FR`, a
backslash, then `OM <image>` on the next line) is a second FROM to BuildKit and none to this script. Only
devkit's `lint-pins` refuses it.

The registry documents (the pinned index, each platform's manifest and config blob): fetched over HTTPS,
anonymously and outside Docker's proxy and login, each verified against the digest it was requested by.
Key spellings that Python and Go would read differently (Go's encoding/json matches keys case-insensitively,
takes the last of several and merges repeated objects) are refused: a non-ASCII key, two keys equal in
lower case, and a key that spells a field this script reads in another case. These key rules apply at any
depth, free-form maps (`Labels`, annotations) included, so they refuse more than Go would read differently.
A platform BuildKit could build for a
release platform (another case, an alias such as `aarch64` or `x86_64`, a variant, or a missing os or
architecture) must be spelled exactly `linux/amd64` or `linux/arm64` (no variant, or `v8` on arm64); any other
platform is only version-checked. A duplicate
`os/architecture` and an index of more than MAX_INDEX_ENTRIES entries are refused, and `unknown/unknown`
attestation entries are ignored. A pinned digest that is not an index is refused: the document needs the
top-level media type of an OCI index or a Docker manifest list (containerd picks how to read a document by
its media type) and a `manifests` list.

JAVA_VERSION must match the tag's version on every platform of the index.

Per release platform (linux/amd64, linux/arm64): the config-key allowlist (ALLOWED_CONFIG_KEYS: a `Shell`
would run every shell-form RUN of the app build, `Volumes` could keep an old trust store across a container
recreate), the Env allowlist (ALLOWED_ENV, which keeps out the JVM
options variables, `QUARKUS_*` settings and `LD_PRELOAD`), an Env name set twice, a PATH whose first entry
is not exactly `$JAVA_HOME/bin`, and ONBUILD triggers (the extraction is then skipped, since its build
would run them). JAVA_HOME must be a plain absolute path with no empty, `.` or `..` segment. The copied
JAVA_HOME and /deployments are read: `bin`, `lib`, `lib/security`, `lib/server`, `bin/java`,
`lib/server/libjvm.so` and `lib/security/cacerts` that are missing, links or the wrong kind; a `bin` or
`bin/java` that others cannot execute (the app runs as user 185; the search bits of JAVA_HOME's parent
directories are not read); a `jssecacerts` (JSSE prefers it to
`cacerts`); any /deployments; and a `cacerts` holding a forbidden eMudhra root.

The script reads the registry itself because `docker buildx imagetools inspect`'s `.Image` JSON drops
OnBuild and imagetools cannot fetch config blobs (both measured).

The check assumes an image as the Temurin project publishes it: its index, its OS and its JRE, run as
`$JAVA_HOME/bin/java`. A crafted one (a trojaned shell or package manager, `/etc/ld.so.preload`, patched
modules, an edited `lib/jvm.cfg`) is beyond what it reads.
Needs Docker with buildx, keytool and network access.
"""

import hashlib
import http.client
import json
import os
import re
import stat
import subprocess
import sys
import tempfile
import urllib.error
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
# The Env names both bases set (measured on amd64 and arm64). Anything else, a JVM options variable,
# a `QUARKUS_*` setting or `LD_PRELOAD`, can change what the app image's JVM trusts or reads.
ALLOWED_ENV = ("PATH", "JAVA_HOME", "JAVA_VERSION", "LANG", "LANGUAGE", "LC_ALL")
# The inner config keys either base sets (measured: Entrypoint, Env and WorkingDir on Alpine; Entrypoint, Env
# and Labels on Ubuntu), plus `OnBuild`, which has its own refusal. Anything else, a `Shell`, `Volumes` or
# `User`, can change how the app image is built or run.
ALLOWED_CONFIG_KEYS = ("Env", "Entrypoint", "WorkingDir", "Labels", "OnBuild")
# Every reference is `eclipse-temurin:...`, so Docker Hub's library/eclipse-temurin. The environment
# variables exist only for the script tests, which point them at a local HTTP server.
REGISTRY = "https://registry-1.docker.io"
TOKEN_URL = "https://auth.docker.io/token?service=registry.docker.io&scope=repository:library/eclipse-temurin:pull"
REPOSITORY_PATH = "/v2/library/eclipse-temurin"
INDEX_TYPES = (
    "application/vnd.oci.image.index.v1+json",
    "application/vnd.docker.distribution.manifest.list.v2+json",
)
MANIFEST_TYPES = (
    *INDEX_TYPES,
    "application/vnd.oci.image.manifest.v1+json",
    "application/vnd.docker.distribution.manifest.v2+json",
)
# The pins' documents are a few KB; the cap only bounds the memory a hostile or broken response can take.
MAX_DOCUMENT_BYTES = 8 * 1024 * 1024
# Architecture spellings containerd's matcher folds into a release platform (any case, aliases). An entry with
# one of them, or with no os or architecture, must be spelled as RELEASE_VARIANTS has it; any other platform
# cannot be built for a release platform and is only version-checked. The 386 and arm fallbacks are left out:
# the matcher ranks an exact entry first, and the check refuses an index without one.
RELEASE_ADJACENT = {"amd64", "x86_64", "x86-64", "arm64", "aarch64"}
RELEASE_VARIANTS = {"amd64": (None,), "arm64": (None, "v8")}
# The pins' index sizes are 4 and 8 entries.
MAX_INDEX_ENTRIES = 16
# The fields this script reads, by their spelling. A JSON reader that matches keys case-insensitively would
# take another spelling for the same field.
READ_FIELDS = {
    name.lower(): name
    for name in (
        "mediaType", "manifests", "platform", "os", "architecture", "variant", "digest", "config", "Env", "OnBuild"
    )
}
DIGEST_FORM = re.compile(r"sha256:[0-9a-f]{64}")
# Bounds each command and each HTTP socket read, not a whole fetch (a server that trickles bytes can outlast
# it); the CI job's timeout bounds the workflow run, and `make release` has no outer bound.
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
    """The registry redirects blob requests to a CDN, which must not see the token. A redirect must keep the
    request's scheme (no https to http), and its body is never read: urllib would read all of it, past
    MAX_DOCUMENT_BYTES, once this returns, and a closed response reads as empty."""

    def redirect_request(self, req, fp, code, msg, headers, newurl):
        fp.close()
        if urllib.parse.urlsplit(newurl).scheme != urllib.parse.urlsplit(req.full_url).scheme:
            raise urllib.error.URLError(f"refused a redirect to {newurl}, which changes the scheme")
        redirected = super().redirect_request(req, fp, code, msg, headers, newurl)
        if redirected is not None:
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


def strict_object(what: str):
    """Return an `object_pairs_hook` refusing the keys a case-insensitive JSON reader (Go's) would read
    differently from Python's exact-case one."""

    def hook(pairs: list[tuple[str, object]]) -> dict:
        seen: set[str] = set()
        for key, _ in pairs:
            if not key.isascii():
                raise CheckError(f"{what} has the non-ASCII key {key!r}")
            lowered = key.lower()
            if lowered in seen:
                raise CheckError(f"{what} has the key {key!r} twice, or two keys that differ only in case")
            seen.add(lowered)
            if READ_FIELDS.get(lowered, key) != key:
                raise CheckError(f"{what} spells {READ_FIELDS[lowered]!r} as {key!r}")
        return dict(pairs)

    return hook


def parse_json(data: bytes, what: str) -> object:
    try:
        return json.loads(data, object_pairs_hook=strict_object(what))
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
    token = document.get("token") if isinstance(document, dict) else None
    if not isinstance(token, str) or not token:
        raise CheckError("the registry token response holds no token")
    return token


def index_platforms(index: dict) -> dict[str, str]:
    """Return each image's manifest digest by `os/architecture`. An entry is an attestation (ignored) only
    when its platform is exactly `unknown/unknown`; one BuildKit could build for a release platform must be
    spelled exactly as RELEASE_VARIANTS has it, and every platform is listed once."""
    entries = index["manifests"]
    # Missing or ASCII strings only: Python lowers a non-ASCII letter differently from Go (`İ`).
    if not isinstance(entries, list) or not all(
        isinstance(entry, dict) and isinstance(entry.get("platform"), dict) and isinstance(entry.get("digest"), str)
        and all(value is None or (isinstance(value, str) and value.isascii())
                for value in (entry["platform"].get(field) for field in ("os", "architecture", "variant")))
        for entry in entries
    ):
        raise CheckError("the image index has an unexpected shape")
    if len(entries) > MAX_INDEX_ENTRIES:
        raise CheckError(f"the image index lists {len(entries)} entries, more than the {MAX_INDEX_ENTRIES} the check reads")
    found: dict[str, str] = {}
    for entry in entries:
        platform, digest = entry["platform"], entry["digest"]
        system, architecture, variant = platform.get("os"), platform.get("architecture"), platform.get("variant")
        if (system, architecture) == ("unknown", "unknown"):
            continue
        could_be_release = not system or not architecture or (
            system.lower() == "linux" and architecture.lower() in RELEASE_ADJACENT
        )
        if could_be_release and not (system == "linux" and variant in RELEASE_VARIANTS.get(architecture, ())):
            raise CheckError(
                f"the image index lists the platform {system!r}/{architecture!r}/{variant!r}, which BuildKit could build for"
                " a release platform; only linux/amd64 and linux/arm64 (no variant, or v8 on arm64) are read"
            )
        name = f"{system}/{architecture}"
        if name in found:
            raise CheckError(f"the image index lists {name} more than once, so the check cannot know which one BuildKit builds")
        found[name] = digest
    return found


def platform_configs(reference: str) -> dict[str, dict]:
    """Return each platform's raw image config, read from the registry and verified by digest."""
    headers = {"Authorization": f"Bearer {fetch_token()}"}
    manifest_headers = {**headers, "Accept": ", ".join(MANIFEST_TYPES)}
    document = fetch_object("manifests", reference.rpartition("@")[2], "the image index", manifest_headers)
    if document.get("mediaType") not in INDEX_TYPES or "manifests" not in document:
        raise CheckError(
            "the pinned digest is not an image index (it names a single image manifest, or lacks an index media type"
            " or a manifests list); the check needs every release platform"
        )
    configs = {}
    for platform, digest in index_platforms(document).items():
        what = f"the manifest of {platform}"
        descriptor = fetch_object("manifests", digest, what, manifest_headers).get("config")
        if not isinstance(descriptor, dict) or not isinstance(descriptor.get("digest"), str):
            raise CheckError(f"{what} is not an image manifest")
        config = fetch_object("blobs", descriptor["digest"], f"the config of {what}", headers)
        if not has_expected_shape(config):
            raise CheckError(f"the image config has an unexpected shape for {platform}")
        configs[platform] = config
    return configs


def has_expected_shape(config: dict) -> bool:
    """Whether the config's `config`, where present, is an object whose `Env` is a list of strings and
    `OnBuild` null or a list."""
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


def has_on_build(config: dict) -> bool:
    return bool((config.get("config") or {}).get("OnBuild"))


def check_base_config(config: dict) -> list[str]:
    """Return the failures of a release platform's config keys, Env, PATH and ONBUILD triggers."""
    inner = config.get("config") or {}
    names = [entry.partition("=")[0] for entry in inner.get("Env") or []]
    failures = [
        f"the base config sets {key}, which is not one of the config keys the check allows"
        for key in inner
        if key not in ALLOWED_CONFIG_KEYS
    ]
    failures += [
        f"the base sets {name}, which is not one of the Env names the check allows"
        if name not in ALLOWED_ENV
        else f"the base sets {name} more than once"
        for name in dict.fromkeys(names)
        if name not in ALLOWED_ENV or names.count(name) > 1
    ]
    if has_on_build(config):
        failures.append("the base has ONBUILD triggers, which run in the app image's build")
    path, java_home = env_value(config, "PATH"), env_value(config, "JAVA_HOME")
    if path is None:
        failures.append("PATH is missing from the image config, and the app images run `java` from PATH")
    elif java_home is not None and (first := path.split(":")[0]) != f"{java_home}/bin":
        failures.append(f"the app images run `java` from PATH, whose first entry must be {java_home}/bin, not {first!r}")
    return failures


def extract_java_home(reference: str, platform: str, java_home: str, directory: Path) -> Path:
    """Copy the platform's JAVA_HOME and /deployments out of the image without emulation or a container.

    `reference` carries the pinned digest, so BuildKit builds the image whose config the registry read. The
    build runs the base's ONBUILD triggers, so the caller never calls this for a base that has them. A
    directory copy keeps the links inside it as links; a copy of a single path, wildcard or not, follows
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
    root, a `jssecacerts`, a JVM file or directory that is missing, a link, the wrong kind or not executable
    by other users, or any /deployments. Only `bin` and `bin/java` need the others-execute bit. The caller
    skips a base with ONBUILD triggers."""
    java_home = env_value(config, "JAVA_HOME")
    if java_home is None:
        raise CheckError("JAVA_HOME missing from the image config")
    if JAVA_HOME_PATH.fullmatch(java_home) is None or any(part in ("", ".", "..") for part in java_home.split("/")[1:]):
        raise CheckError(f"JAVA_HOME is not a plain absolute path: {java_home!r}")
    with tempfile.TemporaryDirectory() as directory:
        output = extract_java_home(reference, platform, java_home, Path(directory))
        jre = output / "jre"
        for relative in ("lib", "lib/security", "bin", "lib/server"):
            require_entry(jre / relative, relative, directory=True)
        for relative in ("bin/java", "lib/server/libjvm.so"):
            require_entry(jre / relative, relative, directory=False)
        # The app runs as uid 185, and a PATH lookup skips a `java` it cannot execute.
        for relative in ("bin", "bin/java"):
            if not stat.S_IMODE((jre / relative).stat().st_mode) & 0o001:
                raise CheckError(f"{relative} is not executable by other users, so the app's user 185 would run another java on PATH")
        security = jre / "lib/security"
        # A directory copy keeps links as links, so lexists also sees a dangling jssecacerts.
        if os.path.lexists(security / "jssecacerts"):
            raise CheckError("lib/security/jssecacerts exists, and JSSE prefers it to cacerts")
        require_entry(security / "cacerts", "lib/security/cacerts", directory=False)
        if os.path.lexists(output / "deployments"):
            raise CheckError("the base has /deployments, the app's working directory, where Quarkus reads .env and config/")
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
        if has_on_build(configs[platform]):
            failures.append(f"{relative}: {platform}: trust store not checked: the extraction build would run the base's ONBUILD triggers")
            continue
        try:
            count = check_trust_store(reference, platform, configs[platform])
        except (CheckError, OSError) as error:
            failures.append(f"{relative}: {platform}: {error}")
        else:
            clean = (
                "no other trust store, JVM file or /deployments finding"
                if config_failures
                else "no other trust store, JVM file, config key, Env, PATH, ONBUILD or /deployments finding"
            )
            successes.append(
                f"{relative}: {platform}: cacerts holds {count} certificates, none of the {len(FORBIDDEN_ROOTS)} forbidden roots; {clean}"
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
