# Mutiny Infrastructure Bootstrap — Performance Impact

## Context

This change replaces Mutiny's lazy, ServiceLoader-based infrastructure initialization
with an explicit `Infrastructure.bootstrap(BootstrapConfiguration)` call at Quarkus
startup. Interceptors and decorators are discovered at build time from
`META-INF/services/` files. A Gizmo 2 generated factory class instantiates them via
direct constructor calls, avoiding runtime reflection. The factory is created at
STATIC_INIT (baked into the native image heap) and consumed at INFRASTRUCTURE phase
when the Quarkus-managed executor is available.

## Test Application

**resteasy-jackson integration test** — a representative Quarkus REST application with
Jackson serialization, Vert.x HTTP layer, SmallRye OpenAPI, and a transitive Mutiny
dependency through the Vert.x stack.

## Environment

| Component | Version |
|-----------|---------|
| CPU | Apple M4 Pro |
| RAM | 48 GB |
| OS | macOS 27.2.1 (Darwin 27.2.0) |
| JDK | OpenJDK 21.0.11 LTS |
| Native | Mandrel 25.0.5 (GraalVM CE) |
| Quarkus | 999-SNAPSHOT (main @ 37dc89d) |
| Mutiny (before) | 3.3.2 |
| Mutiny (after) | 999-SNAPSHOT (feat/infra-bypass @ b70c1c5) |

## Methodology

Each configuration (before/after) was measured in isolation during the same session
on the same machine, with no other CPU-intensive processes running. The measurement
sequence was:

1. **Full build**: `just build-fast` (clean install of the entire Quarkus tree,
   skipping tests and docs) to ensure all modules are consistent.
2. **Package**: `mvn clean package` of the integration test module with the Quarkus
   Maven plugin producing the application artifact (JVM uber-jar or native binary).
3. **Measurement loop** (100 iterations per mode per configuration):
   - Start the application as a foreground process.
   - Poll stdout every 100ms for the `started in` log line.
   - Once detected, wait 500ms for RSS to settle.
   - Capture startup time (from the log line, converted to ms) and RSS
     (`ps -o rss= -p $PID`).
   - Send SIGTERM, wait for clean shutdown, pause 1 second before the next iteration.
4. **Statistics**: min, 5th/25th/50th/75th/95th percentiles, max, arithmetic mean,
   and sample standard deviation. The median (p50) is the primary comparison metric;
   the standard deviation quantifies run-to-run variance.

The before/after measurements used the same JVM jar or native binary path.
Switching between configurations required a full stash/restore of code changes,
a Mutiny version change in the BOM, and a full `just build-fast` rebuild.

**What changed between configurations**: the Mutiny library version (3.3.2 →
999-SNAPSHOT with the `BootstrapConfiguration` API) and the Quarkus Mutiny extension
code (new processor, runtime classes, generated factory). No other Quarkus module
was modified.

## Results

### JVM Mode (n=100 per configuration)

| Metric | Before | After | Delta | Change |
|--------|--------|-------|-------|--------|
| Startup (p50, ms) | 417 | 409 | **−8** | **−1.9%** |
| Startup (mean ± sd, ms) | 419.4 ± 7.3 | 410.6 ± 9.0 | −8.8 | −2.1% |
| Startup (p5, ms) | 411 | 399 | −12 | −2.9% |
| Startup (p95, ms) | 436 | 430 | −6 | −1.4% |
| Startup (min, ms) | 406 | 396 | −10 | −2.5% |
| RSS (mean ± sd, KB) | 149,937 ± 6,027 | 151,771 ± 7,050 | +1,834 | +1.2% |

The 8ms median improvement is consistent across the distribution (p5 through p95)
and exceeds one standard deviation of the baseline, indicating a real effect rather
than noise. The improvement comes from bypassing ServiceLoader's classpath scanning
and avoiding the creation of a throwaway executor pool.

The small RSS increase (+1.2%) is within the natural variance of JVM heap sizing
and is not statistically significant given the standard deviations.

### Native Mode (n=100 per configuration)

| Metric | Before | After | Delta | Change |
|--------|--------|-------|-------|--------|
| Startup (p50, ms) | 16 | 16 | **0** | **0%** |
| Startup (mean ± sd, ms) | 16.8 ± 3.8 | 17.4 ± 4.3 | +0.6 | +3.6% |
| Startup (p5, ms) | 14 | 15 | +1 | +7.1% |
| Startup (p95, ms) | 19 | 20 | +1 | +5.3% |
| Startup (min, ms) | 14 | 14 | 0 | 0% |
| RSS (mean ± sd, KB) | 36,067 ± 30 | 35,779 ± 39 | **−288** | **−0.8%** |

Native startup is at parity — identical median, mean within one standard deviation.
RSS decreased by 288KB, likely because the generated factory (baked into the image
heap at STATIC_INIT) replaces the ServiceLoader infrastructure that was previously
initialized lazily at runtime.

## Analysis

**JVM mode** shows a consistent ~8ms improvement (~2%) from eliminating ServiceLoader
classpath scanning for four SPI types and avoiding the creation of a throwaway
`ScheduledExecutorService` that the old code immediately shut down. The improvement
is modest in absolute terms but represents a clean elimination of wasted work.

**Native mode** is at parity. In native images, ServiceLoader is partially
AOT-compiled by GraalVM, so the runtime scanning cost was already minimal. The
generated Gizmo factory (instantiated at STATIC_INIT, baked into the heap) replaces
ServiceLoader's lazy initialization with zero-cost heap reads, but the difference
is not measurable at the ~16ms scale of a full application startup.

The architectural benefits — build-time interceptor control, single atomic
initialization, configurable buffer sizes, and extensibility via
`MutinyInterceptorBuildItem` — are independent of the performance numbers and are
the primary motivation for this change.

## Approaches Evaluated

Three instantiation strategies were benchmarked (20 runs each) before selecting
approach C for the final 100-run campaign:

| Native metric | Baseline | A (Gizmo + runtime reflection) | C (Gizmo + STATIC_INIT) |
|---------------|----------|------|------|
| median (ms) | 17 | 18 | 18 |
| mean (ms) | 17.5 | 19.6 | 19.1 |
| RSS (KB) | 35,623 | 36,138 | 35,793 |

- **A** generates a factory with Gizmo 2 and instantiates it at runtime via one
  `Class.forName()` + `newInstance()`. This requires a `ReflectiveClassBuildItem`,
  adding ~500KB RSS.
- **C** generates the same factory but instantiates it at STATIC_INIT. The factory
  instance is baked into the native image heap. Zero reflection at runtime, lower RSS.
- **C was selected** for the final measurement because it matches the baseline more
  closely in native mode while preserving all architectural benefits.
