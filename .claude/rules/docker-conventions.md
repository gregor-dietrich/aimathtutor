---
description: "Use when modifying the Dockerfiles, the base-image check, the Compose files or Dependabot's entry for the Dockerfiles. Covers keeping the two images in step, the base image's trusted roots, Dependabot's Temurin changes and compose defaults. Builds, releases and the key volume are in AGENTS.md, Docker."
paths:
  - "src/main/docker/**"
  - "docker-compose.yml"
  - "deploy/compose.yml"
  - "docs/QUICKSTART.md"
  - ".github/dependabot.yml"
  - ".github/workflows/base-images.yml"
  - "scripts/check_base_images.py"
---

# Docker Conventions

- **Two images, one layout:** `Dockerfile.alpine` and `Dockerfile.ubuntu`
  differ only where the distribution does: the base image, the package and
  user-creation commands, and the healthcheck tool (`wget` on Alpine, `curl`
  on Ubuntu). A change to one goes into the other:
  the Temurin 25 JRE base, pinned by digest in a single `FROM`, the first
  instruction, at the same `<version>_<build>` in both (`TemurinBasePinTest`;
  the files hold only tab, LF and printable ASCII after an optional BOM and
  start with no `#!` line or parser directive, because BuildKit trims other
  whitespace before an instruction and a directive (`syntax`, `escape`)
  changes how the file is read, so either would let another base hide from
  that test and `make check-base-images`), the fast-jar copy to
  `/deployments`, user `185`, port `9001`, the `/q/health/ready`
  healthcheck, and the runtime JVM arguments in the exec-form Java
  entrypoint, each with its measured reason in `AGENTS.md` ("Runtime JVM
  arguments") and checked by `JvmArgsParityTest`; add or drop one only after
  measuring the image, and pass no `-D` settings there. Java stays PID 1; add
  operator options via `JDK_JAVA_OPTIONS`, without baking its value into the
  image.
- **Trusted roots come from the Temurin base:** the images reject the
  compromised eMudhra intermediates only because the base's `cacerts` lacks
  `emSign ECC Root CA - G3`, `emSign ECC Root CA - C3`, `emSign Root CA - C1`
  and `AAA Certificate Services`; its `blocked.certs` lists none of them. A
  Temurin bump keeps all four out: `make check-base-images` fails on any of
  them, and the `Base images` workflow runs it. Another check, by hand: the
  eMudhra test hosts at `emudhra.we-have-a-problem.com` still fail certificate
  path validation from the image while a control host such as `api.openai.com`
  succeeds. These gates vouch for the `FROM` base only (an accepted risk): a
  later instruction that replaces the JRE or its trust store (`COPY --from=`
  another image, `ADD <url>`, a `cacerts` from the build context) and a
  `BUILDKIT_SYNTAX` build argument in the build scripts or Compose, which swaps
  the frontend without touching the Dockerfile, pass every gate. Review catches
  them; reopen it if a build ever takes arguments or instructions it does not
  show in the diff.
- **Dependabot proposes Temurin changes:** its `/src/main/docker` entry
  matches the dependency by name (`eclipse-temurin`; a pattern never sees the
  tag) and ignores Java 26 and later.
  - A change arrives in the weekly `infrastructure` group PR, beside other
    ecosystems' updates: a version bump, or a new digest under the same tag,
    because Temurin pushes its version tags again.
  - Dependabot resolves each Dockerfile's tag on its own. While only one
    distribution has the new version, `TemurinBasePinTest` fails that PR;
    wait for the other tag, or set it by hand.
  - The `Base images` workflow runs on pull requests into `main` that change
    `src/main/docker/**`, the script or the workflow. It also fails when an
    image's `JAVA_VERSION` is not its tag's version (a tag changed over an old
    digest). A change to either `FROM` line needs a passing run: `main` has no
    required checks, and a run that never started shows as nothing. Where
    none ran, run `make check-base-images`.
  - The Alpine tag carries no release number (`-jre-alpine`, not
    `-jre-alpine-3.24`). Dependabot reads a trailing release number as a build
    number and then proposes a floating major tag (`25-jre-alpine-3.23` from
    `25.0.5.1_2-jre-alpine-3.24`), so `TemurinBasePinTest` allows only letters
    after `-jre-`. A new Alpine release therefore shows only in the digest.
- **Compose defaults are placeholders:** every credential or
  deployment-specific value comes from `${VAR:-default}`, or from
  `${VAR:?message}` where no placeholder should work, and a default is never a
  real secret (`changeit`, `not-configured`). The same holds for the
  production `deploy/compose.yml`, downloaded as `docker-compose.yml` by
  `docs/QUICKSTART.md`. Root Compose builds from the checkout; production
  Compose runs the published image. Keep PostgreSQL tag/digest parity with
  Dev Services as checked by `PostgresImagePinTest`.
- **The encryption key** stays on the `aimathtutor_keys` volume at the
  `app.security.encryption-key-file` path; see `AGENTS.md`, "Docker".
