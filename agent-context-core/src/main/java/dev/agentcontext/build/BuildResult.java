package dev.agentcontext.build;

import dev.agentcontext.model.ContextGraph;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

public record BuildResult(
        ContextGraph graph,
        CacheStats cacheStats,
        Path outputDir,
        List<String> warnings,
        String repoMap,
        Map<String, String> moduleSummaries,
        int repoMapTokens
) {
    public BuildResult {
        warnings = warnings == null ? List.of() : List.copyOf(warnings);
        moduleSummaries = moduleSummaries == null ? Map.of() : Map.copyOf(moduleSummaries);
    }
}
