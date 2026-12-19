package dev.agentcontext.cli;

import picocli.CommandLine;

import java.nio.file.Path;

/**
 * Repository and output directory shared by every command that reads or writes {@code .context}.
 */
final class RepoOptions {
    @CommandLine.Parameters(index = "0", paramLabel = "REPO", description = "Repository directory")
    Path repository;

    @CommandLine.Option(names = "--output", description = "Context directory (default: REPO/.context)")
    Path output;

    Path root() {
        return repository.toAbsolutePath().normalize();
    }

    Path outputDir() {
        Path root = root();
        return output == null ? root.resolve(".context") : output;
    }
}
