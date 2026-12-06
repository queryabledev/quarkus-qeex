package io.quarkiverse.qeex.runtime;

import jakarta.inject.Inject;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.container.ContainerRequestFilter;

public class LanguageFilter implements ContainerRequestFilter {
    @Inject
    RequestLanguage language;

    @Override
    public void filter(ContainerRequestContext request) {
        language.setPreferences(request.getHeaderString("language"), request.getHeaderString(HttpHeaders.ACCEPT_LANGUAGE));
    }
}
