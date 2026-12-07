# Quarkus QEEX

[![Build](https://github.com/queryabledev/quarkus-qeex/actions/workflows/build.yml/badge.svg?branch=main)](https://github.com/queryabledev/quarkus-qeex/actions/workflows/build.yml)
[![GitHub release](https://img.shields.io/github/v/release/queryabledev/quarkus-qeex)](https://github.com/queryabledev/quarkus-qeex/releases/latest)
[![Java 21](https://img.shields.io/badge/Java-21-blue)](#add-qeex-to-a-quarkus-4-project)
[![Quarkus 4 baseline](https://img.shields.io/badge/Quarkus-4%20baseline-4695EB)](#add-qeex-to-a-quarkus-4-project)
[![Apache License 2.0](https://img.shields.io/badge/License-Apache%202.0-blue)](LICENSE)

Inspired by the typed message bundles in JBoss Logging Tools, QEEX brings that pattern to REST APIs. A Java interface gives each error a stable ID, an HTTP status, and a message template. Endpoints share the catalog, and clients can use the error ID even when the message is translated or revised. [JBoss Logging Tools documentation](https://jboss-logging.github.io/jboss-logging-tools/).

Quarkus generates an injectable implementation for each catalog and registers the REST exception mappers at build time. Keep the error definitions in Java and use runtime configuration for project names, status overrides, and translations. QEEX is a standalone Quarkus REST extension, so projects can adopt it independently of Queryable's data filtering.

**Contents**

- [Add QEEX to a Quarkus 4 project](#add-qeex-to-a-quarkus-4-project)
  - [1. Define a catalog](#1-define-a-catalog)
  - [2. Inject and use the catalog](#2-inject-and-use-the-catalog)
  - [3. Run the application and call the endpoints](#3-run-the-application-and-call-the-endpoints)
- [Use QEEX with Quarkus 3.40.1](#use-qeex-with-quarkus-3401)
- [Build and run in native mode](#build-and-run-in-native-mode)
- [Serve errors in multiple languages](#serve-errors-in-multiple-languages)
  - [Format dates and decimal amounts](#format-dates-and-decimal-amounts)
- [Override errors in application.properties](#override-errors-in-applicationproperties)
  - [Configure unexpected errors](#configure-unexpected-errors)
- [Return RFC 9457 Problem Details](#return-rfc-9457-problem-details)
  - [Throw a problem from an endpoint](#throw-a-problem-from-an-endpoint)
  - [Try it in the integration test app](#try-it-in-the-integration-test-app)
- [OpenAPI integration](#openapi-integration)
  - [Document errors from multiple branches](#document-errors-from-multiple-branches)
- [Catalogs in a separate Maven module](#catalogs-in-a-separate-maven-module)
- [Migrating from the Queryable Maven plugin](#migrating-from-the-queryable-maven-plugin)

## Add QEEX to a Quarkus 4 project

The examples use Java 21 and Quarkus 4.0.1. Install QEEX from this repository into your local Maven repository.

```bash
mvn install
```

In your Quarkus application, keep the Quarkus 4 BOM and Maven plugin. Add the QEEX dependency to your application's `pom.xml`.

```xml
<dependency>
    <groupId>dev.queryable.qeex</groupId>
    <artifactId>quarkus-qeex</artifactId>
    <version>1.1.0</version>
</dependency>
```

### 1. Define a catalog

Create `src/main/java/org/acme/shop/CustomerErrors.java`.

```java
package org.acme.shop;

import dev.queryable.qeex.annotations.QeexExceptionBundle;
import dev.queryable.qeex.annotations.QeexMessage;
import dev.queryable.qeex.exceptions.QeexWebException;

@QeexExceptionBundle(project = "SHOP", language = "en")
public interface CustomerErrors {
    @QeexMessage(id = 101, code = 404, message = "Customer %s not found")
    QeexWebException customerNotFound(String code);

    @QeexMessage(id = 102, code = 409, message = "Customer %s is already assigned to account %s")
    QeexWebException customerAlreadyAssigned(String code, String account);
}
```

Method arguments fill the template in order using Java's `String.format` syntax. For example, `customerAlreadyAssigned("C001", "A002")` produces `Customer C001 is already assigned to account A002`.

Choose explicit IDs for errors consumed by clients. Automatically assigned IDs start at the bundle's `id + 1` (101 by default) and skip explicit IDs. The build rejects duplicate explicit IDs within a bundle. Set an explicit HTTP status for each public error because an omitted method status defaults to 500.

### 2. Inject and use the catalog

Create `src/main/java/org/acme/shop/CustomerResource.java`. These demo endpoints deliberately exercise the error paths. In an application, invoke the corresponding catalog method when a lookup or business rule fails.

```java
package org.acme.shop;

import dev.queryable.qeex.exceptions.QeexWebException;
import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.core.Response;

@Path("/customers")
public class CustomerResource {
    @Inject
    CustomerErrors errors;

    @GET
    @Path("/{code}")
    public void find(@PathParam("code") String code) throws QeexWebException {
        throw errors.customerNotFound(code);
    }

    @GET
    @Path("/{code}/assignment")
    public Response assignment(@PathParam("code") String code) {
        return errors.customerAlreadyAssigned(code, "A002").toResponse();
    }
}
```

Throwing a QEEX exception lets Quarkus map it to an HTTP response. Calling `toResponse()` builds the same response directly and also works inside a `catch` block.

### 3. Run the application and call the endpoints

Run these commands from the application directory, using another terminal for the HTTP requests.

```bash
mvn quarkus:dev
```

```bash
curl -i http://localhost:8080/customers/C001
curl -i http://localhost:8080/customers/C001/assignment
```

The first request returns HTTP 404 with the following JSON body. The second returns HTTP 409 with error ID `102` and the assignment message.

```json
{
  "projectName": "SHOP",
  "id": 101,
  "code": 404,
  "message": "Customer C001 not found",
  "language": "en"
}
```

## Use QEEX with Quarkus 3.40.1

QEEX 1.0.0 declares Quarkus 4 as its baseline. We also verified the same artifact on Quarkus 3.40.1 with Java 21 in JVM mode. The application builds and starts with its Quarkus 3 BOM, but QEEX error responses fail at runtime unless Jackson 3 is on the classpath.

Keep the QEEX dependency and add Jackson Databind 3.1.8 explicitly to your application's POM.

```xml
<dependency>
    <groupId>tools.jackson.core</groupId>
    <artifactId>jackson-databind</artifactId>
    <version>3.1.8</version>
</dependency>
```

With this dependency, the consumer passed five HTTP checks covering QEEX JSON, localized responses, RFC 9457 Problem Details, and unexpected errors. The extension descriptor still declares Quarkus 4, and CI currently uses Quarkus 4. See [Build and run in native mode](#build-and-run-in-native-mode) for the Quarkus 3.40.1 native check. Other Quarkus 3 releases remain unverified.

## Build and run in native mode

QEEX 1.0.0 passed seven HTTP checks on each of **Quarkus 4.0.1** and **Quarkus 3.40.1**. Both executables were built and tested on Linux ARM64 using Docker and Mandrel 25. The checks covered QEEX JSON, RFC 9457 Problem Details, headers, translations, and localized dates and decimals. The Quarkus 3.40.1 application included the [Jackson 3.1.8 dependency](#use-qeex-with-quarkus-3401).

List the locales your application uses in `src/main/resources/application.properties` before building the executable.

```properties
quarkus.locales=en,it,fr
```

With only the build host's default locale included, both test applications could select the Italian message template but still formatted its date and amount using English conventions. Including the supported locales at build time produced the expected Italian output, such as `1.234,50` and `06 dicembre 2026`. [Quarkus locale configuration](https://quarkus.io/guides/all-config#quarkus-core_quarkus-locales)

Run this command from your Quarkus application to reproduce the container build.

```bash
mvn package -Dquarkus.native.enabled=true -Dquarkus.native.container-build=true \
  -Dquarkus.native.builder-image=quay.io/quarkus/ubi9-quarkus-mandrel-builder-image:jdk-25
```

The command creates a Linux executable under `target/`. Run it on a compatible Linux system or container. [Quarkus native build guide](https://quarkus.io/guides/building-native-image/)

## Serve errors in multiple languages

Add translated templates by error ID in `src/main/resources/application.properties`. Keep the method arguments available in each template. For languages that need a different argument order, Java's indexed placeholders such as `%2$s` and `%1$s` can reorder them.

```properties
qeex.messages[0].id=101
qeex.messages[0].language.it=Cliente %s non trovato
qeex.messages[0].language.fr=Client %s introuvable
```

QEEX first tries the custom `language` header, then the weighted preferences in `Accept-Language`. If neither matches, QEEX uses the bundle language. For a bundle that omits its language, `qeex.default.language` supplies the fallback.

```bash
# Use the Italian template
curl -i -H 'Accept-Language: it' http://localhost:8080/customers/C001

# Try German first, then use the French template for fr-CA
curl -i -H 'Accept-Language: de, fr-CA;q=0.9, en;q=0.5' \
  http://localhost:8080/customers/C001

# Prefer the custom header and return Italian
curl -i -H 'language: it' -H 'Accept-Language: fr' \
  http://localhost:8080/customers/C001
```

The first request still returns HTTP 404 with ID `101`. Its body contains `"message":"Cliente C001 non trovato"` and `"language":"it"`. Language selection is scoped to the current request.

### Format dates and decimal amounts

QEEX passes the selected language to Java's formatter. A template can format `LocalDate` and `BigDecimal` arguments directly. For example, add this method to the English catalog and import `java.time.LocalDate` and `java.math.BigDecimal`.

```java
@QeexMessage(id = 104, code = 409, message = "Payment of %2$,.2f due on %1$tB %1$te, %1$tY")
QeexWebException paymentDue(LocalDate dueDate, BigDecimal amount);
```

Add the Italian translation under an available index in `application.properties`.

```properties
qeex.messages[2].id=104
qeex.messages[2].language.it=Pagamento di %2$,.2f in scadenza il %1$td %1$tB %1$tY
```

Call `errors.paymentDue(LocalDate.of(2026, 12, 6), new BigDecimal("1234.50"))`. Both locales return HTTP 409 with ID `104`.

| Language | Message |
|---|---|
| `en` | Payment of 1,234.50 due on December 6, 2026 |
| `it` | Pagamento di 1.234,50 in scadenza il 06 dicembre 2026 |

`%2$,.2f` formats the second argument with grouping and two decimal places. `%1$tB` uses the full month name of the first argument. Each translation specifies its own date order. [Java Formatter reference](https://docs.oracle.com/en/java/javase/21/docs/api/java.base/java/util/Formatter.html).

## Override errors in application.properties

This example replaces the translation-only entry from the previous section. The first entry changes the status and wording for error `101`. The second changes just the wording for error `102`.

```properties
qeex.project=SHOP_PUBLIC

qeex.messages[0].id=101
qeex.messages[0].code=410
qeex.messages[0].message=Customer %s is no longer available
qeex.messages[0].language.it=Cliente %s non più disponibile
qeex.messages[0].language.fr=Le client %s n’est plus disponible

qeex.messages[1].id=102
qeex.messages[1].message=Customer %s already belongs to account %s
```

```bash
curl -i -H 'Accept-Language: it' http://localhost:8080/customers/C001
```

The response now uses HTTP 410, `projectName` is `SHOP_PUBLIC`, and the message is `Cliente C001 non più disponibile`. The ID is still `101`. The assignment endpoint keeps HTTP 409 because its configuration only supplies a `message`. The list index, such as `[0]`, identifies a configuration entry. Its `id` selects the error, so use one entry per ID across your application.

### Configure unexpected errors

QEEX supplies a fallback mapper for exceptions that reach it without a more specific mapper. Its default payload uses the application name (or `qeex.project` when configured), ID 100, HTTP 500, the message `Unexpected application error`, and language `en`. The application can override those fields.

```properties
qeex.default.id=900
qeex.default.code=500
qeex.default.message=Something went wrong while processing the request
qeex.default.language=en
```

A bundle that omits its language can also use `qeex.default.language` for its catalog messages.

## Return RFC 9457 Problem Details

QEEX takes a declarative approach to Problem Details. Define the response with an annotation on a catalog method and let the generated bean produce RFC 9457-compatible JSON. [RFC 9457 on the IETF Datatracker](https://datatracker.ietf.org/doc/html/rfc9457)

For developers who prefer constructing problems through a builder API, the Quarkiverse extension offers `HttpProblem.builder()`. [quarkus-http-problem](https://github.com/quarkiverse/quarkus-http-problem)

The catalog method annotation determines the format whether you throw the exception, call `toResponse()`, or call `toJson()` directly.

- `@QeexMessage` produces the original QEEX JSON format.
- `@QeexProblemJson` produces RFC 9457 Problem Details. The method can declare `QeexProblemException` explicitly. Catalog methods that declare the shared return type `QeexWebException` continue to work.

A catalog can contain methods that use either annotation. Import `@QeexProblemJson` from `dev.queryable.qeex.annotations` and `QeexProblemException` from `dev.queryable.qeex.exceptions`.

```java
@QeexProblemJson(
    id = 105,
    type = "https://api.example.com/problems/bad-hello",
    status = 400,
    title = "Bad hello request",
    detail = "Invalid greeting: %s"
)
QeexProblemException badHello(String greeting);
```

The HTTP response uses `application/problem+json`. Its `status` matches the HTTP status, and `detail` supports the same formatting as a QEEX message. The `id` identifies the entry for configuration overrides. Clients identify the problem type using `type`. If omitted, `type` defaults to `about:blank` and QEEX uses the HTTP status phrase when a title is available from the standard status table. Use `instance` to identify a specific occurrence. Omitted values for `detail` and `instance` are left out of the response.

Configure Problem Details separately from `qeex.messages`. The available override fields are `type`, `title`, `status`, `detail`, and `instance`. Use a stable `type` URI to preserve client compatibility. The `language.<tag>.title` and `language.<tag>.detail` fields select translated text. Use `extensions.<name>` to add string values to the JSON object.

```properties
qeex.problems[0].id=105
qeex.problems[0].status=422
qeex.problems[0].language.it.title=Saluto non valido
qeex.problems[0].language.it.detail=Il saluto "%s" non è valido
qeex.problems[0].extensions.hello=world
```

With `Accept-Language: it`, the response for `badHello("world")` uses HTTP 422 and `Content-Language: it`.

```json
{
  "type": "https://api.example.com/problems/bad-hello",
  "title": "Saluto non valido",
  "status": 422,
  "detail": "Il saluto \"world\" non è valido",
  "language": "it",
  "hello": "world"
}
```

Problem Details responses carry `Content-Language`. The response also includes the JSON `language` field when the problem has templates for more than one language.

### Throw a problem from an endpoint

An endpoint can declare `throws Exception`. Quarkus selects the mapper using the actual exception instance, and `@QeexProblemJson` still determines the response format.

```java
@GET
@Path("/hello")
public void hello() throws Exception {
    throw errors.badHello("world");
}
```

This returns `application/problem+json` with HTTP 400 from the catalog annotation. With the override for error ID `105` shown above, the HTTP status and the JSON `status` field are both 422.

The Java `throws` clause alone does not tell OpenAPI which catalog method supplies the error or which status and media type it returns.

### Try it in the integration test app

The demo catalog declares two `@QeexProblemJson` methods. The resource throws the first error and returns the second with `toResponse()`. [DemoErrors.java](integration-tests/src/main/java/dev/queryable/qeex/exceptions/DemoErrors.java) · [DemoResource.java](integration-tests/src/main/java/dev/queryable/qeex/service/rs/DemoResource.java)

Build and start the demo from the repository root.

```bash
mvn verify
java -jar integration-tests/target/quarkus-app/quarkus-run.jar
```

In another terminal, try both response paths.

```bash
curl -i -H 'Accept-Language: en' http://localhost:8080/errors/hello
curl -i http://localhost:8080/errors/missing-greeting
```

The first request returns HTTP 422 with an English translation, an occurrence URI, and the `hello` extension member. Its catalog method declares HTTP 400, which the demo's configuration overrides. The second returns HTTP 404 with `type: about:blank` and omits the JSON `language` field. Both responses use `application/problem+json`. [Demo configuration](integration-tests/src/main/resources/application.properties)

## OpenAPI integration

Starting in QEEX 1.1.0, when an application includes `quarkus-smallrye-openapi`, QEEX automatically adds catalog error responses to the OpenAPI document served by the application, typically at `/q/openapi`. Use the usual QEEX catalog annotations and REST endpoints. QEEX preserves responses already documented with `@APIResponse`. [Quarkus OpenAPI guide](https://quarkus.io/guides/openapi-swaggerui/)

### Document errors from multiple branches

An endpoint can throw one catalog error and return another with `toResponse()`. The example assumes an injected catalog whose `badHello` and `missingGreeting` methods both use `@QeexProblemJson`.

```java
@GET
@Path("/hello")
public Response hello(@QueryParam("invalid") boolean invalid) throws QeexWebException {
    if (invalid) {
        throw errors.badHello("world");
    }
    return errors.missingGreeting().toResponse();
}
```

The build-time bytecode analysis follows both branches and identifies the catalog method that supplies each response. This also applies if both branches return `toResponse()`, or if the endpoint stores the error in a local variable before throwing or returning it.

With the demo configuration, the OpenAPI operation describes both outcomes.

| Status | Catalog method | Media type |
| --- | --- | --- |
| `404` | `missingGreeting()` | `application/problem+json` |
| `422` | `badHello("world")` | `application/problem+json` |

The catalog declares status 400 for `badHello`, and the demo's `qeex.problems[0].status` overrides it to 422. QEEX identifies catalog methods and payload formats at build time. It applies the effective configuration when the OpenAPI document is initialized at application startup. Calls to `@QeexMessage` methods use the original QEEX schema and `application/json`.

A broad declaration such as `throws Exception` still allows QEEX to infer direct catalog calls in the endpoint body. If the analysis identifies no specific error and the endpoint declares `QeexWebException` or `QeexProblemException`, QEEX adds a generic `default` response. For errors produced in service methods or other indirect calls, use `@APIResponse` when you need an exact status in the document.

## Catalogs in a separate Maven module

If you package catalogs in a library, make sure Quarkus indexes the library. You can package a Jandex index with it or add an entry like this to the consuming application's configuration.

```properties
quarkus.index-dependency.shop-errors.group-id=org.acme.shop
quarkus.index-dependency.shop-errors.artifact-id=shop-errors
```

## Migrating from the Queryable Maven plugin

1. Add the extension dependency and update imports for `QeexExceptionBundle`, `QeexMessage`, and `QeexWebException` from `<groupId>.api.qeex` to `dev.queryable.qeex`. Keep the `annotations` and `exceptions` subpackages.
2. Keep the catalog interfaces and any application customizations. Remove the support classes and catalog `*Impl.java` files generated by the old goals.
3. Remove calls to `queryable:qeexinstall` and `queryable:qeexsource` from your scripts and POM. Run your usual Quarkus build.
4. If you still use a local `RsResponseService`, use the same QEEX branch in both `jsonErrorMessageResponse` and `jsonMessageResponse`.

   ```java
   if (object instanceof QeexWebException error) {
       return error.toResponse();
   }
   ```

[Previous QEEX workflow documentation](https://queryable.dev/docs/getting-started.html#qeex)
