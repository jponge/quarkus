package io.quarkus.mutiny.deployment.test;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Executor;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import org.jboss.shrinkwrap.api.asset.StringAsset;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusExtensionTest;
import io.smallrye.context.impl.Contextualized;
import io.smallrye.mutiny.Multi;
import io.smallrye.mutiny.Uni;
import io.smallrye.mutiny.infrastructure.CallbackDecorator;
import io.smallrye.mutiny.infrastructure.ExecutorConfiguration;
import io.smallrye.mutiny.infrastructure.Infrastructure;
import io.smallrye.mutiny.infrastructure.MultiInterceptor;
import io.smallrye.mutiny.infrastructure.UniInterceptor;

/**
 * Checks that Mutiny providers registered in {@code META-INF/services} are applied without
 * {@link java.util.ServiceLoader} running at application startup or on first use of Mutiny.
 */
public class MutinyServiceLoaderBypassTest {

    static final Queue<String> INSTANTIATIONS_BY_SERVICE_LOADER = new ConcurrentLinkedQueue<>();
    static final Queue<String> INSTANTIATIONS = new ConcurrentLinkedQueue<>();

    @RegisterExtension
    static final QuarkusExtensionTest config = new QuarkusExtensionTest()
            .withApplicationRoot((jar) -> jar
                    .addClasses(SpyUniInterceptor.class, SpyMultiInterceptor.class, SpyCallbackDecorator.class,
                            SpyExecutorConfiguration.class)
                    .addAsResource(new StringAsset(SpyUniInterceptor.class.getName()),
                            "META-INF/services/" + UniInterceptor.class.getName())
                    .addAsResource(new StringAsset(SpyMultiInterceptor.class.getName()),
                            "META-INF/services/" + MultiInterceptor.class.getName())
                    .addAsResource(new StringAsset(SpyCallbackDecorator.class.getName()),
                            "META-INF/services/" + CallbackDecorator.class.getName())
                    .addAsResource(new StringAsset(SpyExecutorConfiguration.class.getName()),
                            "META-INF/services/" + ExecutorConfiguration.class.getName()));

    @Test
    public void providersAreNotInstantiatedByServiceLoader() {
        exerciseMutiny();

        assertThat(INSTANTIATIONS_BY_SERVICE_LOADER)
                .as("providers instantiated by java.util.ServiceLoader")
                .isEmpty();
    }

    @Test
    public void providersFromServiceFilesAreApplied() {
        int uniCreations = SpyUniInterceptor.CREATIONS.get();
        int multiCreations = SpyMultiInterceptor.CREATIONS.get();
        int decorations = SpyCallbackDecorator.DECORATIONS.get();

        exerciseMutiny();

        assertThat(SpyUniInterceptor.CREATIONS.get()).as("Uni interceptor calls").isGreaterThan(uniCreations);
        assertThat(SpyMultiInterceptor.CREATIONS.get()).as("Multi interceptor calls").isGreaterThan(multiCreations);
        assertThat(SpyCallbackDecorator.DECORATIONS.get()).as("callback decorator calls").isGreaterThan(decorations);
        assertThat(INSTANTIATIONS).contains(SpyUniInterceptor.class.getName(), SpyMultiInterceptor.class.getName(),
                SpyCallbackDecorator.class.getName());
    }

    @Test
    public void executorConfigurationProviderIsNotUsed() {
        exerciseMutiny();

        assertThat(INSTANTIATIONS).doesNotContain(SpyExecutorConfiguration.class.getName());
    }

    @Test
    public void contextPropagationDecoratorIsApplied() {
        Supplier<String> supplier = () -> "hello";

        assertThat(Infrastructure.decorate(supplier)).isInstanceOf(Contextualized.class);
    }

    private static void exerciseMutiny() {
        assertThat(Uni.createFrom().item("hello").map(String::toUpperCase).await().indefinitely()).isEqualTo("HELLO");
        assertThat(Multi.createFrom().items(1, 2, 3).map(i -> i * 2).collect().asList().await().indefinitely())
                .containsExactly(2, 4, 6);
        assertThat(Uni.createFrom().item("hello").emitOn(Infrastructure.getDefaultExecutor()).await().indefinitely())
                .isEqualTo("hello");
    }

    static void recordInstantiation(Object provider) {
        String name = provider.getClass().getName();
        INSTANTIATIONS.add(name);
        boolean byServiceLoader = StackWalker.getInstance()
                .walk(frames -> frames.anyMatch(frame -> frame.getClassName().startsWith("java.util.ServiceLoader")));
        if (byServiceLoader) {
            INSTANTIATIONS_BY_SERVICE_LOADER.add(name);
        }
    }

    public static class SpyUniInterceptor implements UniInterceptor {

        static final AtomicInteger CREATIONS = new AtomicInteger();

        public SpyUniInterceptor() {
            recordInstantiation(this);
        }

        @Override
        public <T> Uni<T> onUniCreation(Uni<T> uni) {
            CREATIONS.incrementAndGet();
            return uni;
        }
    }

    public static class SpyMultiInterceptor implements MultiInterceptor {

        static final AtomicInteger CREATIONS = new AtomicInteger();

        public SpyMultiInterceptor() {
            recordInstantiation(this);
        }

        @Override
        public <T> Multi<T> onMultiCreation(Multi<T> multi) {
            CREATIONS.incrementAndGet();
            return multi;
        }
    }

    public static class SpyCallbackDecorator implements CallbackDecorator {

        static final AtomicInteger DECORATIONS = new AtomicInteger();

        public SpyCallbackDecorator() {
            recordInstantiation(this);
        }

        @Override
        public <I, O> java.util.function.Function<I, O> decorate(java.util.function.Function<I, O> function) {
            DECORATIONS.incrementAndGet();
            return function;
        }
    }

    public static class SpyExecutorConfiguration implements ExecutorConfiguration {

        public SpyExecutorConfiguration() {
            recordInstantiation(this);
        }

        @Override
        public Executor getDefaultWorkerExecutor() {
            return ForkJoinPool.commonPool();
        }
    }
}
