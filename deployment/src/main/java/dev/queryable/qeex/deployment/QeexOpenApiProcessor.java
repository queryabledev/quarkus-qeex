package dev.queryable.qeex.deployment;

import static org.objectweb.asm.Opcodes.ARETURN;
import static org.objectweb.asm.Opcodes.ATHROW;
import static org.objectweb.asm.Opcodes.CHECKCAST;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.jboss.jandex.DotName;
import org.jboss.jandex.MethodInfo;
import org.jboss.logging.Logger;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.AnalyzerException;
import org.objectweb.asm.tree.analysis.Frame;
import org.objectweb.asm.tree.analysis.SourceInterpreter;
import org.objectweb.asm.tree.analysis.SourceValue;

import dev.queryable.qeex.exceptions.QeexProblemException;
import dev.queryable.qeex.exceptions.QeexWebException;
import io.quarkus.arc.deployment.AdditionalBeanBuildItem;
import io.quarkus.deployment.Capabilities;
import io.quarkus.deployment.annotations.BuildStep;
import io.quarkus.deployment.builditem.ApplicationArchivesBuildItem;
import io.quarkus.deployment.builditem.GeneratedResourceBuildItem;
import io.quarkus.deployment.builditem.nativeimage.NativeImageResourceBuildItem;
import io.quarkus.resteasy.reactive.server.deployment.ResteasyReactiveResourceMethodEntriesBuildItem;

class QeexOpenApiProcessor {
    private static final Logger LOG = Logger.getLogger(QeexOpenApiProcessor.class);
    private static final String OPENAPI = "io.quarkus.smallrye.openapi";
    private static final String FILTER = "dev.queryable.qeex.runtime.QeexOpenApiFilter";
    static final String METADATA = "META-INF/qeex/openapi-errors";
    private static final DotName WEB = DotName.createSimple(QeexWebException.class);
    private static final DotName PROBLEM = DotName.createSimple(QeexProblemException.class);
    private static final Set<String> QEEX_CATCH_TYPES = Set.of("java/lang/Throwable", "java/lang/Exception",
            WEB.toString().replace('.', '/'));

    @BuildStep
    AdditionalBeanBuildItem registerFilter(Capabilities capabilities) {
        return capabilities.isPresent(OPENAPI) ? AdditionalBeanBuildItem.unremovableOf(FILTER) : null;
    }

    @BuildStep
    NativeImageResourceBuildItem registerMetadata(Capabilities capabilities) {
        return capabilities.isPresent(OPENAPI) ? new NativeImageResourceBuildItem(METADATA) : null;
    }

    @BuildStep
    GeneratedResourceBuildItem describeErrors(Capabilities capabilities, ApplicationArchivesBuildItem archives,
            Optional<ResteasyReactiveResourceMethodEntriesBuildItem> resources,
            List<QeexCatalogMethodBuildItem> catalogMethods) throws IOException {
        if (!capabilities.isPresent(OPENAPI) || resources.isEmpty()) {
            return null;
        }
        Map<String, QeexCatalogMethodBuildItem> catalog = new HashMap<>();
        catalogMethods.forEach(method -> catalog.put(method.key(), method));
        Map<DotName, ClassNode> classes = new HashMap<>();
        var routes = new ArrayList<Route>();
        for (var entry : resources.get().getEntries()) {
            var endpoint = entry.getResourceMethod();
            var method = entry.getMethodInfo();
            if (endpoint.getHttpMethod() == null) {
                continue;
            }

            var owner = classes.computeIfAbsent(method.declaringClass().name(), name -> readClass(archives, name));
            var errors = findErrors(owner, method, catalog);
            var declared = method.exceptions().stream().map(type -> type.name()).toList();
            boolean webFallback = errors.isEmpty() && declared.contains(WEB);
            boolean problemFallback = errors.isEmpty() && (webFallback || declared.contains(PROBLEM));
            if (!errors.isEmpty() || webFallback || problemFallback) {
                String path = joinPath(entry.getBasicResourceClassInfo().getPath(), endpoint.getPath());
                routes.add(new Route(path, endpoint.getHttpMethod(), errors, webFallback, problemFallback));
            }
        }

        var bytes = new ByteArrayOutputStream();
        try (var data = new DataOutputStream(bytes)) {
            data.writeInt(routes.size());
            for (var route : routes) {
                data.writeUTF(route.path());
                data.writeUTF(route.verb());
                data.writeBoolean(route.webFallback());
                data.writeBoolean(route.problemFallback());
                data.writeInt(route.errors().size());
                for (var error : route.errors()) {
                    data.writeInt(error.id);
                    data.writeInt(error.status);
                    data.writeBoolean(error.problem);
                }
            }
        }
        return new GeneratedResourceBuildItem(METADATA, bytes.toByteArray());
    }

    private static ClassNode readClass(ApplicationArchivesBuildItem archives, DotName name) {
        var archive = archives.containingArchive(name);
        if (archive == null) {
            return null;
        }
        var path = archive.getChildPath(name.toString().replace('.', '/') + ".class");
        if (path == null) {
            return null;
        }
        try (var stream = Files.newInputStream(path)) {
            var node = new ClassNode();
            new ClassReader(stream).accept(node, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
            return node;
        } catch (IOException e) {
            LOG.debugf(e, "Could not read bytecode for %s", name);
            return null;
        }
    }

    private static Set<QeexCatalogMethodBuildItem> findErrors(ClassNode owner, MethodInfo method,
            Map<String, QeexCatalogMethodBuildItem> catalog) {
        if (owner == null || catalog.isEmpty()) {
            return Set.of();
        }
        for (var candidate : owner.methods) {
            if (candidate.name.equals(method.name()) && candidate.desc.equals(method.descriptor())) {
                try {
                    return findErrors(owner.name, candidate, catalog);
                } catch (AnalyzerException e) {
                    LOG.debugf(e, "Could not analyze QEEX errors for %s", method);
                    return Set.of();
                }
            }
        }
        return Set.of();
    }

    private static Set<QeexCatalogMethodBuildItem> findErrors(String owner, MethodNode method,
            Map<String, QeexCatalogMethodBuildItem> catalog) throws AnalyzerException {
        var frames = new Analyzer<>(new ProvenanceInterpreter()).analyze(owner, method);
        Set<QeexCatalogMethodBuildItem> errors = new LinkedHashSet<>();
        for (int i = 0; i < frames.length; i++) {
            var instruction = method.instructions.get(i);
            Frame<SourceValue> frame = frames[i];
            if (frame == null || frame.getStackSize() == 0) {
                continue;
            }
            if (instruction.getOpcode() == ATHROW) {
                for (var error : catalogSources(top(frame), catalog)) {
                    if (!isCaught(method, i, error.problem)) {
                        errors.add(error);
                    }
                }
            } else if (instruction.getOpcode() == ARETURN) {
                for (var source : top(frame).insns) {
                    if (source instanceof MethodInsnNode call && call.name.equals("toResponse")
                            && call.desc.equals("()Ljakarta/ws/rs/core/Response;")) {
                        var receiver = top(frames[method.instructions.indexOf(call)]);
                        errors.addAll(catalogSources(receiver, catalog));
                    }
                }
            }
        }
        return errors;
    }

    private static Set<QeexCatalogMethodBuildItem> catalogSources(SourceValue value,
            Map<String, QeexCatalogMethodBuildItem> catalog) {
        Set<QeexCatalogMethodBuildItem> errors = new LinkedHashSet<>();
        for (var instruction : value.insns) {
            if (instruction instanceof MethodInsnNode call) {
                var error = catalog.get(call.owner + "." + call.name + call.desc);
                if (error != null) {
                    errors.add(error);
                }
            }
        }
        return errors;
    }

    private static boolean isCaught(MethodNode method, int index, boolean problem) {
        return method.tryCatchBlocks.stream().anyMatch(handler -> index >= method.instructions.indexOf(handler.start)
                && index < method.instructions.indexOf(handler.end) && handler.type != null
                && (QEEX_CATCH_TYPES.contains(handler.type)
                        || problem && handler.type.equals(PROBLEM.toString().replace('.', '/'))));
    }

    private static SourceValue top(Frame<SourceValue> frame) {
        return frame.getStack(frame.getStackSize() - 1);
    }

    private static String joinPath(String base, String path) {
        String joined = (base == null ? "" : base) + "/" + (path == null ? "" : path);
        joined = joined.replaceAll("/+", "/").replaceAll("/+$", "");
        return joined.isEmpty() ? "/" : joined;
    }

    private record Route(String path, String verb, Set<QeexCatalogMethodBuildItem> errors, boolean webFallback,
            boolean problemFallback) {
    }

    private static final class ProvenanceInterpreter extends SourceInterpreter {
        ProvenanceInterpreter() {
            super(org.objectweb.asm.Opcodes.ASM9);
        }

        @Override
        public SourceValue copyOperation(AbstractInsnNode instruction, SourceValue value) {
            return value;
        }

        @Override
        public SourceValue unaryOperation(AbstractInsnNode instruction, SourceValue value) {
            return instruction.getOpcode() == CHECKCAST ? value : super.unaryOperation(instruction, value);
        }
    }
}
