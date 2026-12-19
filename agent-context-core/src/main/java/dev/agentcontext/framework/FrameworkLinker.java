package dev.agentcontext.framework;

import dev.agentcontext.model.EdgeKind;
import dev.agentcontext.model.NodeKind;
import dev.agentcontext.model.Origin;
import dev.agentcontext.model.SymbolEdge;
import dev.agentcontext.model.SymbolNode;
import dev.agentcontext.model.Visibility;
import dev.agentcontext.resolve.Names;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Adds Spring, Feign, Kafka, and JPA nodes and edges from annotations and call sites.
 * Nothing here starts Spring. A mapping, topic, table, or client is inferred from the
 * annotation text and from string literals on RestTemplate, WebClient, and KafkaTemplate calls.
 */
public final class FrameworkLinker {
    private FrameworkLinker() {
    }

    public static void link(List<TypeFact> types, List<SymbolNode> nodes, List<SymbolEdge> edges) {
        Map<String, TypeFact> byId = new LinkedHashMap<>();
        Map<String, List<TypeFact>> bySimple = new LinkedHashMap<>();
        for (TypeFact type : types) {
            byId.put(type.id(), type);
            bySimple.computeIfAbsent(type.simpleName(), ignored -> new ArrayList<>()).add(type);
        }
        List<TypeFact> ordered = new ArrayList<>(types);
        ordered.sort((left, right) -> left.id().compareTo(right.id()));
        for (TypeFact type : ordered) {
            linkType(type, byId, bySimple, nodes, edges);
        }
    }

    private static void linkType(
            TypeFact type,
            Map<String, TypeFact> byId,
            Map<String, List<TypeFact>> bySimple,
            List<SymbolNode> nodes,
            List<SymbolEdge> edges
    ) {
        List<Anno> classAnnotations = Anno.parse(type.annotations());
        linkEntity(type, classAnnotations, nodes, edges);
        String clientId = linkFeignClient(type, classAnnotations, nodes, edges);
        boolean controller = Anno.named(classAnnotations, "RestController") || Anno.named(classAnnotations, "Controller");
        List<String> classPaths = paths(classAnnotations);
        boolean feign = clientId != null;
        String feignPrefix = feign ? Anno.attr(classAnnotations, "FeignClient", "path") : null;
        List<String> classTopics = topics(classAnnotations);
        for (MemberFact member : type.members()) {
            linkMember(type, member, controller, feign, clientId, classPaths, feignPrefix, classTopics, nodes, edges);
        }
        linkRepository(type, byId, bySimple, edges);
        linkWiring(type, classAnnotations, byId, bySimple, nodes, edges);
    }

    private static void linkEntity(TypeFact type, List<Anno> classAnnotations, List<SymbolNode> nodes, List<SymbolEdge> edges) {
        if (!Anno.named(classAnnotations, "Entity")) {
            return;
        }
        String table = Anno.attr(classAnnotations, "Table", "name");
        if (table == null || table.isBlank()) {
            // JPA defaults the table name to the entity class name when @Table is absent.
            table = type.simpleName();
        }
        String tableId = "table:" + type.module() + ":" + table;
        nodes.add(frameworkNode(tableId, NodeKind.TABLE, table, "table " + table, type, type.line()));
        edges.add(new SymbolEdge(type.id(), tableId, EdgeKind.PERSISTS, type.line()));
    }

    private static String linkFeignClient(
            TypeFact type,
            List<Anno> classAnnotations,
            List<SymbolNode> nodes,
            List<SymbolEdge> edges
    ) {
        if (!Anno.named(classAnnotations, "FeignClient")) {
            return null;
        }
        String clientId = "client:" + type.id();
        String name = firstNonBlank(Anno.attr(classAnnotations, "FeignClient", "name"),
                Anno.attr(classAnnotations, "FeignClient", "value"), type.simpleName());
        String url = Anno.attr(classAnnotations, "FeignClient", "url");
        String path = Anno.attr(classAnnotations, "FeignClient", "path");
        String signature = "FeignClient " + name
                + (url == null || url.isBlank() ? "" : " url=" + url)
                + (path == null || path.isBlank() ? "" : " path=" + path);
        nodes.add(frameworkNode(clientId, NodeKind.CLIENT, name, signature, type, type.line()));
        edges.add(new SymbolEdge(type.id(), clientId, EdgeKind.EXPOSES, type.line()));
        return clientId;
    }

    private static void linkMember(
            TypeFact type,
            MemberFact member,
            boolean controller,
            boolean feign,
            String clientId,
            List<String> classPaths,
            String feignPrefix,
            List<String> classTopics,
            List<SymbolNode> nodes,
            List<SymbolEdge> edges
    ) {
        List<Anno> memberAnnotations = Anno.parse(member.annotations());
        if (controller) {
            // Inbound: the controller exposes the endpoint.
            linkMappings(type, member, memberAnnotations, classPaths, false, nodes, edges);
        }
        if (feign) {
            // Outbound: the Feign method invokes a remote endpoint. The client path is the prefix.
            List<String> endpointIds = linkMappings(type, member, memberAnnotations, prefixPaths(feignPrefix), true, nodes, edges);
            if (clientId != null) {
                for (String endpointId : endpointIds) {
                    edges.add(new SymbolEdge(clientId, endpointId, EdgeKind.EXPOSES, member.line()));
                }
            }
        }
        if (Anno.named(memberAnnotations, "KafkaListener")) {
            linkTopics(member, topics(memberAnnotations), EdgeKind.CONSUMES, type, nodes, edges);
        } else if (Anno.named(memberAnnotations, "KafkaHandler")) {
            // @KafkaHandler methods inherit the topics declared on the class-level @KafkaListener.
            linkTopics(member, classTopics, EdgeKind.CONSUMES, type, nodes, edges);
        }
        linkCalls(type, member, nodes, edges);
    }

    private static List<String> linkMappings(
            TypeFact type,
            MemberFact member,
            List<Anno> annotations,
            List<String> prefixes,
            boolean outbound,
            List<SymbolNode> nodes,
            List<SymbolEdge> edges
    ) {
        List<String> methods = httpMethods(annotations);
        if (methods.isEmpty()) {
            return List.of();
        }
        List<String> suffixes = paths(annotations);
        if (suffixes.isEmpty()) {
            suffixes = List.of("");
        }
        if (prefixes.isEmpty()) {
            prefixes = List.of("");
        }
        List<String> ids = new ArrayList<>();
        // One method can declare several verbs and paths. Each combination is its own endpoint node.
        for (String http : methods) {
            for (String prefix : prefixes) {
                for (String suffix : suffixes) {
                    String path = joinPath(prefix, suffix);
                    String id = "endpoint:" + member.id() + "|" + http + " " + path;
                    String signature = http + " " + path;
                    nodes.add(frameworkNode(id, NodeKind.ENDPOINT, signature, signature, type, member.line()));
                    edges.add(new SymbolEdge(member.id(), id, outbound ? EdgeKind.INVOKES : EdgeKind.EXPOSES, member.line()));
                    if (!outbound) {
                        edges.add(new SymbolEdge(type.id(), id, EdgeKind.EXPOSES, member.line()));
                    }
                    ids.add(id);
                }
            }
        }
        return ids;
    }

    private static void linkTopics(
            MemberFact member,
            List<String> topicNames,
            EdgeKind kind,
            TypeFact type,
            List<SymbolNode> nodes,
            List<SymbolEdge> edges
    ) {
        for (String topic : topicNames) {
            if (topic == null || topic.isBlank()) {
                continue;
            }
            String id = "topic:" + topic;
            nodes.add(frameworkNode(id, NodeKind.TOPIC, topic, "topic " + topic, type, member.line()));
            edges.add(new SymbolEdge(member.id(), id, kind, member.line()));
        }
    }

    private static void linkCalls(TypeFact type, MemberFact member, List<SymbolNode> nodes, List<SymbolEdge> edges) {
        String webClientUri = null;
        List<String> webClientMethods = new ArrayList<>();
        for (CallFact call : member.calls()) {
            String owner = ownerName(call);
            if (owner.contains("KafkaTemplate") && "send".equals(call.callee())) {
                // Only a literal topic can be linked. A topic held in a variable is left unresolved.
                String topic = CallLiterals.first(call.literals());
                if (topic != null) {
                    linkTopics(member, List.of(topic), EdgeKind.PRODUCES, type, nodes, edges);
                }
            }
            if (owner.contains("RestTemplate")) {
                String http = restTemplateMethod(call.callee());
                String url = CallLiterals.first(call.literals());
                if (http != null && url != null) {
                    String id = "endpoint:" + member.id() + "|" + http + " " + url;
                    nodes.add(frameworkNode(id, NodeKind.ENDPOINT, http + " " + url, http + " " + url, type, call.line()));
                    edges.add(new SymbolEdge(member.id(), id, EdgeKind.INVOKES, call.line()));
                }
            }
            if (owner.contains("WebClient")) {
                String http = webClientMethod(call.callee());
                if (http != null) {
                    webClientMethods.add(http);
                }
            }
            if ("uri".equals(call.callee())) {
                String uri = CallLiterals.first(call.literals());
                if (uri != null && webClientUri == null) {
                    webClientUri = uri;
                }
            }
        }
        // WebClient splits the verb and the URI across chained calls, so they are joined after the whole method is scanned.
        if (webClientUri != null && !webClientMethods.isEmpty()) {
            for (String http : distinct(webClientMethods)) {
                String id = "endpoint:" + member.id() + "|" + http + " " + webClientUri;
                nodes.add(frameworkNode(id, NodeKind.ENDPOINT, http + " " + webClientUri, http + " " + webClientUri, type, member.line()));
                edges.add(new SymbolEdge(member.id(), id, EdgeKind.INVOKES, member.line()));
            }
        }
    }

    private static void linkRepository(
            TypeFact type,
            Map<String, TypeFact> byId,
            Map<String, List<TypeFact>> bySimple,
            List<SymbolEdge> edges
    ) {
        for (String raw : type.interfaceRaws()) {
            // Spring Data repositories declare the entity as the first type argument, e.g. JpaRepository<Order, Long>.
            String entity = repositoryEntity(raw);
            if (entity == null) {
                continue;
            }
            TypeFact target = resolveType(entity, type, byId, bySimple);
            if (target != null) {
                edges.add(new SymbolEdge(type.id(), target.id(), EdgeKind.PERSISTS, type.line()));
            }
        }
    }

    private static void linkWiring(
            TypeFact type,
            List<Anno> classAnnotations,
            Map<String, TypeFact> byId,
            Map<String, List<TypeFact>> bySimple,
            List<SymbolNode> nodes,
            List<SymbolEdge> edges
    ) {
        boolean stereotype = Anno.named(classAnnotations, "Service")
                || Anno.named(classAnnotations, "Component")
                || Anno.named(classAnnotations, "Configuration")
                || Anno.named(classAnnotations, "Controller")
                || Anno.named(classAnnotations, "RestController")
                || Anno.named(classAnnotations, "Repository");
        if (stereotype) {
            // Constructor injection uses the constructor with the most parameters, which is the one Spring prefers.
            MemberFact constructor = richestConstructor(type.members());
            if (constructor != null) {
                wireParameters(type, constructor, byId, bySimple, nodes, edges);
            }
            for (MemberFact member : type.members()) {
                if (member.kind() == NodeKind.FIELD) {
                    wireType(type, member.returnFqn(), member.returnRaw(), byId, bySimple, nodes, edges, member.line());
                }
            }
        }
        if (Anno.named(classAnnotations, "Configuration")) {
            for (MemberFact member : type.members()) {
                if (!Anno.named(Anno.parse(member.annotations()), "Bean")) {
                    continue;
                }
                wireType(type, member.returnFqn(), member.returnRaw(), byId, bySimple, nodes, edges, member.line());
                wireParameters(type, member, byId, bySimple, nodes, edges);
            }
        }
    }

    private static void wireParameters(
            TypeFact type,
            MemberFact member,
            Map<String, TypeFact> byId,
            Map<String, List<TypeFact>> bySimple,
            List<SymbolNode> nodes,
            List<SymbolEdge> edges
    ) {
        for (ParamFact parameter : member.parameters()) {
            wireType(type, parameter.fqn(), parameter.raw(), byId, bySimple, nodes, edges, member.line());
        }
    }

    private static void wireType(
            TypeFact from,
            String fqn,
            String raw,
            Map<String, TypeFact> byId,
            Map<String, List<TypeFact>> bySimple,
            List<SymbolNode> nodes,
            List<SymbolEdge> edges,
            int line
    ) {
        String candidate = fqn != null ? fqn : stripGeneric(raw);
        if (candidate == null || candidate.isBlank() || skipWire(candidate)) {
            return;
        }
        TypeFact target = resolveType(candidate, from, byId, bySimple);
        String targetId;
        if (target != null) {
            targetId = target.id();
        } else {
            targetId = candidate;
            nodes.add(externalType(candidate));
        }
        if (!targetId.equals(from.id())) {
            edges.add(new SymbolEdge(from.id(), targetId, EdgeKind.WIRES, line));
        }
    }

    private static SymbolNode externalType(String fqn) {
        String simple = Names.simple(stripGeneric(fqn));
        return new SymbolNode(
                fqn,
                NodeKind.CLASS,
                simple,
                fqn,
                "",
                Names.packageOf(fqn),
                null,
                0,
                "class " + simple,
                Visibility.PUBLIC,
                Origin.EXTERNAL,
                null,
                List.of(),
                List.of(),
                true,
                false,
                false,
                false
        );
    }

    private static SymbolNode frameworkNode(
            String id,
            NodeKind kind,
            String name,
            String signature,
            TypeFact owner,
            int line
    ) {
        return new SymbolNode(
                id,
                kind,
                name,
                signature,
                owner.module(),
                owner.packageName(),
                owner.file(),
                line,
                signature,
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

    private static MemberFact richestConstructor(List<MemberFact> members) {
        MemberFact best = null;
        for (MemberFact member : members) {
            if (member.kind() != NodeKind.CONSTRUCTOR) {
                continue;
            }
            if (best == null || member.parameters().size() > best.parameters().size()) {
                best = member;
            }
        }
        return best;
    }

    private static TypeFact resolveType(
            String token,
            TypeFact owner,
            Map<String, TypeFact> byId,
            Map<String, List<TypeFact>> bySimple
    ) {
        String cleaned = stripGeneric(token);
        if (cleaned == null) {
            return null;
        }
        if (byId.containsKey(cleaned)) {
            return byId.get(cleaned);
        }
        if (owner.packageName() != null && !owner.packageName().isBlank() && byId.containsKey(owner.packageName() + "." + cleaned)) {
            return byId.get(owner.packageName() + "." + cleaned);
        }
        String simple = Names.simple(cleaned);
        List<TypeFact> matches = bySimple.getOrDefault(simple, List.of());
        if (matches.size() == 1) {
            return matches.get(0);
        }
        for (TypeFact match : matches) {
            if (match.packageName().equals(owner.packageName())) {
                return match;
            }
        }
        return null;
    }

    private static String repositoryEntity(String raw) {
        if (raw == null) {
            return null;
        }
        int open = raw.indexOf('<');
        int close = raw.lastIndexOf('>');
        if (open < 0 || close <= open) {
            return null;
        }
        String host = raw.substring(0, open).trim();
        String leaf = Names.simple(host);
        if (!leaf.contains("Repository")) {
            return null;
        }
        String args = raw.substring(open + 1, close);
        String first = args.split(",")[0].trim();
        int nested = first.indexOf('<');
        if (nested >= 0) {
            first = first.substring(0, nested).trim();
        }
        return first.isBlank() ? null : first;
    }

    private static List<String> paths(List<Anno> annotations) {
        List<String> paths = new ArrayList<>();
        for (Anno annotation : annotations) {
            if (!isMapping(annotation.simple())) {
                continue;
            }
            List<String> found = new ArrayList<>();
            addSplit(found, annotation.attr("path"));
            if (found.isEmpty()) {
                addSplit(found, annotation.attr("value"));
            }
            paths.addAll(found);
        }
        return distinct(paths);
    }

    private static List<String> prefixPaths(String prefix) {
        if (prefix == null || prefix.isBlank()) {
            return List.of("");
        }
        return List.of(prefix);
    }

    private static List<String> httpMethods(List<Anno> annotations) {
        List<String> methods = new ArrayList<>();
        for (Anno annotation : annotations) {
            switch (annotation.simple()) {
                case "GetMapping" -> methods.add("GET");
                case "PostMapping" -> methods.add("POST");
                case "PutMapping" -> methods.add("PUT");
                case "DeleteMapping" -> methods.add("DELETE");
                case "PatchMapping" -> methods.add("PATCH");
                case "RequestMapping" -> addSplit(methods, annotation.attr("method") == null ? "*" : annotation.attr("method"));
                default -> {
                }
            }
        }
        return distinct(methods);
    }

    private static boolean isMapping(String simple) {
        return simple.equals("RequestMapping") || simple.equals("GetMapping") || simple.equals("PostMapping")
                || simple.equals("PutMapping") || simple.equals("DeleteMapping") || simple.equals("PatchMapping");
    }

    private static List<String> topics(List<Anno> annotations) {
        List<String> topics = new ArrayList<>();
        for (Anno annotation : annotations) {
            if (!annotation.simple().equals("KafkaListener")) {
                continue;
            }
            addSplit(topics, annotation.attr("topics"));
            addSplit(topics, annotation.attr("topicPattern"));
        }
        return distinct(topics);
    }

    private static void addSplit(List<String> sink, String raw) {
        if (raw == null || raw.isBlank()) {
            return;
        }
        for (String part : raw.split("\\|")) {
            String trimmed = part.trim();
            if (!trimmed.isEmpty()) {
                sink.add(trimmed);
            }
        }
    }

    private static List<String> distinct(List<String> values) {
        List<String> unique = new ArrayList<>();
        for (String value : values) {
            if (!unique.contains(value)) {
                unique.add(value);
            }
        }
        unique.sort(String::compareTo);
        return unique;
    }

    private static String joinPath(String prefix, String suffix) {
        String left = prefix == null ? "" : prefix.trim();
        String right = suffix == null ? "" : suffix.trim();
        if (left.isEmpty()) {
            return normalize(right);
        }
        if (right.isEmpty()) {
            return normalize(left);
        }
        if (left.endsWith("/")) {
            left = left.substring(0, left.length() - 1);
        }
        if (!right.startsWith("/")) {
            right = "/" + right;
        }
        return normalize(left + right);
    }

    private static String normalize(String path) {
        if (path == null || path.isEmpty()) {
            return "/";
        }
        if (path.startsWith("http://") || path.startsWith("https://") || path.startsWith("/")) {
            return path;
        }
        return "/" + path;
    }

    private static String ownerName(CallFact call) {
        String owner = call.bytecodeOwner() == null ? "" : call.bytecodeOwner();
        String receiver = call.receiverType() == null ? "" : call.receiverType();
        return owner + " " + receiver;
    }

    private static String restTemplateMethod(String name) {
        return switch (name) {
            case "getForObject", "getForEntity" -> "GET";
            case "postForObject", "postForEntity", "postForLocation" -> "POST";
            case "put" -> "PUT";
            case "delete" -> "DELETE";
            case "patchForObject" -> "PATCH";
            // exchange takes the verb as an argument, so the HTTP method is unknown from the call name alone.
            case "exchange" -> "*";
            default -> null;
        };
    }

    private static String webClientMethod(String name) {
        return switch (name) {
            case "get" -> "GET";
            case "post" -> "POST";
            case "put" -> "PUT";
            case "delete" -> "DELETE";
            case "patch" -> "PATCH";
            default -> null;
        };
    }

    private static String firstNonBlank(String left, String right, String fallback) {
        if (left != null && !left.isBlank()) {
            return left;
        }
        if (right != null && !right.isBlank()) {
            return right;
        }
        return fallback;
    }

    private static final Set<String> SKIP_WIRES = Set.of(
            "String", "Integer", "Long", "Boolean", "Double", "Float", "Short", "Byte", "Character", "Object",
            "List", "Map", "Set", "Optional", "Collection", "Iterable"
    );

    private static boolean skipWire(String candidate) {
        // JDK types and common containers are constructor parameters, not beans the graph should wire.
        if (Names.isPrimitive(candidate) || candidate.startsWith("java.") || candidate.startsWith("javax.")) {
            return true;
        }
        return SKIP_WIRES.contains(Names.simple(candidate));
    }

    private static String stripGeneric(String type) {
        if (type == null) {
            return null;
        }
        String trimmed = type.trim();
        int open = trimmed.indexOf('<');
        if (open >= 0) {
            trimmed = trimmed.substring(0, open).trim();
        }
        return trimmed;
    }

    public record TypeFact(
            String id,
            String simpleName,
            String module,
            String packageName,
            String file,
            int line,
            NodeKind kind,
            List<String> annotations,
            List<String> interfaceRaws,
            List<MemberFact> members
    ) {
    }

    public record MemberFact(
            String id,
            String name,
            NodeKind kind,
            int line,
            List<String> annotations,
            String returnFqn,
            String returnRaw,
            List<ParamFact> parameters,
            List<CallFact> calls
    ) {
    }

    public record ParamFact(String name, String raw, String fqn) {
    }

    public record CallFact(String callee, String receiverType, String bytecodeOwner, List<String> literals, int line) {
    }

    private record Anno(String simple, Map<String, String> attributes) {
        private static List<Anno> parse(List<String> stored) {
            List<Anno> annotations = new ArrayList<>();
            for (String value : stored) {
                annotations.add(new Anno(AnnotationValues.simple(value), AnnotationValues.attributes(value)));
            }
            return annotations;
        }

        private static boolean named(List<Anno> annotations, String simple) {
            for (Anno annotation : annotations) {
                if (annotation.simple.equals(simple)) {
                    return true;
                }
            }
            return false;
        }

        private static String attr(List<Anno> annotations, String simple, String key) {
            for (Anno annotation : annotations) {
                if (annotation.simple.equals(simple) && annotation.attributes.containsKey(key)) {
                    return annotation.attributes.get(key);
                }
            }
            return null;
        }

        private String attr(String key) {
            return attributes.get(key);
        }
    }
}
