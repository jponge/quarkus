package io.quarkus.mutiny.deployment.test;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.logging.Handler;
import java.util.logging.LogManager;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.mutiny.runtime.MutinyInfrastructure;
import io.quarkus.test.QuarkusExtensionTest;
import io.smallrye.mutiny.Multi;
import io.smallrye.mutiny.Uni;
import io.smallrye.mutiny.infrastructure.Infrastructure;
import io.smallrye.mutiny.subscription.Cancellable;

public class MutinyTest {

    @RegisterExtension
    static final QuarkusExtensionTest config = new QuarkusExtensionTest()
            .withApplicationRoot((jar) -> jar
                    .addClasses(BeanUsingMutiny.class));

    @Inject
    BeanUsingMutiny bean;

    @Test
    public void testUni() {
        String s = bean.greeting().await().indefinitely();
        assertThat(s).isEqualTo("hello");
    }

    @Test
    public void testMulti() {
        List<String> list = bean.stream().collect().asList().await().indefinitely();
        assertThat(list).containsExactly("hello", "world");
    }

    @Test
    public void testDroppedException() {
        TestingJulHandler julHandler = new TestingJulHandler();
        Logger logger = LogManager.getLogManager().getLogger("io.quarkus.mutiny.runtime.MutinyInfrastructure");
        logger.addHandler(julHandler);

        AtomicReference<String> item = new AtomicReference<>();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Cancellable cancellable = bean.droppedException().subscribe().with(item::set, failure::set);
        cancellable.cancel();

        assertThat(item.get()).isNull();
        assertThat(failure.get()).isNull();

        assertThat(julHandler.logRecords).hasSize(1);
        LogRecord logRecord = julHandler.logRecords.get(0);
        assertThat(logRecord.getMessage()).contains("Mutiny had to drop the following exception");
        Throwable thrown = logRecord.getThrown();
        assertThat(thrown).isInstanceOf(IOException.class);
        assertThat(thrown.getMessage()).isEqualTo("boom");
    }

    @Test
    public void testAllowedUniBlocking() {
        String str = Uni.createFrom().item("ok").await().indefinitely();
        assertThat(str).isEqualTo("ok");
    }

    @Test
    public void testForbiddenUniBlocking() throws InterruptedException {
        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<String> item = new AtomicReference<>();
        AtomicReference<Throwable> throwable = new AtomicReference<>();

        new Thread(() -> {
            try {
                String str = Uni.createFrom().item("ok").await().indefinitely();
                item.set(str);
            } catch (Throwable err) {
                throwable.set(err);
            }
            latch.countDown();
        }, MutinyInfrastructure.VERTX_EVENT_LOOP_THREAD_PREFIX + "0").start();

        assertThat(latch.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(item.get()).isNull();

        Throwable exception = throwable.get();
        assertThat(exception).isNotNull()
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("The current thread cannot be blocked");
    }

    @Test
    public void testOperatorLogging() {
        TestingJulHandler julHandler = new TestingJulHandler();
        Logger logger = LogManager.getLogManager().getLogger("io.quarkus.mutiny.runtime.MutinyInfrastructure");
        logger.addHandler(julHandler);

        AtomicReference<String> value = new AtomicReference<>();
        bean.loggingOperator().subscribe().with(value::set);

        assertThat(value.get()).isEqualTo("HELLO");

        assertThat(julHandler.logRecords).hasSize(2);
        assertThat(julHandler.logRecords.get(0).getMessage()).isEqualTo("check.0 | onSubscribe()");
        assertThat(julHandler.logRecords.get(1).getMessage()).isEqualTo("check.0 | onItem(HELLO)");
    }

    @Test
    public void testContextPropagationCancelsUpstream() {
        // See https://github.com/quarkusio/quarkus/issues/50513
        CompletableFuture<String> cf = new CompletableFuture<>();
        // we want to make sure that Infrastructure.setCompletableFutureWrapper uses .copy() in
        // order to create a CF wrapper that forwards cancel upstream, which is what
        // subscribeAsCompletionStage() calls.
        // That cancel is then forwarded to the Uni, which is then forwarded to the original CF
        Uni.createFrom().completionStage(cf).subscribeAsCompletionStage().cancel(true);

        assertThat(cf.isCancelled()).isTrue();
        assertThat(cf.isDone()).isTrue();
        assertThat(cf.isCompletedExceptionally()).isTrue();
    }

    @ApplicationScoped
    public static class BeanUsingMutiny {

        public Uni<String> greeting() {
            return Uni.createFrom().item(() -> "hello")
                    .emitOn(Infrastructure.getDefaultExecutor());
        }

        public Multi<String> stream() {
            return Multi.createFrom().items("hello", "world")
                    .emitOn(Infrastructure.getDefaultExecutor());
        }

        public Uni<String> droppedException() {
            return Uni.createFrom()
                    .<String> emitter(uniEmitter -> {
                        // Do not emit anything
                    })
                    .onCancellation().call(() -> Uni.createFrom().failure(new IOException("boom")));
        }

        public Uni<String> loggingOperator() {
            return Uni.createFrom().item("hello")
                    .onItem().transform(String::toUpperCase)
                    .log("check");
        }
    }

    private static class TestingJulHandler extends Handler {

        private final ArrayList<LogRecord> logRecords = new ArrayList<>();

        public ArrayList<LogRecord> getLogRecords() {
            return logRecords;
        }

        @Override
        public void publish(LogRecord record) {
            logRecords.add(record);
        }

        @Override
        public void flush() {
            // Do nothing
        }

        @Override
        public void close() throws SecurityException {
            // Do nothing
        }
    }
}
