#!/usr/bin/env python3
"""Check the Temurin base image each Dockerfile pins.

For every Dockerfile: the pinned digest's JAVA_VERSION matches the tag's
version, and the base's cacerts holds none of the roots the compromised eMudhra
intermediates chain to. JSSE reads `javax.net.ssl.trustStore`, else `jssecacerts`, else `cacerts`, so the
base must also have no `lib/security/jssecacerts` and no JVM options variable in its image config.
Each Dockerfile must also read the same to BuildKit and to this script: tab, LF and printable ASCII
after an optional byte order mark, no `#!` line or parser directive first, and one FROM that is the
first instruction.
One shape still reads differently: after the pinned FROM, a FROM whose keyword a line continuation
splits (`FR`, a backslash, then `OM <image>` on the next line) is a second FROM to BuildKit and none
to this script. Only devkit's `lint-pins` refuses it.
Needs Docker with buildx, keytool and network access.
"""

import json
import os
import re
import subprocess
import sys
import tempfile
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
# Keep in step with OPTIONS_VARIABLE in JvmArgsParityTest; the script tests compare the two.
OPTIONS_VARIABLES = ("JDK_JAVA_OPTIONS", "JAVA_TOOL_OPTIONS", "_JAVA_OPTIONS")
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


def platform_configs(reference: str) -> dict[str, dict]:
    output = run(
        ["docker", "buildx", "imagetools", "inspect", reference, "--format", "{{json .Image}}"]
    )
    try:
        image = json.loads(output)
    except (ValueError, RecursionError) as error:  # bad JSON, an integer past the digit limit, or nesting past the recursion limit
        raise CheckError(f"image inspect output is not JSON: {error}") from error
    if not isinstance(image, dict):
        raise CheckError("image inspect output is not a JSON object")
    configs = (
        {f"{image.get('os', '?')}/{image.get('architecture', '?')}": image}
        if "config" in image or "architecture" in image
        else image
    )
    for platform, config in configs.items():
        if not has_expected_shape(config):
            raise CheckError(f"image inspect output has an unexpected shape for {platform}")
    return configs


def has_expected_shape(config: object) -> bool:
    """Whether the platform value is an object whose `config` and its `Env`, where present, are an
    object and a list of strings."""
    if not isinstance(config, dict):
        return False
    inner = config.get("config")
    if inner is None:
        return True
    if not isinstance(inner, dict):
        return False
    environment = inner.get("Env")
    return environment is None or (
        isinstance(environment, list) and all(isinstance(entry, str) for entry in environment)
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


def extract_security_directory(reference: str, platform: str, java_home: str, directory: Path) -> Path:
    """Copy the platform's lib/security directory out of the image without emulation or a container."""
    context = directory / "context"
    context.mkdir()
    dockerfile = (
        f"FROM {reference} AS base\n"
        "FROM scratch\n"
        f"COPY --from=base {java_home}/lib/security/ /security/\n"
    )
    output = directory / "out"
    run(
        ["docker", "buildx", "build", "--platform", platform, "--output", f"type=local,dest={output}", "-f", "-", str(context)],
        stdin=dockerfile,
    )
    return output / "security"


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


def check_cacerts(reference: str, platform: str, config: dict) -> int:
    """Return the number of certificates, or raise CheckError naming the roots found."""
    java_home = env_value(config, "JAVA_HOME")
    if java_home is None:
        raise CheckError("JAVA_HOME missing from the image config")
    if JAVA_HOME_PATH.fullmatch(java_home) is None:
        raise CheckError(f"JAVA_HOME is not a plain absolute path: {java_home!r}")
    with tempfile.TemporaryDirectory() as directory:
        security = extract_security_directory(reference, platform, java_home, Path(directory))
        # A directory copy keeps links as links, so lexists also sees a dangling jssecacerts.
        if os.path.lexists(security / "jssecacerts"):
            raise CheckError("lib/security/jssecacerts exists, and JSSE reads it instead of cacerts")
        cacerts = security / "cacerts"
        if cacerts.is_symlink() or not cacerts.is_file():
            raise CheckError("the check reads only a regular lib/security/cacerts file")
        subjects = owners(cacerts)
    names = {name for subject in subjects for name in common_names(subject)}
    found = sorted(set(FORBIDDEN_ROOTS) & names)
    if found:
        raise CheckError(f"cacerts holds {', '.join(found)}")
    return len(subjects)


def check_options_variables(configs: dict[str, dict]) -> list[str]:
    """Return a failure for each JVM options variable a release platform's config sets, even empty."""
    return [
        f"{platform}: the base sets {name}, which can point the JVM at another trust store"
        for platform in RELEASE_PLATFORMS
        if platform in configs
        for name in OPTIONS_VARIABLES
        if env_value(configs[platform], name) is not None
    ]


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
    failures = [f"{relative}: {failure}" for failure in (*version_failures, *check_options_variables(configs))]
    for platform in RELEASE_PLATFORMS:
        if platform not in configs:
            continue
        try:
            count = check_cacerts(reference, platform, configs[platform])
        except CheckError as error:
            failures.append(f"{relative}: {platform}: {error}")
        else:
            successes.append(
                f"{relative}: {platform}: cacerts holds {count} certificates, "
                f"none of the {len(FORBIDDEN_ROOTS)} forbidden roots; no jssecacerts"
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
