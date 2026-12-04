package io.quarkus.mutiny.deployment.test;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.function.Supplier;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusExtensionTest;
import io.smallrye.mutiny.infrastructure.Infrastructure;

/**
 * Checks that the {@code mutiny.disableCallBackDecorators} system property disables the callback decorators,
 * including the context propagation one.
 */
public class MutinyDisableCallbackDecoratorsTest {

    private static final String DISABLE_CALLBACK_DECORATORS = "mutiny.disableCallBackDecorators";

    @RegisterExtension
    static final QuarkusExtensionTest config = new QuarkusExtensionTest()
            .withEmptyApplication()
            .setBeforeAllCustomizer(() -> System.setProperty(DISABLE_CALLBACK_DECORATORS, "true"))
            .setAfterAllCustomizer(() -> System.clearProperty(DISABLE_CALLBACK_DECORATORS));

    @Test
    public void callbacksAreNotDecorated() {
        Supplier<String> supplier = () -> "hello";

        assertThat(Infrastructure.decorate(supplier)).isSameAs(supplier);
    }
}
