package dev.agentcontext.rank;

import java.util.List;

/**
 * Seeds for a future personalized PageRank slice ({@code agent-context slice}).
 * An empty seed list ranks the repository globally.
 */
public record RankQuery(List<String> seedNodeIds) {
    public RankQuery {
        seedNodeIds = seedNodeIds == null ? List.of() : List.copyOf(seedNodeIds);
    }

    public static RankQuery global() {
        return new RankQuery(List.of());
    }
}
