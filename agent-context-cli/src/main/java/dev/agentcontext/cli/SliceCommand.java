package dev.agentcontext.cli;

import dev.agentcontext.build.BuildRequest;
import dev.agentcontext.build.BuildResult;
import dev.agentcontext.build.AgentContextPipeline;
import dev.agentcontext.slice.Slice;
import dev.agentcontext.slice.SliceMetrics;
import dev.agentcontext.slice.SliceTask;
import dev.agentcontext.slice.Slicer;
import dev.agentcontext.token.TokenCounter;
import picocli.CommandLine;

import java.nio.file.Path;
import java.util.concurrent.Callable;

@CommandLine.Command(
        name = "slice",
        description = "Pack a Personalized PageRank task slice into a token budget."
)
public final class SliceCommand implements Callable<Integer> {
    @CommandLine.Mixin
    private RepoOptions repo;

    @CommandLine.Mixin
    private IndexOptions index;

    @CommandLine.Option(names = "--target", required = true, description = "Class, symbol id, or module name")
    private String target;

    @CommandLine.Option(names = "--task", required = true, description = "tests, trace, docs, or change")
    private String task;

    @Override
    public Integer call() {
        try {
            SliceTask sliceTask = SliceTask.parse(task);
            Path root = repo.root();
            Path outputDir = repo.outputDir();
            BuildRequest request = BuildRequest.builder(root)
                    .outputDir(outputDir)
                    .tokenBudget(index.budget)
                    .encoding(index.encoding)
                    .updateIdePointers(false)
                    .includeTests(!index.noTests)
                    .build();
            // Slice always rebuilds first, so the packed context matches the current sources even if .context is stale.
            BuildResult result = new AgentContextPipeline().run(request);
            Slice slice = Slicer.slice(
                    root,
                    result.graph(),
                    result.moduleSummaries(),
                    target,
                    sliceTask,
                    index.budget,
                    TokenCounter.of(index.encoding)
            );
            // The markdown goes to stdout for the caller. The metrics line stays in the local, gitignored log.
            SliceMetrics.append(outputDir.resolve(".metrics.jsonl"), slice);
            System.out.println(slice.markdown());
            System.out.printf(
                    "agent-context slice: task=%s target=%s tokens=%d/%d saved=%d (%s)%n",
                    slice.task(),
                    slice.targetId(),
                    slice.tokensServed(),
                    slice.budget(),
                    slice.tokensSaved(),
                    dev.agentcontext.bench.Benchmarker.savings(slice.naiveTokens(), slice.tokensServed())
            );
            for (String warning : result.warnings()) {
                System.err.println("warning: " + warning);
            }
            return 0;
        } catch (Exception exception) {
            System.err.println("agent-context slice failed: " + exception.getMessage());
            return 1;
        }
    }
}
