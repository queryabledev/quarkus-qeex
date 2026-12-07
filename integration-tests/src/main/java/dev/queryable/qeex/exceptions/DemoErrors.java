package dev.queryable.qeex.exceptions;

import java.math.BigDecimal;
import java.time.LocalDate;

import dev.queryable.qeex.annotations.QeexExceptionBundle;
import dev.queryable.qeex.annotations.QeexMessage;
import dev.queryable.qeex.annotations.QeexProblemJson;
import dev.queryable.qeex.exceptions.QeexWebException;

@QeexExceptionBundle(project = "DEMO", language = "it")
public interface DemoErrors {
    @QeexMessage(code = 404, message = "Customer \"%s\" not found after %d attempts")
    QeexWebException missing(String customer, int attempts);

    @QeexMessage(id = 103, code = 404, message = "Annotation template %s")
    QeexWebException overridden(String customer);

    @QeexMessage(id = 104, code = 409, message = "Pagamento di %2$,.2f in scadenza il %1$td %1$tB %1$tY")
    QeexWebException paymentDue(LocalDate dueDate, BigDecimal amount);

    @QeexMessage(id = 101, message = "Unexpected catalog error")
    QeexWebException internal();

    @QeexProblemJson(id = 105, type = "https://example.com/problems/bad-hello", status = 400,
            title = "Bad hello request", detail = "Invalid greeting: %s")
    QeexWebException badHello(String greeting);

    @QeexProblemJson(id = 106, status = 404)
    QeexProblemException missingGreeting();

    @QeexExceptionBundle(project = "DEMO")
    interface GlobalLanguage {
        @QeexMessage(id = 201, code = 409, message = "Conflict")
        QeexWebException conflict();
    }
}
