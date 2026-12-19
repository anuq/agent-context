package dev.agentcontext.model;

import java.util.Comparator;

/**
 * One directed edge in the context graph.
 * Edges are sorted by {@link #ORDER} so {@code graph.json} stays stable across builds.
 *
 * @param from source {@link SymbolNode#id()}
 * @param to target {@link SymbolNode#id()}
 * @param kind relationship; see {@link EdgeKind} for the meaning of {@code from -> to}
 * @param line 1-based source line of the relationship, or {@code 0} when the line is unknown
 */
public record SymbolEdge(String from, String to, EdgeKind kind, int line) {
    public static final Comparator<SymbolEdge> ORDER = Comparator
            .comparing((SymbolEdge edge) -> edge.kind().name())
            .thenComparing(SymbolEdge::from)
            .thenComparing(SymbolEdge::to)
            .thenComparingInt(SymbolEdge::line);
}
