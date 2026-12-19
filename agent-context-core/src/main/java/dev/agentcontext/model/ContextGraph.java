package dev.agentcontext.model;

import dev.agentcontext.AgentContextInfo;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Immutable, deterministically ordered symbol graph for one repository.
 * Construction copies and sorts modules, nodes, and edges. {@link #findById(String)} builds a
 * lookup index on first use so renderers and slicers do not scan every node.
 */
public final class ContextGraph {
    private final String schemaVersion;
    private final String generatorVersion;
    private final String tokenizer;
    private final List<ModuleInfo> modules;
    private final List<SymbolNode> nodes;
    private final List<SymbolEdge> edges;
    private Map<String, SymbolNode> byId;

    /**
     * @param schemaVersion graph schema version, or {@code null} for the current default
     * @param generatorVersion tool version that produced the graph, or {@code null} for the current default
     * @param tokenizer jtokkit encoding name, or {@code null} for the current default
     * @param modules modules included in the graph
     * @param nodes symbols in the graph
     * @param edges relationships between symbols
     */
    public ContextGraph(
            String schemaVersion,
            String generatorVersion,
            String tokenizer,
            List<ModuleInfo> modules,
            List<SymbolNode> nodes,
            List<SymbolEdge> edges
    ) {
        this.schemaVersion = schemaVersion == null ? AgentContextInfo.SCHEMA_VERSION : schemaVersion;
        this.generatorVersion = generatorVersion == null ? AgentContextInfo.VERSION : generatorVersion;
        this.tokenizer = tokenizer == null ? AgentContextInfo.DEFAULT_ENCODING : tokenizer;
        this.modules = List.copyOf(modules.stream().sorted(Comparator.comparing(ModuleInfo::name)).toList());
        this.nodes = List.copyOf(nodes.stream().sorted(SymbolNode.ORDER).toList());
        this.edges = List.copyOf(edges.stream().sorted(SymbolEdge.ORDER).toList());
    }

    public String schemaVersion() {
        return schemaVersion;
    }

    public String generatorVersion() {
        return generatorVersion;
    }

    public String tokenizer() {
        return tokenizer;
    }

    public List<ModuleInfo> modules() {
        return modules;
    }

    public List<SymbolNode> nodes() {
        return nodes;
    }

    public List<SymbolEdge> edges() {
        return edges;
    }

    /**
     * Looks up a node by its stable id.
     *
     * @param id {@link SymbolNode#id()}
     * @return the node, or empty when the id is unknown
     */
    public Optional<SymbolNode> findById(String id) {
        return Optional.ofNullable(index().get(id));
    }

    public List<SymbolNode> nodesOf(NodeKind kind) {
        return nodes.stream().filter(node -> node.kind() == kind).toList();
    }

    public List<SymbolEdge> edgesOf(EdgeKind kind) {
        return edges.stream().filter(edge -> edge.kind() == kind).toList();
    }

    private Map<String, SymbolNode> index() {
        Map<String, SymbolNode> current = byId;
        if (current == null) {
            // Built once. Callers look up the same ids repeatedly while rendering and slicing.
            current = new LinkedHashMap<>();
            for (SymbolNode node : nodes) {
                current.putIfAbsent(node.id(), node);
            }
            byId = current;
        }
        return current;
    }
}
