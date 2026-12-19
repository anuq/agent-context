package dev.agentcontext.resolve;

import dev.agentcontext.AgentContextInfo;
import dev.agentcontext.framework.AnnotationValues;
import dev.agentcontext.framework.FrameworkLinker;
import dev.agentcontext.framework.ResourceLinker;
import dev.agentcontext.model.ContextGraph;
import dev.agentcontext.model.EdgeKind;
import dev.agentcontext.model.ModuleInfo;
import dev.agentcontext.model.NodeKind;
import dev.agentcontext.model.Origin;
import dev.agentcontext.model.SymbolEdge;
import dev.agentcontext.model.SymbolNode;
import dev.agentcontext.model.Visibility;
import dev.agentcontext.parse.ParsedFile;
import dev.agentcontext.spi.GraphAugmentor;
import dev.agentcontext.spi.GraphSink;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.ServiceLoader;
import java.util.Set;

/**
 * Binds parsed source and bytecode into one symbol graph: exact descriptors,
 * resolved calls, and interface-to-implementation links.
 * Source is applied first so names, lines, and generics come from the .java file.
 * Bytecode is then merged onto the same type: matching members become
 * {@code SOURCE_AND_BYTECODE}, and members that exist only in the class file
 * (Lombok accessors, bridges already filtered) are added as {@code BYTECODE}.
 */
public final class GraphAssembler {
    private GraphAssembler() {
    }

    public static ContextGraph assemble(
            List<ModuleInfo> modules,
            List<ParsedFile> files,
            String tokenizer,
            List<String> warnings
    ) {
        Assembly assembly = mergeParsedFiles(files, warnings);
        addStructuralNodesAndEdges(modules, assembly);
        addCallsAndOverrides(assembly);
        addImports(assembly);
        runLinkersAndAugmentors(assembly, warnings);
        return deduplicate(tokenizer, assembly);
    }

    private static Assembly mergeParsedFiles(List<ParsedFile> files, List<String> warnings) {
        Map<String, TypeModel> types = new LinkedHashMap<>();
        List<ParsedFile> ordered = new ArrayList<>(files);
        ordered.sort(Comparator.comparing(ParsedFile::relativePath).thenComparing(file -> file.kind().name()));
        // Source first: bytecode then fills descriptors and generated members onto those types.
        for (ParsedFile file : ordered) {
            if (file.kind() == ParsedFile.FileKind.SOURCE) {
                applySource(file, types, warnings);
            }
        }
        for (ParsedFile file : ordered) {
            if (file.kind() == ParsedFile.FileKind.BYTECODE) {
                applyBytecode(file, types);
            }
        }
        TypeNames resolver = new TypeNames(types.keySet());
        for (TypeModel type : types.values()) {
            resolveType(type, resolver);
        }
        for (TypeModel type : types.values()) {
            type.mergeMembers();
        }
        return new Assembly(ordered, types, resolver);
    }

    private static void addStructuralNodesAndEdges(List<ModuleInfo> modules, Assembly assembly) {
        for (ModuleInfo module : modules) {
            assembly.moduleInfos.put(module.name(), module);
        }
        for (TypeModel type : assembly.types.values()) {
            if (!type.module.isBlank()) {
                assembly.moduleInfos.putIfAbsent(type.module, new ModuleInfo(type.module, ".", List.of()));
            }
        }
        for (ParsedFile file : assembly.ordered) {
            if (file.kind() != ParsedFile.FileKind.SOURCE) {
                continue;
            }
            if (file.types().isEmpty() && file.imports().isEmpty()) {
                continue;
            }
            assembly.fileNodes.put(file.relativePath(), SymbolNode.file(file.relativePath(), file.moduleName(), file.imports()));
        }
        for (TypeModel type : assembly.types.values()) {
            // A type seen only in bytecode still needs a file node, otherwise DECLARED_IN has nowhere to point.
            if (type.file != null && type.file.endsWith(".class") && !assembly.fileNodes.containsKey(type.file)) {
                assembly.fileNodes.put(type.file, SymbolNode.file(type.file, type.module, List.of()));
            }
            assembly.nodes.add(typeNode(type));
            for (MemberModel member : type.members) {
                assembly.nodes.add(memberNode(type, member));
            }
        }
        Set<String> packageIds = new LinkedHashSet<>();
        for (TypeModel type : assembly.types.values()) {
            String packageId = packageId(type.module, type.packageName);
            if (packageIds.add(packageId)) {
                assembly.nodes.add(packageNode(type.module, type.packageName));
                assembly.edges.add(new SymbolEdge(moduleId(type.module), packageId, EdgeKind.CONTAINS, 0));
            }
            String parent = Names.outerType(type.fqn);
            if (parent != null && assembly.types.containsKey(parent)) {
                assembly.edges.add(new SymbolEdge(parent, type.fqn, EdgeKind.CONTAINS, type.line));
            } else {
                assembly.edges.add(new SymbolEdge(packageId, type.fqn, EdgeKind.CONTAINS, type.line));
            }
            if (type.file != null && assembly.fileNodes.containsKey(type.file)) {
                assembly.edges.add(new SymbolEdge(type.fqn, fileId(type.file), EdgeKind.DECLARED_IN, type.line));
            }
            for (MemberModel member : type.members) {
                assembly.edges.add(new SymbolEdge(type.fqn, member.id(), EdgeKind.CONTAINS, member.line));
                for (String used : member.usedTypes) {
                    addTypeUse(type, member, used, assembly.external, assembly.edges);
                }
            }
            if (type.superFqn != null && !isTrivialSuper(type.superFqn)) {
                TypeModel target = ensureExternal(assembly.external, type.superFqn, NodeKind.CLASS);
                assembly.edges.add(new SymbolEdge(type.fqn, target.fqn, EdgeKind.EXTENDS, type.line));
            }
            for (String interfaceFqn : type.interfaceFqns) {
                TypeModel target = assembly.types.containsKey(interfaceFqn)
                        ? assembly.types.get(interfaceFqn)
                        : ensureExternal(assembly.external, interfaceFqn, NodeKind.INTERFACE);
                assembly.edges.add(new SymbolEdge(type.fqn, target.fqn, EdgeKind.IMPLEMENTS, type.line));
            }
            addAnnotations(type.fqn, type.annotations, type, assembly.external, assembly.edges);
            for (MemberModel member : type.members) {
                addAnnotations(member.id(), member.annotations, type, assembly.external, assembly.edges);
            }
        }
    }

    private static void addCallsAndOverrides(Assembly assembly) {
        for (TypeModel type : assembly.types.values()) {
            for (MemberModel member : type.methods()) {
                resolveCalls(type, member, assembly.types, assembly.resolver, assembly.edges);
            }
            linkOverrides(type, assembly.types, assembly.edges);
        }
    }

    private static void addImports(Assembly assembly) {
        for (ParsedFile file : assembly.ordered) {
            if (file.kind() != ParsedFile.FileKind.SOURCE || !assembly.fileNodes.containsKey(file.relativePath())) {
                continue;
            }
            String from = fileId(file.relativePath());
            TypeModel context = file.types().isEmpty() ? null : assembly.types.get(file.types().get(0).fqn());
            String packageName = file.packageName();
            String enclosing = context == null ? null : context.fqn;
            for (String item : file.imports()) {
                if (item.startsWith("static ") || item.endsWith(".*")) {
                    continue;
                }
                String resolved = assembly.resolver.resolve(item, packageName, enclosing, file.imports(), Set.of());
                if (resolved == null || isJavaLang(resolved)) {
                    continue;
                }
                TypeModel target = assembly.types.containsKey(resolved)
                        ? assembly.types.get(resolved)
                        : ensureExternal(assembly.external, resolved, NodeKind.CLASS);
                assembly.edges.add(new SymbolEdge(from, target.fqn, EdgeKind.IMPORTS, 0));
            }
        }
    }

    private static void runLinkersAndAugmentors(Assembly assembly, List<String> warnings) {
        assembly.nodes.addAll(assembly.fileNodes.values());
        for (ModuleInfo module : assembly.moduleInfos.values()) {
            assembly.nodes.add(moduleNode(module));
        }
        for (TypeModel extra : assembly.external.values()) {
            assembly.nodes.add(typeNode(extra));
        }
        addModuleDependencies(assembly.moduleInfos.values(), assembly.types, assembly.edges);
        List<FrameworkLinker.TypeFact> facts = frameworkFacts(assembly.types);
        FrameworkLinker.link(facts, assembly.nodes, assembly.edges);
        ResourceLinker.link(assembly.ordered, facts, assembly.nodes, assembly.edges);

        GraphSink sink = new GraphSink() {
            @Override
            public void addNode(SymbolNode node) {
                assembly.nodes.add(node);
            }

            @Override
            public void addEdge(SymbolEdge edge) {
                assembly.edges.add(edge);
            }
        };
        try {
            ServiceLoader.load(GraphAugmentor.class, GraphAugmentor.class.getClassLoader())
                    .forEach(augmentor -> augmentor.augment(sink));
        } catch (Throwable throwable) {
            warnings.add("Graph augmentor failed: " + throwable.getMessage());
        }
    }

    private static ContextGraph deduplicate(String tokenizer, Assembly assembly) {
        // Source, bytecode, and framework linking can emit the same id twice. Keep the richer node.
        Map<String, SymbolNode> uniqueNodes = new LinkedHashMap<>();
        for (SymbolNode node : assembly.nodes) {
            SymbolNode previous = uniqueNodes.get(node.id());
            if (previous == null || richness(node) > richness(previous)) {
                uniqueNodes.put(node.id(), node);
            }
        }
        Map<String, SymbolEdge> uniqueEdges = new LinkedHashMap<>();
        for (SymbolEdge edge : assembly.edges) {
            String key = edge.kind().name() + "\0" + edge.from() + "\0" + edge.to();
            SymbolEdge previous = uniqueEdges.get(key);
            // Prefer a real source line over line 0, and the earliest line when both are known.
            if (previous == null || (edge.line() > 0 && (previous.line() == 0 || edge.line() < previous.line()))) {
                uniqueEdges.put(key, edge);
            }
        }
        return new ContextGraph(
                AgentContextInfo.SCHEMA_VERSION,
                AgentContextInfo.VERSION,
                tokenizer,
                new ArrayList<>(assembly.moduleInfos.values()),
                new ArrayList<>(uniqueNodes.values()),
                new ArrayList<>(uniqueEdges.values())
        );
    }

    private static final class Assembly {
        private final List<ParsedFile> ordered;
        private final Map<String, TypeModel> types;
        private final TypeNames resolver;
        private final Map<String, TypeModel> external = new LinkedHashMap<>();
        private final List<SymbolNode> nodes = new ArrayList<>();
        private final List<SymbolEdge> edges = new ArrayList<>();
        private final Map<String, ModuleInfo> moduleInfos = new LinkedHashMap<>();
        private final Map<String, SymbolNode> fileNodes = new LinkedHashMap<>();

        private Assembly(List<ParsedFile> ordered, Map<String, TypeModel> types, TypeNames resolver) {
            this.ordered = ordered;
            this.types = types;
            this.resolver = resolver;
        }
    }

    private static void applySource(ParsedFile file, Map<String, TypeModel> types, List<String> warnings) {
        for (ParsedFile.Type type : file.types()) {
            TypeModel existing = types.get(type.fqn());
            if (existing != null && existing.fromSource) {
                // The same FQN in two source files is a project error. Keep the first declaration.
                warnings.add(file.relativePath() + ": duplicate type " + type.fqn());
                continue;
            }
            TypeModel model = existing == null ? new TypeModel(type.fqn()) : existing;
            model.applySource(file, type);
            types.put(type.fqn(), model);
        }
    }

    private static void applyBytecode(ParsedFile file, Map<String, TypeModel> types) {
        for (ParsedFile.Type type : file.types()) {
            TypeModel model = types.computeIfAbsent(type.fqn(), TypeModel::new);
            model.applyBytecode(file, type);
        }
    }

    private static void resolveType(TypeModel type, TypeNames resolver) {
        Set<String> typeParameters = TypeNames.typeParameters(type.typeParameters);
        type.superFqn = resolveName(resolver, type, type.superRaw, typeParameters);
        if ("java.lang.Object".equals(type.superFqn) || "java.lang.Record".equals(type.superFqn)
                || "java.lang.Enum".equals(type.superFqn)) {
            type.superFqn = null;
        }
        List<String> interfaces = new ArrayList<>();
        for (String raw : type.interfaceRaws) {
            String resolved = resolveName(resolver, type, raw, typeParameters);
            if (resolved != null) {
                interfaces.add(resolved);
            }
        }
        interfaces.sort(String::compareTo);
        type.interfaceFqns = interfaces;
        type.annotations = resolveAnnotations(type, type.annotations, resolver);
        for (MemberModel member : type.sourceMembers) {
            resolveMember(resolver, type, member, typeParameters);
        }
        for (MemberModel member : type.byteMembers) {
            resolveMember(resolver, type, member, typeParameters);
        }
    }

    private static void resolveMember(TypeNames resolver, TypeModel type, MemberModel member, Set<String> typeParameters) {
        Set<String> parameters = new LinkedHashSet<>(typeParameters);
        parameters.addAll(member.typeParameters);
        if (member.returnRaw != null) {
            member.returnFqn = resolveName(resolver, type, member.returnRaw, parameters);
        }
        for (ParamModel parameter : member.parameters) {
            parameter.fqn = resolveName(resolver, type, parameter.raw, parameters);
        }
        // Source methods have no JVM descriptor until every parameter and the return type resolve.
        // The descriptor is what later lets a source method match its bytecode twin.
        if (member.descriptor == null) {
            List<String> parameterTypes = new ArrayList<>();
            boolean complete = member.returnFqn != null || "void".equals(member.returnRaw);
            String returnType = member.constructor ? "void" : member.returnFqn;
            if (member.constructor) {
                complete = true;
                returnType = "void";
            }
            for (ParamModel parameter : member.parameters) {
                if (parameter.fqn == null) {
                    complete = false;
                    break;
                }
                parameterTypes.add(parameter.fqn);
            }
            if (complete && returnType != null) {
                member.descriptor = Descriptors.method(returnType, parameterTypes);
            }
        }
        member.usedTypes.clear();
        rememberUse(resolver, type, member, member.returnRaw, member.returnFqn, parameters);
        for (ParamModel parameter : member.parameters) {
            rememberUse(resolver, type, member, parameter.raw, parameter.fqn, parameters);
        }
        List<String> annotations = new ArrayList<>();
        for (String annotation : member.rawAnnotations) {
            String packed = packResolvedAnnotation(resolver, type, annotation, parameters);
            if (packed != null) {
                annotations.add(packed);
            }
        }
        member.annotations = annotations;
    }

    private static List<String> resolveAnnotations(TypeModel type, List<String> rawAnnotations, TypeNames resolver) {
        List<String> resolved = new ArrayList<>();
        Set<String> parameters = TypeNames.typeParameters(type.typeParameters);
        for (String annotation : rawAnnotations) {
            String packed = packResolvedAnnotation(resolver, type, annotation, parameters);
            if (packed != null) {
                resolved.add(packed);
            }
        }
        return resolved;
    }

    private static String packResolvedAnnotation(
            TypeNames resolver,
            TypeModel type,
            String annotation,
            Set<String> parameters
    ) {
        String rawName = AnnotationValues.name(annotation);
        String resolved = resolveName(resolver, type, rawName, parameters);
        String name = resolved == null || resolved.isBlank() ? rawName : resolved;
        if (isNoiseAnnotation(name)) {
            return null;
        }
        return AnnotationValues.pack(name, AnnotationValues.attributes(annotation));
    }

    private static void rememberUse(
            TypeNames resolver,
            TypeModel type,
            MemberModel member,
            String raw,
            String resolved,
            Set<String> typeParameters
    ) {
        if (resolved != null) {
            member.usedTypes.add(resolved);
        }
        for (String atom : typeAtoms(raw)) {
            String atomResolved = resolveName(resolver, type, atom, typeParameters);
            if (atomResolved != null) {
                member.usedTypes.add(atomResolved);
            }
        }
    }

    private static List<String> typeAtoms(String raw) {
        if (raw == null || raw.isBlank()) {
            return List.of();
        }
        String cleaned = raw.replace("extends", " ").replace("super", " ").replace("?", " ");
        String[] parts = cleaned.split("[^A-Za-z0-9_.$]+");
        List<String> names = new ArrayList<>();
        for (String part : parts) {
            if (!part.isBlank() && !Names.isPrimitive(part)) {
                names.add(part);
            }
        }
        return names;
    }

    private static String resolveName(TypeNames resolver, TypeModel type, String raw, Set<String> typeParameters) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        return resolver.resolve(raw, type.packageName, type.fqn, type.imports, typeParameters);
    }

    private static void resolveCalls(
            TypeModel owner,
            MemberModel member,
            Map<String, TypeModel> types,
            TypeNames resolver,
            List<SymbolEdge> edges
    ) {
        // Bytecode calls name the exact owner and descriptor. Source calls are used only when no class file was indexed.
        List<ParsedFile.Call> calls = member.hasBytecode ? member.bytecodeCalls : member.sourceCalls;
        for (ParsedFile.Call call : calls) {
            if (call.bytecodeOwner() != null) {
                TypeModel targetType = types.get(call.bytecodeOwner());
                if (targetType == null) {
                    continue;
                }
                MemberModel target = targetType.findMethod(call.callee(), call.bytecodeDescriptor(), call.arity(), true);
                if (target != null) {
                    edges.add(new SymbolEdge(member.id(), target.id(), EdgeKind.CALLS, call.line()));
                }
                continue;
            }
            String receiver = call.receiverIsCurrentType() || call.receiverTypeName() == null
                    ? owner.fqn
                    : resolver.resolve(call.receiverTypeName(), owner.packageName, owner.fqn, owner.imports, TypeNames.typeParameters(owner.typeParameters));
            if (receiver == null) {
                continue;
            }
            if (receiver.endsWith("[]")) {
                continue;
            }
            TypeModel targetType = types.get(receiver);
            if (targetType == null) {
                continue;
            }
            List<Candidate> candidates = hierarchy(targetType, types, call.callee(), call.arity(), "<init>".equals(call.callee()));
            Candidate best = pick(owner, call, candidates, resolver);
            if (best != null) {
                edges.add(new SymbolEdge(member.id(), best.method.id(), EdgeKind.CALLS, call.line()));
            }
        }
    }

    private static List<Candidate> hierarchy(
            TypeModel start,
            Map<String, TypeModel> types,
            String name,
            int arity,
            boolean constructor
    ) {
        List<Candidate> candidates = new ArrayList<>();
        ArrayDeque<TypeModel> queue = new ArrayDeque<>();
        Set<String> seen = new LinkedHashSet<>();
        queue.add(start);
        int distance = 0;
        while (!queue.isEmpty()) {
            int level = queue.size();
            for (int i = 0; i < level; i++) {
                TypeModel current = queue.removeFirst();
                if (!seen.add(current.fqn)) {
                    continue;
                }
                for (MemberModel method : current.methods()) {
                    if (method.constructor != constructor || !method.name.equals(name) || method.parameters.size() != arity) {
                        continue;
                    }
                    candidates.add(new Candidate(method, distance));
                }
                List<TypeModel> parents = new ArrayList<>();
                if (current.superFqn != null && types.containsKey(current.superFqn)) {
                    parents.add(types.get(current.superFqn));
                }
                List<String> interfaces = new ArrayList<>(current.interfaceFqns);
                interfaces.sort(String::compareTo);
                for (String interfaceFqn : interfaces) {
                    if (types.containsKey(interfaceFqn)) {
                        parents.add(types.get(interfaceFqn));
                    }
                }
                // Superclass first, then interfaces by name, so hierarchy walks stay deterministic.
                if (current.superFqn != null) {
                    parents.sort(Comparator.comparing((TypeModel parent) -> parent.fqn.equals(current.superFqn) ? 0 : 1)
                            .thenComparing(parent -> parent.fqn));
                } else {
                    parents.sort(Comparator.comparing(parent -> parent.fqn));
                }
                queue.addAll(parents);
            }
            distance++;
        }
        return candidates;
    }

    private static Candidate pick(TypeModel owner, ParsedFile.Call call, List<Candidate> candidates, TypeNames resolver) {
        if (candidates.isEmpty()) {
            return null;
        }
        List<Candidate> scored = new ArrayList<>();
        for (Candidate candidate : candidates) {
            int score = score(owner, call, candidate.method, resolver);
            scored.add(new Candidate(candidate.method, candidate.distance, score));
        }
        scored.sort(Comparator.comparingInt((Candidate candidate) -> -candidate.score)
                .thenComparingInt(candidate -> candidate.distance)
                .thenComparing(candidate -> candidate.method.id()));
        Candidate best = scored.get(0);
        if (scored.size() == 1 || best.score > scored.get(1).score || best.distance < scored.get(1).distance) {
            return best;
        }
        // Two overloads tied on argument score and inheritance distance. Leaving the call unresolved is safer than guessing.
        return null;
    }

    private static int score(TypeModel owner, ParsedFile.Call call, MemberModel method, TypeNames resolver) {
        if (call.argumentTypes().isEmpty()) {
            return 0;
        }
        int score = 0;
        Set<String> typeParameters = TypeNames.typeParameters(owner.typeParameters);
        for (int i = 0; i < method.parameters.size() && i < call.argumentTypes().size(); i++) {
            String raw = call.argumentTypes().get(i);
            if (raw == null) {
                continue;
            }
            String argument = resolver.resolve(raw, owner.packageName, owner.fqn, owner.imports, typeParameters);
            String parameter = method.parameters.get(i).fqn;
            if (argument == null || parameter == null) {
                continue;
            }
            if (argument.equals(parameter)) {
                score += 5;
            } else if (boxingCompatible(argument, parameter)) {
                // int and Integer are different source types but the same call after boxing.
                score += 3;
            } else {
                score -= 4;
            }
        }
        return score;
    }

    private static void linkOverrides(TypeModel type, Map<String, TypeModel> types, List<SymbolEdge> edges) {
        List<String> parents = new ArrayList<>();
        if (type.superFqn != null) {
            parents.add(type.superFqn);
        }
        parents.addAll(type.interfaceFqns);
        for (String parentFqn : parents) {
            TypeModel parent = types.get(parentFqn);
            if (parent == null) {
                continue;
            }
            for (MemberModel method : type.methods()) {
                if (method.constructor || method.isStatic) {
                    continue;
                }
                MemberModel overridden = parent.findMethod(
                        method.name,
                        method.descriptor,
                        method.parameters.size(),
                        method.descriptor == null
                );
                if (overridden != null && !overridden.id().equals(method.id())) {
                    edges.add(new SymbolEdge(method.id(), overridden.id(), EdgeKind.OVERRIDES, method.line));
                }
            }
        }
    }

    private static void addTypeUse(
            TypeModel owner,
            MemberModel member,
            String targetFqn,
            Map<String, TypeModel> external,
            List<SymbolEdge> edges
    ) {
        if (targetFqn == null || Names.isPrimitive(targetFqn) || isJavaLang(stripArray(targetFqn))) {
            return;
        }
        String target = stripArray(targetFqn);
        if (target.equals(owner.fqn)) {
            edges.add(new SymbolEdge(member.id(), owner.fqn, EdgeKind.USES_TYPE, member.line));
            return;
        }
        edges.add(new SymbolEdge(member.id(), target, EdgeKind.USES_TYPE, member.line));
        external.computeIfAbsent(target, fqn -> TypeModel.external(fqn, NodeKind.CLASS));
    }

    private static void addAnnotations(
            String from,
            List<String> annotations,
            TypeModel context,
            Map<String, TypeModel> external,
            List<SymbolEdge> edges
    ) {
        for (String annotation : annotations) {
            String name = AnnotationValues.name(annotation);
            if (isNoiseAnnotation(name) || isJavaLang(name)) {
                continue;
            }
            external.computeIfAbsent(name, fqn -> TypeModel.external(fqn, NodeKind.ANNOTATION_TYPE));
            edges.add(new SymbolEdge(from, name, EdgeKind.ANNOTATED_WITH, context.line));
        }
    }

    private static TypeModel ensureExternal(Map<String, TypeModel> external, String fqn, NodeKind kind) {
        return external.computeIfAbsent(fqn, key -> TypeModel.external(key, kind));
    }

    private static void addModuleDependencies(
            Iterable<ModuleInfo> modules,
            Map<String, TypeModel> types,
            List<SymbolEdge> edges
    ) {
        Set<String> names = new LinkedHashSet<>();
        for (ModuleInfo module : modules) {
            names.add(module.name());
        }
        List<SymbolEdge> snapshot = new ArrayList<>(edges);
        for (ModuleInfo module : modules) {
            for (String dependency : module.dependencies()) {
                int colon = dependency.lastIndexOf(':');
                String artifact = colon < 0 ? dependency : dependency.substring(colon + 1);
                if (names.contains(artifact) && !artifact.equals(module.name())) {
                    edges.add(new SymbolEdge(moduleId(module.name()), moduleId(artifact), EdgeKind.DEPENDS_ON, 0));
                }
            }
        }
        for (SymbolEdge edge : snapshot) {
            String from = moduleOf(edge.from(), types);
            String to = moduleOf(edge.to(), types);
            if (from != null && to != null && !from.equals(to)) {
                edges.add(new SymbolEdge(moduleId(from), moduleId(to), EdgeKind.DEPENDS_ON, 0));
            }
        }
    }

    private static String moduleOf(String nodeId, Map<String, TypeModel> types) {
        if (nodeId.startsWith("module:") || nodeId.startsWith("package:") || nodeId.startsWith("file:")) {
            return null;
        }
        String typeId = nodeId.indexOf('#') < 0 ? nodeId : nodeId.substring(0, nodeId.indexOf('#'));
        TypeModel type = types.get(typeId);
        if (type == null || type.external || type.module.isBlank()) {
            return null;
        }
        return type.module;
    }

    private static SymbolNode typeNode(TypeModel type) {
        return new SymbolNode(
                type.fqn,
                type.kind,
                type.simpleName,
                type.fqn,
                type.module,
                type.packageName,
                type.file,
                type.line,
                typeSignature(type),
                type.visibility,
                type.origin(),
                null,
                displayAnnotations(type.annotations),
                List.of(),
                type.external,
                type.isStatic,
                type.isFinal,
                type.isAbstract
        );
    }

    private static SymbolNode memberNode(TypeModel type, MemberModel member) {
        boolean field = member.kind == NodeKind.FIELD;
        return new SymbolNode(
                member.id(),
                member.kind,
                member.name,
                type.fqn + "." + member.name,
                type.module,
                type.packageName,
                type.file,
                member.line,
                field ? fieldSignature(member) : methodSignature(type, member),
                member.visibility,
                member.origin(),
                member.descriptor,
                displayAnnotations(member.annotations),
                List.of(),
                false,
                member.isStatic,
                member.isFinal,
                member.isAbstract
        );
    }

    private static SymbolNode moduleNode(ModuleInfo module) {
        return new SymbolNode(
                moduleId(module.name()),
                NodeKind.MODULE,
                module.name(),
                module.name(),
                module.name(),
                "",
                module.path(),
                0,
                module.path(),
                Visibility.PUBLIC,
                Origin.SOURCE,
                null,
                List.of(),
                List.of(),
                false,
                false,
                false,
                false
        );
    }

    private static SymbolNode packageNode(String module, String packageName) {
        String name = packageName == null || packageName.isBlank() ? "(default)" : packageName;
        return new SymbolNode(
                packageId(module, packageName),
                NodeKind.PACKAGE,
                name,
                name,
                module,
                packageName == null ? "" : packageName,
                null,
                0,
                name,
                Visibility.PUBLIC,
                Origin.SOURCE,
                null,
                List.of(),
                List.of(),
                false,
                false,
                false,
                false
        );
    }

    private static String typeSignature(TypeModel type) {
        StringBuilder signature = new StringBuilder();
        appendVisibility(signature, type.visibility);
        if (type.isStatic && type.fqn.indexOf('$') >= 0) {
            signature.append("static ");
        }
        if (type.isAbstract && type.kind == NodeKind.CLASS) {
            signature.append("abstract ");
        }
        if (type.isFinal && type.kind == NodeKind.CLASS) {
            signature.append("final ");
        }
        signature.append(switch (type.kind) {
            case INTERFACE -> "interface ";
            case RECORD -> "record ";
            case ENUM -> "enum ";
            case ANNOTATION_TYPE -> "@interface ";
            default -> "class ";
        });
        signature.append(type.simpleName);
        return signature.toString();
    }

    private static String methodSignature(TypeModel type, MemberModel method) {
        StringBuilder signature = new StringBuilder();
        appendVisibility(signature, method.visibility);
        if (method.isDefault) {
            signature.append("default ");
        }
        if (method.isStatic) {
            signature.append("static ");
        }
        if (method.isAbstract) {
            signature.append("abstract ");
        }
        if (method.isFinal) {
            signature.append("final ");
        }
        if (method.constructor) {
            signature.append(type.simpleName);
        } else {
            signature.append(display(method.returnFqn, method.returnRaw)).append(' ').append(method.name);
        }
        signature.append('(');
        for (int i = 0; i < method.parameters.size(); i++) {
            if (i > 0) {
                signature.append(", ");
            }
            ParamModel parameter = method.parameters.get(i);
            signature.append(display(parameter.fqn, parameter.raw)).append(' ').append(parameter.name);
        }
        signature.append(')');
        return signature.toString();
    }

    private static String fieldSignature(MemberModel field) {
        StringBuilder signature = new StringBuilder();
        appendVisibility(signature, field.visibility);
        if (field.isStatic) {
            signature.append("static ");
        }
        if (field.isFinal) {
            signature.append("final ");
        }
        signature.append(display(field.returnFqn, field.returnRaw)).append(' ').append(field.name);
        return signature.toString();
    }

    private static void appendVisibility(StringBuilder signature, Visibility visibility) {
        switch (visibility) {
            case PUBLIC -> signature.append("public ");
            case PROTECTED -> signature.append("protected ");
            case PRIVATE -> signature.append("private ");
            case PACKAGE -> {
                // package-private has no keyword
            }
        }
    }

    private static String display(String fqn, String raw) {
        if (fqn != null) {
            return Names.simple(fqn);
        }
        if (raw == null) {
            return "void";
        }
        String normalized = Names.normalizeTypeText(raw);
        return Names.simple(normalized == null ? raw : normalized);
    }

    private static boolean isJavaLang(String fqn) {
        return fqn != null && (fqn.equals("java.lang") || fqn.startsWith("java.lang."));
    }

    private static boolean isTrivialSuper(String fqn) {
        return "java.lang.Object".equals(fqn) || "java.lang.Record".equals(fqn) || "java.lang.Enum".equals(fqn);
    }

    private static boolean isNoiseAnnotation(String name) {
        String simple = AnnotationValues.simple(name);
        return "Override".equals(simple) || "SuppressWarnings".equals(simple);
    }

    private static List<String> displayAnnotations(List<String> annotations) {
        List<String> displayed = new ArrayList<>();
        for (String annotation : annotations) {
            displayed.add(AnnotationValues.display(annotation));
        }
        return displayed;
    }

    private static List<FrameworkLinker.TypeFact> frameworkFacts(Map<String, TypeModel> types) {
        List<FrameworkLinker.TypeFact> facts = new ArrayList<>();
        for (TypeModel type : types.values()) {
            if (type.external) {
                continue;
            }
            List<FrameworkLinker.MemberFact> members = new ArrayList<>();
            for (MemberModel member : type.members) {
                List<FrameworkLinker.ParamFact> parameters = new ArrayList<>();
                for (ParamModel parameter : member.parameters) {
                    parameters.add(new FrameworkLinker.ParamFact(parameter.name, parameter.raw, parameter.fqn));
                }
                List<FrameworkLinker.CallFact> calls = new ArrayList<>();
                for (ParsedFile.Call call : member.sourceCalls) {
                    calls.add(new FrameworkLinker.CallFact(
                            call.callee(),
                            call.receiverTypeName(),
                            call.bytecodeOwner(),
                            call.argumentLiterals(),
                            call.line()
                    ));
                }
                members.add(new FrameworkLinker.MemberFact(
                        member.id(),
                        member.name,
                        member.kind,
                        member.line,
                        member.annotations,
                        member.returnFqn,
                        member.returnRaw,
                        parameters,
                        calls
                ));
            }
            facts.add(new FrameworkLinker.TypeFact(
                    type.fqn,
                    type.simpleName,
                    type.module,
                    type.packageName,
                    type.file,
                    type.line,
                    type.kind,
                    type.annotations,
                    type.interfaceRaws,
                    members
            ));
        }
        facts.sort(Comparator.comparing(FrameworkLinker.TypeFact::id));
        return facts;
    }

    private static String stripArray(String type) {
        String current = type;
        while (current.endsWith("[]")) {
            current = current.substring(0, current.length() - 2);
        }
        return current;
    }

    private static boolean boxingCompatible(String left, String right) {
        return box(left).equals(box(right)) && !left.equals(right);
    }

    private static String box(String type) {
        return switch (type) {
            case "boolean", "java.lang.Boolean" -> "boolean";
            case "byte", "java.lang.Byte" -> "byte";
            case "short", "java.lang.Short" -> "short";
            case "int", "java.lang.Integer" -> "int";
            case "long", "java.lang.Long" -> "long";
            case "char", "java.lang.Character" -> "char";
            case "float", "java.lang.Float" -> "float";
            case "double", "java.lang.Double" -> "double";
            default -> type;
        };
    }

    private static int richness(SymbolNode node) {
        // When two nodes share an id, prefer the project symbol that was seen in both source and bytecode and has a line.
        int score = node.external() ? 0 : 2;
        if (node.origin() == Origin.SOURCE_AND_BYTECODE) {
            score += 3;
        } else if (node.origin() == Origin.SOURCE) {
            score += 2;
        } else if (node.origin() == Origin.BYTECODE) {
            score += 1;
        }
        if (node.line() > 0) {
            score += 1;
        }
        return score;
    }

    private static String moduleId(String name) {
        return "module:" + name;
    }

    private static String packageId(String module, String packageName) {
        return "package:" + module + ":" + (packageName == null ? "" : packageName);
    }

    private static String fileId(String relativePath) {
        return "file:" + relativePath;
    }

    private static final class TypeModel {
        private final String fqn;
        private String simpleName;
        private NodeKind kind = NodeKind.CLASS;
        private Visibility visibility = Visibility.PUBLIC;
        private String module = "";
        private String packageName = "";
        private String file;
        private int line;
        private boolean external;
        private boolean fromSource;
        private boolean fromBytecode;
        private boolean isStatic;
        private boolean isFinal;
        private boolean isAbstract;
        private String superRaw;
        private String superFqn;
        private List<String> interfaceRaws = new ArrayList<>();
        private List<String> interfaceFqns = new ArrayList<>();
        private List<String> typeParameters = new ArrayList<>();
        private List<String> imports = new ArrayList<>();
        private List<String> annotations = new ArrayList<>();
        private final List<MemberModel> sourceMembers = new ArrayList<>();
        private final List<MemberModel> byteMembers = new ArrayList<>();
        private List<MemberModel> members = new ArrayList<>();

        private TypeModel(String fqn) {
            this.fqn = fqn;
            this.simpleName = Names.simple(fqn);
            this.packageName = Names.packageOf(fqn);
        }

        private static TypeModel external(String fqn, NodeKind kind) {
            TypeModel model = new TypeModel(fqn);
            model.kind = kind;
            model.external = true;
            model.visibility = Visibility.PUBLIC;
            return model;
        }

        private void applySource(ParsedFile file, ParsedFile.Type type) {
            fromSource = true;
            simpleName = type.simpleName();
            kind = type.kind();
            visibility = type.visibility();
            module = file.moduleName();
            packageName = file.packageName();
            this.file = file.relativePath();
            line = type.line();
            isStatic = type.isStatic();
            isFinal = type.isFinal();
            isAbstract = type.isAbstract();
            superRaw = type.superName();
            interfaceRaws = new ArrayList<>(type.interfaceNames());
            typeParameters = new ArrayList<>(type.typeParameters());
            imports = new ArrayList<>(file.imports());
            annotations = new ArrayList<>();
            for (String annotation : type.annotations()) {
                if (!isNoiseAnnotation(annotation)) {
                    annotations.add(annotation);
                }
            }
            sourceMembers.clear();
            for (ParsedFile.Field field : type.fields()) {
                sourceMembers.add(MemberModel.field(field, false));
            }
            for (ParsedFile.Method method : type.methods()) {
                sourceMembers.add(MemberModel.method(method, false));
            }
            tagOwners();
        }

        private void applyBytecode(ParsedFile file, ParsedFile.Type type) {
            fromBytecode = true;
            // Bytecode may introduce a type that source never declared, such as a generated class.
            // When source already described the type, keep its names and lines and only merge members.
            if (!fromSource) {
                simpleName = type.simpleName();
                kind = type.kind();
                visibility = type.visibility();
                module = file.moduleName();
                packageName = Names.packageOf(type.fqn());
                this.file = file.relativePath();
                line = type.line();
                isStatic = type.isStatic();
                isFinal = type.isFinal();
                isAbstract = type.isAbstract();
                superRaw = type.superName();
                interfaceRaws = new ArrayList<>(type.interfaceNames());
                annotations = new ArrayList<>(type.annotations());
            } else {
                for (String annotation : type.annotations()) {
                    if (!annotations.contains(annotation) && !isNoiseAnnotation(annotation)) {
                        annotations.add(annotation);
                    }
                }
            }
            byteMembers.clear();
            for (ParsedFile.Field field : type.fields()) {
                byteMembers.add(MemberModel.field(field, true));
            }
            for (ParsedFile.Method method : type.methods()) {
                byteMembers.add(MemberModel.method(method, true));
            }
            tagOwners();
        }

        private void tagOwners() {
            for (MemberModel member : sourceMembers) {
                member.ownerFqn = fqn;
            }
            for (MemberModel member : byteMembers) {
                member.ownerFqn = fqn;
            }
        }

        private void mergeMembers() {
            List<MemberModel> merged = new ArrayList<>();
            Map<String, MemberModel> methodsByDescriptor = new LinkedHashMap<>();
            Map<String, MemberModel> fieldsByName = new LinkedHashMap<>();
            for (MemberModel member : sourceMembers) {
                merged.add(member);
                if (member.kind == NodeKind.FIELD) {
                    fieldsByName.put(member.name, member);
                } else if (member.descriptor != null) {
                    methodsByDescriptor.put(member.name + member.descriptor, member);
                }
            }
            for (MemberModel bytecode : byteMembers) {
                if (bytecode.kind == NodeKind.FIELD) {
                    MemberModel existing = fieldsByName.get(bytecode.name);
                    if (existing == null) {
                        merged.add(bytecode);
                        fieldsByName.put(bytecode.name, bytecode);
                    } else {
                        existing.absorb(bytecode);
                    }
                    continue;
                }
                MemberModel existing = matchBytecodeMethod(bytecode, methodsByDescriptor);
                if (existing == null) {
                    merged.add(bytecode);
                } else {
                    existing.absorb(bytecode);
                    existing.matched = true;
                    if (existing.descriptor != null) {
                        methodsByDescriptor.put(existing.name + existing.descriptor, existing);
                    }
                }
            }
            merged.sort(Comparator.comparing((MemberModel member) -> member.kind.name())
                    .thenComparing(member -> member.name)
                    .thenComparing(member -> member.descriptor == null ? "" : member.descriptor));
            members = merged;
            List<String> resolvedAnnotations = new ArrayList<>();
            for (String annotation : annotations) {
                if (!isNoiseAnnotation(annotation)) {
                    resolvedAnnotations.add(annotation);
                }
            }
            annotations = resolvedAnnotations;
        }

        private MemberModel matchBytecodeMethod(MemberModel bytecode, Map<String, MemberModel> methodsByDescriptor) {
            MemberModel existing = bytecode.descriptor == null ? null : methodsByDescriptor.get(bytecode.name + bytecode.descriptor);
            if (existing != null) {
                return existing;
            }
            // Source resolution may have failed to build a descriptor. One source method with the same
            // name and arity is still treated as the same member; several candidates are left unmatched.
            List<MemberModel> sameArity = new ArrayList<>();
            for (MemberModel source : sourceMembers) {
                if (source.kind == NodeKind.FIELD || source.matched || !source.name.equals(bytecode.name)) {
                    continue;
                }
                if (source.parameters.size() == bytecode.parameters.size() && source.constructor == bytecode.constructor) {
                    sameArity.add(source);
                }
            }
            return sameArity.size() == 1 ? sameArity.get(0) : null;
        }

        private Origin origin() {
            if (external) {
                return Origin.EXTERNAL;
            }
            if (fromSource && fromBytecode) {
                return Origin.SOURCE_AND_BYTECODE;
            }
            return fromBytecode ? Origin.BYTECODE : Origin.SOURCE;
        }

        private List<MemberModel> methods() {
            List<MemberModel> methods = new ArrayList<>();
            for (MemberModel member : members) {
                if (member.kind != NodeKind.FIELD) {
                    methods.add(member);
                }
            }
            return methods;
        }

        private MemberModel findMethod(String name, String descriptor, int arity, boolean allowArityFallback) {
            MemberModel arityMatch = null;
            int arityMatches = 0;
            for (MemberModel method : methods()) {
                if (!method.name.equals(name)) {
                    continue;
                }
                if (descriptor != null && descriptor.equals(method.descriptor)) {
                    return method;
                }
                if (method.parameters.size() == arity) {
                    arityMatch = method;
                    arityMatches++;
                }
            }
            if (allowArityFallback && arityMatches == 1) {
                return arityMatch;
            }
            return null;
        }
    }

    private static final class MemberModel {
        private final NodeKind kind;
        private final String name;
        private final boolean constructor;
        private Visibility visibility;
        private boolean isStatic;
        private boolean isFinal;
        private boolean isAbstract;
        private boolean isDefault;
        private String returnRaw;
        private String returnFqn;
        private String descriptor;
        private int line;
        private final List<ParamModel> parameters = new ArrayList<>();
        private final List<String> typeParameters = new ArrayList<>();
        private final List<String> rawAnnotations = new ArrayList<>();
        private List<String> annotations = new ArrayList<>();
        private final List<String> usedTypes = new ArrayList<>();
        private final List<ParsedFile.Call> sourceCalls = new ArrayList<>();
        private List<ParsedFile.Call> bytecodeCalls = new ArrayList<>();
        private boolean hasSource;
        private boolean hasBytecode;
        private boolean matched;
        private String ownerFqn;

        private MemberModel(String ownerFqn, NodeKind kind, String name, boolean constructor) {
            this.ownerFqn = ownerFqn;
            this.kind = kind;
            this.name = name;
            this.constructor = constructor;
        }

        private static MemberModel field(ParsedFile.Field field, boolean bytecode) {
            MemberModel model = new MemberModel("", NodeKind.FIELD, field.name(), false);
            model.visibility = field.visibility();
            model.isStatic = field.isStatic();
            model.isFinal = field.isFinal();
            model.returnRaw = field.typeName();
            model.descriptor = field.descriptor();
            model.line = field.line();
            model.rawAnnotations.addAll(field.annotations());
            if (bytecode) {
                model.hasBytecode = true;
            } else {
                model.hasSource = true;
            }
            return model;
        }

        private static MemberModel method(ParsedFile.Method method, boolean bytecode) {
            NodeKind kind = method.constructor() ? NodeKind.CONSTRUCTOR : NodeKind.METHOD;
            MemberModel model = new MemberModel("", kind, method.name(), method.constructor());
            model.visibility = method.visibility();
            model.isStatic = method.isStatic();
            model.isFinal = method.isFinal();
            model.isAbstract = method.isAbstract();
            model.isDefault = method.isDefault();
            model.returnRaw = method.returnType();
            model.descriptor = method.descriptor();
            model.line = method.line();
            model.typeParameters.addAll(method.typeParameters());
            model.rawAnnotations.addAll(method.annotations());
            for (ParsedFile.Param parameter : method.parameters()) {
                model.parameters.add(new ParamModel(parameter.name(), parameter.typeName()));
            }
            if (bytecode) {
                model.hasBytecode = true;
                model.bytecodeCalls = new ArrayList<>(method.calls());
            } else {
                model.hasSource = true;
                model.sourceCalls.addAll(method.calls());
            }
            return model;
        }

        private void absorb(MemberModel bytecode) {
            hasBytecode = true;
            // The class file is authoritative for the descriptor. Source stays authoritative for the line and parameter names.
            if (bytecode.descriptor != null) {
                descriptor = bytecode.descriptor;
            }
            if (line == 0) {
                line = bytecode.line;
            }
            bytecodeCalls = bytecode.bytecodeCalls;
            if (returnFqn == null) {
                returnFqn = bytecode.returnFqn;
            }
            if (usedTypes.isEmpty()) {
                usedTypes.addAll(bytecode.usedTypes);
            }
            for (int i = 0; i < parameters.size() && i < bytecode.parameters.size(); i++) {
                if (parameters.get(i).fqn == null) {
                    parameters.get(i).fqn = bytecode.parameters.get(i).fqn;
                }
            }
            for (String annotation : bytecode.annotations.isEmpty() ? bytecode.rawAnnotations : bytecode.annotations) {
                if (!rawAnnotations.contains(annotation) && !annotations.contains(annotation) && !isNoiseAnnotation(annotation)) {
                    annotations.add(annotation);
                }
            }
            // arg0, arg1 means source had no names. Bytecode debug info may have recovered real ones.
            if (parameters.stream().allMatch(parameter -> parameter.name.startsWith("arg"))) {
                for (int i = 0; i < parameters.size() && i < bytecode.parameters.size(); i++) {
                    parameters.get(i).name = bytecode.parameters.get(i).name;
                }
            }
        }

        private Origin origin() {
            if (hasSource && hasBytecode) {
                return Origin.SOURCE_AND_BYTECODE;
            }
            return hasBytecode ? Origin.BYTECODE : Origin.SOURCE;
        }

        private String id() {
            if (kind == NodeKind.FIELD) {
                String type = descriptor != null ? descriptor : (returnFqn != null ? returnFqn : String.valueOf(returnRaw));
                return ownerFqn + "#" + name + ":" + type;
            }
            if (descriptor != null) {
                return ownerFqn + "#" + name + descriptor;
            }
            List<String> raws = new ArrayList<>();
            for (ParamModel parameter : parameters) {
                raws.add(parameter.raw == null ? "?" : parameter.raw);
            }
            return ownerFqn + "#" + name + "(" + String.join(",", raws) + ")";
        }
    }

    private static final class ParamModel {
        private String name;
        private final String raw;
        private String fqn;

        private ParamModel(String name, String raw) {
            this.name = name;
            this.raw = raw;
        }
    }

    private static final class Candidate {
        private final MemberModel method;
        private final int distance;
        private final int score;

        private Candidate(MemberModel method, int distance) {
            this(method, distance, 0);
        }

        private Candidate(MemberModel method, int distance, int score) {
            this.method = method;
            this.distance = distance;
            this.score = score;
        }
    }
}
