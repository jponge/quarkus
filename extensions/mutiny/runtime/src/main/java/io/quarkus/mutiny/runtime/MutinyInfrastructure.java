package io.quarkus.mutiny.runtime;

import java.util.concurrent.ScheduledExecutorService;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;

import org.jboss.logging.Logger;

import io.smallrye.mutiny.infrastructure.CallbackDecorator;
import io.smallrye.mutiny.infrastructure.Infrastructure;
import io.smallrye.mutiny.infrastructure.MultiInterceptor;
import io.smallrye.mutiny.infrastructure.UniInterceptor;

/**
 * Utility methods for configuring the Mutiny {@link Infrastructure} during application startup.
 */
public class MutinyInfrastructure {

    /**
     * The prefix used by Vert.x event loop thread names.
     */
    public static final String VERTX_EVENT_LOOP_THREAD_PREFIX = "vert.x-eventloop-thread-";

    private static final Logger log = Logger.getLogger(MutinyInfrastructure.class);

    private static final Consumer<Throwable> DROPPED_EXCEPTION_HANDLER = new Consumer<>() {
        @Override
        public void accept(Throwable throwable) {
            log.error("Mutiny had to drop the following exception", throwable);
        }
    };

    /*
     * So far all threads and Vert.x worker threads can block, but Vert.x event-loop threads must not block.
     * It is safe to detect Vert.x event-loop threads by naming convention.
     *
     * It also avoids adding a dependency of this extension on the Vert.x APIs to check if we are
     * calling from a Vert.x event-loop context / thread.
     */
    private static final BooleanSupplier CAN_CALLER_THREAD_BE_BLOCKED_SUPPLIER = new BooleanSupplier() {
        @Override
        public boolean getAsBoolean() {
            return !Thread.currentThread().getName().startsWith(VERTX_EVENT_LOOP_THREAD_PREFIX);
        }
    };

    private static final Infrastructure.OperatorLogger OPERATOR_LOGGER = new Infrastructure.OperatorLogger() {
        @Override
        public void log(String identifier, String event, Object value, Throwable failure) {
            String msg = identifier + " | ";
            if (failure != null) {
                msg = msg + event + "(" + failure.getClass() + "(" + failure.getMessage() + "))";
            } else if (value != null) {
                msg = msg + event + "(" + value + ")";
            } else {
                msg = msg + event + "()";
            }
            MutinyInfrastructure.log.info(msg);
        }
    };

    /**
     * Holds the build-time-generated interceptor factory.
     * Set at STATIC_INIT (baked into the native image heap), read at INFRASTRUCTURE.
     */
    private static volatile MutinyInterceptorFactory factory;

    /**
     * Called at STATIC_INIT to register the generated interceptor factory.
     * In native mode, the factory instance is baked into the image heap.
     */
    public static void setFactory(MutinyInterceptorFactory factory) {
        MutinyInfrastructure.factory = factory;
    }

    /**
     * Bootstrap the Mutiny infrastructure with all configuration in one atomic call.
     * <p>
     * The interceptor factory must have been set via {@link #setFactory} before calling this method.
     *
     * @param executor the Quarkus-managed executor
     * @param overflowBufferSize default buffer size for Multi overflow strategy
     * @param bufferSizeXs extra-small internal buffer size
     * @param bufferSizeS small internal buffer size
     */
    public static void bootstrap(
            ScheduledExecutorService executor,
            int overflowBufferSize,
            int bufferSizeXs,
            int bufferSizeS) {

        MutinyInterceptorFactory interceptorFactory = factory;
        if (interceptorFactory == null) {
            throw new IllegalStateException("MutinyInterceptorFactory was not set at STATIC_INIT");
        }

        Infrastructure.bootstrap(
                executor,
                DROPPED_EXCEPTION_HANDLER,
                CAN_CALLER_THREAD_BE_BLOCKED_SUPPLIER,
                OPERATOR_LOGGER,
                new Supplier<UniInterceptor[]>() {
                    @Override
                    public UniInterceptor[] get() {
                        return interceptorFactory.uniInterceptors();
                    }
                },
                new Supplier<MultiInterceptor[]>() {
                    @Override
                    public MultiInterceptor[] get() {
                        return interceptorFactory.multiInterceptors();
                    }
                },
                new Supplier<CallbackDecorator[]>() {
                    @Override
                    public CallbackDecorator[] get() {
                        return interceptorFactory.callbackDecorators();
                    }
                },
                null,
                overflowBufferSize, bufferSizeXs, bufferSizeS);
    }
}
