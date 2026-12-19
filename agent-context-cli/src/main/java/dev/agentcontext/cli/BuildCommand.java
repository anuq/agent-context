package dev.agentcontext.cli;

import dev.agentcontext.build.BuildRequest;
import dev.agentcontext.build.BuildResult;
import dev.agentcontext.build.AgentContextPipeline;
import picocli.CommandLine;

import java.util.concurrent.Callable;

@CommandLine.Command(name = "build", description = "Build the symbol graph and write .context outputs.")
public final class BuildCommand implements Callable<Integer> {
    @CommandLine.Mixin
    private RepoOptions repo;

    @CommandLine.Mixin
    private IndexOptions index;

    @CommandLine.Option(names = "--no-ide-pointers", description = "Do not update AGENTS.md, CLAUDE.md, Copilot instructions, or the Cursor rule")
    private boolean noIdePointers;

    @Override
    public Integer call() {
        try {
            BuildResult result = new AgentContextPipeline().run(request());
            System.out.printf(
                    "agent-context build: modules=%d nodes=%d edges=%d cacheHits=%d cacheMisses=%d%n",
                    result.graph().modules().size(),
                    result.graph().nodes().size(),
                    result.graph().edges().size(),
                    result.cacheStats().hits(),
                    result.cacheStats().misses()
            );
            System.out.println("Tokenizer: " + result.graph().tokenizer() + " (jtokkit)");
            System.out.println("Repository map context tokens served: " + result.repoMapTokens() + " / budget " + index.budget);
            System.out.println("Wrote " + result.outputDir());
            for (String warning : result.warnings()) {
                System.err.println("warning: " + warning);
            }
            return 0;
        } catch (Exception exception) {
            // Return a status instead of throwing, so Picocli does not replace the message with a stack trace.
            System.err.println("agent-context build failed: " + exception.getMessage());
            return 1;
        }
    }

    BuildRequest request() {
        BuildRequest.Builder builder = BuildRequest.builder(repo.root())
                .tokenBudget(index.budget)
                .encoding(index.encoding)
                .updateIdePointers(!noIdePointers)
                .includeTests(!index.noTests);
        if (repo.output != null) {
            builder.outputDir(repo.output);
        }
        return builder.build();
    }
}
