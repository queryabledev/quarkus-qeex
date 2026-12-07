package dev.queryable.qeex.exceptions;

import java.util.LinkedHashMap;
import java.util.Map;

import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import tools.jackson.databind.json.JsonMapper;

public class QeexWebException extends Exception {
    private static final long serialVersionUID = 1L;
    private static final JsonMapper JSON = JsonMapper.builder().build();

    public String projectName;
    public int id;
    public int code;
    public String message;
    public String language;

    protected QeexWebException() {
    }

    public static QeexWebException builder(String projectName) {
        QeexWebException exception = new QeexWebException();
        exception.projectName = projectName;
        return exception;
    }

    public QeexWebException id(int id) {
        this.id = id;
        return this;
    }

    public QeexWebException code(int code) {
        this.code = code;
        return this;
    }

    public QeexWebException message(String message) {
        this.message = message;
        return this;
    }

    public QeexWebException language(String language) {
        this.language = language;
        return this;
    }

    @Override
    public String getMessage() {
        return message;
    }

    /** Builds the same HTTP response as the QEEX exception mapper. */
    public Response toResponse() {
        return Response.status(code).type(MediaType.APPLICATION_JSON)
                .header(HttpHeaders.VARY, "Accept-Language, language")
                .entity(toJson()).build();
    }

    /**
     * Serializes a catalog error in the original QEEX JSON format.
     * {@link QeexProblemException#toJson()} serializes RFC 9457 Problem Details.
     */
    public String toJson() {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("projectName", projectName);
        payload.put("id", id);
        payload.put("code", code);
        payload.put("message", message);
        payload.put("language", language);
        return JSON.writeValueAsString(payload);
    }
}
