package dev.queryable.qeex.deployment;

import static java.lang.reflect.Modifier.isAbstract;
import static java.lang.reflect.Modifier.isPrivate;
import static java.lang.reflect.Modifier.isStatic;

import java.net.URI;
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

import dev.queryable.qeex.annotations.QeexExceptionBundle;
import dev.queryable.qeex.annotations.QeexMessage;
import dev.queryable.qeex.annotations.QeexProblemJson;
import dev.queryable.qeex.exceptions.QeexProblemException;
import dev.queryable.qeex.exceptions.QeexWebException;
import dev.queryable.qeex.runtime.CatalogErrors;
import dev.queryable.qeex.runtime.DefaultExceptionMapper;
import dev.queryable.qeex.runtime.LanguageFilter;
import dev.queryable.qeex.runtime.QeexExceptionMapper;
import dev.queryable.qeex.runtime.RequestLanguage;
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
    private static final DotName PROBLEM = DotName.createSimple(QeexProblemJson.class);
    private static final DotName EXCEPTION = DotName.createSimple(QeexWebException.class);
    private static final DotName PROBLEM_EXCEPTION = DotName.createSimple(QeexProblemException.class);
    private static final MethodDescriptor CREATE_ERROR = MethodDescriptor.ofMethod(CatalogErrors.class, "create",
            QeexWebException.class, String.class, String.class, int.class, int.class, String.class, Object[].class);
    private static final MethodDescriptor CREATE_PROBLEM = MethodDescriptor.ofMethod(CatalogErrors.class, "createProblem",
            QeexWebException.class, String.class, String.class, int.class, int.class, String.class, String.class,
            String.class, String.class, Object[].class);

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
    void generateCatalogs(CombinedIndexBuildItem combinedIndex, BuildProducer<GeneratedBeanBuildItem> beans,
            BuildProducer<QeexCatalogMethodBuildItem> catalogMethods) {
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
                int id = intValue(errorAnnotation(method), "id", -1);
                if (id != -1 && !ids.add(id)) {
                    throw invalid(method, "duplicate error ID " + id + " in " + catalog.name());
                }
            }

            int nextId = intValue(bundle, "id", 100);
            try (var implementation = ClassCreator.builder().classOutput(output)
                    .className(catalog.name() + "$$QeexCatalog").interfaces(catalog.name().toString()).build()) {
                implementation.addAnnotation(ApplicationScoped.class);
                for (MethodInfo method : methods) {
                    var message = errorAnnotation(method);
                    int id = intValue(message, "id", -1);
                    if (id == -1) {
                        do {
                            nextId = Math.incrementExact(nextId);
                        } while (!ids.add(nextId));
                        id = nextId;
                    }
                    boolean problem = message.name().equals(PROBLEM);
                    int code = intValue(message, problem ? "status" : "code", 500);
                    if (code < 100 || code > 599) {
                        throw invalid(method, "invalid HTTP status " + code);
                    }
                    catalogMethods.produce(new QeexCatalogMethodBuildItem(catalog.name().toString(), method.name(),
                            method.descriptor(), id, code, problem));
                    var body = implementation.getMethodCreator(MethodDescriptor.of(method));
                    ResultHandle[] arguments = new ResultHandle[method.parametersCount()];
                    for (int i = 0; i < arguments.length; i++) {
                        arguments[i] = body.getMethodParam(i);
                    }
                    var project = body.load(bundle.value("project").asString());
                    var language = body.load(stringValue(bundle, "language", ""));
                    var errorId = body.load(id);
                    var status = body.load(code);
                    var parameters = body.marshalAsArray(Object.class, arguments);
                    if (problem) {
                        String type = uriReference(method, message, "type", "about:blank");
                        String instance = uriReference(method, message, "instance", "");
                        var error = body.invokeStaticMethod(CREATE_PROBLEM, project, language, errorId, status,
                                body.load(type), body.load(stringValue(message, "title", "")),
                                body.load(stringValue(message, "detail", "")), body.load(instance), parameters);
                        body.returnValue(method.returnType().name().equals(PROBLEM_EXCEPTION)
                                ? body.checkCast(error, QeexProblemException.class) : error);
                    } else {
                        body.returnValue(body.invokeStaticMethod(CREATE_ERROR, project, language, errorId, status,
                                body.load(stringValue(message, "message", "")), parameters));
                    }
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
                boolean problem = method.hasAnnotation(PROBLEM);
                if (method.hasAnnotation(MESSAGE) == problem) {
                    throw invalid(method, "abstract catalog methods must declare exactly one of @QeexMessage and @QeexProblemJson");
                }
                DotName returnType = method.returnType().name();
                if (!returnType.equals(EXCEPTION) && !(problem && returnType.equals(PROBLEM_EXCEPTION))) {
                    throw invalid(method, problem ? "@QeexProblemJson requires QeexWebException or QeexProblemException"
                            : "@QeexMessage requires QeexWebException");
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

    private static AnnotationInstance errorAnnotation(MethodInfo method) {
        var problem = method.annotation(PROBLEM);
        return problem == null ? method.annotation(MESSAGE) : problem;
    }

    private static String uriReference(MethodInfo method, AnnotationInstance annotation, String name, String fallback) {
        String value = stringValue(annotation, name, fallback);
        try {
            URI.create(value);
        } catch (IllegalArgumentException exception) {
            throw invalid(method, name + " is not a valid URI reference: " + value);
        }
        return value;
    }

    private static String stringValue(AnnotationInstance annotation, String name, String fallback) {
        var value = annotation.value(name);
        return value == null ? fallback : value.asString();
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
