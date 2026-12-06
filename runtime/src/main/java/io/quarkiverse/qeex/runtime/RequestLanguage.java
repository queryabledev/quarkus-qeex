package io.quarkiverse.qeex.runtime;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import jakarta.enterprise.context.RequestScoped;

@RequestScoped
public class RequestLanguage {
    private List<Locale.LanguageRange> preferences = List.of();

    public String select(List<String> supported, String fallback) {
        String match = Locale.lookupTag(preferences, supported);
        return match == null ? fallback : match;
    }

    public void setPreferences(String language, String acceptLanguage) {
        var standard = parse(acceptLanguage);
        if (language == null || language.isBlank() || language.contains(",") || language.contains(";")) {
            preferences = standard;
            return;
        }
        var combined = new ArrayList<>(parse(language));
        combined.addAll(standard);
        preferences = List.copyOf(combined);
    }

    private static List<Locale.LanguageRange> parse(String value) {
        if (value == null || value.isBlank()) {
            return List.of();
        }
        try {
            return Locale.LanguageRange.parse(value);
        } catch (IllegalArgumentException ignored) {
            return List.of();
        }
    }
}
