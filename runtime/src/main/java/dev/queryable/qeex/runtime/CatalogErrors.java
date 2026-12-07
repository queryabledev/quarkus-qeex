package dev.queryable.qeex.runtime;

import java.net.URI;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

import org.eclipse.microprofile.config.ConfigProvider;

import dev.queryable.qeex.exceptions.QeexProblemException;
import dev.queryable.qeex.exceptions.QeexWebException;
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

        String selected = selectLanguage(templates.keySet(), fallback);
        return QeexWebException.builder(config.project().orElse(project))
                .id(id).code(code).message(format(templates.get(selected), selected, arguments)).language(selected);
    }

    public static QeexWebException createProblem(String project, String language, int id, int status,
            String type, String title, String detail, String instance, Object[] arguments) {
        var config = config();
        String fallback = language.isBlank() ? config.defaults().language() : language;
        var override = config.problems().orElseGet(List::of).stream().filter(entry -> entry.id() == id).findFirst();
        var base = new ProblemText(override.flatMap(QeexConfig.ProblemOverride::title).orElse(title),
                override.flatMap(QeexConfig.ProblemOverride::detail).orElse(detail));
        var templates = new TreeMap<String, ProblemText>(String.CASE_INSENSITIVE_ORDER);
        templates.put(fallback, base);
        override.ifPresent(entry -> entry.language().forEach((tag, translation) -> templates.put(tag,
                new ProblemText(translation.title().orElse(base.title()), translation.detail().orElse(base.detail())))));

        String selected = selectLanguage(templates.keySet(), fallback);
        var text = templates.get(selected);
        return new QeexProblemException(config.project().orElse(project), id,
                override.map(entry -> entry.status().orElse(status)).orElse(status),
                selected, override.flatMap(QeexConfig.ProblemOverride::type).orElseGet(() -> URI.create(type)),
                text.title(), format(text.detail(), selected, arguments),
                override.flatMap(QeexConfig.ProblemOverride::instance).orElseGet(() -> instance.isEmpty() ? null : URI.create(instance)),
                templates.size() > 1, override.map(QeexConfig.ProblemOverride::extensions).orElseGet(Map::of));
    }

    private static String selectLanguage(Collection<String> supported, String fallback) {
        var container = Arc.container();
        if (container.requestContext().isActive()) {
            return container.instance(RequestLanguage.class).get().select(List.copyOf(supported), fallback);
        }
        return fallback;
    }

    private static String format(String template, String language, Object[] arguments) {
        return arguments.length == 0 ? template : String.format(Locale.forLanguageTag(language), template, arguments);
    }

    private record ProblemText(String title, String detail) {
    }

    static QeexConfig config() {
        return ConfigProvider.getConfig().unwrap(SmallRyeConfig.class).getConfigMapping(QeexConfig.class);
    }
}
