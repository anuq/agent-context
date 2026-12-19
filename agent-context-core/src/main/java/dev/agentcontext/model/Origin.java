package dev.agentcontext.model;

/**
 * Where a {@link SymbolNode} was observed.
 * Source and bytecode of the same member are merged into one node when both are present.
 */
public enum Origin {
    /** Seen only in Java, SQL, or YAML source. */
    SOURCE,
    /** Seen only in a compiled class file, including generated members such as Lombok accessors. */
    BYTECODE,
    /** Seen in both source and bytecode; source supplies names and lines, bytecode supplies the descriptor. */
    SOURCE_AND_BYTECODE,
    /** Referenced by the repository but not declared in it, such as a JDK or library type. */
    EXTERNAL
}
