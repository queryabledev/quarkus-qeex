package io.quarkiverse.qeex.it;

import io.quarkiverse.qeex.annotations.QeexExceptionBundle;
import io.quarkiverse.qeex.annotations.QeexMessage;
import io.quarkiverse.qeex.exceptions.QeexWebException;

@QeexExceptionBundle(project = "DEMO", language = "it")
public interface DemoErrors {
    @QeexMessage(code = 404, message = "Customer \"%s\" not found after %d attempts")
    QeexWebException missing(String customer, int attempts);

    @QeexMessage(id = 103, code = 404, message = "Annotation template %s")
    QeexWebException overridden(String customer);

    @QeexMessage(id = 101, message = "Unexpected catalog error")
    QeexWebException internal();

    @QeexExceptionBundle(project = "DEMO")
    interface GlobalLanguage {
        @QeexMessage(id = 201, code = 409, message = "Conflict")
        QeexWebException conflict();
    }
}
