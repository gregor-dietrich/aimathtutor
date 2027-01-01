---
applyTo: "**"
---

# AIMathTutor Project

## Important Note

You should challenge the user's request if it would result in implementing
anti-patterns, security or performance issues, potential bugs, or if there are
better alternatives, best practices, design choices, etc., that you recommend
instead. You must follow the user's instructions if they disagree with you,
however.

## Agent Tooling

- **Claude Code uses the agent-kit plugin**, installed once per machine at user
  scope, as the plugin's README describes. It is deliberately not declared in a
  tracked `.claude/settings.json`: a project declaration makes Claude Code keep
  a separate project-scope install for every checkout and worktree that opens a
  session, and those lag behind the user-scope one. It carries the
  generic agent method (delegation to pinned agents, review triage, debugging,
  design exploration, planning and multi-agent review skills) and guard hooks;
  for Claude Code that method is not repeated here.
- **Agents are agent-kit's** (`agent-kit:backend-developer`,
  `agent-kit:frontend-developer`, `agent-kit:code-reviewer`,
  `agent-kit:software-architect`, `agent-kit:scout`); the project defines none.
  Each reads this file and the scoped rules before acting.
- **Scoped rules** live in `.claude/rules/`: `ai-providers.md`, `vaadin-ui.md`,
  `test-conventions.md` and `docker-conventions.md`. Claude Code loads each for
  the paths its frontmatter names; other agents read the one for the area they
  touch.
- **The marketplace is on a private forge.** No build, test or CI step depends
  on the plugin.

## Build & Development

- **Primary interface:** `make` commands. Run `make help` for all targets.
- **Java 25 required.** `make check` enforces JDK 25 + python3 ≥3.11, and checks
  the devkit parent POM; the parent's enforcer checks the JDK that Maven runs
  on. `make lint` also needs node ≥22.22.2 with npm (lint-md), curl, tar and
  sha256sum/shasum (the gitleaks download), and git 2.36 or later (lint-secrets,
  which the git hooks also run). `devkitw` needs `ssh-keygen` (OpenSSH 8.1 or
  later) whenever it fetches a devkit release it has not cached; in a container,
  the running UID needs a passwd entry for it. CI uses the one Temurin 25 build
  that `.github/download_jdk.sh` pins, so that it does not depend on Adoptium's
  API. Nothing proposes a newer one: change the script when the Dockerfiles'
  Temurin base moves.
- **Maven:** every target that runs Maven, the project's own included, runs
  devkit's pinned Maven, downloaded and checksum-verified on first use into
  devkit's tools cache (`${XDG_CACHE_HOME:-~/.cache}/devkit/tools`; needs curl,
  tar, sha256sum/shasum); it never uses `mvn` on `PATH` or `./mvnw`. That Maven
  reads its own `conf/`, so a system Maven's global `settings.xml` does not
  apply under make; use `~/.m2/settings.xml`, or `-gs <file>` in
  `.mvn/maven.config`. `./mvnw` stays for IDE or bare use.
- **Dev mode:** `make dev` → `quarkus:dev` on port `9001`. Dev UI:
  `http://localhost:9001/q/dev/`. A production build leaves precompressed
  `.br`/`.gz` copies of the static CSS and JS in
  `target/classes/META-INF/resources/`, and dev mode serves those stale copies
  to browsers that accept them instead of the edited files; run `make clean`
  before checking CSS or JS changes in dev mode after a production build.
- **Tests:** `make test` → `make test-scripts` (python unittest of
  `scripts/tests`), then `mvn -q verify` with Quarkus console/file logging off.
  Runs unit tests (skips integration tests). Uses `@QuarkusTest` and Mockito;
  every `@QuarkusTest` gets the Dev Services database, so it needs Docker.
  After the tests it runs the frontend pin check and the checks of the compiled
  classes that `make lint` runs, so CI and the git hooks run them too.
- **Coverage:** `make coverage` (devkit) writes `.coverage.md`. Runs **all
  tests** (unit + integration tests via `-DskipITs=false`) with JaCoCo and
  generates a combined report. The JaCoCo `report` goal is bound to
  `post-integration-test` so the report includes `*IT` coverage — surefire and
  failsafe both append to the same `target/jacoco.exec`, and a report generated
  earlier (at `test`) would silently omit every integration test.
- **Install (skip tests):** `make install` → `make check`, the
  `frontend-manifest` check, `mvn -q clean install -DskipTests`, then the
  frontend pin check. It builds from the committed `package.json`,
  `pnpm-lock.yaml` and `pnpm-workspace.yaml` and fails if any is missing; it
  never regenerates them.
- **Format:** `make format` — runs `format-md` (markdownlint fixes), then
  `spotless:apply` to auto-format code.
- **Lint:** `make lint` — runs `lint-repo` first (`lint-devkitw`, `lint-pins`,
  `lint-decisions`, `lint-secrets`, `lint-md`), then compilation (Error Prone &
  NullAway), spotless:check, checkstyle (shared and project rules), spotbugs,
  PMD, CPD, the frontend pin check (minimums in `devkit.toml`
  `[frontend.min-pins]`) and the checks of the compiled classes: tool-named
  annotations, unused methods, and main classes NullAway does not check.
- **Unused methods:** `make lint` and `make test` fail on a non-private method
  no production code reaches; a call from a test does not count. Delete it, with
  the tests that only call it. The few kept for tests are
  `[[java.unused-methods.accepted]]` entries in `devkit.toml`; a new entry is an
  exclusion, so it needs the maintainer's approval. What only an accepted method
  calls needs no entry, and an unneeded entry fails the check.
- **Audit:** `make audit` checks the Maven dependencies against the OSV
  database, then runs the OWASP dependency-check (`NVD_API_KEY` from the
  environment or gitignored `.env.build`, not `.env`, which Compose hands to the
  app container). An advisory is accepted with a
  `[[java.audit.accepted]]` entry in `devkit.toml`, one that only
  dependency-check reports in `dependency-check-suppression.xml`. It needs
  `github.com` and `osv-vulnerabilities.storage.googleapis.com`, and pnpm 10.5
  or later on `PATH`: dependency-check runs `pnpm audit`, and older releases
  refuse a `pnpm-workspace.yaml` without a `packages` key, which this one lacks.
  CI pins a pnpm 11 release, which need not follow the one Vaadin runs.
  - **Transitive frontend packages (accepted risk):** under pnpm,
    dependency-check matches only the packages `package.json` declares against
    the NVD, where under npm it matched every package `package-lock.json`
    locked. The packages they pull in are checked only by `pnpm audit`,
    against the npm registry's advisories, the source npm's audit used. devkit
    accepts it too (`.devkit/docs/contract.md`). Reopen it if a vulnerability in
    a transitive frontend package is found that `pnpm audit` missed, or once
    devkit's audit matches `pnpm-lock.yaml`'s packages.
- **Production build:** Must pass `-Pproduction` for Vaadin `prepare-frontend` +
  `build-frontend`. CI: `make install` with `MAVEN_ARGS=-Pproduction`.
  The pinned Maven's launcher reads `MAVEN_ARGS`, so this works through
  any devkit target (`./mvnw` ignores it).
- **Runtime JVM arguments:** both Dockerfiles' exec-form entrypoints run
  `java -jar /deployments/quarkus-run.jar` with no JVM arguments: none was
  measured to be needed by the production jar (#250). That measurement left out
  arm64, outbound TLS to the AI providers, HTTP compression (off) and writes of
  encrypted email addresses; an accepted risk, since operators can restore an
  argument without a rebuild. An argument with no measured consumer stays out
  of the images; each `--add-opens` opens a JDK package to the whole class
  path, and `-XX:+EnableDynamicAgentLoading` would silence the JDK's warning
  when an agent is loaded into the running JVM. The entrypoints set no `-D`
  property: settings come from the environment, so an operator's value (for
  example `QUARKUS_HTTP_HOST`) is never overridden. Operators add JVM options,
  or restore a dropped argument, with `JDK_JAVA_OPTIONS`; do not bake a value
  for that variable into the images.
- **Dev JVM arguments:** devkit's Quarkus parent
  (`.devkit/java/quarkus/pom.xml`, `quarkus-maven-plugin` `<jvmArgs>`, the
  `make dev` JVM) and `.mvn/jvm.config` (Maven's own JVM, which also runs the
  Quarkus build) carry their own arguments, kept unmeasured because they are
  dev-only: the `java.base` opens and the native-access, Unsafe-access and
  agent-loading flags each file lists; the
  `jdk.compiler/com.sun.tools.javac.*` exports and opens for Error Prone
  (including during live reload) and `-Xshare:off` in both. The parent ends its
  list with `${jvm.args}`; the Netty properties are
  this project's `<jvm.args>` in `pom.xml`, so they are in the `make dev` JVM
  only. The `jdk.compiler` arguments never go into the images. Plain JUnit
  `JvmArgsParityTest` substitutes `<jvm.args>` into the parent's list and
  checks that both exec-form entrypoints are identical and set no `-D`
  property, that no Dockerfile line outside a comment names a JVM options
  variable (the Docker rule says what gets past these two checks), that both
  dev files contain every runtime argument, and that the `jdk.compiler` set
  is the same in both dev files and absent from the images.
- **Node.js is pinned:** `vaadin.node.version`, set in devkit's Vaadin parent
  (Vaadin's default for the release it pins), is used by every frontend build
  path (production and regen builds, the Quarkus build step, dev mode). Vaadin
  downloads it to `~/.vaadin`, ignores any `node` on `PATH`, and runs the pnpm
  version its release pins through that Node.js's `npx`, so every machine
  resolves with the same pnpm. It moves with the devkit pin and is never
  bumped here by hand; CI reads it from `.devkit/java/vaadin/pom.xml`.
- **Frontend installs use pnpm's frozen lockfile** (`vaadin.ci.build`, default
  `true` in devkit's Vaadin parent): builds install exactly what
  `pnpm-lock.yaml` records and fail when `package.json` or
  `pnpm-workspace.yaml` disagrees with it, e.g. after changing an
  `@NpmPackage`. Fix that with `make regen-frontend` (the only path that runs
  an unfrozen `pnpm install`, besides dev mode's runtime dev server, which
  Vaadin can't switch to a frozen install), then commit the regenerated
  manifest. `pnpm-lock.yaml` records no registry URL, so it does not depend on
  the registries a machine configures.
- **Vaadin's React integration is off** (`vaadin.react.enable`, `false` in
  `pom.xml`): the app has no React views, and the integration adds commercially
  licensed `@vaadin` packages, Highcharts and native binaries to every frontend
  install. Vaadin then navigates with `@vaadin/router`, and builds its own
  bundles instead of using its prebuilt ones, which contain React. `react`
  itself stays in the lockfile, as a peer dependency of Vaadin's build plugins.
  Never set the property on one command line: a build with the other value
  rewrites the manifest. Adding a React view, or a component built on
  `ReactAdapterComponent`, means switching it on and accepting those packages.
- **Minimum release age:** `pnpm-workspace.yaml` sets `minimumReleaseAge: 1440`
  (minutes) and excludes `@vaadin/*` (`minimumReleaseAgeExclude`): pnpm
  resolves no version published less than a day ago (devkit's 24-hour rule,
  applied here), except `@vaadin/*`, whose versions Vaadin's `overrides` in
  the same file and devkit's frontend pin check hold to the parent's Vaadin
  release.
  `make regen-frontend` writes both settings into a new file before the build,
  and Vaadin keeps them when it adds its `overrides`.
  - A regeneration starts from no locked versions: Vaadin's dev bundle carries
    only an npm lockfile, which pnpm does not read. Each regeneration therefore
    resolves every range afresh under the age limit, and can move a version the
    previous lockfile held.
  - Vaadin keeps a configured age instead of writing its own default, so the
    file holds one day whichever way a Vaadin release changes its default.
- **Versioning:** Maven property `${revision}` (default `1.0.0-SNAPSHOT`). Pass
  `-Drevision=X.Y.Z`.

### Shared tooling (devkit)

- **Pinned, not copied:** the shared Make targets, scripts,
  Checkstyle/PMD/formatter configs, the SpotBugs baseline and the parent POM
  (`de.vptr.devkit:devkit-vaadin-parent`, derived from `devkit-quarkus-parent`,
  which derives from `devkit-parent`; together they configure and activate every
  Maven gate plugin and pin their versions) come from devkit, pinned by
  `version` and `commit` in `devkit.toml`. The Quarkus and Vaadin parents own
  the Quarkus and Vaadin versions and BOMs, the Vaadin extension,
  `quarkus-junit` and `quarkus-jacoco`, the `quarkus-maven-plugin` with the
  shared dev JVM arguments, the `native` and `production` profiles (the latter
  runs Vaadin's frontend build), and Vaadin's opt-outs (`-Xlint:-serial`,
  `-Xlint:-this-escape`, a SpotBugs filter and a PMD ruleset). Dependabot
  therefore proposes no Quarkus or Vaadin versions. A Quarkus or Vaadin fix
  arrives with a devkit release. Ahead of one, a Quarkus fix comes only through
  the command-line override `.devkit/docs/contract.md` describes
  (`-Dquarkus.platform.version=…`, also through `MAVEN_ARGS`), which is
  unrecorded and unchecked. A Vaadin fix has no such route: `make lint` and
  `make install`, and with them `make release` and CI, fail on any
  `vaadin.version` but the parent's. `./devkitw`
  fetches the `devkit.toml` pin into a read-only per-user cache, after verifying
  the release tag's SSH signature and that the commit is on devkit's `main`, and
  links it as `.devkit`. Any `make` target creates the link; a bare `./mvnw` or
  an IDE import fails on a fresh clone because Maven cannot resolve the parent
  POM without the link. The pom therefore declares no repository besides
  Central: any other repository would be asked for the parent.
- **Never edit `.devkit` or `devkitw`.** A shared gate changes in devkit and is
  released there. To adopt a release, edit `version` and `commit` in
  `devkit.toml` together with the root pom's `<parent><version>` (the tag
  without the `v`), and copy the new `devkitw` when the release changed it
  (`lint-devkitw` fails until it is copied), then re-run `make hooks`. Follow
  the upgrade notes in `.devkit/README.md` for every release the bump crosses.
  A bump that moves Vaadin's minor version runs ADR-2's guard
  (`docs/decisions.md`). Dependabot cannot bump the pin; Renovate
  (`renovate.json`) proposes each bump as one pull request moving
  `devkit.toml` and the parent version; copying the new `devkitw`,
  `make hooks` and the upgrade notes stay by hand on that pull request.
- **Project values stay here:** `pom.xml` keeps overrides of the parent's
  properties (`jacoco.check.*`, `nullaway.annotated.packages`,
  `error-prone.extra.args`, `vaadin.react.enable`), `jvm.args`, the project's
  own plugin configuration (e.g. JaCoCo excludes) and any spelling the
  parent's license allowlist lacks (appended in an `add-third-party` execution
  with `combine.children="append"`). Beside it are
  `checkstyle-project.xml` (the project's own Checkstyle rules, run as
  checkstyle execution `project`), and the suppression/exclusion files
  (`checkstyle-suppressions.xml`, `spotbugs-exclude.xml`,
  `dependency-check-suppression.xml`).
- **Hooks:** run `make hooks` once per clone: pre-commit runs `make lint-repo`,
  pre-push runs `make lint-repo test`. `make gate` runs the push gate and
  records a passing clean HEAD, so the next push skips it.

## Architecture

- **Monolithic Quarkus 3.40 + Vaadin 25.** No REST boundary between views and
  services.
- **Base package:** `de.vptr.aimathtutor`. Views inject services via CDI
  (`@Inject`). REST clients are **only** for external AI APIs.
- **Packages:** `entity/` (Panache Active Record), `repository/`, `service/`
  (`@ApplicationScoped`; its `security/` holds the security services),
  `view/` (Vaadin), `dto/`, `event/`, `exception/`,
  `util/`, `component/`.
- **Graspable Math** workspace embedded via Vaadin + JavaScript API.
  - **Which equations can complete a problem:** a step on any equation on the
    canvas, copied and inserted ones included, is reported. Only a step on a
    loaded equation, or on a copy or case of one (the library splits `x=±3` into
    the cases `x=3` and `x=-3`), can complete the exercise or generated problem,
    and only such a step sets the session's final expression. The script tells
    the equations apart by ID and sends `canComplete` with each step. This is no
    protection against cheating: a student can retype a loaded equation (#495),
    and a crafted client can send any step.
  - **Dragging a number is one step:** the canvas's "scrub" tool changes the
    equation at every value the pointer passes. The script reports one step when
    the drag ends, or when another tool is chosen during it, so a target that is
    only passed does not complete a problem, and a drag back to the first value
    reports nothing. An equation that follows the dragged one (a copy, or one it
    was substituted into) changes with it and reports no step of its own.
  - **Trust in graspablemath.com (accepted risk):** `js/graspable-math-init.js`
    loads the version-pinned library from graspablemath.com with Subresource
    Integrity, but its two stylesheets (`shared/fonts/fonts.css`,
    `shared/css/canvas.css`) without: their URLs are unversioned, so a hash
    would break whenever they change.
  - The script points the library's `resource_path` and server at that
    origin, and the Content-Security-Policy admits scripts, styles, fonts,
    images and connections from it, so the workspace rests on that site. When
    the library fails to load, the script shows a message in place of the
    canvas.
  - Reopen it if graspablemath.com serves the stylesheets under versioned URLs
    (add integrity hashes), or once nothing else of the workspace loads from
    that origin: the library, its `resource_path` assets, its help pages and its
    server. Self-hosting the library alone leaves the rest there.
  - **Stalled connection (accepted risk):** when the connection to
    graspablemath.com stalls instead of failing, the page shows neither the
    canvas nor the message until the browser gives up. Reopen it (show the
    message after a timeout) if an endlessly empty canvas is reported.
  - **Canvas memory (accepted risk):** each visit to a math page keeps about
    1.75 MB in the browser until the page is reloaded (measured with gmath
    3.5.16): the library keeps listeners per canvas and offers no way to release
    one, `Canvas.prototype.remove` included. Reopen it if a slow or crashing tab
    is reported, or a library version can release a canvas.
- **Content-Security-Policy:** `application.properties` sets it for every
  response. `InlineScriptNonce`, called last in `AppVaadinServlet`'s
  `modifyIndexHtmlResponse`, gives each page a new nonce, in `script-src` and on
  its inline scripts. A page fails unless its response has exactly one policy,
  with a `script-src`.
  - Never add `'unsafe-inline'` or a CDN to `script-src`. `'unsafe-eval'` stays:
    Vaadin runs `executeJs` through it.
  - `'unsafe-eval'` also lets a library run text it passes to `eval`, nonce or
    not. The jQuery of the Graspable Math formula editor (`window.jQuery`) does
    that with scripts in HTML it inserts, so `graspable-math-init.js` switches
    it off. Check a new library, and each new version of that one, for this.
  - An inline script belongs in the page before it is sent (`@Inline`, an
    `IndexHtmlRequestListener`), where it gets the nonce. A script loaded later
    is a file of the application, the Graspable Math library excepted. Load it
    with `AppScripts.load`, which names the application's version in the URL,
    not with `Page.addJavaScript`: a browser may use its copy of a URL for an
    hour without asking.
  - Leave Vaadin's `contentSecurityPolicy` setting off: every other mode puts
    Vaadin's own nonce on the scripts, which this policy does not hold, and
    `strict` makes `executeJs` with a string throw.
  - `DevUiPolicy`, registered only in the dev profile, replaces the policy of
    `/q/dev-ui`, which is blank under the fixed one. A `quarkus.http.filter`
    header does not replace it: Quarkus sends both, and browsers enforce both.
  - In dev mode, the page Vaadin shows while it builds the frontend bundle
    cannot reload itself: reload it by hand.
  - Quarkus's error page in dev mode shows only its headline, since an inline
    script reveals the trace: read the trace in the terminal.
- **KaTeX** is served from `js/katex/<version>/`: unmodified upstream files and
  the fonts' licence. `js/katex-init.js` loads them and says how to upgrade.
  - **No advisory check (accepted risk):** `make audit` does not check these
    files. Chat text is rendered with `trust: false`. Reopen it (an npm
    dependency, which `pnpm audit` covers) if `trust` is switched on, or an
    advisory that applies without it is published.
- **Appearance:** each user's design and colour mode are `users.design` and
  `users.color_mode` (`Appearance.Design`/`ColorMode`, stored as enum names).
  - `AuthService` loads them into the session at login and clears them with the
    other sign-in attributes.
  - `ThemeService` renders the session's appearance into every bootstrap page
    through an `IndexHtmlRequestListener`, as `data-design`, `data-base` and
    `data-color-mode` on `<html>`. It also removes whichever base-theme link is
    not in use (`AppConfig` declares Lumo and Aura).
  - `js/appearance.js`, inlined into `<head>`, sets `data-color-scheme`
    (`light`/`dark`) and follows the OS for "Follow system".
  - Login, logout and saving in Settings reload the page; only the top-bar
    toggle switches the colour mode live.

## Coding Conventions

- **Indentation:** 4 spaces. No tabs.
- **No FQCNs.** Always use imports. Enforced by Checkstyle
  `RegexpSinglelineJava`.
- **Logging:** Use `org.jboss.logging.Logger` (not SLF4J). Use `*f` methods
  (`infof`, `debugf`) with `%s` placeholders, not `*v` MessageFormat methods.
  Both enforced by Checkstyle.
- **Log arguments that can hold outside text go through `LogUtil.safe()`**,
  which escapes line breaks and other control characters (TAB excepted).
  find-sec-bugs reads it as CR/LF encoding through `findsecbugs-taint.txt`
  (`CRLF_INJECTION_LOGS`), a static check of each call, so the wraps stay
  although the filter below finds nothing left to escape in them. Wrap a class
  name, number or enum value only where find-sec-bugs reports it. Browser text
  (an event type, expression or question) is cut inside the wrap, with
  `StoredTextUtil.cut(…, AppConstants.AI_INPUT_MAX_LENGTH)`: the argument is
  built and escaped even when its level is off.
  - `LogEscapingFilter` (`util/`), named by `quarkus.log.console.filter` and
    `quarkus.log.file.filter`, applies the same escaping to every record those
    handlers print: the formatted message, other libraries' records included,
    and the `toString()` of a logged `Throwable`, its causes and its suppressed
    exceptions. Each is replaced only when it needs escaping, the throwable by
    an escaped copy (also when one of its parts cannot be read); stack frames
    are not escaped.
  - A message's own line breaks print as `\n`, so log multi-line text as one
    record per line.
  - The filter never drops a record or throws a `RuntimeException`; its javadoc
    says what it prints for a part it cannot read.
  - The handlers share one record, so a handler after the console handler sees
    the escaped record (no parameters, the copy's class as the exception type)
    whether or not it names the filter. A syslog or socket handler added later
    still needs the filter named on it, for the records the console handler
    does not accept, and a JSON formatter reports the copy's class as the
    exception type.
- **Locales:** a call whose output the locale can change names one, never
  `Locale.getDefault()`, which follows the server's locale settings: use
  `Locale.ROOT`, and for the configured date patterns
  `DateTimeFormatterUtil.ofPattern`, which takes `Locale.ENGLISH` (English
  names and US week numbering; `Locale.ROOT` abbreviates full names). Error
  Prone's `DefaultLocale` refuses such JDK calls when they take the default
  locale implicitly, such as `String.format` with `%d` and
  `DateTimeFormatter.ofPattern`; it passes a template of only `%s`, accepts an
  explicit `Locale.getDefault()`, and does not read JBoss `*f` templates,
  which keep to `%s` (see Logging).
- **ULIDs:** Use `UlidUtil`, never import `com.github.f4b6a3.ulid.UlidCreator`
  directly. Enforced by Checkstyle `IllegalImport`.
- **A service refuses with a plain `ValidationException`** (or Bean
  Validation's `ConstraintViolationException`) whose message the user reads (a
  missing permission: `PermissionDeniedException`).
  `ServiceRejectionUtil.runWrite`/`callWrite` and `AsyncDataLoader` show both;
  a refusal is logged at DEBUG, a permission refusal at WARN in
  `runWrite`/`callWrite` and at DEBUG in `AsyncDataLoader`. Anything else is
  an unexpected failure, shown as one and logged at ERROR, so a check only a
  defect can fail throws `IllegalArgumentException` or
  `IllegalStateException`, or is an `Objects.requireNonNull`, whose
  `NullPointerException` takes the same path. Do not throw
  `WebApplicationException`: the app has no REST endpoints, and no handler
  shows one as a refusal. Checkstyle `IllegalImport` refuses an import of any
  exception class directly in `jakarta.ws.rs` but `ProcessingException`, which
  the REST clients throw.
- **A database constraint becomes a refusal only by its kind.** Write and flush
  inside the `try`, catch Hibernate's `ConstraintViolationException`
  (`org.hibernate.exception`, not Bean Validation's), refuse only when
  `getKind()` is the kind the message describes (`UNIQUE` for a duplicate,
  `FOREIGN_KEY` for a row still referenced) and no other constraint of that
  kind can fail inside the `try`, and rethrow anything else. Never refuse on a
  `PersistenceException` caught as such, or on a constraint violation found in
  its cause chain: a lost connection, a failed version check or another
  constraint would then show that refusal, logged at DEBUG instead of ERROR.
- **Vaadin UI threading:** Never block the UI thread. Load view data through
  `AsyncDataLoader.load(...)` (`util/`), which runs the call off the UI thread
  with a timeout and applies the result or the error in `ui.access()`: a
  service's `ValidationException` or `PermissionDeniedException` shows its
  message (an ended session returns to login), a timeout says the outcome is
  unknown, and any other error is logged once. The loader runs each call, and
  then its UI callback, on a virtual thread of its own
  (`VirtualThreads.perTask`), off Quarkus's shared worker pool, with no
  request, transaction or servlet context. Never use the common
  ForkJoinPool directly: its parallelism is the CPU count minus one (at least
  one), and under `make dev` its threads lack the app's class loader, so a bean
  first created there cannot read its config. The call's thread inherits the
  caller's context class loader; the callback's thread may be created by the
  JDK's delay scheduler (a timeout), so the loader re-applies the caller's
  loader there, and a load started from a callback inherits it.
  Where the loader doesn't fit, call the service's `*Async` method and chain
  `.thenAccept(...)` with `ui.access()` and `.exceptionally(...)`. A service
  offering one runs it on its own `VirtualThreads.perTask` executor, as
  `AiTutorService` does for the AI calls and problem generation (`ai-call-`). A
  continuation runs on the thread that completes the future, or on the caller's
  thread when the future is already complete, so it touches the UI only inside
  `ui.access()` and never writes to the database: a service that records a
  call's result does so in its own task, as `AiTutorService` logs the AI
  interactions. A view cancels each such future in `onDetach`. It hands a
  question, with its `PendingFutures` (`util/`), to `AiChatUtil.askQuestion`,
  which starts the AI call only once the view has a UI and passes the answer
  future to `handleAsyncAnswer`, and a feedback future to `handleAsyncFeedback`;
  these keep the future there and build its chain, and `cancelAll()` then
  cancels it. Where the view starts its chat afresh, it calls `cancelAll()` and
  clears its conversation context too: a result already handed to `ui.access()`
  then shows nothing
  (`PendingFutures.stillCurrent()`). Never inject
  `ManagedExecutor` (enforced by Checkstyle `IllegalImport`): its default
  propagation shares the starting request's context with a task that can
  outlive the request, leaving the finished request's servlet context attached,
  on Quarkus's shared worker pool, which also serves requests.

```java
final var ui = getUI().orElse(null);
if (ui == null) return;
this.someService.loadAsync(/* ... */).thenAccept(result -> {
    final var _ = ui.access(() -> { /* update UI */ });
}).exceptionally(ex -> {
    final var _ = ui.access(() -> { /* show error */ });
    return null;
});
```

- **Unbounded loads (accepted risk):** the loader does not bound how many loads
  run at once, so concurrent loads, a timed-out one included until its query
  returns, can take every database connection (Agroal's default pool of 50).
  Sign-in, navigation and the AI calls then wait for a connection up to the
  acquisition timeout (default 5 s) and fail, where the common pool used to
  queue loads instead. Every load follows a signed-in user's action. Reopen it
  (bound the loader, for example with a semaphore) if connection-pool
  exhaustion is reported or a load can run for long.
- **Unbounded lesson list (accepted risk):** `LessonService.getAllLessons`
  returns every lesson, on each navigation to the students' lesson page as well
  as in the administration. A limit would hide the oldest lessons, with their
  sub-lessons and exercises, from students, and a save in the administration
  would remove a parent outside it. Only a user whose rank holds `lessonAdd`
  creates lessons, so students cannot make the list longer. The read took 0.2 s
  with 2,000 lessons and 1.4 s with 10,000 (in a test, one exercise per
  lesson); the students' page took 2.9 to 3.4 s with 2,005 (dev mode). Reopen
  it if a lesson page is reported slow: the students' page could load
  sub-lessons when a lesson is opened, while the administration needs every
  lesson. #483 covers the counts both read.
- **Unbounded AI calls (accepted risk):** `AiTutorService` does not bound how
  many AI calls run at once. Each holds a virtual thread and an outbound
  connection for as long as the provider's timeouts and retries allow, but no
  database connection while it waits; the per-user rate limit lets each user
  start at most 10 provider calls a minute. Reopen it if a call can hold a
  database connection across the provider wait, or if memory or outbound
  connections run out under load.
- **Rows of AI calls no limit counts (accepted risk):** a math action that gets
  feedback is saved as one AI interaction and an exercise question as two, the
  question and the answer (`AiInteractionLogger`), also where no limit counts
  the call: the per-user AI rate limit refused it (its "too many requests"
  hint is saved), the mock provider answered it (the seeded default, which the
  limit skips), it is completion feedback (given before the limit), or the
  tutor is disabled (a question gets the offline answer). Only how fast a
  signed-in user's browser sends math actions or questions bounds those rows.
  They are kept so that a session's details show every action that got
  feedback, refused ones included. A call that fails for good
  (`NonRetryableProviderException`, such as a reply the provider stopped for
  an unexpected finish reason) saves no row. The log keeps at most
  `AppConstants.AI_INPUT_MAX_LENGTH` (2000) code points of a question and of
  each expression, as many as the prompt sends, and marks a cut with
  `...[truncated]` (`StoredTextUtil.cut`); a session's final expression and the
  expression a completion message quotes are cut the same way. A provider's
  answer or feedback is not cut (#324). The session-details page reads a
  session's rows oldest first, a page at a time; each page sorts all of the
  session's rows, which only `session_id` indexes. Reopen it (count every saved
  call against a limit, or stop saving those no limit counts) if the growth of
  `ai_interactions` or crowded session details are reported; add an index on
  `(session_id, created, id)` if a large session's details are reported slow.
- **Oversized text from earlier versions (accepted risk):** the cut applies to
  what is stored from now on. An `ai_interactions` row or a session's final
  expression stored before it keeps its size, and no read shortens it: the
  session-details page reads 50
  such rows a page and shows the final expression whole, and every read of
  whole sessions loads their final expressions, the unpaged admin session and
  progress listings, the lesson list's completion badges and an exercise's
  page included. Reopen it (shorten both in a migration) if the session
  details or a page that reads sessions is reported slow or failing on an
  upgraded installation.
- **Browser text is cut where it enters:** a math action's event type and
  expressions (`GraspableEventFactory`), a chat question (`AiChatPanel`'s send)
  and a custom problem's expression (`MathWorkspaceView.loadCustomProblem`)
  pass through `StoredTextUtil.cutBrowserText`, which keeps
  `AppConstants.AI_INPUT_MAX_LENGTH` (2000) code points, marks a cut with
  `...[truncated]`, and turns a null, which only a crafted client sends, into
  an empty text. A view keeps and
  compares these texts only cut, the completion check included: after a math
  action it keeps the event's fields, not the arguments of `onMathAction`. The
  check strips whitespace after the cut, so an expression over the bound that
  is mostly whitespace no longer matches its target. The canvas sends none
  (gmath's `to_ascii` puts at most a space after a function name, measured on
  3.5.16), so only a crafted client's own completion is affected. The
  chat field and the custom-problem field set the same number as their maximum
  length, which the browser enforces in UTF-16 units, so there only a crafted
  client's text is cut; a math action's expressions have no limit in the
  browser. A new text argument of a `@ClientCallable` method is cut the same
  way. A text field's own value is not: it stays as the browser sent it (see the
  next two entries).
- **Request size:** `META-INF/web.xml` sets Vaadin's `maxRequestBodySize` to
  524,288 characters as a servlet context parameter; Vaadin does not read the
  key from `application.properties`. Vaadin applies it to each XHR request and
  each push message, and it is the only bound on a text field's value as the
  browser sends it, the sign-in fields before sign-in included.
  `RequestBodyLimitTest` pins that the app refuses a larger XHR request and
  admits the largest exercise that can be saved. The limit is also the cap on
  an AI configuration value, which has no other. Operators raise it with
  `-Dvaadin.maxRequestBodySize=…` in `JDK_JAVA_OPTIONS` (the system property
  outranks the parameter, measured with a lower and a higher value); the images
  set nothing. `quarkus.http.limits.max-body-size` stays at Quarkus's default
  (10 MiB, in bytes, XHR only), which a request within Vaadin's limit never
  reaches.
  - A request over the limit gets HTTP 413, a push message a rejection in the
    log, and neither a message of the app's own. Vaadin's client takes the 413
    for a lost connection: the page shows "Connection lost, trying to
    reconnect...", sends the same request again every few seconds and nothing
    else, so the change is lost and the page needs a reload (measured on the
    production jar, for a minute). An ordinary browser gets there by pasting
    a text near or over the limit into a field without a maximum length.
  - A field whose ordinary values could come near the limit therefore gets a
    maximum length; no field is in that position today (the largest capped
    text is exercise content, 50,000 characters).
- **Views and sessions are not counted (accepted risk):** a view holds each of
  its text fields' values as the browser sent it, as large as one request: an
  ordinary browser gets there by pasting into a field without a maximum
  length, a crafted client in any field. For the sign-in page's two fields,
  with no account, that is about 2 MiB (computed: two values of 524,083
  characters at two bytes each; measured in dev mode, 1.5 MiB a page as the
  mean over eight pages). The texts cut at entry add a few hundred KiB a view
  at most (computed). Nothing bounds the views of a session, the sessions of an
  account or the sessions without one, and a closed browser's view stays until
  a later request of its session or the session's end (measured: still held
  after 25 minutes). A cap per session or account would not reach the sign-in
  page. Reopen it (drop an over-long field value on the server, which reaches
  the sign-in page too, or count the UIs of a session, which reaches only
  signed-in users) if memory exhaustion through many views or sessions is
  reported.
- **Unbounded reply reads (accepted risk):** a discussion page returns each
  thread's newest three replies, but its window query ranks every visible reply
  of the page's threads, and "Show earlier replies" (`listReplies`) returns and
  renders a whole thread, unpaged. Replies grow at most one per 5 s and 200 a
  day per poster, across all of the poster's sessions: the comment rate check
  takes `CommentRepository.lockCommentsOf` before it counts, so an author's
  posts commit one at a time. Reopen it (page `listReplies`, or a per-thread
  limited read) if the discussion or "Show earlier replies" is reported slow,
  or a thread's replies reach the thousands.
- **Settings page lookup (accepted risk):** `UserSettingsView.beforeEnter`
  reads the user through `getCurrentUserEntity()`, which does not check ban or
  activation, so an account banned or deactivated as it opens Settings sees its
  own username and email until the page's settings load (`requireSessionUser`)
  returns it to the sign-in page. Reopen it (switch the lookup to
  `requireCurrentUser()`) if the page shows anything else before that load, or
  the load stops checking the session.
- **@Push:** Enabled globally on `AppConfig`. Views do not need their own
  `@Push`.
- **Session at sign-in:** the click on Login, and logout, replace the servlet
  session (`AppVaadinSession.renewSession` →
  `VaadinService.reinitializeSession`) instead of renaming it, and close the
  session's other pages. Replacing it ends the old session, so a request already
  waiting on it cannot read or act on the signed-in pages; `changeSessionId()`
  only renames the session and leaves that gap (measured: a concurrent request
  then reads the signed-in page).
  - Keep `@Push` on a transport whose client requests go over XHR (the
    default), or nobody can sign in.
  - `reinitializeSession` is deprecated for removal and kept deliberately with
    `@SuppressWarnings("removal")`; once Vaadin removes it, whatever replaces
    it must still end the old servlet session.
  - The Vaadin session itself lives on, so `AppVaadinSession` renews its push
    ID, which is all Vaadin checks when a push connection opens (not the
    `Origin`), and refuses a new page to a request whose servlet session ended
    while it waited. `AppVaadinServlet` creates it in place of Vaadin's own;
    without either, a script on another origin of the same site could receive
    the signed-in page's updates.
  - The servlet's service finds no page for an HTTP request whose servlet
    session ended while it waited. Vaadin's own `findUI` opens a new servlet
    session for it, whose cookie then replaces the signed-in one in the browser
    and leaves the user signed out (measured).
  - **Page loads during a sign-in (accepted risk):** a page that another tab
    loads while the sign-in replaces the session shows only "Session expired"
    (HTTP 403) until it is reloaded. One sent with the old cookie just after
    that gets a new session, whose cookie can sign the user out again. The
    server cannot tell that cookie from an expired one, and renaming the session
    has the same gap (measured: about 0.1 s and at most about 20 ms per
    sign-in). Do not answer the 403 with a redirect: the browser may still send
    the old cookie. Reopen it if users report either one.
- **Theme-neutral styling:** the app runs on Lumo or Aura, so Java names no
  base-theme token or variant. Only `AppConfig` (which stylesheets load) and
  `ThemeService` (which base link a page keeps) name a theme, through the
  `Lumo` and `Aura` classes; `Appearance.Base` names them only as `data-base`
  values.
  - Inline styles use Vaadin's theme-neutral properties:
    `--vaadin-text-color[-secondary]`, `--vaadin-background-color`,
    `--vaadin-background-container[-strong]`,
    `--vaadin-border-color[-secondary]`, `--vaadin-radius-*`,
    `--vaadin-padding-*` for padding, and `--vaadin-gap-*` for margins and
    gaps.
  - Accent and status colours have no neutral property, so they use the
    `--app-*` tokens through `AppStyles`.
  - Variants use the neutral constants (`ButtonVariant.PRIMARY`, not
    `LUMO_PRIMARY`); badges are `Badge` with `BadgeVariant`.
  - Styling shared by two or more components is a class in `styles.css`,
    named in `AppStyles`.
  - Checkstyle `RegexpSinglelineJava` `BaseThemeCoupling` rejects `--lumo-*`,
    `--aura-*` (also their private `--_lumo-*`/`--_aura-*`), `LUMO_*` and
    `AURA_*` in Java.
  - Checkstyle `Regexp` `LiteralSpacing` rejects a `px`, `em` or `rem` length
    as an inline padding, margin or gap in Java.
- **The base-theme bridge** at the top of `styles.css` and the design
  stylesheets are the only places `--lumo-*` and `--aura-*` appear.
  - Each `--app-*` token takes Lumo's value and falls back to Aura's, so it
    follows whichever base stylesheet is loaded. Never load both.
  - Every `var()` in its `:root` tokens is substituted on `<html>`, where the
    app sets the colour scheme. They would still follow one set lower down,
    because both themes write those colours as `light-dark()` on `:root`, which
    an unregistered token carries unresolved to the element that uses it.
  - So they reference only `--lumo-*`/`--aura-*`, never `--vaadin-*` colours:
    Vaadin registers six of those as `<color>`, which fixes them to one colour
    on `<html>`. Read a `--vaadin-*` colour where it is used.
  - `AppStylesTest` pins every `AppStyles` name against the stylesheets.
- **Designs** are one stylesheet each under `META-INF/resources/designs/`,
  keyed on `html[data-design]` (Vellum's contrast badge keys on
  `html[data-base="aura"]`); the Lumo designs feed private `--design-*`
  inks to `lumo-inks.css`, and an Aura design never sets `--lumo-*`.
  - Their fonts are self-hosted under `designs/fonts/<family>/` with that
    family's `OFL.txt`; `designs/fonts.css` records each file's source and
    version. Material Icons, the font of the Graspable Math toolbar, is there
    too, with its `LICENSE.txt`.
  - Rules that style Vaadin component internals (host box model, `::part`) go
    only in `designs/component-tweaks.css`.
- **All `@Inject` fields in Vaadin views must be `transient`.** Vaadin
  serializes views.
- **In `onDetach(DetachEvent)`, use `detachEvent.getUI()` not `getUI()`.**
- **To-one associations are lazy:** `@ManyToOne(fetch = FetchType.LAZY)`, as
  every existing one is. Fetch eagerly only where profiling justifies it.
- **Passwords** are hashed and verified only through `PasswordHashingService`
  (bcrypt). bcrypt reads at most 72 bytes, so `UserService` and
  `PasswordHashingService` refuse a password over 72 UTF-8 bytes, and `UserDto`
  caps it at 72 characters (`AppConstants.PASSWORD_MAX_LENGTH`, pinned by
  `PasswordSizeConstraintTest`).
- **Rank permissions** are listed once, in `Permission` (`dto/`).
  `UserRankEntity.has` reads them through a switch the compiler refuses
  without a case for every constant. `UserRankService.setPermission` writes
  them; its switch needs a `default` (Checkstyle and PMD), so `PermissionTest`
  catches a missing case there. The DTOs hold them in an `EnumMap`, where a
  missing key is not granted; the privilege ceiling compares
  `Set<Permission>`s, and `UserRankEntity.granted()` returns a snapshot. A new
  permission needs its constant, its entity field, a migration that adds the
  column and sets it on every rank holding all the others (otherwise no
  administrator remains), the column in the README's recovery SQL, and the
  check that enforces it: a named `PermissionService.requireXxx()`, kept per
  permission so that a missing one is a compile error at its caller.
  `PermissionTest` and `AdminRecoverySqlTest` fail until the entity and the
  README match the enum.
- **Entity field `@Nullable` convention (NullAway-driven):** NullAway runs at
  ERROR level and treats unannotated fields as `@NonNull`. JPA entities use a
  no-arg constructor, so reference-type fields are null after construction
  before Hibernate populates them. Therefore **all entity fields** that are
  reference types (or collections) MUST be `@Nullable`, even if the DB column is
  `nullable=false`. Decision matrix:
  - **Primitives** (`boolean`, `int`, etc.): never `@Nullable`
  - **Auto-generated** (`id`, `version`, `publicId`, `created`, `lastEdit`):
    `@Nullable` — null before persist
  - **Collections** (`@OneToMany`, `@ManyToMany`): `@Nullable` — null before
    Hibernate wraps as PersistentBag
  - **Required business fields** (`username`, `title`, `content`, `name` with
    `nullable=false`): `@Nullable` — null after no-arg ctor, enforced at persist
    via `@NotBlank`/`@NotNull`
  - **Genuinely optional** (`email`, `avatarEmoji`, `parent`, moderation
    fields): `@Nullable`
  - **To-one associations** (`@ManyToOne`, `@OneToOne`): `@Nullable` even with
    `@JoinColumn(nullable=false)` — same null-after-ctor reason
  - **Enums with a Java initializer** (`CommentEntity.status`,
    `UserEntity.design`, `UserEntity.colorMode`): not `@Nullable`. The
    initializer covers `new` and the column `DEFAULT` covers SQL inserts; keep
    them equal (`Appearance.DEFAULT`, pinned by `UserServiceTest`).
  - **Pairing `@Nullable` + `@NotNull` (Bean Validation)** on the same field is
    valid: `@Nullable` placates NullAway, `@NotNull` rejects null at persist
    time

### Critical Anti-Patterns (Do Not Propose)

- **Do NOT make LoginView async.** `authService.authenticate()` in
  `CompletableFuture.supplyAsync()` causes `ContextNotActiveException` —
  `ui.access()` has no CDI request context and `MainLayout.beforeEnter()` needs
  EntityManager. Keep login synchronous.
- **CommentsPanel must NOT have `@Observes` methods.** Instantiated with `new`,
  not CDI. Real-time refresh uses `CommentCreatedEventBridge` with programmatic
  listeners. Its parts, `CommentForm` and `CommentThreadView`, are built with
  `new` and look nothing up: the panel alone resolves services and runs every
  load and write, and hands them callbacks; the form's post callback returns
  how the write ended. A thread's Show earlier replies loads through
  `AsyncDataLoader` with the thread view as the component, so a reload that
  replaced it drops the result.
- **Reports, replies and authors' own edits and deletes check status.**
  Reporting a comment, replying to it, or editing or soft-deleting one's own,
  needs it VISIBLE; a reply and an author's edit also need its thread's first
  comment not HIDDEN. Otherwise, as for a missing comment (also in
  moderation), the service refuses with
  `AppConstants.COMMENT_UNAVAILABLE_MESSAGE` (a plain `ValidationException`).
  In the discussion, `CommentsPanel.runWrite` reports it as `UNAVAILABLE`: the
  discussion reloads, and a refused reply leaves reply mode and keeps its
  text. A caller with `commentEdit` edits, and one with `commentDelete`
  deletes, another user's comment in any status.
- **ConversationContextDto fields must stay `private final` with unmodifiable
  getters.**
- **`VaadinSession.getCurrent()` can be null.** Always null-check. Applies to
  `AuthService.getCurrentUserEntity()`, `currentSessionCredentials()`,
  `renewCredentialStamp()`, `logout()`, `isAuthenticated()`.
- **MathWorkspaceView request ID staleness checks must stay.**
  `problemRequestId` counter, `pendingProblemFuture.cancel()`, and JS
  `window.currentProblemRequestId` prevent race conditions on rapid problem
  generation.
- **LoginAttemptServiceTest must verify exact cap value of 3600.** Do not revert
  to weak `<= 3600`.
- **Login throttle invariants.** Per-key counts outlive a lock by an hour so
  lockouts escalate.
  - `LoginAttemptService`'s size cap counts only unlocked entries and evicts the
    lowest count first. Locked buckets stay on top of the cap, bounded by bcrypt
    throughput times lock length. Trimming the map to the cap would let a flood
    of fresh keys lift locks or wipe escalation history.
  - `AuthService` (through `ClientIpUtil`) honours `X-Forwarded-For` only when
    the direct peer is in `app.security.trusted-proxy-ips`; otherwise the peer
    is the client. It then takes the rightmost entry, over all header lines,
    that is not a trusted proxy. When every entry is trusted, or at the first
    entry that is not an IP address, the direct peer counts. Never skip such an
    entry instead: behind a proxy that appends a port, skipping lets the client
    pick its own address. A sign-in whose `X-Forwarded-For` comes from an
    unlisted peer logs a warning (`ForwarderWarnings`), each peer (IPv6 by its
    /64) at most once per hour-long window and at most 16 peers per window.
  - Addresses are parsed only with `InetAddress.ofLiteral` (never a DNS lookup),
    IPv4 only in four-part dotted form.
  - The client and username+client buckets key an IPv6 client by its /64
    prefix, an IPv4 one (IPv4-mapped included) by its address (ADR-3).
  - A successful sign-in clears its username+client bucket and subtracts that
    bucket's failures from the client bucket. It forgives one more failure
    there when its account is new to that client's sign-in window (an hour
    from the window's first sign-in) and another account already signed in
    within it; nothing is banked while the count is zero. Never forgive more
    for the window's first account or a repeated one, and never forgive other
    usernames' failures on a success: an account holder could then shrink the
    bound on spraying other usernames by signing in between guesses (ADR-3).
  - The per-client sign-in windows have their own map under the same size cap,
    evicting the windows with the fewest accounts first; evicting one only
    withholds forgiveness and never touches a lock.
  - `LoginThrottle` applies the buckets to each sign-in. It checks them before
    the user lookup, an early refusal that costs no password check, and again
    when it commits the outcome after the password check: under one lock,
    holding map operations only (the size-cap sweep and the logging run outside
    it), it records the failure or the success only if no bucket is locked, and
    otherwise answers `THROTTLED` and records nothing, whether the password was
    right or wrong. Overlapping sign-ins therefore learn no more outcomes than
    consecutive ones, and no failure is recorded during a lock.
  - Keep the test and the record of all three buckets in that one lock: an
    atomic step per bucket lets a withheld attempt lock the client, lets one
    address lock an account for everyone, and lets a withheld right password
    clear the account bucket. In production code only `LoginThrottle` calls the
    sign-in record methods, which are package-private; anything else that
    changes a bucket outside the lock may only remove an expired or evictable
    entry, conditionally on the value it read. `LoginAttemptService.makeRoom`
    runs the sweep before the lock and tests every map either outcome could
    write, so a withheld right password and a withheld wrong one cost the same
    at the cap; never narrow it to the maps one outcome writes.
  - A failure that leaves a bucket locked logs a WARN once (the client
    bucket's names its key, which ADR-3's guard reads). Refusals log only at
    DEBUG, since they record nothing and the lock they met logged its WARN when
    it started: one before the lookup as throttled, one at the commit as an
    outcome withheld, in the same line whether the withheld password was right
    or wrong. A refusal is a `THROTTLED` result, which the sign-in page shows as
    a notification.
  - `AuthService` refuses a username longer than the `users.username` column
    (255 characters), or one holding U+0000 after the trim that removes it at
    either end, as invalid credentials, before the throttle: no account has
    one. The size cap counts keys, not bytes, so the throttle never keeps a
    long one, and U+0000 never reaches the user lookup, where PostgreSQL would
    fail the query.
  - **Password checks of overlapping sign-ins (accepted risk):** the check
    before the user lookup only reads the buckets, so every sign-in that starts
    while they are unlocked gets the lookup and a password check; one committed
    after a bucket locked is answered `THROTTLED` with its outcome withheld.
    Only how many sign-ins the server runs at once bounds them. Each costs a
    password check of CPU (see "Total sign-in load" below) and, uncounted,
    samples any timing difference between a known and an unknown username: the
    lookup of an existing row (the rank join and the email decryption) and a
    stored hash the app did not write. New hashes use
    `BcryptUtil`'s default cost, which equals the dummy's (10), so only SQL can
    store one of another cost, or an empty or malformed one, which skips
    bcrypt. Reopen it (reserve a place in each bucket
    before the lookup, so that a bucket admits no more sign-ins at once than it
    can take failures; its cost: an account holder at a shared address could
    then keep everyone else there out with correct sign-ins alone) if many
    sign-ins at once at one account or one client are reported. Consecutive
    sign-ins sample the timing difference too, so reserving places does not
    close it: if one is measured, make an unknown username's lookup and check
    cost what a known one's do, and if a stored hash of another cost, or an
    empty or malformed one, is found, repair it and check an unusable hash
    against the dummy.
  - **Total sign-in load (accepted risk):** the buckets bound outcomes per
    account and per client, not how many sign-ins run: an attacker spraying
    fresh usernames from fresh addresses (an IPv6 /64 each) meets empty buckets
    every time, and overlapping sign-ins from one address all pass the check
    before the lookup. Each costs a password check of CPU. `authenticate` reads
    the user in a short transaction of its own (joining the caller's, which
    only tests have) and checks the password after it commits, so a sign-in
    holds a pooled database connection only for the lookup. Agroal returns an
    enlisted connection only when its transaction ends, so never move the
    password check into a transaction: more sign-ins at once than the pool
    holds (50 by default) would make every database access wait up to the
    acquisition timeout (5 s) and fail. Reopen it (bound concurrent password
    checks, refusing the excess at once; its cost: a flood then keeps everyone
    out of sign-in) if sign-in CPU load is reported.
- **`X-Forwarded-Proto` only marks the session cookie `Secure`**
  (`SessionCookieHardening`): its first element counts (`https`, or `wss`),
  from any sender, listed in `app.security.trusted-proxy-ips` or not. Another
  site cannot add it to a victim's request, and a forged `https` only makes the
  sender's own browser refuse the cookie.
- **RateLimitServiceTest must use `UUID.randomUUID()` for user IDs.** Hardcoded
  strings cause state leakage (`@ApplicationScoped`).
- **AdminConfigView saves pass session credentials, never a user ID.** Each
  save, reset or connection test captures
  `AuthService.currentSessionCredentials()` on the UI thread when the user acts
  and runs through `AsyncDataLoader`. For a save, `AiConfigService` checks them
  with `PermissionService.requireAiConfigEdit(credentials)` in a short
  transaction before it validates any value or URL (so an ended or
  unauthorised session never triggers a DNS lookup) and again in the write's
  transaction. `ProviderTestService` checks them the same way before any
  config read, URL validation or request. Reset to Defaults is the exception:
  it writes the built-in defaults without validating them and checks the
  session only in the write's transaction, because they are constants, every
  provider call and connection test re-validates the stored URL, and
  `AiConfigResetTest` pins that each default passes a save's validation. A URL
  key added to the defaults needs a check where it is used before a reset may
  write it unvalidated.
- **Do NOT move `ProductionProfileGuard` or `SchemaManagementGuard` to
  `StartupEvent`**, even though Maven builds log a Quarkus warning recommending
  it. Flyway (with a dev/test profile's clean-at-start) and Hibernate's schema
  management run before `StartupEvent`, so a `StartupEvent` guard would run
  after they had already acted on the database. Both guards observe
  `@Initialized(ApplicationScoped.class)`, which fires during static init;
  `ProductionProfileGuardTest` and `SchemaManagementGuardTest` pin that.
- **`html[data-color-scheme]` is the only dark-mode signal.** CSS and JS key on
  `html[data-color-scheme="dark"]`. Never set a `theme` attribute for colour,
  on `<html>` or the UI's `<body>`, and never call `Page.setColorScheme`: it
  overwrites `<html theme>` and enables Lumo's legacy `[theme~=dark]` block,
  which overrides the designs.
  - **Exception:** Graspable Math's own elements (`#gm-keyboard`, the help
    button and dialog) key on `html.gm-dark-theme`, the class gmath sets itself.
    gmath 3.5.16 cannot switch from dark back to light (`setDarkTheme(false)`
    throws and the class stays), so these overrides follow gmath, not the
    scheme, and the workspace stays dark until the next page load.
  - The canvas's tint follows the same class. Each design sets it as
    `--design-canvas-l` and `--design-canvas-d`, which `styles.css` hands to
    gmath's `--gm-canvas-background-color`. Keep the dark tint opaque: gmath's
    dark menus use the same colour, and after a switch from dark to light its
    light ink would stand on the light page (measured: barely visible).
  - So do an equation's colours: gmath copies its defaults into each equation,
    and its dark theme does not reach one already on the canvas. The script
    therefore makes the defaults `--gm-equation-*` variables
    (`useThemeVariables`), which `styles.css` sets for light and dark. gmath
    animates the ink by counting the digits in its value up or down, so the
    script names only the variable: with a fallback colour beside it, fraction
    bars vanished during every animation on a light page (measured).
- **Never load Lumo and Aura together.** `styles.css`'s `--app-*` tokens
  resolve as `var(--lumo-…, <aura>)`, so with both loaded they silently take
  Lumo's values. The base theme changes only between page loads.
- **Do not apply the appearance in `beforeEnter` or after attach.** Eager
  server load is off, so first paint happens before view code runs; only the
  bootstrap listener avoids a flash of the default look.
- **Security is session-based via `VaadinSession`, not Quarkus
  `SecurityIdentity`.** Permission checks via `PermissionService` in service
  layer. Do **not** add `@RolesAllowed` or `@Authenticated` to views.
  `MainLayout` and `AdminMainLayout` enforce auth via `BeforeEnterObserver`.
- **The session holds the user's `publicId` and a credential stamp, never the
  username.** Every lookup of the current user goes through
  `AuthService.getCurrentUserEntity()`, which refuses a session whose stamp no
  longer matches the password hash, so a password change ends the account's
  other sessions; off-UI-thread work takes
  `AuthService.currentSessionCredentials()` captured on the UI thread and
  verifies them in its own transaction, as `UserService.changePassword` does,
  through `AuthService.requireSessionUser`. Only `changePassword` changes the
  caller's own password, after the current-password check and its per-session
  attempt limit; admin write paths refuse it with
  `AppConstants.OWN_PASSWORD_MESSAGE`. A service that acts for the signed-in
  user resolves the caller itself instead of trusting a user ID a view kept:
  code entered on the UI thread calls `AuthService.requireCurrentUser()`; code
  that runs off it takes the `SessionCredentials` captured on the UI thread
  when the user acted (never earlier, never kept in a field) and verifies them
  with `AuthService.requireSessionUser()` in its own transaction. Both refuse a
  revoked, banned, deactivated or deleted account with
  `AppConstants.SESSION_ENDED_MESSAGE`, which `AsyncDataLoader` and
  `ServiceRejectionUtil.runOrShowRejection` turn into a return to login.
  `PermissionService`'s session `require*` checks resolve the caller through
  `requireCurrentUser()`, so an ended session gets that message, not a
  permission error; views call every write those checks guard through
  `ServiceRejectionUtil`. A view keeps the user's ID for display only; an ID it
  resolves on the UI thread for one action may go with that action (the AI
  rate-limit key and interaction log, and the lesson list's completion badges).
  Admin reads of user data (user, group, comment, session and exercise listings,
  session details and progress summaries) and the rank listings, although they
  hold none, call
  `PermissionService.requireAdminView(credentials)`; the dashboard's aggregate
  counts and charts do not, nor do lesson listings, which hold no user data and
  which the student lesson list shares. An exercise's discussion, open to every
  signed-in user, is read through `CommentService.listCommentThreads` (a page of
  threads, each with its newest replies) and `CommentService.listReplies` (every
  reply of one listed thread), which verify the credentials with
  `AuthService.requireSessionUser`. Both return only visible replies, and
  `listReplies` serves only a visible or deleted top-level comment. AI-config
  writes and connection tests check the caller with
  `PermissionService.requireAiConfigEdit(credentials)`. An AI call or AI-config
  save already handed to its worker is not cancelled by a revocation during the
  provider call, and rows a page loaded while its user had access stay readable
  in it until it reloads or navigates: only new loads are refused. Every user
  write that can end sessions fires `UserAccountChangedEvent`; `AuthService`
  evicts its cache in an `AFTER_SUCCESS` observer, never before commit.
- **Every user or rank write path must enforce the privilege ceiling.** Read the
  caller's permissions with `UserRankService.requireCallerPermissions()` (user
  writes: `requireCallerRank()`, the same read) before writing (before editing a
  rank, which may be the caller's own), and call
  `UserRankService.requireWithin()` on every rank the write touches, assigns or
  produces. A caller may never create, change, assign or delete a user or rank
  holding a permission their own rank lacks.
- **Role-gated user fields are ignored, not refused.** `UserService` sets
  `activated` and `banned` only for a caller with `adminView` (otherwise a new
  user is neither, and an existing user keeps them), and changes an existing
  user's rank only for a caller with `userRankEdit`. Creating a user takes the
  rank from the form, within the ceiling: there is deliberately no default rank
  (see `UserService.applyRankToUser`).
- **Admin-path writes from a stolen session (accepted risk):** the admin path
  asks for no current password and refuses only a change of the caller's own
  password (`AppConstants.OWN_PASSWORD_MESSAGE`).
  - A stolen session of a caller with `userEdit` can therefore set the password
    of any user within its ceiling, which admits the caller's own rank (giving
    that rank needs `userRankEdit`, or `userAdd` for a new user), and sign in as
    that user: an account that outlives the stolen session. If that account's
    rank holds `userEdit` and every permission of the original's rank, as the
    caller's own rank does, it can reset the original account's password,
    which ends that account's sessions.
  - The same session can rename its own account, ban or deactivate it with
    `adminView`, and demote it with `userRankEdit`; beyond those permissions,
    only the last-administrator check limits that. A rename keeps the owner
    out of new sign-ins until an administrator renames the account back, since
    Settings offers no rename.
  - Reopen it (step-up re-authentication for admin-path credential writes) if
    the app is deployed on the internet with several administrators, or a
    session theft is reported.
- **Usernames** match `AppConstants.USERNAME_PATTERN`, an ASCII allowlist
  (letters, digits, `.`, `_`, `-`), because Unicode files blank characters as
  letters and has lookalike letters. `UserDto` checks it, and
  `UserInputRules.normalizeUsername` checks it again for every write.
- **User text is stored without HTML encoding and escaped where it is shown.**
  Lesson names, exercise content and comments pass through no HTML sanitizer:
  one that encodes on input makes every view, since each escapes, show `+` as
  `&#43;`. Views show user text as a Vaadin text node, a component's text, value
  or title, or through `ChartUtil.escapeXml` where they build markup. Never put
  user text into `innerHTML`, an `Html` component, a renderer template or a
  script string unescaped: a comment holding `<script>` would then run in its
  reader's browser. A field that is to show formatting gets it where it is
  rendered, from Vaadin's `Markdown` component (which sanitizes what it renders)
  or an allow-list sanitizer, never from a sanitizer on input. Checkstyle
  refuses `Html` and `LitRenderer` imports (`IllegalImport.RawHtml`) and the
  words `innerHTML`, `outerHTML` and `insertAdjacentHTML` outside comments
  (`RegexpSinglelineJava.InnerHtml`).
- **Text that displays as blank is refused:** free-text names (group and
  lesson names, exercise titles), exercise content and comments.
  `VisibleTextUtil.displaysAsBlank` (`util/`) counts a text as blank unless it
  holds a letter, number, punctuation mark or symbol other than the four Hangul
  fillers, U+2800 and U+1D159. The services check the value they store (a
  comment after trimming), and the admin dialogs check their name, title and
  exercise-content fields with the same method; the rank dialog shares the
  name field, while `UserRankService` keeps its own rule. A text with a visible
  character anywhere is not blank, invisible characters included, since ZWJ
  and ZWNJ belong in emoji and in Persian and Indic text. Names are not
  normalised: NFKC would rewrite maths notation (`x²` to `x2`). Lesson and
  group names longer than their 255-character column are refused in the
  service (`StoredTextUtil.requireStorableName`, counting code points as the
  column does), not by an entity `@Size` or a maximum length on the dialog's
  name field: both count UTF-16 units, so they would refuse a 255-character name
  holding an emoji.
- **No write stores U+0000**, which PostgreSQL text cannot hold. Free-text
  names, exercise content and its Graspable Math fields, comments, moderation
  reasons, avatar emojis, AI configuration values and a math action's final
  expression are refused when they hold it (`StoredTextUtil.requireNoNul`).
  The AI interaction log, which has no user to show a refusal to, stores its
  texts without it (`StoredTextUtil.withoutNul`); it also cuts an event type to
  its 50-character column and stores a blank one as `UNKNOWN`, and cuts a
  question and each expression to `AppConstants.AI_INPUT_MAX_LENGTH` code
  points. A new user-text column gets `requireNoNul` or `withoutNul`. Admin
  `LIKE` search terms drop it before the query (`SearchPatternUtil.escapeLike`);
  a search by email address sends only its blind index. Sign-in refuses a
  username holding it (see the login throttle).
- **User, group, rank, lesson and exercise writes are version-checked.**
  `UserService`, `UserGroupService`, `UserRankService`, `LessonService` and
  `ExerciseService` refuse an update whose non-null `version` differs from the
  stored one (`BaseEntity.requireVersion`, `AppConstants.STALE_EDIT_MESSAGE`),
  after the lock, permission and ceiling checks they have. A null version skips
  the check, so an admin dialog sends the version it loaded (`toUserDto()`,
  `toUserGroupDto()`, `toUserRankDto()`, `toLessonDto()`, `toExerciseDto()`; the
  lesson dialog also copies it to the entity it saves), and adopts a returned
  version only from a write that sent it and changed nothing the row shows: a
  row with its old values and the new version would pass the check and undo the
  write. A user's own settings (design, colour mode, avatars) carry
  `@OptimisticLock(excluded = true)` so they never make an admin's edit stale;
  a new self-service column gets it too, an admin-visible one never.
  `@DynamicUpdate` on `UserEntity` keeps a write from rewriting columns it did
  not change.
  - **Overlapping group, lesson or exercise saves (accepted risk):** these
    updates take no lock, so two that overlap can both pass the check.
    Hibernate's own version check then fails the later one: nothing is
    overwritten, but it shows the general "Failed to save" message and is logged
    at ERROR. Reopen it if administrators report that message.
- **AI settings saves are checked by value.** `AdminConfigView` sends only the
  settings whose form value differs from the loaded one, of the providers only
  the selected one's, each with that loaded value
  (`AiConfigUpdateDto.loadedValue`). `AiConfigService` refuses the whole save,
  naming the keys, when a stored row yields neither that value nor the new one.
  Writing a value that is already stored undoes nothing, for example when two
  administrators make the same change.
  - Both sides compare what the page shows: `getEffectiveConfig()` and the check
    share `effectiveValue`, which replaces a malformed number by its default and
    turns every spelling of the tutor switch into `true` or `false`.
  - It compares the value, not the version: Reset to Defaults can raise the
    version of a row whose value it keeps, since it records who wrote it.
  - The check and the write share one read of each row, never the cache. A null
    `loadedValue` skips the check, as Reset to Defaults does.
  - Once a save is stored, the page takes the values it sent as the loaded ones.
    The save's own task does that, not the success callback, which never runs
    after a timeout: the save can still go through, and undoing its edit must
    then be sent. The buttons of the tab that saves stay disabled until the save
    ends or times out: a second save meanwhile would still carry the values from
    before the first, so it could overlap that one and fail, or be refused.
  - A Reset to Defaults that fails or times out loads the settings again, as one
    that succeeds does, since it may still go through. Text not saved is lost.
  - A field the administrator did not change keeps showing the loaded value
    until the page is reloaded, while Test Connection tests the values the
    tutor uses. A malformed row shows its default and stays until the setting is
    changed or reset.
  - **Overlapping AI settings saves (accepted risk):** two that change the same
    setting can both pass the check. The later one then fails as an overlapping
    lesson save does (above), with "Error saving configuration". Reopen it if
    administrators report that message.
  - **Timed-out AI settings write still running (accepted risk):** the page
    knows nothing of it yet. An edit undone meanwhile counts as unchanged and is
    not sent, and a reset can go through after the page loaded the settings
    again; "No changes to save" is then wrong once the write is stored. The
    timeout message asks for a reload. Reopen it if administrators report a
    setting that differs from what the page showed after a timeout.
- **Every user or rank write path a caller triggers must keep an active
  administrator** (activated, unbanned, rank holding every permission;
  `UserRepository.isActiveAdministrator`). A path that can remove one
  (`updateUser`, `patchUser`, `deleteUser`, `updateRank`) calls
  `UserRepository.lockAdministrators()` before it reads anything from the
  database (before its permission check loads the caller and before it loads the
  target), so concurrent writes can't each count the other's administrator; this
  relies on READ COMMITTED, which `application.properties` pins. A path that
  sets a password hashes it before taking the lock, never under it
  (`UserService.hashNewPassword`, whose javadoc records the risk accepted with
  that order). Take the before-state before modifying anything, as
  `UserService.saveUpdatedUser`/`deleteUser` and
  `UserRankService.holdsLastAdministrators` do, and refuse with
  `AppConstants.LAST_ADMINISTRATOR_MESSAGE`.
- **Wait on the administrator lock (accepted risk):** `lockAdministrators()`
  takes `pg_advisory_xact_lock`, which waits with no limit, and the datasource
  sets no `lock_timeout` or `statement_timeout`. The admin views run the writes
  that take it (listed above) on the UI thread, each waiting call holding a
  pooled connection, so while the holder is stuck each of those writes queues
  and freezes its admin's page. The holder's own work is lookups, counts and the
  write itself; no password is hashed under the lock. A user deletion's write
  also deletes or unlinks every row that references the account, so it grows
  with the account's use (not measured). Otherwise the holder stays stuck only
  while one of its statements waits on a row lock taken outside the app, such as
  an operator's open `psql` transaction. Reopen it (`SET LOCAL lock_timeout` in
  `lockAdministrators()`, or `pg_try_advisory_xact_lock` with a short retry, and
  a "try again" message) if a freeze of the admin pages is reported, or the
  datasource gets a lock or statement timeout for another reason.

## Code Quality Gates

| Gate              | Command                                          | Notes                                                                                                                                                              |
| ----------------- | ------------------------------------------------ | ------------------------------------------------------------------------------------------------------------------------------------------------------------------ |
| Repository        | `make lint-repo`                                 | `lint-devkitw` + `lint-pins` + `lint-decisions` + `lint-secrets` (gitleaks) + `lint-md` (markdownlint); `make format-md` fixes Markdown; `make lint` runs it first |
| Lint (all)        | `make lint`                                      | Runs lint-repo, then spotless:check + checkstyle + spotbugs + PMD + CPD + frontend pin check + tool-named annotations + unused methods + NullAway coverage         |
| Spotless          | `./mvnw spotless:check`                          | Enforces code formatting (runs at `verify` phase); use `make format` to fix                                                                                        |
| Tests             | `make test`                                      | CI runs `make test` with `MAVEN_ARGS=-DskipITs=false` (unit + ITs); `make test` alone runs unit tests only. Then the last four checks of `make lint`               |
| Coverage          | `make coverage`                                  | Runs all tests (including ITs) and generates report                                                                                                                |
| SpotBugs          | `./mvnw spotbugs:check`                          | Exclusions in `spotbugs-exclude.xml`, read after devkit's `spotbugs-baseline.xml` and `spotbugs-vaadin.xml`; find-sec-bugs runs as a SpotBugs plugin               |
| Checkstyle        | `make lint`                                      | Google Java Style; shared config from devkit, project rules in `checkstyle-project.xml`; alone: `./mvnw checkstyle:check checkstyle:check@project`                 |
| PMD               | `./mvnw initialize pmd:check`                    | Unused code, complexity, style rules                                                                                                                               |
| CPD               | `./mvnw pmd:cpd-check`                           | Code duplication detection (DRY). Property `pmd-cpd.minTokens` (devkit parent default 65). CLI override: `-Dpmd-cpd.minTokens=60`. Tokens ≈ lines × 6.             |
| Audit             | `make audit`                                     | Bound to no phase; CI `security` job runs it. OSV, then dependency-check; fails on any finding. Needs pnpm 10.5+; `NVD_API_KEY` in env or gitignored `.env.build`  |
| License allowlist | `./mvnw license:add-third-party@add-third-party` | Runs at `verify`; fails on a dependency whose license neither the parent's allowlist nor a `pom.xml` append names (`mvn verify` without `-q` lists each)           |
| Base images       | `make check-base-images`                         | `JAVA_VERSION` matches each tag; the trust store passes the Docker rule. Needs Docker + buildx, `keytool`, network. Run by `make release`, path-filtered CI        |

CI order: `test` (`make -k lint-repo`, so every repo gate runs even if one
fails, then the Compose validation, then `make test-scripts`, then
`make -o test-scripts test` with `MAVEN_ARGS=-DskipITs=false`; the `-o` skips
the prerequisite already run, so a failing script test doesn't stop the Java
tests; each runs regardless of the steps before it) and `security` (CodeQL
around `make install`, then `make audit` when `NVD_API_KEY` is set; only that
step receives the key) run in parallel,
then `build` (`make install` with `MAVEN_ARGS=-Pproduction`: package, spotless,
SpotBugs, Checkstyle, PMD, CPD). A push-only
`dependency-submission` job submits the Maven dependency graph after
`./devkitw path`. Secret scanning is `lint-secrets`, not a separate action.
A separate `Base images` workflow runs `make check-base-images` for pull
requests into `main` that change `src/main/docker/**`,
`scripts/check_base_images.py`, `.github/download_jdk.sh` or the workflow.

- **Compiler warnings are build failures.** `maven-compiler-plugin`, configured
  in devkit's parent POM, passes `-Werror` and
  `-Xlint:all,-classfile`, plus `-Xlint:-serial` and `-Xlint:-this-escape`
  appended by the Vaadin parent, so every javac lint warning and every Error
  Prone warning (any severity) fails compilation. The three
  excluded lint categories are deliberate and documented in the parent POMs;
  do not exclude further categories to work around a warning — fix the code.
  The project adds Error Prone's `DefaultLocale` at ERROR
  (`error-prone.extra.args` in `pom.xml`; see **Locales** under Coding
  Conventions).
- **Intentional build warning (do not fix):** `[WARNING]
  [io.quarkus.arc.deployment.ObserverValidationProcessor] The method
  de.vptr.aimathtutor.ProductionProfileGuard#checkProfiles is an observer for
  @Initialized(ApplicationScoped.class) ... We strongly recommend to observe
  StartupEvent instead`. The same warning is logged for
  `SchemaManagementGuard#checkStrategy`. See the `ProductionProfileGuard`
  anti-pattern above. `application.properties` raises that processor's log
  category to `ERROR`, which silences it in dev mode; the Maven build logs
  through Maven, which ignores the category, so it still prints it.

### ⚠️ Never Change Quality Gate Thresholds

**Never modify** any quality gate threshold, tolerance, or exclusion count in
`pom.xml`, `devkit.toml`, `checkstyle-project.xml`, the suppression files, or
any other configuration. The thresholds live in devkit's parent POM and shared
configs plus this pom's override properties (`jacoco.check.*`, and the Error
Prone checks `error-prone.extra.args` adds); never change
either here, and a shared value changes only through a devkit release. This
includes, but is not limited to:

- `pmd-cpd.minTokens` (CPD minimum tokens)
- Checkstyle severity levels
- Error Prone check severities
- SpotBugs effort/maxRank
- PMD ruleset thresholds
- JaCoCo coverage limits

These thresholds are deliberately set by the project maintainers. Changing them
to work around a code issue is strictly forbidden. Instead, refactor the code to
pass the existing gates, but do so meaningfully, i.e. do not try to game
detection by making meaningless changes - refactor properly instead. Also,
Suppressions and Exclusions should be used as rarely as possible while being as
fine-grained as possible.

Not threshold changes: bumping the devkit pin (`[devkit]` `version`/`commit`
with the parent `<version>`) and changing `[frontend.min-pins]`, each as its
issue directs (e.g. #165, #207). Appending in `pom.xml` a spelling of a license
the parent already allows is not one either; admitting a new license needs the
maintainer's approval. A suppression or exclusion changes only with the
maintainer's approval, in either direction. With that approval, two changes to
the exclusion count are not threshold changes: removing or narrowing an entry
(in a suppression or exclusion file, or a suppression in the code), and a
suppression that ships with a new check and covers only the files that check
legitimately exempts.

## Database

- **PostgreSQL.** Dev/test uses Quarkus Dev Services (dev on port `55432`,
  test on a random port). Root and production Compose pin the same exact
  PostgreSQL tag and digest; Dev Services uses `postgres@sha256:<digest>`
  with the matching tag in the immediately preceding comment. Keep all
  three in step; plain JUnit `PostgresImagePinTest` checks parity. Dependabot
  covers both Compose directories and keeps PostgreSQL on 18.x. Its PostgreSQL
  bumps change only the Compose files, so the parity test fails on that PR
  until the Dev Services digest and its tag comment are updated there by hand.
- **Schema strategy:** Flyway owns the schema in all profiles. Hibernate is
  `validate`-only. Migrations live in `src/main/resources/db/migration`, and
  dev/test demo data lives in `db/demo/R__demo_data.sql`. Profiles are picked at
  runtime, so `ProductionProfileGuard` refuses a production launch
  (`LaunchMode.NORMAL`) with a dev/test profile before Flyway and Hibernate
  start. `SchemaManagementGuard` refuses one whose Hibernate schema action is
  anything but `none`/`validate` under the names it checks:
  `schema-management.strategy`, the deprecated `database.generation`, and
  `jakarta.persistence.schema-generation.database.action` and
  `hibernate.hbm2ddl.auto` via `unsupported-properties`, each under the plain,
  `"<default>"` and `<default>` persistence-unit names. A new name Hibernate
  takes the schema action from needs adding there.
- **Test accounts:** `admin`/`admin`, `teacher`/`teacher`,
  `student1`/`student1`, `student2`/`student2`. Production seeds no accounts: on
  startup in `LaunchMode.NORMAL`, `AppLifecycleBean` creates the first admin
  from `app.bootstrap.admin-username`/`-password` when `users` is empty, and
  replaces the password of a 4.x-seeded `admin` that still accepts `admin`. Both
  fail startup when no password is configured. 4.x-seeded
  `teacher`/`student1`/`student2` that still accept their published passwords
  are deactivated on every production start.
- **Password utility:** `make password` generates a bcrypt hash for seed data or
  an administrator reset (README).

### Migrations

- Name files `V<n>__<snake_case>.sql`, with `n` = the next integer.
- **Never edit a migration that has been merged to main**, because checksum
  validation fails on every deployed DB. Fix it with a new migration.
  - **Exception until the first 5.x tag** (any `5.*` or `v5.*` tag on origin,
    release candidates included): no release carries V2 or later, so a schema
    or data change may go into the latest migration instead of a new one, when
    the maintainers confirm it; they want few files in the first 5.x release.
    Never into V1: a database adopted from 4.0.x is baselined at V1 without
    running it. Keep the file name.
  - The edited migration must apply cleanly over every earlier merged version
    of itself and reach the current schema and data: guard added statements
    (`IF [NOT] EXISTS`), drop and recreate an object whose definition changed,
    since `IF NOT EXISTS` keeps the old one, and let a data change touch only
    rows still in their old state, so it never applies twice.
  - A database that already ran an earlier version (any non-dev build on a
    persistent volume, such as the root Compose stack) fails Flyway's checksum
    validation at startup. Check that the startup error names only that
    migration: a repair realigns every mismatch it finds, and a migration it
    realigns never runs its changes. Then run the current migration by hand in
    one transaction (`psql -1 -v ON_ERROR_STOP=1 -f …`), start once with
    `QUARKUS_FLYWAY_REPAIR_AT_START=true` and remove it again: a repair alone
    leaves the changed statements unapplied, and a standing one hides every
    later checksum mismatch. Give `psql` the database's connection options;
    the root Compose stack publishes no database port, so there, from the
    checkout:

    ```sh
    docker compose exec -T db sh -c 'psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -1 -v ON_ERROR_STOP=1 -f -' < src/main/resources/db/migration/<file>
    ```

  - Once a 5.x tag exists, the rule binds as written.
- Every entity change that alters the schema ships with its migration in the
  same PR.
- Indexes and constraints are declared only in migrations, never via
  `@Table(indexes/uniqueConstraints)`.
- Every foreign key needs an index whose leading columns are the key's columns.
  `ForeignKeyIndexIT` enforces this; it runs with the integration tests, not
  under `make test`.
- Update `R__demo_data.sql` when the migration touches seeded tables.
- Migrations must be safe on a populated production DB. For example, a new
  `NOT NULL` column needs a `DEFAULT` or a backfill.
- Enum names stored in a column are data: renaming or removing a constant needs
  a migration that rewrites those rows first. Hibernate refuses to load a row
  with an unknown name, and for `users` that blocks the login.

## Encrypt-at-Rest

PII fields (currently `UserEntity.email`) are encrypted with AES-256-GCM at the
JPA layer.

### Infrastructure

- **`EncryptionKeyManager`** (`service/security/`): loads/generates the 256-bit
  master key. Resolution order:
  1. `app.security.encryption-key-file` property (if set and non-empty —
     SmallRye Config will pick this up from env vars or properties)
  2. `$XDG_DATA_HOME/aimathtutor/encryption.key` if file exists
  3. `~/.aimathtutor/encryption.key` if file exists
  4. The XDG path. A missing key file is generated at the resolved path
     (creates dirs, sets permissions 600).
- **In production, a missing key file is generated only on a database without
  encrypted data.** In `LaunchMode.NORMAL`, when the resolved key file does not
  exist and `users` holds a non-null `email` or `email_blind_index`,
  `EncryptionKeyManager.init()` refuses to start, naming the path and asking for
  the key to be restored. A new encrypted column joins that query. A
  `StartupEvent` observer at `Interceptor.Priority.APPLICATION` creates the
  manager after Flyway and before `AppLifecycleBean`; dev and test never run the
  query. A key file that is present but wrong is not detected at startup; it
  fails at the first read of an encrypted email, so no startup check compares
  the key against stored data.
- **`EncryptionService`** (`service/security/`): derives two sub-keys from
  master with the JDK's HKDF-SHA256 (`javax.crypto.KDF`), without a salt and
  with the label as info (`"encrypt"` → AES key, `"blind-index"` → HMAC key).
  Changing any of these breaks reading or looking up stored emails;
  `EncryptionServiceKeyDerivationTest` pins the result. Provides `encrypt()`,
  `decrypt()`, and `generateBlindIndex()`.
- **`EncryptedStringConverter`** (`entity/converter/`): JPA `AttributeConverter`
  that calls `EncryptionService` via
  `CDI.current().select(EncryptionService.class).get()`.

### Ciphertext envelope format

`1|base64(iv)|base64(ciphertext+tag)` — version prefix `1` allows future
key-rotation migrations.

### Searchable encrypted fields (blind index)

Encrypted columns cannot use SQL `LIKE`. Equality lookups use a companion
`email_blind_index` column (`VARCHAR(44) UNIQUE`):

- Populated automatically in `UserRepository.persist()` via
  `encryptionService.generateBlindIndex(user.email)`.
- `findByEmailOptional()` queries by blind index, not by the encrypted column.
- Input is lowercased before hashing (`Locale.ROOT`) to support case-insensitive
  equality.
- The admin user and progress searches (`UserRepository.search`) take a term
  containing `@` as a whole email address and look it up through
  `findByEmailOptional()`, since `LIKE` on encrypted data is impossible; any
  other term finds the usernames that contain it.

### Schema

- `email` column: `TEXT` (not `VARCHAR(255)`; encrypted envelope can reach ~380
  chars).
- `email_blind_index`: `VARCHAR(44) UNIQUE`, indexed.

## AI Configuration

- **API keys:** `app.google.api.key`, `app.openai.api.key`.
- **SSRF protection:** `app.security.allowed-ollama-hosts` — comma-separated
  list of permitted hostnames for Ollama (defaults to `ollama,localhost`).
  It is the trust boundary for Ollama URLs, which skip the address check.
  For Google and OpenAI URLs and other URL settings, that check refuses every
  address in an IANA special-purpose range that is not globally reachable,
  judging an IPv4-mapped, NAT64 or 6to4 address by the IPv4 address it embeds
  (`AiConfigService.isNonPublicAddress`).
- **Runtime settings (DB-backed):** Model, temperature (Google and Ollama;
  OpenAI requests send none), max tokens, prompts and the optional OpenAI
  Organization ID — configured via Admin Settings UI at `/admin/config`. The
  Organization ID has no property/environment input.
- **Missing settings rows (accepted risk):** V1 seeds a row for every key, and
  only direct SQL removes one. A save or reset of a key without a row recreates
  it as `STRING`/`GENERAL` and not optional. Saves of a recreated numeric or
  boolean key then skip its type and range checks (URL checks go by key and
  still apply; the runtime falls back to the default for an unparseable number
  and clamps temperature and max tokens), and a recreated
  `openai.organization-id` refuses a blank value. Restore the row as V1 seeds
  it; per-key metadata in the code would duplicate the migration. Reopen if
  anything but SQL can delete a row.
- **Config cache:** `AiConfigService` caches values in `AiConfigCache`. A fill
  caches only if no eviction happened since its read began (a generation taken
  before the read), and never when the calling thread has a transaction of any
  status but `STATUS_NO_TRANSACTION` (rollback-only included): it may be an
  uncommitted value, and CDI notifies a transactional observer at once, not
  after completion, when the transaction is not active. A write evicts its keys
  in its transaction and again in an `AFTER_COMPLETION` observer of
  `AiConfigChangedEvent`, also on rollback, for readers outside the writing
  transaction. Do not drop the generation check or either eviction;
  `AiConfigCacheRaceTest` pins all three. Do not narrow the observer to
  `AFTER_SUCCESS` either: a refused stale save rolls back, and a row changed in
  SQL would then stay cached at its old value and have every save of any value
  but the stored one refused (`AiConfigStaleSaveTest`). For the same reason the
  event is fired before the stale check. The settings page loads its values
  through `AiConfigService.getEffectiveConfig()` off the UI thread; that method
  stays non-transactional so its reads fill the cache.
- **Host resolution:** the SSRF checks resolve hosts only through
  `HostResolver`; a test-scope `TestHostResolver` replaces it in every
  `@QuarkusTest`, so no test resolves a real host name; a class needing specific
  answers uses `@InjectMock`.
- **DNS rebinding (accepted risk):** the call-time URL check and the HTTP
  connection resolve a Google or OpenAI host separately, so a name that answers
  differently to the second lookup reaches an address the check never saw.
  - Both providers require https, and both clients verify the certificate
    against the URL's host name before sending the API key or any request: the
    REST client keeps `verifyHost` on and follows no redirects, the connection
    test's JDK `HttpClient` does the same by default (`ProviderTestServiceTest`
    pins its redirect policy). An endpoint without a trusted certificate for
    that name therefore gets only a TCP connect and a TLS ClientHello on the
    configured port.
  - The connection test says only that the endpoint could not be reached, not
    why; how long it took still shows.
  - This does not hold for an internal endpoint holding a certificate for that
    name that the JVM trusts. An attacker who also holds one can put bytes of
    its choice (a session ticket from an earlier connection) into that
    ClientHello. Exploiting it needs control of an allow-listed name's DNS
    answers or of the resolver.
  - It assumes the JVM's default trust store and no option that relaxes TLS
    verification, such as a `JDK_JAVA_OPTIONS` trust store or a `quarkus.tls.*`
    setting; an operator who sets one takes the risk on without any change
    here.
  - Reopen it (pin the connect address) if Google or OpenAI URLs may use http,
    if certificate or host-name verification is relaxed (a trust-all setting, a
    trust store with an internal CA, a custom verifier), if a client follows
    redirects, if a provider gets an address check without TLS, or if a URL
    setting checked only when saved and against no allow-list (`custom.url`
    and the like, `validateGenericUrlSafe`) gets a consumer that sends to it.
  - Pinning was not done because the REST client exposes no per-request
    connect address and a separate client would cost more than the probe it
    closes.

- **Mock provider:** `ai.tutor.provider=mock` or `ai.tutor.enabled=false`.
- **Test profile:** Disables `@Retry` delays on AI provider calls, sets 1s
  connect/read timeouts for Ollama.

## Changelog

- Per-version files in `changelog/` (e.g., `changelog/2.2.5.md`).
- Follow [Keep a Changelog](https://keepachangelog.com). User-facing changes
  only, no class/method names.

## Docker

- **Production:** `deploy/compose.yml` runs the published image;
  `docs/QUICKSTART.md` downloads it as `docker-compose.yml` beside `.env`.
  The root `docker-compose.yml` (app + PostgreSQL; optional
  pgadmin/Ollama) builds the app from the checkout (`pull_policy: build`) and is
  for development only.
- **Dockerfiles:** `src/main/docker/Dockerfile.alpine` and `Dockerfile.ubuntu`
  (port 9001, healthcheck `/q/health/ready`). Java runs directly as PID 1,
  with no JVM arguments in either entrypoint (see "Runtime JVM arguments").
  Add operator options with `JDK_JAVA_OPTIONS` (for example `-Xmx512m`);
  Compose passes it through from `.env`.
- **Compose validation:** CI runs
  `docker compose --project-directory <tmp> -f <file> config --quiet` for root
  and production files, with `.env.example` copied to `<tmp>/.env`; a `.env`
  in the checkout would reach the Quarkus tests. Also validate the optional
  `pgadmin` and `ollama` services and volumes when changing their commented
  blocks.
- **Build:** `scripts/build.sh` via `make build` — host-platform images into the
  local image store (`docker buildx build --load`, or plain `docker build`
  without buildx).
- **Release:** `scripts/release.sh` via `make release` — one `docker buildx
  build --platform linux/amd64,linux/arm64 --push` per Dockerfile with all of
  its tags; nothing is pushed from the local image store. It refuses up front
  any version `make tag` would refuse (anything but `X.Y.Z`, optionally prefixed
  `v` and followed by `rcN` or `-rcN`, which covers `-SNAPSHOT`), and fails
  before testing if the current buildx builder lacks either platform (the
  `docker` driver also needs the containerd image store) or
  `make check-base-images` (which needs `keytool` on `PATH` and HTTPS to Docker
  Hub outside Docker's proxy and login) fails. It
  also refuses a `package.json`, `pnpm-lock.yaml` or `pnpm-workspace.yaml` that
  differs from HEAD,
  both before the tests and again right before packaging, so the images ship
  the committed lockfile (`scripts/lib/frontend.sh`). A cache-only
  multi-platform build of each Dockerfile runs before the git tag, so only a
  push can fail after it. Helpers shared with `make build` live in
  `scripts/lib/images.sh`.
- Named volume `aimathtutor_keys` mounted at `/etc/aimathtutor/keys`; property
  `app.security.encryption-key-file=/etc/aimathtutor/keys/encryption.key`.
- **Back up the key volume.** Losing the key makes all encrypted data
  permanently unrecoverable.
