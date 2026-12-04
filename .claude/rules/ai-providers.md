---
description: "Use when writing, modifying, or reviewing the AI provider layer (Google, OpenAI, Ollama, mock) or its tests. Covers the class layout, retry and timeout handling, configuration and keys, the OpenAI request parameters and finish-reason handling."
paths:
  - "src/main/java/de/vptr/aimathtutor/service/ai/**"
  - "src/main/java/de/vptr/aimathtutor/exception/*ProviderException.java"
  - "src/main/java/de/vptr/aimathtutor/dto/{Google,OpenAi,Ollama}*Dto.java"
  - "src/test/java/de/vptr/aimathtutor/service/ai/**"
  - "src/test/java/de/vptr/aimathtutor/util/RetryAnnotationVerifier.java"
  - "src/test/java/de/vptr/aimathtutor/dto/{Google,OpenAi,Ollama}*Test.java"
---

# AI Providers

- **Layout:** `service/ai/` holds the REST-calling services (`GoogleService`,
  `OpenAiService`, `OllamaService`) on the shared base
  `AbstractProviderService`. `service/ai/provider/` holds the
  `ProviderInterface` implementations: the Google, OpenAI and Ollama providers
  extend `AbstractProvider`, and `MockProvider` implements the interface
  directly.
- **Retry:** each content-generating method (`generateContent`,
  `generateJsonContent`) carries
  `@Retry(..., abortOn = NonRetryableProviderException.class)` with the
  `AppConstants.RETRY_*` values; health checks such as
  `OllamaService.isAvailable()` do not retry. Throw `ProviderException` for a
  transient failure and `NonRetryableProviderException` for one a retry cannot
  fix (missing key, blocked content, misconfiguration). The shared
  `ProviderException.httpFailure` factory classifies HTTP 400–499 as permanent
  except 408 and 429; every other status (5xx, but also 1xx–3xx) and transport
  failures remain retryable.
  Both HTTP exception categories preserve the provider, status and message.
- **Timeouts** are set on the JAX-RS client that `AbstractProviderService`
  builds, from `getConnectTimeoutSeconds()`/`getReadTimeoutSeconds()`; the
  code uses no `@Timeout`.
- **Test profile:** `application.properties` zeroes `maxRetries` and `delay`
  per method under `%test.<fully.qualified.Class>/<method>/Retry/`. A new
  `@Retry` method needs its own pair there, or its failing tests wait out every
  retry.
- **Configuration:** model, temperature, max tokens and prompts are DB-backed
  through `AiConfigService` (Admin Settings UI); API keys come only from
  properties (see `AGENTS.md`, "AI Configuration") and never appear in logs or
  error messages.
- **OpenAI request:** `OpenAiRequestDto` leaves out null fields
  (`@JsonInclude(NON_NULL)`), so a parameter is omitted, never sent as `null`.
  It sends `max_completion_tokens`, which replaces the deprecated `max_tokens`,
  and no `temperature`: OpenAI's guide for its newest models says to omit it,
  and whether `gpt-6-luna` takes one was not checked.
- **Finish reasons:** `OpenAiService` and `GoogleService` refuse a reply whose
  finish reason is not on their response DTO's allow-list, through
  `AbstractProviderService.refusedFinish`. It is a
  `NonRetryableProviderException`, so it is neither retried nor answered by the
  mock provider. A value a provider adds later is refused until it is listed; a
  missing reason passes. A token-limit stop (OpenAI `length`, Google
  `MAX_TOKENS` or `CONTINUATION`, Ollama `done_reason` `length`) is logged at
  WARN before the empty-reply check, and its text is shown. Ollama replies are
  never refused for their `done_reason`.
