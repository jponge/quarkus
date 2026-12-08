package io.quarkus.mutiny.deployment.test;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusExtensionTest;
import io.smallrye.mutiny.infrastructure.Infrastructure;

public class MutinyBufferSizeDefaultsTest {

    @RegisterExtension
    static final QuarkusExtensionTest config = new QuarkusExtensionTest()
            .withApplicationRoot((jar) -> jar.addClasses(MutinyBufferSizeDefaultsTest.class));

    @Test
    void defaultBufferSizesMatchMutinyConstants() {
        assertThat(Infrastructure.getBufferSizeXs()).isEqualTo(32);
        assertThat(Infrastructure.getBufferSizeS()).isEqualTo(256);
        assertThat(Infrastructure.getMultiOverflowDefaultBufferSize()).isEqualTo(128);
    }
}
