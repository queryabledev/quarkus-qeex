package io.quarkiverse.qeex.it;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;

import org.junit.jupiter.api.Test;

import io.quarkus.test.common.http.TestHTTPResource;
import io.quarkus.test.junit.QuarkusTest;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@QuarkusTest
class QeexTest {
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @TestHTTPResource
    URI base;

    @Test
    void formatsCatalogErrorAndEscapesJson() throws Exception {
        try (HttpClient client = HttpClient.newHttpClient()) {
            JsonNode error = read(client.send(request("/errors/catalog").build(),
                    BodyHandlers.ofString()), 404);
            assertEquals("CONFIGURED", error.get("projectName").asString());
            assertEquals(102, error.get("id").asInt());
            assertEquals(404, error.get("code").asInt());
            assertEquals("Customer \"A\\B\n\" not found after 3 attempts", error.get("message").asString());
            assertEquals("it", error.get("language").asString());

        }
    }

    @Test
    void appliesOverridesToCaughtErrorsAndNegotiatesLanguagePerRequest() throws Exception {
        try (HttpClient client = HttpClient.newHttpClient()) {
            var weighted = client.send(request("/errors/caught")
                    .header("Accept-Language", "de, fr-CA;q=0.9, en;q=0.5").build(), BodyHandlers.ofString());
            assertCatalogOverride(read(weighted, 409), "fr", "Client C001 en double");
            assertEquals("Accept-Language, language", weighted.headers().firstValue("Vary").orElseThrow());

            var custom = client.send(request("/errors/caught")
                    .header("language", "en").header("Accept-Language", "fr").build(), BodyHandlers.ofString());
            assertCatalogOverride(read(custom, 409), "en", "Duplicate customer C001");

            var excluded = client.send(request("/errors/caught")
                    .header("Accept-Language", "fr;q=0, en;q=0.5").build(), BodyHandlers.ofString());
            assertCatalogOverride(read(excluded, 409), "en", "Duplicate customer C001");

            var fallback = client.send(request("/errors/caught").build(), BodyHandlers.ofString());
            assertCatalogOverride(read(fallback, 409), "it", "Cliente C001 duplicato");
        }
    }

    @Test
    void usesConfiguredLanguageWhenBundleOmitsIt() throws Exception {
        try (HttpClient client = HttpClient.newHttpClient()) {
            JsonNode error = read(client.send(request("/errors/global-language").build(), BodyHandlers.ofString()), 409);
            assertEquals("en", error.get("language").asString());
        }
    }

    private static void assertCatalogOverride(JsonNode error, String language, String message) {
        assertEquals(103, error.get("id").asInt());
        assertEquals(409, error.get("code").asInt());
        assertEquals(language, error.get("language").asString());
        assertEquals(message, error.get("message").asString());
    }

    @Test
    void preservesOmittedMethodStatus() throws Exception {
        try (HttpClient client = HttpClient.newHttpClient()) {
            JsonNode error = read(client.send(request("/errors/internal").build(), BodyHandlers.ofString()), 500);
            assertEquals(101, error.get("id").asInt());
        }
    }

    @Test
    void mapsUnexpectedExceptionUsingConfiguredDefaults() throws Exception {
        try (HttpClient client = HttpClient.newHttpClient()) {
            JsonNode error = read(client.send(request("/errors/unexpected").build(), BodyHandlers.ofString()), 503);
            assertEquals("CONFIGURED", error.get("projectName").asString());
            assertEquals(900, error.get("id").asInt());
            assertEquals(503, error.get("code").asInt());
            assertEquals("Service unavailable", error.get("message").asString());
            assertEquals("en", error.get("language").asString());
        }
    }

    private HttpRequest.Builder request(String path) {
        return HttpRequest.newBuilder(base.resolve(path));
    }

    private static JsonNode read(HttpResponse<String> response, int status) {
        assertEquals(status, response.statusCode(), response.body());
        assertTrue(response.headers().firstValue("Content-Type").orElse("").startsWith("application/json"));
        return JSON.readTree(response.body());
    }
}
