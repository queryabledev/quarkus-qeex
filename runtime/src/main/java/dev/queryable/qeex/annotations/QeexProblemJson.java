package dev.queryable.qeex.annotations;

import static java.lang.annotation.ElementType.METHOD;
import static java.lang.annotation.RetentionPolicy.RUNTIME;

import java.lang.annotation.Documented;
import java.lang.annotation.Retention;
import java.lang.annotation.Target;

/** Defines an RFC 9457 Problem Details response for a catalog method. */
@Target(METHOD)
@Retention(RUNTIME)
@Documented
public @interface QeexProblemJson {
    /** QEEX error identifier used to select configuration overrides. */
    int id() default -1;

    /** URI reference identifying the problem type. */
    String type() default "about:blank";

    /** Short summary of the problem type. */
    String title() default "";

    /** HTTP status code for this occurrence. */
    int status() default 500;

    /** Description of this occurrence, optionally formatted with the method arguments. */
    String detail() default "";

    /** URI reference identifying this occurrence. */
    String instance() default "";
}
