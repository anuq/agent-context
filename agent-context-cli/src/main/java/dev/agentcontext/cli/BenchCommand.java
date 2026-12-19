package dev.agentcontext.cli;

import dev.agentcontext.bench.Benchmarker;
import dev.agentcontext.build.BuildResult;
import dev.agentcontext.build.AgentContextPipeline;
import dev.agentcontext.render.TextFiles;
import dev.agentcontext.token.TokenCounter;
import picocli.CommandLine;

import java.util.concurrent.Callable;

@CommandLine.Command(
        name = "bench",
        description = "Compare naive source context with the code graph. Prints context tokens served."
)
public final class BenchCommand implements Callable<Integer> {
    // Reuse build's repository, budget, output, encoding, and test flags so bench and build accept the same options.
    @CommandLine.Mixin
    private BuildCommand build;

    @Override
    public Integer call() {
        try {
            BuildResult result = new AgentContextPipeline().run(build.request());
            System.out.printf(
                    "agent-context bench: nodes=%d edges=%d%n",
                    result.graph().nodes().size(),
                    result.graph().edges().size()
            );
            var report = Benchmarker.run(
                    build.request().repositoryRoot(),
                    result.graph(),
                    result.moduleSummaries(),
                    TokenCounter.of(result.graph().tokenizer()),
                    build.request().tokenBudget()
            );
            TextFiles.write(result.outputDir().resolve("token-savings.md"), report.markdown());
            System.out.println(report.markdown());
            for (String warning : result.warnings()) {
                System.err.println("warning: " + warning);
            }
            return 0;
        } catch (Exception exception) {
            System.err.println("agent-context bench failed: " + exception.getMessage());
            return 1;
        }
    }
}
