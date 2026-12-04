package io.quarkus.mutiny.deployment.test;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.builder.BuildChainBuilder;
import io.quarkus.builder.BuildContext;
import io.quarkus.builder.BuildStep;
import io.quarkus.mutiny.deployment.MutinyInterceptorBuildItem;
import io.quarkus.test.QuarkusExtensionTest;
import io.smallrye.mutiny.Multi;
import io.smallrye.mutiny.Uni;
import io.smallrye.mutiny.groups.UniCreate;
import io.smallrye.mutiny.infrastructure.CallbackDecorator;
import io.smallrye.mutiny.infrastructure.Infrastructure;
import io.smallrye.mutiny.infrastructure.MultiInterceptor;
import io.smallrye.mutiny.infrastructure.UniInterceptor;

/**
 * Checks that interceptors registered with {@link MutinyInterceptorBuildItem} are applied, in ordinal order.
 */
public class MutinyInterceptorBuildItemTest {

    static final Queue<String> UNI_INTERCEPTOR_CALLS = new ConcurrentLinkedQueue<>();
    static volatile Thread recordingThread;

    @RegisterExtension
    static final QuarkusExtensionTest config = new QuarkusExtensionTest()
            .withApplicationRoot((jar) -> jar
                    .addClasses(FirstUniInterceptor.class, SecondUniInterceptor.class, CountingMultiInterceptor.class,
                            CountingCallbackDecorator.class))
            .addBuildChainCustomizer(buildCustomizer());

    static Consumer<BuildChainBuilder> buildCustomizer() {
        return new Consumer<BuildChainBuilder>() {

            @Override
            public void accept(BuildChainBuilder builder) {
                builder.addBuildStep(new BuildStep() {

                    @Override
                    public void execute(BuildContext context) {
                        // registered in reverse ordinal order to check that the interceptors are sorted
                        context.produce(new MutinyInterceptorBuildItem(UniInterceptor.class,
                                SecondUniInterceptor.class.getName()));
                        context.produce(new MutinyInterceptorBuildItem(UniInterceptor.class,
                                FirstUniInterceptor.class.getName()));
                        context.produce(new MutinyInterceptorBuildItem(MultiInterceptor.class,
                                CountingMultiInterceptor.class.getName()));
                        context.produce(new MutinyInterceptorBuildItem(CallbackDecorator.class,
                                CountingCallbackDecorator.class.getName()));
                    }
                }).produces(MutinyInterceptorBuildItem.class).build();
            }
        };
    }

    @Test
    public void uniInterceptorsAreAppliedInOrdinalOrder() {
        // the static initializer of UniCreate creates a Uni, so initialize it before recording
        UniCreate uniCreate = Uni.createFrom();
        UNI_INTERCEPTOR_CALLS.clear();
        recordingThread = Thread.currentThread();
        try {
            uniCreate.item("hello");
        } finally {
            recordingThread = null;
        }

        assertThat(List.copyOf(UNI_INTERCEPTOR_CALLS)).containsExactly("first", "second");
    }

    @Test
    public void multiInterceptorIsApplied() {
        int before = CountingMultiInterceptor.CREATIONS.get();

        Multi.createFrom().items(1, 2).collect().asList().await().indefinitely();

        assertThat(CountingMultiInterceptor.CREATIONS.get()).isGreaterThan(before);
    }

    @Test
    public void callbackDecoratorIsApplied() {
        int before = CountingCallbackDecorator.DECORATIONS.get();
        Supplier<String> supplier = () -> "hello";

        Infrastructure.decorate(supplier);

        assertThat(CountingCallbackDecorator.DECORATIONS.get()).isGreaterThan(before);
    }

    public static class FirstUniInterceptor implements UniInterceptor {

        @Override
        public int ordinal() {
            return 1;
        }

        @Override
        public <T> Uni<T> onUniCreation(Uni<T> uni) {
            recordUniInterceptorCall("first");
            return uni;
        }
    }

    public static class SecondUniInterceptor implements UniInterceptor {

        @Override
        public int ordinal() {
            return 2;
        }

        @Override
        public <T> Uni<T> onUniCreation(Uni<T> uni) {
            recordUniInterceptorCall("second");
            return uni;
        }
    }

    static void recordUniInterceptorCall(String name) {
        // only record the calls made by the test thread, not by Uni instances created by Quarkus on other threads
        if (Thread.currentThread() == recordingThread) {
            UNI_INTERCEPTOR_CALLS.add(name);
        }
    }

    public static class CountingMultiInterceptor implements MultiInterceptor {

        static final AtomicInteger CREATIONS = new AtomicInteger();

        @Override
        public <T> Multi<T> onMultiCreation(Multi<T> multi) {
            CREATIONS.incrementAndGet();
            return multi;
        }
    }

    public static class CountingCallbackDecorator implements CallbackDecorator {

        static final AtomicInteger DECORATIONS = new AtomicInteger();

        @Override
        public <T> Supplier<T> decorate(Supplier<T> supplier) {
            DECORATIONS.incrementAndGet();
            return supplier;
        }

        @Override
        public <I, O> Function<I, O> decorate(Function<I, O> function) {
            DECORATIONS.incrementAndGet();
            return function;
        }
    }
}
