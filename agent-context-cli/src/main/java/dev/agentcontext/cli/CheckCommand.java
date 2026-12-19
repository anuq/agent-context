package dev.agentcontext.cli;

import dev.agentcontext.build.BuildRequest;
import dev.agentcontext.build.ContextChecker;
import picocli.CommandLine;

import java.util.concurrent.Callable;

@CommandLine.Command(
        name = "check",
        description = "Fail when .context/repo-map.md, modules, or graph.json are stale."
)
public final class CheckCommand implements Callable<Integer> {
    @CommandLine.Mixin
    private RepoOptions repo;

    @CommandLine.Mixin
    private IndexOptions index;

    @Override
    public Integer call() {
        try {
            BuildRequest.Builder builder = BuildRequest.builder(repo.root())
                    .tokenBudget(index.budget)
                    .encoding(index.encoding)
                    .updateIdePointers(false)
                    .includeTests(!index.noTests);
            if (repo.output != null) {
                builder.outputDir(repo.output);
            }
            ContextChecker.CheckReport report = ContextChecker.check(builder.build());
            if (report.fresh()) {
                System.out.println(report.message());
                return 0;
            }
            // Stale context is a failed check, not a crash. Exit 1 so CI can gate on it.
            System.err.println(report.message());
            return 1;
        } catch (Exception exception) {
            System.err.println("agent-context check failed: " + exception.getMessage());
            return 1;
        }
    }
}
