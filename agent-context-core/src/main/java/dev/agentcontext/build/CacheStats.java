package dev.agentcontext.build;

import java.util.List;

public record CacheStats(int hits, int misses, List<String> missedPaths) {
    public CacheStats {
        missedPaths = missedPaths == null ? List.of() : List.copyOf(missedPaths);
    }
}
