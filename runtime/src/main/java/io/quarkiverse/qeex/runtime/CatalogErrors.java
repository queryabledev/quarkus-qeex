package io.quarkiverse.qeex.runtime;

import java.util.List;
import java.util.Locale;
import java.util.TreeMap;

import org.eclipse.microprofile.config.ConfigProvider;

import io.quarkiverse.qeex.exceptions.QeexWebException;
import io.quarkus.arc.Arc;
import io.smallrye.config.SmallRyeConfig;

public final class CatalogErrors {
    private CatalogErrors() {
    }

    public static QeexWebException create(String project, String language, int id, int code,
            String message, Object[] arguments) {
        var config = config();
        String fallback = language.isBlank() ? config.defaults().language() : language;
        var templates = new TreeMap<String, String>(String.CASE_INSENSITIVE_ORDER);
        templates.put(fallback, message);
        for (var override : config.messages().orElseGet(List::of)) {
            if (override.id() == id) {
                code = override.code().orElse(code);
                override.message().ifPresent(template -> templates.put(fallback, template));
                templates.putAll(override.language());
                break;
            }
        }

        String selected = fallback;
        var container = Arc.container();
        if (container.requestContext().isActive()) {
            selected = container.instance(RequestLanguage.class).get().select(List.copyOf(templates.keySet()), fallback);
        }
        String template = templates.get(selected);
        String formatted = arguments.length == 0 ? template
                : String.format(Locale.forLanguageTag(selected), template, arguments);
        return QeexWebException.builder(config.project().orElse(project))
                .id(id).code(code).message(formatted).language(selected);
    }

    static QeexConfig config() {
        return ConfigProvider.getConfig().unwrap(SmallRyeConfig.class).getConfigMapping(QeexConfig.class);
    }
}
