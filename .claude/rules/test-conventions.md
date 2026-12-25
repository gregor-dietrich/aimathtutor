---
description: "Use when writing, modifying, or reviewing tests. Covers unit vs integration tests, mocking, naming, test isolation, and the encryption test pattern."
paths:
  - "src/test/**"
---

# Test Conventions

The test-specific rules in `AGENTS.md` (`RateLimitServiceTest`,
`LoginAttemptServiceTest`, `ForeignKeyIndexIT`) and the AI test profile
(`ai-providers.md`) still apply.

## Unit and integration tests

- A test that needs CDI is a `@QuarkusTest`; pure logic (utilities, DTOs) is
  plain JUnit 5. Every `@QuarkusTest`, `*Test` or `*IT`, boots the app against
  the PostgreSQL that Dev Services starts, with Flyway migrating it, so those
  tests need Docker; plain JUnit tests do not.
- **`*Test`** classes run under `make test` (surefire). **`*IT`** classes run
  only under failsafe, with `MAVEN_ARGS=-DskipITs=false make test`, as CI does.
- One class or method: `./mvnw test -Dtest=AiTutorServiceTest[#method]`. A
  bare `./mvnw` needs the `.devkit` link, which any `make` target creates.

## Mocking

- Replace a CDI bean with Quarkus's `@InjectMock` (`quarkus-junit-mockito`),
  and stub with `Mockito.when(...)`.
- To keep a bean real and stub only some of its methods, use `@InjectSpy`, and
  stub with `Mockito.doReturn(...)`/`doThrow(...)`: `Mockito.when(spy.m())`
  runs the real `m()` while stubbing it.
- Mock AI providers at the JAX-RS client (`AbstractJaxRsAiServiceTest` mocks
  `Client`, `WebTarget` and `Invocation.Builder`), or run with
  `ai.tutor.provider=mock` / `ai.tutor.enabled=false`; no test calls a real AI
  API.
- No test resolves a real host name: the test-scope `TestHostResolver` replaces
  `HostResolver` in every `@QuarkusTest`. A class needing specific answers or
  interaction checks uses `@InjectMock HostResolver`.

## Naming

Methods are mostly `testMethodName` or `testMethodName_context`; some larger
classes use behaviour names (`shouldLockOutAfterMaxFailedAttempts`). Most
classes add a `@DisplayName` sentence.

## Isolation

- A test that writes to the database rolls back with `@TestTransaction`,
  unless it needs the commit itself (next bullet). One that must observe state
  after its write rolls back can run the write in
  `QuarkusTransaction.requiringNew()`, mark it `setRollbackOnly()`, and assert
  that the `QuarkusTransactionException` reporting the rollback has a
  `jakarta.transaction.RollbackException` as its cause: a failed assertion
  inside the transaction is reported as that exception's cause instead.
- A test that needs the commit itself runs with no test transaction: inside
  one, or inside a rollback-only one, the service would join it, and nothing it
  does would commit. That covers a service called as a view calls it, so that
  its own transaction commits or fails as in production; work that runs only
  after a commit, such as an eviction; and writes that race in separate
  transactions. Such a test cleans up afterwards, in a `finally` or an
  `@AfterEach`: it deletes the rows it created, which carry unique identifiers
  (next bullet), and restores any existing row it changed.
  Tests that can only write the fixed AI setting keys, such as
  `AiConfigResetTest`, snapshot and restore them through `AiConfigTestSupport`.
- Where state outlives the test, use unique identifiers (`UUID.randomUUID()`,
  or ULIDs via `UlidUtil`), never fixed strings: in-memory state of
  `@ApplicationScoped` services (as in `RateLimitServiceTest`), and data a test
  commits.

## Encryption tests

`EncryptionIT` asserts on what is stored, not on what the entity returns:
inject `DataSource`, read the raw column over JDBC, and check the versioned
envelope (`1|...`) and the blind index, rolling back with `@TestTransaction`
where the test writes. Its one test that deliberately passes `null` to a
non-null parameter carries `@SuppressWarnings("NullAway")` on that method, as
every test does: no test class carries the suppression at class level.
