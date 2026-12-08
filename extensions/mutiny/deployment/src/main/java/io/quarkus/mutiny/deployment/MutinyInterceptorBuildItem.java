package io.quarkus.mutiny.deployment;

import io.quarkus.builder.item.MultiBuildItem;

/**
 * A build item representing a Mutiny interceptor or decorator discovered at build time.
 * <p>
 * Extensions can produce instances of this item to register custom
 * {@link io.smallrye.mutiny.infrastructure.UniInterceptor},
 * {@link io.smallrye.mutiny.infrastructure.MultiInterceptor}, or
 * {@link io.smallrye.mutiny.infrastructure.CallbackDecorator} implementations
 * that will be passed to {@code Infrastructure.bootstrap()} at startup.
 */
public final class MutinyInterceptorBuildItem extends MultiBuildItem {

    public enum InterceptorKind {

        UNI_INTERCEPTOR("io.smallrye.mutiny.infrastructure.UniInterceptor"),
        MULTI_INTERCEPTOR("io.smallrye.mutiny.infrastructure.MultiInterceptor"),
        CALLBACK_DECORATOR("io.smallrye.mutiny.infrastructure.CallbackDecorator");

        private final String serviceTypeName;

        InterceptorKind(String serviceTypeName) {
            this.serviceTypeName = serviceTypeName;
        }

        public String serviceTypeName() {
            return serviceTypeName;
        }
    }

    private final InterceptorKind kind;
    private final String className;

    public MutinyInterceptorBuildItem(InterceptorKind kind, String className) {
        if (kind == null) {
            throw new IllegalArgumentException("kind must not be null");
        }
        if (className == null || className.isBlank()) {
            throw new IllegalArgumentException("className must not be null or blank");
        }
        this.kind = kind;
        this.className = className;
    }

    public InterceptorKind kind() {
        return kind;
    }

    public String className() {
        return className;
    }
}
