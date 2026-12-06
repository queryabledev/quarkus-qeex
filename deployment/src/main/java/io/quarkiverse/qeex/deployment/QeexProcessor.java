package io.quarkiverse.qeex.deployment;

import static java.lang.reflect.Modifier.isAbstract;
import static java.lang.reflect.Modifier.isPrivate;
import static java.lang.reflect.Modifier.isStatic;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.jboss.jandex.AnnotationInstance;
import org.jboss.jandex.ClassInfo;
import org.jboss.jandex.DotName;
import org.jboss.jandex.IndexView;
import org.jboss.jandex.MethodInfo;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.ws.rs.Priorities;

import io.quarkiverse.qeex.annotations.QeexExceptionBundle;
import io.quarkiverse.qeex.annotations.QeexMessage;
import io.quarkiverse.qeex.exceptions.QeexWebException;
import io.quarkiverse.qeex.runtime.CatalogErrors;
import io.quarkiverse.qeex.runtime.DefaultExceptionMapper;
import io.quarkiverse.qeex.runtime.LanguageFilter;
import io.quarkiverse.qeex.runtime.QeexExceptionMapper;
import io.quarkiverse.qeex.runtime.RequestLanguage;
import io.quarkus.arc.deployment.AdditionalBeanBuildItem;
import io.quarkus.arc.deployment.GeneratedBeanBuildItem;
import io.quarkus.arc.deployment.GeneratedBeanGizmoAdaptor;
import io.quarkus.deployment.annotations.BuildProducer;
import io.quarkus.deployment.annotations.BuildStep;
import io.quarkus.deployment.builditem.CombinedIndexBuildItem;
import io.quarkus.deployment.builditem.FeatureBuildItem;
import io.quarkus.gizmo.ClassCreator;
import io.quarkus.gizmo.MethodDescriptor;
import io.quarkus.gizmo.ResultHandle;
import io.quarkus.resteasy.reactive.spi.ContainerRequestFilterBuildItem;
import io.quarkus.resteasy.reactive.spi.ExceptionMapperBuildItem;

class QeexProcessor {
    private static final DotName BUNDLE = DotName.createSimple(QeexExceptionBundle.class);
    private static final DotName MESSAGE = DotName.createSimple(QeexMessage.class);
    private static final DotName EXCEPTION = DotName.createSimple(QeexWebException.class);
    private static final MethodDescriptor CREATE_ERROR = MethodDescriptor.ofMethod(CatalogErrors.class, "create",
            QeexWebException.class, String.class, String.class, int.class, int.class, String.class, Object[].class);

    @BuildStep
    FeatureBuildItem feature() {
        return new FeatureBuildItem("qeex");
    }

    @BuildStep
    AdditionalBeanBuildItem requestLanguage() {
        return AdditionalBeanBuildItem.unremovableOf(RequestLanguage.class);
    }

    @BuildStep
    ContainerRequestFilterBuildItem languageFilter() {
        return new ContainerRequestFilterBuildItem.Builder(LanguageFilter.class.getName()).setRegisterAsBean(true).build();
    }

    @BuildStep
    void exceptionMappers(BuildProducer<ExceptionMapperBuildItem> mappers) {
        mappers.produce(new ExceptionMapperBuildItem(QeexExceptionMapper.class.getName(),
                QeexWebException.class.getName(), Priorities.USER + 1, true));
        mappers.produce(new ExceptionMapperBuildItem(DefaultExceptionMapper.class.getName(),
                Throwable.class.getName(), Priorities.USER + 1, true));
    }

    @BuildStep
    void generateCatalogs(CombinedIndexBuildItem combinedIndex, BuildProducer<GeneratedBeanBuildItem> beans) {
        IndexView index = combinedIndex.getIndex();
        var output = new GeneratedBeanGizmoAdaptor(beans);
        for (AnnotationInstance bundle : index.getAnnotations(BUNDLE)) {
            ClassInfo catalog = bundle.target().asClass();
            if (!catalog.isInterface() || catalog.isAnnotation() || isPrivate(catalog.flags()) || catalog.isSealed()) {
                throw new IllegalArgumentException("@QeexExceptionBundle requires a non-private, non-sealed interface: "
                        + catalog.name());
            }

            List<MethodInfo> methods = catalogMethods(index, catalog);
            Set<Integer> ids = new HashSet<>();
            for (MethodInfo method : methods) {
                int id = intValue(method.annotation(MESSAGE), "id", -1);
                if (id != -1 && !ids.add(id)) {
                    throw invalid(method, "duplicate error ID " + id + " in " + catalog.name());
                }
            }

            int nextId = intValue(bundle, "id", 100);
            try (var implementation = ClassCreator.builder().classOutput(output)
                    .className(catalog.name() + "$$QeexCatalog").interfaces(catalog.name().toString()).build()) {
                implementation.addAnnotation(ApplicationScoped.class);
                for (MethodInfo method : methods) {
                    var message = method.annotation(MESSAGE);
                    int id = intValue(message, "id", -1);
                    if (id == -1) {
                        do {
                            nextId = Math.incrementExact(nextId);
                        } while (!ids.add(nextId));
                        id = nextId;
                    }
                    int code = intValue(message, "code", 500);
                    if (code < 100 || code > 599) {
                        throw invalid(method, "invalid HTTP status " + code);
                    }
                    var body = implementation.getMethodCreator(MethodDescriptor.of(method));
                    ResultHandle[] arguments = new ResultHandle[method.parametersCount()];
                    for (int i = 0; i < arguments.length; i++) {
                        arguments[i] = body.getMethodParam(i);
                    }
                    var template = message.value("message");
                    var language = bundle.value("language");
                    body.returnValue(body.invokeStaticMethod(CREATE_ERROR,
                            body.load(bundle.value("project").asString()), body.load(language == null ? "" : language.asString()),
                            body.load(id), body.load(code), body.load(template == null ? "" : template.asString()),
                            body.marshalAsArray(Object.class, arguments)));
                }
            }
        }
    }

    private static List<MethodInfo> catalogMethods(IndexView index, ClassInfo catalog) {
        List<MethodInfo> methods = new ArrayList<>();
        Set<String> signatures = new HashSet<>();
        Set<DotName> visited = new HashSet<>();
        var pending = new ArrayDeque<ClassInfo>();
        pending.add(catalog);
        while (!pending.isEmpty()) {
            ClassInfo type = pending.remove();
            if (!visited.add(type.name())) {
                continue;
            }
            for (MethodInfo method : type.methodsInDeclarationOrder()) {
                if (isStatic(method.flags()) || isPrivate(method.flags())
                        || !signatures.add(method.name() + method.descriptor()) || !isAbstract(method.flags())) {
                    continue;
                }
                if (!method.hasAnnotation(MESSAGE) || !method.returnType().name().equals(EXCEPTION)) {
                    throw invalid(method, "abstract catalog methods must declare @QeexMessage and return QeexWebException");
                }
                methods.add(method);
            }
            for (DotName name : type.interfaceNames()) {
                ClassInfo parent = index.getClassByName(name);
                if (parent == null) {
                    throw new IllegalArgumentException("QEEX catalog " + catalog.name()
                            + " extends an unindexed interface: " + name);
                }
                pending.add(parent);
            }
        }
        return methods;
    }

    private static int intValue(AnnotationInstance annotation, String name, int fallback) {
        var value = annotation.value(name);
        return value == null ? fallback : value.asInt();
    }

    private static IllegalArgumentException invalid(MethodInfo method, String reason) {
        return new IllegalArgumentException("Invalid QEEX method " + method.declaringClass().name()
                + "#" + method.name() + ": " + reason);
    }
}
