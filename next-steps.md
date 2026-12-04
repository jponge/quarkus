# Mutiny without ServiceLoader: limitations and next steps

Quarkus configures Mutiny with a single `Infrastructure.configure(..)` call at static init.
The interceptors and callback decorators are discovered from `META-INF/services` at build time, or registered with `MutinyInterceptorBuildItem`.
This depends on a Mutiny release that contains `Infrastructure.configure(InfrastructureConfiguration)`.

## Before merging

- Replace `mutiny.version` `999-SNAPSHOT` in `bom/application/pom.xml` with the released Mutiny version.
- Do not commit `mise.toml` at the repository root (untracked, unrelated).

## Quarkus: known limitations

1. **Ordering is not enforced.**
   The `io.quarkus.mutiny.static-init` service has no ordering edge to other static-init code (`ServiceGraphBuilder` gives pure service nodes no step-graph edges).
   If some code uses Mutiny before `configure()` runs, Mutiny falls back to `ServiceLoader` and `configure()` then replaces the result.
   Behaviour stays correct, but the boot-time saving is lost and nothing detects it.
   No checked application hit this: `integration-tests/rest-client-reactive`, and a 13-extension application in JVM and native mode.
   Options: a Mutiny-side signal that the fallback happened (e.g. `isConfigured()` or a log), partial ordering edges (`.before(..)`, a build item consumed by Mutiny-using static-init steps), or a spy-provider check in a multi-extension integration test.
2. **Build-item classes are only partly checked at build time.**
   Classes from `MutinyInterceptorBuildItem` are not filtered with `QuarkusClassLoader.isClassPresentAtRuntime`, so a deployment-only class passes the build and fails at startup with `NoClassDefFoundError`.
   The public no-argument constructor is also only checked at startup.
3. **Service-file entries for classes absent at runtime are skipped silently.**
   `ServiceLoader` used to fail with `ServiceConfigurationError`. Consider a debug log.
4. **Undocumented behaviour changes.**
   - `ExecutorConfiguration` providers are no longer used.
   - An unknown interceptor class registered through the build item now fails the build.
   - Interceptors with the same ordinal can run in a different (deterministic) order than with `ServiceLoader`.
   - `-Dmutiny.disableCallBackDecorators` is read at static init, which is build time for native executables (as with Mutiny's own static field before).
5. **Not tested.**
   The runtime-presence filter, the de-duplication of classes registered more than once, and dev-mode restarts.
   Native mode is covered only by `integration-tests/rest-client-reactive`.
6. **Not measured.** The boot-time gain.
7. **Build item design.**
   The interceptor type is a `Class` token validated at runtime, and the allowed types are listed twice (`MutinyProcessor`, `MutinyInterceptorBuildItem`).
   There is no way to exclude or replace a discovered provider (e.g. the context propagation decorator), or to register a configured instance.

## Mutiny

Done in the Mutiny worktree (`feat-infra-rework-optimizations`), not committed:

- `reload()` restored to the 3.x semantics: it no longer replaces and shuts down the default executor, and no longer resets the caller thread blocking check supplier. Test: `InfrastructureTest.reloadKeepsExecutorAndBlockingSupplier`.

Known limitations, not fixed by decision:

- **Concurrent first use without `configure()` is not thread-safe.**
  The lazy initialization of the default executor and of the interceptor arrays is a plain check-then-act on non-volatile fields.
  Concurrent first use can create executors that another thread then shuts down, and a lazy `ServiceLoader` lookup can overwrite what `configure()` installed.
  Reproduced on the unfixed code: 183/300 runs with distinct executors, 209 executors returned already shut down, 57/500 configured interceptors lost.
  Mutiny 3.x did this initialization in the static initializer, which the JVM makes thread-safe.
  A lock is not wanted in `Infrastructure`; a lock-free option is the holder-class idiom.
- **Buffer-size system properties are read once** (`mutiny.buffer-size.xs`, `mutiny.buffer-size.s`).
  In a native executable initialized at build time, a runtime `-D` value is ignored.
  A malformed value fails the static initializer, which breaks `Infrastructure` for the rest of the process.

Worth considering:

- Javadoc for `configure()`.
- When `configure()` replaces an executor that Mutiny created itself, shut it down (it currently uses `shutdownPrevious=false`).
- `configure()` without an executor eagerly creates a cached thread pool, which Quarkus replaces at runtime init: wasted work, and part of the native image heap.
- `InfrastructureConfiguration`: accept `List<? extends ..>`, reject `null` elements.
- "An unset list means no interceptors" silently drops context propagation for an integrator that only sets the executor.
  "Lists always replace" rules out a two-phase setup (interceptors at static init, executor later).
- Document that `configure()` ignores `mutiny.disableCallBackDecorators` and `ExecutorConfiguration` providers.
- Add tests for the interplay between `configure()` and `mutiny.disableCallBackDecorators`.
