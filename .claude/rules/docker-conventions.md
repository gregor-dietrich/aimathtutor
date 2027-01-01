---
description: "Use when modifying the Dockerfiles, the base-image check, the scripts that build the images, the Compose files or Dependabot's entry for the Dockerfiles. Covers keeping the two images in step, the base image's trusted roots and what their gates do not see, Dependabot's Temurin changes and compose defaults. Builds, releases and the key volume are in AGENTS.md, Docker."
paths:
  - "src/main/docker/**"
  - "docker-compose.yml"
  - "deploy/compose.yml"
  - "docs/QUICKSTART.md"
  - ".github/dependabot.yml"
  - ".github/workflows/base-images.yml"
  - "scripts/check_base_images.py"
  - "scripts/build.sh"
  - "scripts/release.sh"
  - "scripts/lib/images.sh"
---

# Docker Conventions

- **Two images, one layout:** `Dockerfile.alpine` and `Dockerfile.ubuntu`
  differ only where the distribution does: the base image, the package and
  user-creation commands, and the healthcheck tool (`wget` on Alpine, `curl`
  on Ubuntu). A change to one goes into the other:
  the Temurin 25 JRE base, pinned by digest in a single `FROM`, the first
  instruction, at the same `<version>_<build>` in both
  (`TemurinBasePinTest`), the fast-jar copy to
  `/deployments`, user `185`, port `9001`, the `/q/health/ready`
  healthcheck, and the runtime JVM arguments in the exec-form Java
  entrypoint, each with its measured reason in `AGENTS.md` ("Runtime JVM
  arguments") and checked by `JvmArgsParityTest`; add or drop one only after
  measuring the image, and pass no `-D` settings there. Java stays PID 1; add
  operator options via `JDK_JAVA_OPTIONS`, without baking its value into the
  image.
  - `TemurinBasePinTest` and `make check-base-images` refuse a file that
    holds anything but tab, LF and printable ASCII after an optional BOM, or
    that starts with a `#!` line or parser directive: each would let another
    base hide from them. BuildKit trims other whitespace before an
    instruction, a directive (`syntax`, `escape`) changes how the file is
    read, and BuildKit still reads directives after a `#!` first line: `#!x`
    followed by `# syntax=docker/dockerfile:1` swaps the frontend.
  - One shape gets past both: after the pinned `FROM`, a second one whose
    keyword a line continuation splits (`FR\`, then `OM <image>` on the next
    line). BuildKit builds from it, and only devkit's `lint-pins` refuses it
    (a FROM with "a continued line"), so check that refusal when reviewing a
    devkit bump.
- **Trusted roots come from the Temurin base:** the images reject the
  compromised eMudhra intermediates only because the base's `cacerts` lacks
  `emSign ECC Root CA - G3`, `emSign ECC Root CA - C3`, `emSign Root CA - C1`
  and `AAA Certificate Services`; its `blocked.certs` lists none of them. A
  Temurin bump keeps all four out: `make check-base-images` fails on any of
  them, and the `Base images` workflow and `make release` (before its tests)
  run it. It also fails on a base that could point the JVM at another trust
  store or change the build through its image config (Env, `PATH`, `ONBUILD`,
  other config keys), its JRE's layout (links, `jssecacerts`) or
  `/deployments`; the script's docstring lists what it reads. It reads the
  registry documents itself, anonymously and outside Docker's proxy and login,
  because `imagetools` drops `ONBUILD` and
  cannot fetch a config. It assumes an image (index, OS and JRE) as the Temurin
  project publishes it: a crafted one is beyond what it reads. Another check,
  by hand: the eMudhra test hosts at `emudhra.we-have-a-problem.com` still fail
  certificate path validation from the image while a control host such as
  `api.openai.com` succeeds. These gates vouch for the `FROM` base only, an
  accepted risk to re-evaluate if a build ever takes arguments or instructions
  that no tracked file records. In Compose, devkit's `lint-pins` refuses
  `dockerfile_inline:`, `BUILDKIT_SYNTAX`, `additional_contexts` and a list-form
  build argument whose name holds a variable; check those refusals too when
  reviewing a devkit bump. The script tests read the tracked root Compose files
  line by line: every `build` key they can read must be a `build:` with
  `context: .`, a `dockerfile:` from the check's `DOCKERFILES` and at most a
  `target:` and an `args:` block besides (each checked Dockerfile has one
  digest-pinned `FROM`, which neither can move), and they refuse
  `include:`, `extends:`, escapes, explicit `?` keys, alias keys and a tracked
  `.env` (its `COMPOSE_FILE` would load other files). They tie the
  `"src/main/docker/…"` literals in the Java tests to `DOCKERFILES`. A key only
  a YAML parser would find, such as one in a multi-line quoted scalar, gets
  past them, and so does anything outside the tracked files (command-line
  flags, the environment, an untracked `.env`).
  Among what passes every gate, so that only review catches it:
  - A later instruction that changes which JRE runs or which trust store it
    reads, for example `COPY --from=` another image, `ADD <url>`, a `cacerts`
    from the build context, a `RUN` that installs a JRE or rewrites
    `cacerts`, or an `ENV` that moves `PATH`.
  - A JVM options variable or a `-D` that `JvmArgsParityTest` does not see.
    It reads one exec-form `ENTRYPOINT`, and a variable's name only where one
    line spells it whole: a name split by a line continuation or built from
    an `ARG`, and a later `ENTRYPOINT` in shell form, pass it.
  - In the build scripts, an argument that changes what is built without
    touching the Dockerfile, for example a `BUILDKIT_SYNTAX` build argument,
    which swaps the frontend,
    `--build-context "<pinned ref>=docker-image://<other>"`, which replaces
    the pinned `FROM` base, or `-f` naming another Dockerfile.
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
    `src/main/docker/**`, `scripts/check_base_images.py`,
    `.github/download_jdk.sh` or the workflow. It also fails when an image's
    `JAVA_VERSION` is not its tag's version (a tag changed over an old
    digest). A change to either `FROM` line needs a passing run: `main` has no
    required checks, and a run that never started shows as nothing. Where
    none ran, run `make check-base-images`.
  - The check allowlists what the pins carry: a new Env name or image-config
    key in a Temurin release fails it until `ALLOWED_ENV` or
    `ALLOWED_CONFIG_KEYS` in the script lists it. Before adding one, check that
    it cannot move the trust store or the JRE that runs. A new architecture
    needs no change unless BuildKit could build it for linux/amd64 or
    linux/arm64, but it is still version-checked, it may appear once per
    `os/architecture` only, and it counts toward the index's 16-entry cap.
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
- **The production app port is published on IPv4 only**
  (`"0.0.0.0:80:9001/tcp"` in `deploy/compose.yml`, `-p 0.0.0.0:80:9001` in
  the Quickstart's `docker run`; the development root `docker-compose.yml`
  keeps `"80:9001"`). Their networks have no IPv6 by default, and through a
  mapping without a host address Docker's userland proxy hands IPv6
  connections to the container from the network's gateway (measured on Engine
  29.10 for connections from the host over `::1` and link-local, #268 and its
  PR; remote clients take the same proxy, documented): all IPv6 clients would
  share one sign-in client bucket, and a gateway listed in
  `app.security.trusted-proxy-ips` for a same-host proxy would let them name
  any client in `X-Forwarded-For`. An explicit `0.0.0.0:` also overrides a
  host's default address for published ports, such as loopback (measured for a
  network's `host_binding_ipv4`); the Quickstart and the 5.0.0 Upgrade Notes
  say what to do there. IPv6 on the Compose network was rejected: without a
  fixed IPv6 subnet or an IPv6 default address pool `up` fails before Engine
  27, and it fails wherever ip6tables does not work (documented); a glibc
  client container on that network (measured with `python:3.14-slim`, not a
  proxy) connects to the app over IPv6, so a glibc-based proxy container listed
  by its IPv4 address would stop matching;
  that a remote IPv6 client keeps its own address there was not measured; and
  it would not cover `docker run`. IPv6 clients go through a reverse proxy on
  the host. Reopen it (IPv6 on the network) if direct IPv6 access is asked for
  and a remote IPv6 client is shown to reach the app with its own address.
  - **Hosts that publish on loopback by default (accepted risk):** a host
    whose Docker publishes ports on `127.0.0.1` by default, and that upgrades
    without the Upgrade Notes' check, serves plain HTTP on every IPv4 address,
    past its reverse proxy. The app cannot see how its port was published, and
    no mapping is known that publishes on IPv4 only while keeping the host's
    default address. Reopen it (for example, take the host address from
    `.env`) if such an exposure is reported.
  - **A recreated proxy container (accepted risk):** a proxy container listed
    in `app.security.trusted-proxy-ips` by the address Docker gave it can get
    another one when it is recreated. The new address is not listed, so its
    clients share one sign-in client bucket and `ForwarderWarnings` logs the
    proxy at sign-in; only a container that later gets the old address could
    name clients in `X-Forwarded-For`, and no other service of the stack sends
    HTTP to the app. Pinning the address (`ipv4_address`) would need a fixed
    subnet in the shipped file, since Docker picks the network's subnet when
    it creates the network. Reopen it if the stack gains a service that sends
    HTTP to the app, or a recreated proxy's old address is reported still
    trusted.
- **Setups where every client arrives from the gateway:** on Docker Desktop,
  on an Engine with `"iptables": false`, and on rootless Docker with
  RootlessKit's `builtin` port driver while the userland proxy is on, a
  container behind a published port sees its network's gateway as the peer of
  every client, IPv4 included (measured behind `0.0.0.0:`, `127.0.0.1:` and no
  host address, on Docker Desktop 4.101.0 on Windows and on Engine 29.10.1
  nested in privileged containers; #427 and its PR). All clients then share
  one sign-in client bucket, and a proxy container that publishes its ports
  sees only the gateway too (inferred from the same mechanism, not probed with
  a proxy), so the Quickstart tells these setups to run the reverse proxy on
  the host itself.
  - Through a `127.0.0.1:` mapping the host arrives as the gateway on all
    three, so the same-host proxy advice holds there. The nested engines
    refused a client container on that mapping.
  - **Local callers of a loopback mapping on Docker Desktop (accepted risk):**
    there a WSL distribution (over `127.0.0.1`) and containers on any network
    (over `host.docker.internal`) connect through a `127.0.0.1:` mapping too
    and arrive as the gateway (measured). While the gateway is listed in
    `app.security.trusted-proxy-ips`, they can name any client in
    `X-Forwarded-For`, as processes on the host can on any setup: their
    sign-ins could escape their own lockout or lock out the address they name.
    No mapping is known that admits only the host's own processes there, and
    leaving the gateway unlisted puts every client in one sign-in client
    bucket; the Quickstart says who reaches the mapping. Reopen it (let the
    app tell its proxy from other local callers, for example by a secret the
    proxy sends) if such spoofing is reported, or the app gets another reason
    to authenticate its proxy.
  - Rootless Docker keeps the clients' addresses with `--userland-proxy=false`
    (from RootlessKit 3.0, by the guide table in `dockerd-rootless.sh`) or with
    the `slirp4netns` port driver, through which the host arrives as
    `10.0.2.2`, not the gateway (both measured with RootlessKit 3.3.0). The
    Quickstart names only the default: `dockerd-rootless.sh` 29.10.1 sets
    `builtin` unless the network driver is `pasta` (read in the script, not
    run).
  - For a setup this list does not name, the Quickstart gives a check: the
    HTTP access log (`QUARKUS_HTTP_ACCESS_LOG_ENABLED=true` through `.env`)
    prints each request's peer, whatever `X-Forwarded-For` says (measured on
    `deploy/compose.yml` with a production build, on Docker Desktop: the
    gateway for clients through the published port, its own address for each
    container on the stack's network).
  - Not measured: Docker Desktop on macOS and on Linux; `"iptables": false`
    and rootless Docker on a host installed that way; rootless Docker as
    `dockerd-rootless.sh` starts it (the measured image starts RootlessKit
    itself, without `--detach-netns`) or with a network driver other than
    `slirp4netns`; a proxy in a WSL distribution.
  - Reopen it if one of these setups is shown to hand a container its
    clients' addresses through a published port.
- **The encryption key** stays on the `aimathtutor_keys` volume at the
  `app.security.encryption-key-file` path; see `AGENTS.md`, "Docker".
