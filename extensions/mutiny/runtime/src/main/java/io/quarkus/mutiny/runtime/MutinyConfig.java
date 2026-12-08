package io.quarkus.mutiny.runtime;

import io.quarkus.runtime.annotations.ConfigPhase;
import io.quarkus.runtime.annotations.ConfigRoot;
import io.smallrye.config.ConfigMapping;
import io.smallrye.config.WithDefault;

@ConfigMapping(prefix = "quarkus.mutiny")
@ConfigRoot(phase = ConfigPhase.BUILD_AND_RUN_TIME_FIXED)
public interface MutinyConfig {

    /** Buffer size settings for Mutiny internal buffers. */
    BufferSize bufferSize();

    interface BufferSize {

        /** Default buffer size for Multi overflow strategy. */
        @WithDefault("128")
        int overflowDefault();

        /** Extra-small internal buffer size. */
        @WithDefault("32")
        int xs();

        /** Small internal buffer size. */
        @WithDefault("256")
        int s();
    }
}
