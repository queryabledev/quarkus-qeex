package dev.queryable.qeex.it;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;

import org.junit.jupiter.api.Test;

import jakarta.inject.Inject;

import dev.queryable.qeex.exceptions.DemoErrors;
import dev.queryable.qeex.exceptions.QeexProblemException;
import io.quarkus.test.common.http.TestHTTPResource;
import io.quarkus.test.junit.QuarkusTest;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@QuarkusTest
class QeexTest {
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Inject
    DemoErrors errors;

    @TestHTTPResource
    URI base;

    @Test
    void formatsCatalogErrorAndEscapesJson() throws Exception {
        try (HttpClient client = HttpClient.newHttpClient()) {
            JsonNode error = read(client.send(request("/errors/catalog").build(),
                    BodyHandlers.ofString()), 404);
            assertEquals("CONFIGURED", error.get("projectName").asString());
            assertEquals(102, error.get("id").asInt());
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
    void keepsTranslationsSeparateForConcurrentRequests() throws Exception {
        try (HttpClient client = HttpClient.newHttpClient()) {
            var french = client.sendAsync(request("/errors/override")
                    .header("Accept-Language", "fr").build(), BodyHandlers.ofString());
            var english = client.sendAsync(request("/errors/override")
                    .header("Accept-Language", "en").build(), BodyHandlers.ofString());

            assertCatalogOverride(read(french.join(), 409), "fr", "Client C001 en double");
            assertCatalogOverride(read(english.join(), 409), "en", "Duplicate customer C001");
        }
    }

    @Test
    void fallsBackToCatalogLanguageForUnsupportedOrMalformedHeaders() throws Exception {
        try (HttpClient client = HttpClient.newHttpClient()) {
            var unsupported = client.send(request("/errors/override")
                    .header("language", "ja").header("Accept-Language", "de, es;q=0.5").build(),
                    BodyHandlers.ofString());
            assertCatalogOverride(read(unsupported, 409), "it", "Cliente C001 duplicato");

            var malformed = client.send(request("/errors/override")
                    .header("Accept-Language", "fr;q=invalid").build(), BodyHandlers.ofString());
            assertCatalogOverride(read(malformed, 409), "it", "Cliente C001 duplicato");
        }
    }

    @Test
    void preservesErrorIdAndOverriddenStatusWhenThrownOrCaught() throws Exception {
        try (HttpClient client = HttpClient.newHttpClient()) {
            JsonNode thrown = read(client.send(request("/errors/override").build(), BodyHandlers.ofString()), 409);
            JsonNode caught = read(client.send(request("/errors/caught").build(), BodyHandlers.ofString()), 409);

            assertCatalogOverride(thrown, "it", "Cliente C001 duplicato");
            assertEquals(thrown, caught);
        }
    }

    @Test
    void formatsDatesAndDecimalsInTheSelectedLanguage() throws Exception {
        try (HttpClient client = HttpClient.newHttpClient()) {
            var italian = client.send(request("/errors/payment").header("Accept-Language", "it").build(),
                    BodyHandlers.ofString());
            var english = client.send(request("/errors/payment").header("Accept-Language", "en").build(),
                    BodyHandlers.ofString());

            JsonNode italianError = read(italian, 409);
            assertEquals(104, italianError.get("id").asInt());
            assertEquals("it", italianError.get("language").asString());
            assertEquals("Pagamento di 1.234,50 in scadenza il 06 dicembre 2026", italianError.get("message").asString());

            JsonNode englishError = read(english, 409);
            assertEquals(104, englishError.get("id").asInt());
            assertEquals("en", englishError.get("language").asString());
            assertEquals("Payment of 1,234.50 due on December 6, 2026", englishError.get("message").asString());
        }
    }

    @Test
    void usesConfiguredLanguageWhenBundleOmitsIt() throws Exception {
        try (HttpClient client = HttpClient.newHttpClient()) {
            JsonNode error = read(client.send(request("/errors/global-language").build(), BodyHandlers.ofString()), 409);
            assertEquals(201, error.get("id").asInt());
            assertEquals("en", error.get("language").asString());
        }
    }

    private static void assertCatalogOverride(JsonNode error, String language, String message) {
        assertEquals(103, error.get("id").asInt());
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
            assertEquals("Service unavailable", error.get("message").asString());
            assertEquals("en", error.get("language").asString());
        }
    }

    @Test
    void mapsTranslatedProblemDetailsWithConfiguredOverrides() throws Exception {
        try (HttpClient client = HttpClient.newHttpClient()) {
            var response = client.send(request("/errors/hello").header("Accept-Language", "en").build(),
                    BodyHandlers.ofString());
            assertEquals(422, response.statusCode());
            assertEquals("application/problem+json", response.headers().firstValue("Content-Type").orElseThrow());
            assertEquals("en", response.headers().firstValue("Content-Language").orElseThrow());
            assertEquals("Accept-Language, language", response.headers().firstValue("Vary").orElseThrow());

            var problem = JSON.readTree(response.body());
            assertEquals("https://example.com/problems/bad-hello", problem.get("type").asString());
            assertTrue(problem.get("status").isIntegralNumber());
            assertEquals(422, problem.get("status").asInt());
            assertEquals("Bad hello request", problem.get("title").asString());
            assertEquals("Greeting \"world\" is invalid", problem.get("detail").asString());
            assertEquals("/hello/occurrences/123", problem.get("instance").asString());
            assertEquals("world", problem.get("hello").asString());
            assertEquals("en", problem.get("language").asString());
        }
    }

    @Test
    void returnsMonolingualProblemDetailsDirectly() throws Exception {
        try (HttpClient client = HttpClient.newHttpClient()) {
            var response = client.send(request("/errors/missing-greeting").build(), BodyHandlers.ofString());
            assertEquals(404, response.statusCode());
            assertEquals("application/problem+json", response.headers().firstValue("Content-Type").orElseThrow());
            assertEquals("it", response.headers().firstValue("Content-Language").orElseThrow());

            var problem = JSON.readTree(response.body());
            assertEquals("about:blank", problem.get("type").asString());
            assertEquals("Not Found", problem.get("title").asString());
            assertEquals(404, problem.get("status").asInt());
            assertTrue(problem.path("instance").isMissingNode());
            assertTrue(problem.path("detail").isMissingNode());
            assertTrue(problem.path("language").isMissingNode());
        }
    }

    @Test
    void serializesDirectlyUsingTheCatalogAnnotation() {
        var classic = errors.missing("world", 3);
        var classicJson = JSON.readTree(classic.toJson());
        assertEquals(404, classicJson.get("code").asInt());
        assertEquals("Customer \"world\" not found after 3 attempts", classicJson.get("message").asString());
        assertTrue(classicJson.path("status").isMissingNode());

        var problem = assertInstanceOf(QeexProblemException.class, errors.badHello("world"));
        var problemJson = JSON.readTree(problem.toJson());
        assertEquals(422, problemJson.get("status").asInt());
        assertEquals("Invalid greeting: world", problemJson.get("detail").asString());
        assertTrue(problemJson.path("code").isMissingNode());
        assertTrue(problemJson.path("message").isMissingNode());

        QeexProblemException typedProblem = errors.missingGreeting();
        assertEquals(404, JSON.readTree(typedProblem.toJson()).get("status").asInt());
    }

    @Test
    void documentsOnlyErrorsThatCanLeaveAnEndpoint() throws Exception {
        try (HttpClient client = HttpClient.newHttpClient()) {
            var response = client.send(request("/q/openapi").header("Accept", "application/json").build(),
                    BodyHandlers.ofString());
            assertEquals(200, response.statusCode());
            var paths = JSON.readTree(response.body()).path("paths");
            var branching = paths.path("/errors/branching").path("get").path("responses");
            assertEquals("integer", branching.at("/404/content/application~1problem+json/schema/properties/status/type").asString());
            assertEquals("uri-reference", branching.at("/422/content/application~1problem+json/schema/properties/type/format").asString());
            assertTrue(branching.path("400").isMissingNode());
            assertTrue(branching.path("default").isMissingNode());

            var classic = paths.path("/errors/catalog").path("get").path("responses");
            assertEquals("integer", classic.at("/404/content/application~1json/schema/properties/code/type").asString());
            assertTrue(classic.at("/404/content/application~1problem+json").isMissingNode());

            var discarded = paths.path("/errors/discarded").path("get").path("responses");
            assertTrue(discarded.path("422").isMissingNode());
            assertTrue(discarded.path("default").isMissingNode());

            var invalid = client.send(request("/errors/branching?invalid=true").build(), BodyHandlers.ofString());
            assertEquals(422, invalid.statusCode());
            assertEquals("application/problem+json", invalid.headers().firstValue("Content-Type").orElseThrow());

            var missing = client.send(request("/errors/branching").build(), BodyHandlers.ofString());
            assertEquals(404, missing.statusCode());
            assertEquals("application/problem+json", missing.headers().firstValue("Content-Type").orElseThrow());
        }
    }

    private HttpRequest.Builder request(String path) {
        return HttpRequest.newBuilder(base.resolve(path));
    }

    private static JsonNode read(HttpResponse<String> response, int status) {
        assertEquals(status, response.statusCode(), response.body());
        assertTrue(response.headers().firstValue("Content-Type").orElse("").startsWith("application/json"));
        JsonNode error = JSON.readTree(response.body());
        assertTrue(error.path("code").isIntegralNumber(), response.body());
        assertEquals(status, error.path("code").asInt(), response.body());
        return error;
    }
}
