package io.quarkus.mutiny.deployment;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ScheduledExecutorService;

import io.quarkus.bootstrap.classloading.QuarkusClassLoader;
import io.quarkus.core.Phase;
import io.quarkus.core.deployment.service.ServiceRegistrar;
import io.quarkus.deployment.annotations.BuildProducer;
import io.quarkus.deployment.annotations.BuildStep;
import io.quarkus.deployment.builditem.ExecutorBuildItem;
import io.quarkus.deployment.util.ServiceUtil;
import io.quarkus.mutiny.runtime.MutinyInfrastructure;
import io.smallrye.mutiny.infrastructure.CallbackDecorator;
import io.smallrye.mutiny.infrastructure.MultiInterceptor;
import io.smallrye.mutiny.infrastructure.MutinyInterceptor;
import io.smallrye.mutiny.infrastructure.UniInterceptor;

/**
 * Build steps for configuring the Mutiny infrastructure.
 */
public class MutinyProcessor {

    private static final List<Class<? extends MutinyInterceptor>> INTERCEPTOR_TYPES = List.of(UniInterceptor.class,
            MultiInterceptor.class, CallbackDecorator.class);

    /**
     * Configure the Mutiny infrastructure with the application's executor at runtime.
     * <p>
     * The {@code executorBuildItem} parameter is consumed (but not used directly) to ensure
     * that the build step which aliases the executor into the service graph runs before this one.
     *
     * @param reg the service registrar
     * @param executorBuildItem consumed for build-step ordering (the executor value is obtained
     *        via the service graph)
     * @return a build item signaling that Mutiny runtime initialization is complete
     */
    @BuildStep
    @SuppressWarnings("unused")
    MutinyRuntimeInitBuildItem runtimeInit(ServiceRegistrar reg, ExecutorBuildItem executorBuildItem) {
        reg
                .forService("io.quarkus.mutiny.runtime-init")
                .atPhase(Phase.INFRASTRUCTURE)
                .require(ScheduledExecutorService.class)
                .onStart((ctx, executor) -> MutinyInfrastructure.configureMutinyInfrastructure(executor));

        return new MutinyRuntimeInitBuildItem();
    }

    /**
     * Discover the Mutiny interceptors and callback decorators declared in {@code META-INF/services}, so that Mutiny
     * does not look them up with {@link java.util.ServiceLoader} at runtime.
     *
     * @param interceptors the producer of the discovered interceptors
     * @throws IOException if a service file cannot be read
     */
    @BuildStep
    void discoverInterceptors(BuildProducer<MutinyInterceptorBuildItem> interceptors) throws IOException {
        ClassLoader classLoader = Thread.currentThread().getContextClassLoader();
        for (Class<? extends MutinyInterceptor> interceptorType : INTERCEPTOR_TYPES) {
            for (String className : ServiceUtil.classNamesNamedIn(classLoader,
                    "META-INF/services/" + interceptorType.getName())) {
                if (QuarkusClassLoader.isClassPresentAtRuntime(className)) {
                    interceptors.produce(new MutinyInterceptorBuildItem(interceptorType, className));
                }
            }
        }
    }

    /**
     * Configure the Mutiny infrastructure at static init time with a single {@code Infrastructure.configure()} call:
     * interceptors, callback decorators, dropped exception handler, thread blocking checker, and operator logger.
     * <p>
     * This must happen before any other use of Mutiny, so that Mutiny never uses {@link java.util.ServiceLoader}.
     * <p>
     * The interceptors are instantiated reflectively at static init, which runs at build time for native
     * executables, so they are not registered for reflection.
     *
     * @param reg the service registrar
     * @param interceptors the interceptors and callback decorators to register
     */
    @BuildStep
    void buildTimeInit(ServiceRegistrar reg, List<MutinyInterceptorBuildItem> interceptors) {
        List<Class<? extends UniInterceptor>> uniInterceptors = classes(interceptors, UniInterceptor.class);
        List<Class<? extends MultiInterceptor>> multiInterceptors = classes(interceptors, MultiInterceptor.class);
        List<Class<? extends CallbackDecorator>> callbackDecorators = classes(interceptors, CallbackDecorator.class);
        reg
                .forService("io.quarkus.mutiny.static-init")
                .atPhase(Phase.STATIC_INIT)
                .onStart(ctx -> MutinyInfrastructure.configure(uniInterceptors, multiInterceptors, callbackDecorators));
    }

    private static <T extends MutinyInterceptor> List<Class<? extends T>> classes(
            List<MutinyInterceptorBuildItem> interceptors, Class<T> interceptorType) {
        // a class registered more than once is instantiated once, as with ServiceLoader
        Set<String> classNames = new LinkedHashSet<>();
        for (MutinyInterceptorBuildItem interceptor : interceptors) {
            if (interceptor.getInterceptorType() == interceptorType) {
                classNames.add(interceptor.getClassName());
            }
        }
        ClassLoader classLoader = Thread.currentThread().getContextClassLoader();
        List<Class<? extends T>> classes = new ArrayList<>(classNames.size());
        for (String className : classNames) {
            try {
                classes.add(Class.forName(className, false, classLoader).asSubclass(interceptorType));
            } catch (ClassNotFoundException | ClassCastException e) {
                throw new IllegalStateException("Unable to register " + className + " as a Mutiny "
                        + interceptorType.getName() + ": the class does not exist or does not implement it", e);
            }
        }
        return List.copyOf(classes);
    }
}
