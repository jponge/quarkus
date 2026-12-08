package io.quarkus.mutiny.deployment.test;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.atomic.AtomicReference;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusExtensionTest;
import io.smallrye.mutiny.Uni;
import io.smallrye.mutiny.infrastructure.UniInterceptor;

public class MutinyServiceLoaderBypassTest {

    @RegisterExtension
    static final QuarkusExtensionTest config = new QuarkusExtensionTest()
            .withApplicationRoot((jar) -> jar
                    .addClasses(StackTraceCapturingInterceptor.class, TriggerBean.class)
                    .addAsServiceProvider(UniInterceptor.class, StackTraceCapturingInterceptor.class));

    @Inject
    TriggerBean bean;

    @Test
    void interceptorIsNotInstantiatedByServiceLoader() {
        // Trigger a Uni creation to ensure the interceptor is invoked
        bean.trigger().await().indefinitely();

        assertThat(StackTraceCapturingInterceptor.instantiationStackTrace())
                .as("Interceptor must have been instantiated")
                .isNotNull();

        String stackTrace = StackTraceCapturingInterceptor.instantiationStackTrace();
        assertThat(stackTrace)
                .as("Interceptor must not be instantiated by ServiceLoader")
                .doesNotContain("java.util.ServiceLoader");
        assertThat(stackTrace)
                .as("Interceptor must be instantiated by MutinyInfrastructure")
                .contains("io.quarkus.mutiny.runtime.MutinyInfrastructure");
    }

    public static class StackTraceCapturingInterceptor implements UniInterceptor {

        private static final AtomicReference<String> STACK_TRACE = new AtomicReference<>();

        public StackTraceCapturingInterceptor() {
            StringBuilder sb = new StringBuilder();
            for (StackTraceElement element : Thread.currentThread().getStackTrace()) {
                sb.append(element.getClassName()).append('.').append(element.getMethodName()).append('\n');
            }
            STACK_TRACE.set(sb.toString());
        }

        public static String instantiationStackTrace() {
            return STACK_TRACE.get();
        }

        @Override
        public <T> Uni<T> onUniCreation(Uni<T> uni) {
            return uni;
        }

        @Override
        public int ordinal() {
            return 999;
        }
    }

    @ApplicationScoped
    public static class TriggerBean {

        public Uni<String> trigger() {
            return Uni.createFrom().item("ok");
        }
    }
}
