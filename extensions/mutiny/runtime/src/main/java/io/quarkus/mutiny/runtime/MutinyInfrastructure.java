package io.quarkus.mutiny.runtime;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ScheduledExecutorService;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

import org.jboss.logging.Logger;

import io.smallrye.mutiny.infrastructure.CallbackDecorator;
import io.smallrye.mutiny.infrastructure.Infrastructure;
import io.smallrye.mutiny.infrastructure.InfrastructureConfiguration;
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

    /**
     * The system property disabling the Mutiny callback decorators, as read by {@link Infrastructure}.
     */
    static final String DISABLE_CALLBACK_DECORATORS_PROPERTY = "mutiny.disableCallBackDecorators";

    /**
     * Configure the Mutiny infrastructure in a single call, so that Mutiny does not look up its interceptors,
     * callback decorators and default executor with {@link java.util.ServiceLoader}.
     * <p>
     * The interceptors and callback decorators are discovered at build time. The callback decorators are not
     * registered when the {@value #DISABLE_CALLBACK_DECORATORS_PROPERTY} system property is {@code true}, as Mutiny
     * does when it uses {@link java.util.ServiceLoader}.
     *
     * @param uniInterceptors the {@link UniInterceptor} classes
     * @param multiInterceptors the {@link MultiInterceptor} classes
     * @param callbackDecorators the {@link CallbackDecorator} classes
     */
    public static void configure(List<Class<? extends UniInterceptor>> uniInterceptors,
            List<Class<? extends MultiInterceptor>> multiInterceptors,
            List<Class<? extends CallbackDecorator>> callbackDecorators) {
        List<CallbackDecorator> decorators;
        if (Boolean.getBoolean(DISABLE_CALLBACK_DECORATORS_PROPERTY)) {
            decorators = List.of();
        } else {
            decorators = instantiate(callbackDecorators);
        }
        Infrastructure.configure(new InfrastructureConfiguration()
                .withUniInterceptors(instantiate(uniInterceptors))
                .withMultiInterceptors(instantiate(multiInterceptors))
                .withCallbackDecorators(decorators)
                .withDroppedExceptionHandler(droppedExceptionHandler())
                .withCanCallerThreadBeBlockedSupplier(threadBlockingChecker())
                .withOperatorLogger(operatorLogger()));
    }

    private static <T> List<T> instantiate(List<Class<? extends T>> classes) {
        List<T> instances = new ArrayList<>(classes.size());
        for (Class<? extends T> clazz : classes) {
            try {
                // like ServiceLoader, require a public no-argument constructor
                instances.add(clazz.getConstructor().newInstance());
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException("Unable to instantiate the Mutiny interceptor " + clazz.getName(), e);
            }
        }
        return instances;
    }

    /**
     * Configure the Mutiny infrastructure to use the given executor as the default executor.
     * The default worker pool is shut down first to prevent a leak.
     *
     * @param executor the executor to use as the default executor (must not be {@code null})
     */
    public static void configureMutinyInfrastructure(ScheduledExecutorService executor) {
        // Mutiny leaks a ScheduledExecutorService if we don't do this
        Infrastructure.getDefaultWorkerPool().shutdown();
        Infrastructure.setDefaultExecutor(executor);
    }

    /**
     * The dropped exception handler, logging the exceptions that Mutiny could not deliver.
     */
    private static Consumer<Throwable> droppedExceptionHandler() {
        Logger logger = Logger.getLogger(MutinyInfrastructure.class);
        return new Consumer<Throwable>() {
            @Override
            public void accept(Throwable throwable) {
                logger.error("Mutiny had to drop the following exception", throwable);
            }
        };
    }

    /**
     * The thread blocking checker, preventing blocking on Vert.x event loop threads.
     */
    private static BooleanSupplier threadBlockingChecker() {
        return new BooleanSupplier() {
            @Override
            public boolean getAsBoolean() {
                /*
                 * So far all threads and Vert.x worker threads can block, but Vert.x event-loop threads must not block.
                 * It is safe to detect Vert.x event-loop threads by naming convention.
                 *
                 * It also avoids adding a dependency of this extension on the Vert.x APIs to check if we are
                 * calling from a Vert.x event-loop context / thread.
                 */
                String threadName = Thread.currentThread().getName();
                return !threadName.startsWith(VERTX_EVENT_LOOP_THREAD_PREFIX);
            }
        };
    }

    /**
     * The operator logger for Mutiny pipeline debugging.
     */
    private static Infrastructure.OperatorLogger operatorLogger() {
        Logger logger = Logger.getLogger(MutinyInfrastructure.class);
        return new Infrastructure.OperatorLogger() {
            @Override
            public void log(String identifier, String event, Object value, Throwable failure) {
                String log = identifier + " | ";
                if (failure != null) {
                    log = log + event + "(" + failure.getClass() + "(" + failure.getMessage() + "))";
                } else if (value != null) {
                    log = log + event + "(" + value + ")";
                } else {
                    log = log + event + "()";
                }
                logger.info(log);
            }
        };
    }
}
