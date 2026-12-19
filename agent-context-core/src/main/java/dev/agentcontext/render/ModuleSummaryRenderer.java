package dev.agentcontext.render;

import dev.agentcontext.model.ContextGraph;
import dev.agentcontext.model.EdgeKind;
import dev.agentcontext.model.ModuleInfo;
import dev.agentcontext.model.NodeKind;
import dev.agentcontext.model.SymbolEdge;
import dev.agentcontext.model.SymbolNode;
import dev.agentcontext.model.Visibility;
import dev.agentcontext.resolve.Names;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Writes one markdown summary per module. Sections and lines are sorted so an unchanged
 * module produces the same file on every build.
 */
public final class ModuleSummaryRenderer {
    private ModuleSummaryRenderer() {
    }

    public static Map<String, String> renderAll(ContextGraph graph) {
        Map<String, String> summaries = new LinkedHashMap<>();
        List<ModuleInfo> modules = new ArrayList<>(graph.modules());
        modules.sort((left, right) -> left.name().compareTo(right.name()));
        for (ModuleInfo module : modules) {
            summaries.put(module.name(), render(graph, module));
        }
        return summaries;
    }

    public static String render(ContextGraph graph, ModuleInfo module) {
        List<SymbolNode> types = graph.nodes().stream()
                .filter(node -> module.name().equals(node.module()))
                .filter(node -> !node.external() && node.isType())
                .sorted((left, right) -> left.qualifiedName().compareTo(right.qualifiedName()))
                .toList();
        // membersOf used to rebuild the node map for every type. One index serves the whole summary.
        RenderIndex index = RenderIndex.of(graph);
        StringBuilder out = new StringBuilder();
        out.append("# Module `").append(module.name()).append("`\n\n");
        out.append("Path: `").append(module.path()).append("`\n\n");
        publicApi(out, types, index);
        internalDependencies(out, graph, module);
        externalDependencies(out, graph, module);
        implementations(out, graph, module);
        appendFramework(out, graph, module);
        appendResources(out, graph, module);
        keyTypes(out, types, index);
        return out.toString();
    }

    private static void publicApi(StringBuilder out, List<SymbolNode> types, RenderIndex index) {
        out.append("## Public API\n\n");
        boolean anyPublic = false;
        for (SymbolNode type : types) {
            if (type.visibility() != Visibility.PUBLIC) {
                continue;
            }
            anyPublic = true;
            out.append("### `").append(type.qualifiedName()).append("`\n\n");
            out.append(type.signature());
            if (!type.annotations().isEmpty()) {
                out.append("\n\nAnnotations:");
                for (String annotation : type.annotations()) {
                    out.append(" `").append(annotation).append("`");
                }
            }
            out.append("\n\n");
            List<SymbolNode> members = membersOf(index, type.id()).stream()
                    .filter(member -> member.visibility() == Visibility.PUBLIC || member.visibility() == Visibility.PROTECTED)
                    .sorted((left, right) -> {
                        int byLine = Integer.compare(left.line(), right.line());
                        return byLine != 0 ? byLine : left.signature().compareTo(right.signature());
                    })
                    .toList();
            for (SymbolNode member : members) {
                out.append("- `").append(member.signature()).append("`\n");
            }
            out.append('\n');
        }
        if (!anyPublic) {
            out.append("No public types.\n\n");
        }
    }

    private static void internalDependencies(StringBuilder out, ContextGraph graph, ModuleInfo module) {
        out.append("## Internal dependencies\n\n");
        Set<String> internal = new TreeSet<>();
        String moduleId = "module:" + module.name();
        for (SymbolEdge edge : graph.edgesOf(EdgeKind.DEPENDS_ON)) {
            if (edge.from().equals(moduleId) && edge.to().startsWith("module:")) {
                internal.add(edge.to().substring("module:".length()));
            }
        }
        if (internal.isEmpty()) {
            out.append("None.\n\n");
        } else {
            for (String dependency : internal) {
                out.append("- `").append(dependency).append("`\n");
            }
            out.append('\n');
        }
    }

    private static void externalDependencies(StringBuilder out, ContextGraph graph, ModuleInfo module) {
        out.append("## External dependencies\n\n");
        out.append("### Declared\n\n");
        if (module.dependencies().isEmpty()) {
            out.append("None.\n\n");
        } else {
            for (String dependency : module.dependencies()) {
                out.append("- `").append(dependency).append("`\n");
            }
            out.append('\n');
        }
        out.append("### Referenced packages\n\n");
        Set<String> packages = new TreeSet<>();
        for (SymbolEdge edge : graph.edges()) {
            if (edge.kind() != EdgeKind.USES_TYPE && edge.kind() != EdgeKind.ANNOTATED_WITH
                    && edge.kind() != EdgeKind.EXTENDS && edge.kind() != EdgeKind.IMPLEMENTS) {
                continue;
            }
            SymbolNode source = graph.findById(edge.from()).orElse(null);
            if (source == null || !module.name().equals(source.module())) {
                continue;
            }
            SymbolNode target = graph.findById(edge.to()).orElse(null);
            if (target == null || !target.external()) {
                continue;
            }
            String pkg = Names.packageOf(target.qualifiedName());
            if (pkg.startsWith("java.") || pkg.startsWith("javax.") || pkg.startsWith("jdk.") || pkg.isBlank()) {
                continue;
            }
            // Collapse to the first three segments so the summary lists libraries, not every imported class.
            packages.add(topPackage(pkg));
        }
        if (packages.isEmpty()) {
            out.append("None.\n\n");
        } else {
            for (String pkg : packages) {
                out.append("- `").append(pkg).append("`\n");
            }
            out.append('\n');
        }
    }

    private static void implementations(StringBuilder out, ContextGraph graph, ModuleInfo module) {
        out.append("## Interface implementations\n\n");
        List<String> implementations = new ArrayList<>();
        for (SymbolEdge edge : graph.edgesOf(EdgeKind.IMPLEMENTS)) {
            SymbolNode child = graph.findById(edge.from()).orElse(null);
            SymbolNode parent = graph.findById(edge.to()).orElse(null);
            if (child == null || parent == null || !module.name().equals(child.module()) || child.external()) {
                continue;
            }
            implementations.add("- `" + child.qualifiedName() + "` implements `" + parent.qualifiedName() + "`");
        }
        implementations.sort(String::compareTo);
        if (implementations.isEmpty()) {
            out.append("None.\n\n");
        } else {
            for (String line : implementations) {
                out.append(line).append('\n');
            }
            out.append('\n');
        }
    }

    private static void keyTypes(StringBuilder out, List<SymbolNode> types, RenderIndex index) {
        out.append("## Key types\n\n");
        out.append("| Type | Kind | Methods |\n| --- | --- | ---: |\n");
        for (SymbolNode type : types) {
            long methods = membersOf(index, type.id()).stream()
                    .filter(member -> member.kind() == NodeKind.METHOD || member.kind() == NodeKind.CONSTRUCTOR)
                    .count();
            out.append("| `").append(type.qualifiedName()).append("` | ")
                    .append(type.kind().name().toLowerCase(Locale.ROOT)).append(" | ")
                    .append(methods).append(" |\n");
        }
    }

    private static void appendFramework(StringBuilder out, ContextGraph graph, ModuleInfo module) {
        out.append("## Framework\n\n");
        out.append("### Endpoints\n\n");
        List<String> endpoints = new ArrayList<>();
        for (SymbolNode node : graph.nodesOf(NodeKind.ENDPOINT)) {
            if (!module.name().equals(node.module())) {
                continue;
            }
            endpoints.add("- `" + node.signature() + "`");
        }
        endpoints.sort(String::compareTo);
        writeLines(out, endpoints);
        out.append("### HTTP clients\n\n");
        List<String> clients = new ArrayList<>();
        for (SymbolNode node : graph.nodesOf(NodeKind.CLIENT)) {
            if (module.name().equals(node.module())) {
                clients.add("- `" + node.signature() + "`");
            }
        }
        clients.sort(String::compareTo);
        writeLines(out, clients);
        out.append("### Messaging\n\n");
        List<String> messages = new ArrayList<>();
        for (SymbolEdge edge : graph.edges()) {
            if (edge.kind() != EdgeKind.CONSUMES && edge.kind() != EdgeKind.PRODUCES) {
                continue;
            }
            SymbolNode source = graph.findById(edge.from()).orElse(null);
            SymbolNode topic = graph.findById(edge.to()).orElse(null);
            if (source == null || topic == null || !module.name().equals(source.module())) {
                continue;
            }
            String verb = edge.kind() == EdgeKind.CONSUMES ? "consumes" : "produces";
            messages.add("- `" + source.qualifiedName() + "` " + verb + " `" + topic.name() + "`");
        }
        messages.sort(String::compareTo);
        writeLines(out, messages);
        out.append("### Persistence\n\n");
        List<String> persistence = new ArrayList<>();
        for (SymbolEdge edge : graph.edgesOf(EdgeKind.PERSISTS)) {
            SymbolNode source = graph.findById(edge.from()).orElse(null);
            SymbolNode target = graph.findById(edge.to()).orElse(null);
            if (source == null || target == null || !module.name().equals(source.module())) {
                continue;
            }
            String label = target.kind() == NodeKind.TABLE ? "table" : "entity";
            persistence.add("- `" + source.qualifiedName() + "` " + label + " `" + target.name() + "`");
        }
        persistence.sort(String::compareTo);
        writeLines(out, persistence);
        out.append("### Wiring\n\n");
        Map<String, Set<String>> wires = new LinkedHashMap<>();
        for (SymbolEdge edge : graph.edgesOf(EdgeKind.WIRES)) {
            SymbolNode source = graph.findById(edge.from()).orElse(null);
            SymbolNode target = graph.findById(edge.to()).orElse(null);
            if (source == null || target == null || !module.name().equals(source.module())) {
                continue;
            }
            wires.computeIfAbsent(source.qualifiedName(), ignored -> new TreeSet<>()).add(target.qualifiedName());
        }
        if (wires.isEmpty()) {
            out.append("None.\n\n");
        } else {
            List<String> names = new ArrayList<>(wires.keySet());
            names.sort(String::compareTo);
            for (String name : names) {
                out.append("- `").append(name).append("` wires");
                for (String dependency : wires.get(name)) {
                    out.append(" `").append(dependency).append("`");
                }
                out.append('\n');
            }
            out.append('\n');
        }
    }

    private static void appendResources(StringBuilder out, ContextGraph graph, ModuleInfo module) {
        out.append("## SQL\n\n");
        List<String> sql = new ArrayList<>();
        for (SymbolNode node : graph.nodes()) {
            if (!module.name().equals(node.module()) || node.external()) {
                continue;
            }
            if (node.kind() == NodeKind.PROCEDURE || node.kind() == NodeKind.SQL_PACKAGE
                    || node.kind() == NodeKind.SQL_TEST
                    || (node.kind() == NodeKind.TABLE && node.id().startsWith("sql-table:"))) {
                sql.add("- `" + node.signature() + "`");
            }
        }
        sql.sort(String::compareTo);
        if (sql.isEmpty()) {
            // Omit the heading entirely when the module has no SQL, rather than printing an empty section.
            out.setLength(out.length() - "## SQL\n\n".length());
        } else {
            writeLines(out, sql);
        }
        out.append("## Config\n\n");
        List<String> config = new ArrayList<>();
        for (SymbolNode node : graph.nodesOf(NodeKind.CONFIG)) {
            if (module.name().equals(node.module())) {
                config.add("- `" + node.signature() + "`");
            }
        }
        for (SymbolEdge edge : graph.edgesOf(EdgeKind.CONFIGURES)) {
            SymbolNode source = graph.findById(edge.from()).orElse(null);
            SymbolNode target = graph.findById(edge.to()).orElse(null);
            if (source == null || target == null || !module.name().equals(source.module())) {
                continue;
            }
            config.add("- `" + source.qualifiedName() + "` configures `" + target.qualifiedName() + "`");
        }
        config.sort(String::compareTo);
        if (config.isEmpty()) {
            // Same as SQL: drop the heading when this module has no config keys or configures edges.
            out.setLength(out.length() - "## Config\n\n".length());
        } else {
            writeLines(out, config);
        }
    }

    private static void writeLines(StringBuilder out, List<String> lines) {
        if (lines.isEmpty()) {
            out.append("None.\n\n");
            return;
        }
        for (String line : lines) {
            out.append(line).append('\n');
        }
        out.append('\n');
    }

    private static List<SymbolNode> membersOf(RenderIndex index, String typeId) {
        Set<String> ids = index.membersByType.getOrDefault(typeId, Set.of());
        List<SymbolNode> members = new ArrayList<>();
        for (String id : ids) {
            SymbolNode node = index.byId.get(id);
            if (node != null && !node.isType()) {
                members.add(node);
            }
        }
        return members;
    }

    private static String topPackage(String pkg) {
        String[] parts = pkg.split("\\.");
        int count = Math.min(3, parts.length);
        return String.join(".", java.util.Arrays.copyOf(parts, count));
    }

    private record RenderIndex(Map<String, SymbolNode> byId, Map<String, Set<String>> membersByType) {
        private static RenderIndex of(ContextGraph graph) {
            Map<String, SymbolNode> byId = new LinkedHashMap<>();
            for (SymbolNode node : graph.nodes()) {
                byId.put(node.id(), node);
            }
            Map<String, Set<String>> membersByType = new LinkedHashMap<>();
            for (SymbolEdge edge : graph.edgesOf(EdgeKind.CONTAINS)) {
                membersByType.computeIfAbsent(edge.from(), ignored -> new LinkedHashSet<>()).add(edge.to());
            }
            return new RenderIndex(byId, membersByType);
        }
    }
}
