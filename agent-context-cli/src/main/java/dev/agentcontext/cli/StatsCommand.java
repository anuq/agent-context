package dev.agentcontext.cli;

import dev.agentcontext.slice.SliceMetrics;
import picocli.CommandLine;

import java.util.concurrent.Callable;

@CommandLine.Command(name = "stats", description = "Show cumulative token savings from agent-context slice runs.")
public final class StatsCommand implements Callable<Integer> {
    @CommandLine.Mixin
    private RepoOptions repo;

    @Override
    public Integer call() {
        try {
            // A missing metrics file renders an empty report. That is success: no slices have been recorded yet.
            System.out.print(SliceMetrics.render(repo.outputDir().resolve(".metrics.jsonl")));
            return 0;
        } catch (Exception exception) {
            System.err.println("agent-context stats failed: " + exception.getMessage());
            return 1;
        }
    }
}
