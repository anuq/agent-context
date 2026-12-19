package dev.agentcontext.spi;

/**
 * Extension point for framework-specific edges.
 * The phase 1 builder loads implementations with {@link java.util.ServiceLoader}
 * and invokes them after Java and bytecode resolution. No built-in augmentor is
 * shipped yet; Spring request mappings, Kafka listeners, and Feign clients belong here.
 */
public interface GraphAugmentor {
    void augment(GraphSink graph);
}
