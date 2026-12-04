package io.quarkus.mutiny.deployment;

import java.util.Objects;

import io.quarkus.builder.item.MultiBuildItem;
import io.smallrye.mutiny.infrastructure.CallbackDecorator;
import io.smallrye.mutiny.infrastructure.MultiInterceptor;
import io.smallrye.mutiny.infrastructure.MutinyInterceptor;
import io.smallrye.mutiny.infrastructure.UniInterceptor;

/**
 * A Mutiny {@link UniInterceptor}, {@link MultiInterceptor} or {@link CallbackDecorator} to register in the Mutiny
 * infrastructure.
 * <p>
 * Quarkus configures Mutiny without {@link java.util.ServiceLoader}. The providers declared in
 * {@code META-INF/services} are discovered at build time, and extensions can register more with this build item.
 * The class must be public and have a public no-argument constructor.
 */
public final class MutinyInterceptorBuildItem extends MultiBuildItem {

    private final Class<? extends MutinyInterceptor> interceptorType;
    private final String className;

    /**
     * @param interceptorType one of {@link UniInterceptor}, {@link MultiInterceptor} or {@link CallbackDecorator}
     * @param className the name of the class implementing {@code interceptorType}
     */
    public MutinyInterceptorBuildItem(Class<? extends MutinyInterceptor> interceptorType, String className) {
        Objects.requireNonNull(interceptorType, "interceptorType");
        Objects.requireNonNull(className, "className");
        if (interceptorType != UniInterceptor.class && interceptorType != MultiInterceptor.class
                && interceptorType != CallbackDecorator.class) {
            throw new IllegalArgumentException("Unsupported Mutiny interceptor type " + interceptorType.getName()
                    + ", expected one of " + UniInterceptor.class.getName() + ", " + MultiInterceptor.class.getName()
                    + " or " + CallbackDecorator.class.getName());
        }
        this.interceptorType = interceptorType;
        this.className = className;
    }

    public Class<? extends MutinyInterceptor> getInterceptorType() {
        return interceptorType;
    }

    public String getClassName() {
        return className;
    }
}
