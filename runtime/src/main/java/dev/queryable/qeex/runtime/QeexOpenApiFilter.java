package dev.queryable.qeex.runtime;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.eclipse.microprofile.openapi.OASFactory;
import org.eclipse.microprofile.openapi.OASFilter;
import org.eclipse.microprofile.openapi.models.OpenAPI;
import org.eclipse.microprofile.openapi.models.Operation;
import org.eclipse.microprofile.openapi.models.media.Schema;
import org.eclipse.microprofile.openapi.models.media.Schema.SchemaType;
import org.eclipse.microprofile.openapi.models.responses.APIResponse;

import io.quarkus.smallrye.openapi.OpenApiFilter;

@OpenApiFilter(stages = OpenApiFilter.RunStage.RUNTIME_STARTUP)
public class QeexOpenApiFilter implements OASFilter {
    private static final String METADATA = "META-INF/qeex/openapi-errors";

    @Override
    public void filterOpenAPI(OpenAPI document) {
        if (document.getPaths() == null) {
            return;
        }
        var routes = readRoutes();
        if (routes.isEmpty()) {
            return;
        }
        var config = CatalogErrors.config();
        document.getPaths().getPathItems().forEach((path, item) -> item.getOperations().forEach((verb, operation) -> {
            List<Route> matches = routes.get(new RouteKey(normalizePath(path), verb.name()));
            if (matches != null) {
                addResponses(operation, matches, config);
            }
        }));
    }

    private static void addResponses(Operation operation, List<Route> routes, QeexConfig config) {
        Map<String, APIResponse> additions = new HashMap<>();
        for (var route : routes) {
            for (var error : route.errors()) {
                addResponse(additions, Integer.toString(effectiveStatus(error, config)), error.problem());
            }
            if (route.webFallback()) {
                addResponse(additions, "default", false);
            }
            if (route.problemFallback()) {
                addResponse(additions, "default", true);
            }
        }
        var responses = operation.getResponses();
        if (responses == null) {
            responses = OASFactory.createAPIResponses();
            operation.setResponses(responses);
        }
        for (var entry : additions.entrySet()) {
            if (!responses.hasAPIResponse(entry.getKey())) {
                responses.addAPIResponse(entry.getKey(), entry.getValue());
            }
        }
    }

    private static int effectiveStatus(Error error, QeexConfig config) {
        if (error.problem()) {
            return config.problems().orElseGet(List::of).stream().filter(entry -> entry.id() == error.id())
                    .findFirst().map(entry -> entry.status().orElse(error.status())).orElse(error.status());
        }
        return config.messages().orElseGet(List::of).stream().filter(entry -> entry.id() == error.id())
                .findFirst().map(entry -> entry.code().orElse(error.status())).orElse(error.status());
    }

    private static void addResponse(Map<String, APIResponse> responses, String status, boolean problem) {
        var response = responses.computeIfAbsent(status,
                ignored -> OASFactory.createAPIResponse().description("QEEX catalog error").content(OASFactory.createContent()));
        String media = problem ? "application/problem+json" : "application/json";
        if (!response.getContent().hasMediaType(media)) {
            response.getContent().addMediaType(media, OASFactory.createMediaType().schema(schema(problem)));
        }
    }

    private static Schema schema(boolean problem) {
        var schema = OASFactory.createSchema().addType(SchemaType.OBJECT);
        var textFields = problem ? List.of("type", "title", "detail", "instance", "language")
                : List.of("projectName", "message", "language");
        for (String field : textFields) {
            schema.addProperty(field, OASFactory.createSchema().addType(SchemaType.STRING));
        }
        if (problem) {
            schema.getProperties().get("type").setFormat("uri-reference");
            schema.getProperties().get("instance").setFormat("uri-reference");
            return schema.addProperty("status", OASFactory.createSchema().addType(SchemaType.INTEGER))
                    .addRequired("status");
        }
        return schema.addProperty("id", OASFactory.createSchema().addType(SchemaType.INTEGER))
                .addProperty("code", OASFactory.createSchema().addType(SchemaType.INTEGER))
                .addRequired("id").addRequired("code");
    }

    private static Map<RouteKey, List<Route>> readRoutes() {
        var stream = Thread.currentThread().getContextClassLoader().getResourceAsStream(METADATA);
        if (stream == null) {
            return Map.of();
        }
        Map<RouteKey, List<Route>> routes = new HashMap<>();
        try (var data = new DataInputStream(stream)) {
            int entries = data.readInt();
            for (int i = 0; i < entries; i++) {
                var key = new RouteKey(normalizePath(data.readUTF()), data.readUTF().toUpperCase(Locale.ROOT));
                boolean webFallback = data.readBoolean();
                boolean problemFallback = data.readBoolean();
                var errors = new ArrayList<Error>();
                int size = data.readInt();
                for (int j = 0; j < size; j++) {
                    errors.add(new Error(data.readInt(), data.readInt(), data.readBoolean()));
                }
                routes.computeIfAbsent(key, ignored -> new ArrayList<>()).add(new Route(errors, webFallback, problemFallback));
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read QEEX OpenAPI metadata", e);
        }
        return routes;
    }

    private static String normalizePath(String path) {
        return path.equals("/") ? path : path.replaceAll("\\{([^}:]+):[^}]*}", "{$1}").replaceAll("/+$", "");
    }

    private record RouteKey(String path, String verb) {
    }

    private record Route(List<Error> errors, boolean webFallback, boolean problemFallback) {
    }

    private record Error(int id, int status, boolean problem) {
    }
}
