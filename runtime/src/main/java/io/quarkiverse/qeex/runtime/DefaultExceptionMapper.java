package io.quarkiverse.qeex.runtime;

import org.eclipse.microprofile.config.ConfigProvider;

import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.ext.ExceptionMapper;

import io.quarkiverse.qeex.exceptions.QeexWebException;

public class DefaultExceptionMapper implements ExceptionMapper<Throwable> {
    @Override
    public Response toResponse(Throwable exception) {
        if (exception instanceof WebApplicationException webException) {
            return webException.getResponse();
        }

        var config = CatalogErrors.config();
        var defaults = config.defaults();
        String project = config.project().orElseGet(() -> ConfigProvider.getConfig()
                .getOptionalValue("quarkus.application.name", String.class).orElse("application"));
        return QeexWebException.builder(project)
                .id(defaults.id()).code(defaults.code()).message(defaults.message()).language(defaults.language())
                .toResponse();
    }
}
