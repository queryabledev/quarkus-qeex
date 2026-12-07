package dev.queryable.qeex.runtime;

import java.net.URI;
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

    /** RFC 9457 overrides selected by error ID. */
    Optional<List<ProblemOverride>> problems();

    interface ProblemOverride {
        /** The catalog error ID to override. */
        int id();

        /** URI reference for the problem type. */
        Optional<URI> type();

        /** The replacement HTTP status. */
        OptionalInt status();

        /** The replacement problem title. */
        Optional<String> title();

        /** The replacement detail template. */
        Optional<String> detail();

        /** URI reference for this occurrence. */
        Optional<URI> instance();

        /** Translations keyed by language tag. */
        Map<String, ProblemTranslation> language();

        /** Additional string members of the Problem Details object. */
        Map<String, String> extensions();
    }

    interface ProblemTranslation {
        /** The translated title. */
        Optional<String> title();

        /** The translated detail template. */
        Optional<String> detail();
    }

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
