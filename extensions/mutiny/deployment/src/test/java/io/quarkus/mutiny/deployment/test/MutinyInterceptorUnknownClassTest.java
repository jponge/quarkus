package io.quarkus.mutiny.deployment.test;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.function.Consumer;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.builder.BuildChainBuilder;
import io.quarkus.builder.BuildContext;
import io.quarkus.builder.BuildStep;
import io.quarkus.mutiny.deployment.MutinyInterceptorBuildItem;
import io.quarkus.test.QuarkusExtensionTest;
import io.smallrye.mutiny.infrastructure.UniInterceptor;

/**
 * Checks that an interceptor class that does not exist fails the build, not the application startup.
 */
public class MutinyInterceptorUnknownClassTest {

    private static final String UNKNOWN_CLASS = "io.quarkus.mutiny.deployment.test.DoesNotExistUniInterceptor";

    @RegisterExtension
    static final QuarkusExtensionTest config = new QuarkusExtensionTest()
            .withEmptyApplication()
            .addBuildChainCustomizer(buildCustomizer())
            .assertException(t -> {
                // the failure comes from the build step, not from the static init of the application
                assertThat(t).hasStackTraceContaining("io.quarkus.mutiny.deployment.MutinyProcessor.buildTimeInit")
                        .hasStackTraceContaining(UNKNOWN_CLASS)
                        .hasStackTraceContaining(UniInterceptor.class.getName());
            });

    static Consumer<BuildChainBuilder> buildCustomizer() {
        return new Consumer<BuildChainBuilder>() {

            @Override
            public void accept(BuildChainBuilder builder) {
                builder.addBuildStep(new BuildStep() {

                    @Override
                    public void execute(BuildContext context) {
                        context.produce(new MutinyInterceptorBuildItem(UniInterceptor.class, UNKNOWN_CLASS));
                    }
                }).produces(MutinyInterceptorBuildItem.class).build();
            }
        };
    }

    @Test
    public void buildFails() {
        // the assertion is in assertException
    }
}
