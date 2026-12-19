package dev.agentcontext.cli;

import picocli.CommandLine;

@CommandLine.Command(
        name = "agent-context",
        mixinStandardHelpOptions = true,
        version = "agent-context 0.1.0",
        description = "Symbol-level code graph for Java repositories.",
        subcommands = {
            BuildCommand.class,
            BenchCommand.class,
            SliceCommand.class,
            StatsCommand.class,
            CheckCommand.class
    }
)
public final class AgentContextCli implements Runnable {
    @Override
    public void run() {
        // No subcommand: print usage. Picocli treats that as success, which matches --help.
        CommandLine.usage(this, System.out);
    }

    public static void main(String[] args) {
        int code = new CommandLine(new AgentContextCli()).execute(args);
        // Commands return 0 or 1. System.exit makes that value the process status for scripts and CI.
        System.exit(code);
    }
}
