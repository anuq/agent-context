package dev.agentcontext;

/**
 * Version constants for the code graph schema and generator.
 * Phase 2 features (task slicing, framework edges, stats, CI freshness) add
 * fields without reusing these identifiers for a different shape.
 */
public final class AgentContextInfo {

    public static final String GENERATOR = "agent-context";
    public static final String VERSION = "0.1.0";
    public static final String SCHEMA_VERSION = "1.0.0";
    public static final String CACHE_VERSION = "1.2.0";
    public static final int DEFAULT_TOKEN_BUDGET = 2048;
    public static final String DEFAULT_ENCODING = "o200k_base";

    private AgentContextInfo() {
    }
}
