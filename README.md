# Quarkus QEEX

Inspired by the typed message bundles in JBoss Logging Tools, QEEX brings that pattern to REST APIs. A Java interface gives each error a stable ID, an HTTP status, and a message template. Endpoints share the catalog, and clients can use the error ID even when the message is translated or revised. [JBoss Logging Tools documentation](https://jboss-logging.github.io/jboss-logging-tools/).

Quarkus generates an injectable implementation for each catalog and registers the REST exception mappers at build time. Keep the error definitions in Java and use runtime configuration for project names, status overrides, and translations. QEEX is a standalone Quarkus REST extension, so projects can adopt it independently of Queryable's data filtering.

## Add QEEX to a Quarkus 4 project

The examples use Java 21 and Quarkus 4.0.1. Install the current snapshot from this repository into your local Maven repository.

```bash
mvn install
```

In your Quarkus application, keep the Quarkus 4 BOM and Maven plugin. Add the QEEX dependency to your application's `pom.xml`.

```xml
<dependency>
    <groupId>dev.queryable.qeex</groupId>
    <artifactId>quarkus-qeex</artifactId>
    <version>1.0.0-SNAPSHOT</version>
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
