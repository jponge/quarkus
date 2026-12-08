package io.quarkus.mutiny.deployment.test;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.atomic.AtomicBoolean;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusExtensionTest;
import io.smallrye.mutiny.Uni;
import io.smallrye.mutiny.infrastructure.UniInterceptor;

public class MutinyInterceptorDiscoveryTest {

    @RegisterExtension
    static final QuarkusExtensionTest config = new QuarkusExtensionTest()
            .withApplicationRoot((jar) -> jar
                    .addClasses(TestUniInterceptor.class, InterceptorVerifierBean.class)
                    .addAsServiceProvider(UniInterceptor.class, TestUniInterceptor.class));

    @Inject
    InterceptorVerifierBean bean;

    @BeforeEach
    void resetInterceptor() {
        TestUniInterceptor.reset();
    }

    @Test
    void customUniInterceptorIsInvoked() {
        String result = bean.greet().await().indefinitely();
        assertThat(result).isEqualTo("hello");
        assertThat(TestUniInterceptor.intercepted()).isTrue();
    }

    public static class TestUniInterceptor implements UniInterceptor {

        private static final AtomicBoolean INTERCEPTED = new AtomicBoolean(false);

        public static boolean intercepted() {
            return INTERCEPTED.get();
        }

        public static void reset() {
            INTERCEPTED.set(false);
        }

        @Override
        public <T> Uni<T> onUniCreation(Uni<T> uni) {
            INTERCEPTED.set(true);
            return uni;
        }

        @Override
        public int ordinal() {
            return 1000;
        }
    }

    @ApplicationScoped
    public static class InterceptorVerifierBean {

        public Uni<String> greet() {
            return Uni.createFrom().item("hello");
        }
    }
}
