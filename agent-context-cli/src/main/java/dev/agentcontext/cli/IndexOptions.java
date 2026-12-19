package dev.agentcontext.cli;

import dev.agentcontext.AgentContextInfo;
import picocli.CommandLine;

/**
 * Indexing options shared by build, check, and slice.
 */
final class IndexOptions {
    @CommandLine.Option(names = "--budget", defaultValue = "" + AgentContextInfo.DEFAULT_TOKEN_BUDGET,
            description = "Token budget for repo-map.md and slices")
    int budget;

    @CommandLine.Option(names = "--encoding", defaultValue = AgentContextInfo.DEFAULT_ENCODING,
            description = "jtokkit encoding: o200k_base or cl100k_base")
    String encoding;

    @CommandLine.Option(names = "--no-tests", description = "Skip src/test/java and target/test-classes")
    boolean noTests;
}
