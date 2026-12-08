package io.quarkus.mutiny.deployment.test;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusExtensionTest;
import io.smallrye.mutiny.infrastructure.Infrastructure;

public class MutinyBufferSizeConfigTest {

    @RegisterExtension
    static final QuarkusExtensionTest config = new QuarkusExtensionTest()
            .withApplicationRoot((jar) -> jar.addClasses(MutinyBufferSizeConfigTest.class))
            .overrideConfigKey("quarkus.mutiny.buffer-size.overflow-default", "64")
            .overrideConfigKey("quarkus.mutiny.buffer-size.xs", "16")
            .overrideConfigKey("quarkus.mutiny.buffer-size.s", "512");

    @Test
    void customBufferSizesAreApplied() {
        assertThat(Infrastructure.getBufferSizeXs()).isEqualTo(16);
        assertThat(Infrastructure.getBufferSizeS()).isEqualTo(512);
        assertThat(Infrastructure.getMultiOverflowDefaultBufferSize()).isEqualTo(64);
    }
}
