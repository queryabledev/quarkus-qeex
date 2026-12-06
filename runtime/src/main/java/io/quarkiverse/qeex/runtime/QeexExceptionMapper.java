package io.quarkiverse.qeex.runtime;

import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.ext.ExceptionMapper;

import io.quarkiverse.qeex.exceptions.QeexWebException;

public class QeexExceptionMapper implements ExceptionMapper<QeexWebException> {
    @Override
    public Response toResponse(QeexWebException exception) {
        return exception.toResponse();
    }
}
