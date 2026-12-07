package dev.queryable.qeex.service.rs;

import java.math.BigDecimal;
import java.time.LocalDate;

import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.Response;
import dev.queryable.qeex.exceptions.DemoErrors;
import dev.queryable.qeex.exceptions.QeexWebException;

@Path("/errors")
public class DemoResource {
    @Inject
    DemoErrors errors;

    @Inject
    DemoErrors.GlobalLanguage globalLanguage;

    @GET
    @Path("/catalog")
    public void catalog() throws QeexWebException {
        throw errors.missing("A\\B\n", 3);
    }

    @GET
    @Path("/caught")
    public Response caught() {
        try {
            overridden();
            return Response.noContent().build();
        } catch (QeexWebException error) {
            return error.toResponse();
        }
    }

    @GET
    @Path("/override")
    public void overridden() throws QeexWebException {
        throw errors.overridden("C001");
    }

    @GET
    @Path("/payment")
    public void payment() throws QeexWebException {
        throw errors.paymentDue(LocalDate.of(2026, 12, 6), new BigDecimal("1234.50"));
    }

    @GET
    @Path("/global-language")
    public void globalLanguage() throws QeexWebException {
        throw globalLanguage.conflict();
    }

    @GET
    @Path("/internal")
    public void internal() throws QeexWebException {
        throw errors.internal();
    }

    @GET
    @Path("/hello")
    public void hello() throws QeexWebException {
        throw errors.badHello("world");
    }

    @GET
    @Path("/missing-greeting")
    public Response missingGreeting() {
        return errors.missingGreeting().toResponse();
    }

    @GET
    @Path("/branching")
    public Response branching(@QueryParam("invalid") boolean invalid) throws Exception {
        if (invalid) {
            throw errors.badHello("world");
        }
        var error = errors.missingGreeting();
        return error.toResponse();
    }

    @GET
    @Path("/discarded")
    public Response discarded() {
        errors.badHello("unused");
        return Response.noContent().build();
    }

    @GET
    @Path("/unexpected")
    public void unexpected() {
        throw new IllegalStateException("Internal application detail");
    }
}
