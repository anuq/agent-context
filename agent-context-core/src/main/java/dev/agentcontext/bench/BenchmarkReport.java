package dev.agentcontext.bench;

import java.util.List;

public record BenchmarkReport(String encoding, String markdown, List<TaskResult> tasks) {
    public BenchmarkReport {
        tasks = tasks == null ? List.of() : List.copyOf(tasks);
    }

    public record TaskResult(String name, int naiveTokens, int graphTokens, String savings) {
    }
}
