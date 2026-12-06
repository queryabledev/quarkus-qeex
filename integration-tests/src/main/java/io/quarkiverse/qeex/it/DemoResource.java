package io.quarkiverse.qeex.it;

import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.core.Response;

import io.quarkiverse.qeex.exceptions.QeexWebException;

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
            raiseOverride();
            return Response.noContent().build();
        } catch (QeexWebException error) {
            return error.toResponse();
        }
    }

    private void raiseOverride() throws QeexWebException {
        throw errors.overridden("C001");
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
    @Path("/unexpected")
    public void unexpected() {
        throw new IllegalStateException("Internal application detail");
    }
}
