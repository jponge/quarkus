package io.quarkus.mutiny.deployment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import org.junit.jupiter.api.Test;

import io.smallrye.mutiny.infrastructure.CallbackDecorator;
import io.smallrye.mutiny.infrastructure.MultiInterceptor;
import io.smallrye.mutiny.infrastructure.MutinyInterceptor;
import io.smallrye.mutiny.infrastructure.UniInterceptor;

class MutinyInterceptorBuildItemValidationTest {

    @Test
    void supportedInterceptorTypesAreAccepted() {
        assertThat(new MutinyInterceptorBuildItem(UniInterceptor.class, "a.Uni").getInterceptorType())
                .isEqualTo(UniInterceptor.class);
        assertThat(new MutinyInterceptorBuildItem(MultiInterceptor.class, "a.Multi").getInterceptorType())
                .isEqualTo(MultiInterceptor.class);
        assertThat(new MutinyInterceptorBuildItem(CallbackDecorator.class, "a.Decorator").getClassName())
                .isEqualTo("a.Decorator");
    }

    @Test
    void unsupportedInterceptorTypeIsRejected() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new MutinyInterceptorBuildItem(MutinyInterceptor.class, "a.Interceptor"))
                .withMessageContaining(MutinyInterceptor.class.getName());
    }

    @Test
    void nullArgumentsAreRejected() {
        assertThatNullPointerException()
                .isThrownBy(() -> new MutinyInterceptorBuildItem(null, "a.Interceptor"))
                .withMessageContaining("interceptorType");
        assertThatNullPointerException()
                .isThrownBy(() -> new MutinyInterceptorBuildItem(UniInterceptor.class, null))
                .withMessageContaining("className");
    }
}
