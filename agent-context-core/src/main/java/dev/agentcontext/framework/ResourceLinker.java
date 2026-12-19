package dev.agentcontext.framework;

import dev.agentcontext.model.EdgeKind;
import dev.agentcontext.model.NodeKind;
import dev.agentcontext.model.Origin;
import dev.agentcontext.model.SymbolEdge;
import dev.agentcontext.model.SymbolNode;
import dev.agentcontext.model.Visibility;
import dev.agentcontext.parse.ParsedFile;
import dev.agentcontext.resolve.Names;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Adds SQL, utPLSQL, and YAML config nodes, then links Java call sites and
 * property references to those nodes.
 * Java reaches SQL through {@code @Procedure}, {@code @NamedStoredProcedureQuery},
 * a {@code @Query} that contains {@code call}, {@code SimpleJdbcCall} name setters,
 * and {@code CallableStatement} SQL of the form {@code {call name}}.
 * Config links come from {@code @ConfigurationProperties} prefixes and {@code ${key}} placeholders,
 * including placeholders inside {@code @Value}.
 */
public final class ResourceLinker {
    private static final Pattern PLACEHOLDER = Pattern.compile("\\$\\{([^}:]+)(?::[^}]*)?}");
    private static final Pattern CALLABLE = Pattern.compile("(?i)\\{\\s*(?:\\?\\s*=\\s*)?call\\s+([\\w$#.]+)");
    private static final Pattern QUERY_CALL = Pattern.compile("(?i)\\bcall\\s+([\\w$#.]+)");

    private ResourceLinker() {
    }

    public static void link(
            List<ParsedFile> files,
            List<FrameworkLinker.TypeFact> types,
            List<SymbolNode> nodes,
            List<SymbolEdge> edges
    ) {
        List<ParsedFile> ordered = new ArrayList<>(files);
        ordered.sort((left, right) -> left.relativePath().compareTo(right.relativePath()));
        Map<String, SymbolNode> resources = new LinkedHashMap<>();
        Map<String, LinkedHashSet<String>> configProfiles = new LinkedHashMap<>();
        Set<String> packages = new LinkedHashSet<>();
        for (ParsedFile file : ordered) {
            if (file.kind() != ParsedFile.FileKind.SQL && file.kind() != ParsedFile.FileKind.CONFIG) {
                continue;
            }
            String fileId = "file:" + file.relativePath();
            nodes.add(SymbolNode.file(file.relativePath(), file.moduleName(), List.of()));
            for (ParsedFile.Resource resource : file.resources()) {
                String packageName = packageOf(resource);
                String packageId = "package:" + file.moduleName() + ":" + packageName;
                if (packages.add(packageId)) {
                    nodes.add(packageNode(file.moduleName(), packageName));
                    edges.add(new SymbolEdge("module:" + file.moduleName(), packageId, EdgeKind.CONTAINS, 0));
                }
                String id = idOf(file.moduleName(), resource);
                if (resource.kind() == NodeKind.CONFIG && resources.containsKey(id)) {
                    // The same key in application.yml and application-prod.yml is one node. Profiles are merged below.
                    configProfiles.computeIfAbsent(id, ignored -> new LinkedHashSet<>()).addAll(resource.labels());
                    edges.add(new SymbolEdge(id, fileId, EdgeKind.DECLARED_IN, resource.line()));
                    continue;
                }
                SymbolNode node = resourceNode(file, resource);
                nodes.add(node);
                resources.put(node.id(), node);
                if (resource.kind() == NodeKind.CONFIG) {
                    configProfiles.computeIfAbsent(id, ignored -> new LinkedHashSet<>()).addAll(resource.labels());
                }
                edges.add(new SymbolEdge(packageId, node.id(), EdgeKind.CONTAINS, resource.line()));
                edges.add(new SymbolEdge(node.id(), fileId, EdgeKind.DECLARED_IN, resource.line()));
            }
        }
        for (Map.Entry<String, LinkedHashSet<String>> entry : configProfiles.entrySet()) {
            SymbolNode current = resources.get(entry.getKey());
            if (current == null || entry.getValue().isEmpty()) {
                continue;
            }
            List<String> profiles = new ArrayList<>(entry.getValue());
            profiles.sort(String::compareTo);
            String signature = "config " + current.qualifiedName() + " profile=" + String.join(",", profiles);
            // Rewriting the signature to list every profile must not drop the sensitive-key marker.
            if (current.signature() != null && current.signature().endsWith(" redacted")) {
                signature = signature + " redacted";
            }
            SymbolNode merged = new SymbolNode(
                    current.id(), current.kind(), current.name(), current.qualifiedName(), current.module(),
                    current.packageName(), current.file(), current.line(), signature, current.visibility(),
                    current.origin(), current.descriptor(), profiles, current.imports(), current.external(),
                    current.isStatic(), current.isFinal(), current.isAbstract()
            );
            resources.put(merged.id(), merged);
            for (int i = 0; i < nodes.size(); i++) {
                if (nodes.get(i).id().equals(merged.id())) {
                    nodes.set(i, merged);
                    break;
                }
            }
        }
        linkSql(ordered, resources, edges);
        linkJava(types, resources, edges);
    }

    private static void linkSql(List<ParsedFile> files, Map<String, SymbolNode> resources, List<SymbolEdge> edges) {
        for (ParsedFile file : files) {
            if (file.kind() != ParsedFile.FileKind.SQL) {
                continue;
            }
            for (ParsedFile.Resource resource : file.resources()) {
                String from = idOf(file.moduleName(), resource);
                for (String call : resource.calls()) {
                    SymbolNode target = findSql(resources, call, NodeKind.PROCEDURE, NodeKind.SQL_PACKAGE);
                    if (target != null && !target.id().equals(from)) {
                        edges.add(new SymbolEdge(from, target.id(), EdgeKind.CALLS, resource.line()));
                    }
                }
                for (String table : resource.tables()) {
                    SymbolNode target = findSql(resources, table, NodeKind.TABLE);
                    if (target != null && !target.id().equals(from)) {
                        edges.add(new SymbolEdge(from, target.id(), EdgeKind.PERSISTS, resource.line()));
                    }
                }
                if (resource.kind() == NodeKind.SQL_TEST && !resource.testsTarget().isBlank()) {
                    SymbolNode target = findSql(resources, resource.testsTarget(), NodeKind.PROCEDURE, NodeKind.SQL_PACKAGE);
                    if (target != null) {
                        edges.add(new SymbolEdge(from, target.id(), EdgeKind.TESTS, resource.line()));
                    }
                }
            }
        }
    }

    private static void linkJava(
            List<FrameworkLinker.TypeFact> types,
            Map<String, SymbolNode> resources,
            List<SymbolEdge> edges
    ) {
        List<FrameworkLinker.TypeFact> ordered = new ArrayList<>(types);
        ordered.sort((left, right) -> left.id().compareTo(right.id()));
        for (FrameworkLinker.TypeFact type : ordered) {
            linkAnnotations(type.id(), type.annotations(), type.line(), resources, edges);
            for (FrameworkLinker.MemberFact member : type.members()) {
                linkAnnotations(member.id(), member.annotations(), member.line(), resources, edges);
                for (FrameworkLinker.CallFact call : member.calls()) {
                    linkCall(member.id(), call, resources, edges);
                }
            }
        }
    }

    private static void linkAnnotations(
            String from,
            List<String> annotations,
            int line,
            Map<String, SymbolNode> resources,
            List<SymbolEdge> edges
    ) {
        for (String stored : annotations) {
            String simple = AnnotationValues.simple(stored);
            Map<String, String> attributes = AnnotationValues.attributes(stored);
            if ("Procedure".equals(simple) || "NamedStoredProcedureQuery".equals(simple)) {
                String name = first(attributes, "procedureName", "value", "name");
                linkProcedure(from, name, line, resources, edges);
            }
            if ("ConfigurationProperties".equals(simple)) {
                // The prefix binds this type to that key and to every nested key under it.
                String prefix = first(attributes, "prefix", "value");
                linkPrefix(from, prefix, line, resources, edges);
            }
            if ("Query".equals(simple)) {
                String query = first(attributes, "value", "query");
                if (query != null) {
                    Matcher matcher = QUERY_CALL.matcher(query);
                    while (matcher.find()) {
                        linkProcedure(from, matcher.group(1), line, resources, edges);
                    }
                }
            }
            // @Value("${orders.timeout}") and similar annotations carry the placeholder in an attribute.
            for (String value : attributes.values()) {
                linkPlaceholders(from, value, line, resources, edges);
            }
            if (attributes.isEmpty()) {
                linkPlaceholders(from, stored, line, resources, edges);
            }
        }
    }

    private static void linkCall(
            String from,
            FrameworkLinker.CallFact call,
            Map<String, SymbolNode> resources,
            List<SymbolEdge> edges
    ) {
        String callee = call.callee() == null ? "" : call.callee();
        // SimpleJdbcCall names the procedure in a setter rather than in SQL text.
        if ("withProcedureName".equals(callee) || "withFunctionName".equals(callee) || "procedureName".equals(callee)) {
            linkProcedure(from, CallLiterals.first(call.literals()), call.line(), resources, edges);
        }
        if ("prepareCall".equals(callee) || "prepareStatement".equals(callee)) {
            String sql = CallLiterals.first(call.literals());
            if (sql != null) {
                Matcher matcher = CALLABLE.matcher(sql);
                if (matcher.find()) {
                    linkProcedure(from, matcher.group(1), call.line(), resources, edges);
                }
            }
        }
        if (call.literals() != null) {
            for (String literal : call.literals()) {
                linkPlaceholders(from, literal, call.line(), resources, edges);
            }
        }
    }

    private static void linkProcedure(
            String from,
            String name,
            int line,
            Map<String, SymbolNode> resources,
            List<SymbolEdge> edges
    ) {
        if (name == null || name.isBlank()) {
            return;
        }
        SymbolNode target = findSql(resources, name, NodeKind.PROCEDURE, NodeKind.SQL_PACKAGE);
        if (target != null) {
            edges.add(new SymbolEdge(from, target.id(), EdgeKind.CALLS, line));
        }
    }

    private static void linkPrefix(
            String from,
            String prefix,
            int line,
            Map<String, SymbolNode> resources,
            List<SymbolEdge> edges
    ) {
        if (prefix == null || prefix.isBlank()) {
            return;
        }
        String normalized = prefix.endsWith(".") ? prefix.substring(0, prefix.length() - 1) : prefix;
        for (SymbolNode node : resources.values()) {
            if (node.kind() != NodeKind.CONFIG) {
                continue;
            }
            String key = node.qualifiedName();
            if (key.equals(normalized) || key.startsWith(normalized + ".")) {
                edges.add(new SymbolEdge(from, node.id(), EdgeKind.CONFIGURES, line));
            }
        }
    }

    private static void linkPlaceholders(
            String from,
            String text,
            int line,
            Map<String, SymbolNode> resources,
            List<SymbolEdge> edges
    ) {
        if (text == null || !text.contains("${")) {
            return;
        }
        Matcher matcher = PLACEHOLDER.matcher(text);
        while (matcher.find()) {
            String key = matcher.group(1).trim();
            for (SymbolNode node : resources.values()) {
                if (node.kind() == NodeKind.CONFIG && key.equals(node.qualifiedName())) {
                    edges.add(new SymbolEdge(from, node.id(), EdgeKind.CONFIGURES, line));
                }
            }
        }
    }

    private static SymbolNode findSql(Map<String, SymbolNode> resources, String name, NodeKind... kinds) {
        if (name == null || name.isBlank()) {
            return null;
        }
        String wanted = normalize(name);
        String simple = Names.leaf(wanted);
        SymbolNode simpleMatch = null;
        for (SymbolNode node : resources.values()) {
            if (!kindAllowed(node.kind(), kinds)) {
                continue;
            }
            String qualified = normalize(node.qualifiedName());
            if (qualified.equals(wanted)) {
                return node;
            }
            // Java and SQL often omit the schema or package. The first simple-name match is the fallback.
            if (Names.leaf(qualified).equals(simple) && simpleMatch == null) {
                simpleMatch = node;
            }
        }
        return simpleMatch;
    }

    private static boolean kindAllowed(NodeKind kind, NodeKind[] kinds) {
        for (NodeKind candidate : kinds) {
            if (candidate == kind) {
                return true;
            }
        }
        return false;
    }

    private static SymbolNode resourceNode(ParsedFile file, ParsedFile.Resource resource) {
        return new SymbolNode(
                idOf(file.moduleName(), resource),
                resource.kind(),
                resource.name(),
                resource.qualifiedName(),
                file.moduleName(),
                packageOf(resource),
                file.relativePath(),
                resource.line(),
                resource.signature(),
                Visibility.PUBLIC,
                Origin.SOURCE,
                null,
                resource.labels(),
                List.of(),
                false,
                false,
                false,
                false
        );
    }

    private static String idOf(String module, ParsedFile.Resource resource) {
        String prefix = switch (resource.kind()) {
            case PROCEDURE -> "procedure:";
            case SQL_PACKAGE -> "sql-package:";
            case SQL_TEST -> "sql-test:";
            case CONFIG -> "config:";
            case TABLE -> "sql-table:";
            default -> "resource:";
        };
        return prefix + module + ":" + resource.qualifiedName();
    }

    private static String packageOf(ParsedFile.Resource resource) {
        if (resource.kind() == NodeKind.CONFIG) {
            return "config";
        }
        String qualified = resource.qualifiedName();
        int dot = qualified.lastIndexOf('.');
        if (resource.kind() == NodeKind.PROCEDURE && dot > 0) {
            return qualified.substring(0, dot);
        }
        return "sql";
    }

    private static SymbolNode packageNode(String module, String packageName) {
        return new SymbolNode(
                "package:" + module + ":" + packageName,
                NodeKind.PACKAGE,
                packageName,
                packageName,
                module,
                packageName,
                null,
                0,
                packageName,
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

    private static String first(Map<String, String> attributes, String... keys) {
        for (String key : keys) {
            String value = attributes.get(key);
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return null;
    }

    private static String normalize(String name) {
        return name.replace("\"", "").toLowerCase(Locale.ROOT);
    }
}
