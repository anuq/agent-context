package dev.agentcontext.spi;

import dev.agentcontext.model.SymbolEdge;
import dev.agentcontext.model.SymbolNode;

/**
 * Mutable sink used by {@link GraphAugmentor} implementations.
 * Phase 2 framework analyzers (Spring, Kafka, Feign) add nodes and edges here
 * after symbol resolution and before deterministic sorting.
 */
public interface GraphSink {
    void addNode(SymbolNode node);

    void addEdge(SymbolEdge edge);
}
