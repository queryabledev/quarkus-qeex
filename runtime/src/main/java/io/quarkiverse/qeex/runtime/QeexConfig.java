package io.quarkiverse.qeex.runtime;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;

import io.quarkus.runtime.annotations.ConfigPhase;
import io.quarkus.runtime.annotations.ConfigRoot;
import io.smallrye.config.ConfigMapping;
import io.smallrye.config.WithDefault;
import io.smallrye.config.WithName;

/** Configuration for QEEX REST errors. */
@ConfigRoot(phase = ConfigPhase.RUN_TIME)
@ConfigMapping(prefix = "qeex")
public interface QeexConfig {
    /** Project name to use in error payloads. */
    Optional<String> project();

    /** Defaults for unexpected errors and for catalogs without a language. */
    @WithName("default")
    Defaults defaults();

    /** Message and status overrides selected by error ID. */
    Optional<List<MessageOverride>> messages();

    interface Defaults {
        /** Error ID for unexpected errors. */
        @WithDefault("100")
        int id();

        /** HTTP status for unexpected errors. */
        @WithDefault("500")
        int code();

        /** Message for unexpected errors. */
        @WithDefault("Unexpected application error")
        String message();

        /** Default language tag. */
        @WithDefault("en")
        String language();
    }

    interface MessageOverride {
        /** The catalog error ID to override. */
        int id();

        /** The replacement HTTP status. */
        OptionalInt code();

        /** The replacement message in the catalog's fallback language. */
        Optional<String> message();

        /** Translated message templates keyed by language tag. */
        Map<String, String> language();
    }
}
