package dev.queryable.qeex.exceptions;

import java.net.URI;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.Response;

import tools.jackson.databind.json.JsonMapper;

/** A QEEX error represented as RFC 9457 Problem Details. */
public final class QeexProblemException extends QeexWebException {
    private static final long serialVersionUID = 1L;
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Set<String> RESERVED = Set.of("type", "title", "status", "detail", "instance", "language");

    private final URI type;
    private final String title;
    private final URI instance;
    private final boolean multilingual;
    private final Map<String, String> extensions;

    public QeexProblemException(String project, int id, int status, String language, URI type, String title,
            String detail, URI instance, boolean multilingual, Map<String, String> extensions) {
        if (status < 100 || status > 599) {
            throw new IllegalArgumentException("Invalid HTTP status for QEEX problem " + id + ": " + status);
        }
        for (String name : extensions.keySet()) {
            if (RESERVED.contains(name)) {
                throw new IllegalArgumentException("Reserved QEEX problem field for ID " + id + ": " + name);
            }
        }
        projectName = project;
        id(id).code(status).language(language).message(detail);
        this.type = type;
        this.title = title;
        this.instance = instance;
        this.multilingual = multilingual;
        this.extensions = Map.copyOf(extensions);
    }

    @Override
    public Response toResponse() {
        return Response.status(code).type("application/problem+json")
                .header(HttpHeaders.CONTENT_LANGUAGE, language)
                .header(HttpHeaders.VARY, "Accept-Language, language")
                .entity(toJson()).build();
    }

    /** Serializes this error as an RFC 9457 Problem Details object. */
    @Override
    public String toJson() {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("type", type.toString());
        String summary = title;
        if (summary.isEmpty() && type.toString().equals("about:blank")) {
            var status = Response.Status.fromStatusCode(code);
            if (status != null) {
                summary = status.getReasonPhrase();
            }
        }
        if (!summary.isEmpty()) {
            payload.put("title", summary);
        }
        payload.put("status", code);
        if (message != null && !message.isEmpty()) {
            payload.put("detail", message);
        }
        if (instance != null) {
            payload.put("instance", instance.toString());
        }
        if (multilingual) {
            payload.put("language", language);
        }
        payload.putAll(extensions);
        return JSON.writeValueAsString(payload);
    }
}
