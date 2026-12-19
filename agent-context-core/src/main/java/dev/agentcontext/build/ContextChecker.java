package dev.agentcontext.build;

import dev.agentcontext.PortablePaths;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

/**
 * Compares committed {@code .context} files with a fresh build.
 * Maven checks set {@code mergeWithCache} and seed the temp rebuild from {@code .cache.json}
 * so sibling reactor modules stay in the comparison.
 */
public final class ContextChecker {
    private ContextChecker() {
    }

    public static CheckReport check(BuildRequest request) throws IOException {
        Path output = request.outputDir() == null
                ? request.repositoryRoot().resolve(".context")
                : request.outputDir();
        // Rebuild into a temp directory. Writing the fresh graph over the committed .context files
        // would hide staleness, and a failed check would leave the repository half-updated.
        Path temp = Files.createTempDirectory("agent-context-check-");
        try {
            // Maven generate indexes one module and merges into the shared cache. The check rebuild
            // starts in an empty temp directory, so copy that cache first or sibling modules vanish
            // from the fresh graph and every multi-module check reports staleness.
            if (request.mergeWithCache()) {
                Path cache = output.resolve(".cache.json");
                if (Files.isRegularFile(cache)) {
                    Files.copy(cache, temp.resolve(".cache.json"));
                }
            }
            new AgentContextPipeline().run(request.forCheck(temp));
            List<String> problems = new ArrayList<>();
            compare(problems, output.resolve("graph.json"), temp.resolve("graph.json"), "graph.json");
            compare(problems, output.resolve("repo-map.md"), temp.resolve("repo-map.md"), "repo-map.md");
            compareTree(problems, output.resolve("modules"), temp.resolve("modules"), "modules");
            return new CheckReport(problems);
        } finally {
            delete(temp);
        }
    }

    private static void compare(List<String> problems, Path actual, Path expected, String label) throws IOException {
        if (!Files.isRegularFile(expected)) {
            return;
        }
        if (!Files.isRegularFile(actual)) {
            problems.add(label + " is missing");
            return;
        }
        // A checkout may convert line endings. Compare the text, not the platform newline.
        String left = Files.readString(actual, StandardCharsets.UTF_8).replace("\r\n", "\n");
        String right = Files.readString(expected, StandardCharsets.UTF_8).replace("\r\n", "\n");
        if (!left.equals(right)) {
            problems.add(label + " is stale");
        }
    }

    private static void compareTree(List<String> problems, Path actualDir, Path expectedDir, String label) throws IOException {
        if (Files.isDirectory(expectedDir)) {
            List<Path> expectedFiles;
            try (Stream<Path> stream = Files.walk(expectedDir)) {
                expectedFiles = stream.filter(Files::isRegularFile).sorted().toList();
            }
            for (Path expected : expectedFiles) {
                String relative = PortablePaths.unix(expectedDir.relativize(expected));
                compare(problems, actualDir.resolve(relative), expected, label + "/" + relative);
            }
        }
        if (!Files.isDirectory(actualDir)) {
            return;
        }
        // A removed module leaves its summary behind. Extra files mean the committed tree is stale
        // even when every expected file still matches.
        List<Path> actualFiles;
        try (Stream<Path> stream = Files.walk(actualDir)) {
            actualFiles = stream.filter(Files::isRegularFile).sorted().toList();
        }
        for (Path actual : actualFiles) {
            String relative = PortablePaths.unix(actualDir.relativize(actual));
            if (!Files.isDirectory(expectedDir) || !Files.isRegularFile(expectedDir.resolve(relative))) {
                problems.add(label + "/" + relative + " is unexpected");
            }
        }
    }

    private static void delete(Path root) throws IOException {
        if (!Files.exists(root)) {
            return;
        }
        try (Stream<Path> stream = Files.walk(root)) {
            // Reverse order deletes files before their parent directories.
            List<Path> paths = stream.sorted(Comparator.reverseOrder()).toList();
            for (Path path : paths) {
                Files.deleteIfExists(path);
            }
        }
    }

    public record CheckReport(List<String> problems) {
        public CheckReport {
            problems = problems == null ? List.of() : List.copyOf(problems);
        }

        public boolean fresh() {
            return problems.isEmpty();
        }

        public String message() {
            if (fresh()) {
                return "agent-context check: .context is fresh";
            }
            return "agent-context check: stale or missing context\n- " + String.join("\n- ", problems);
        }
    }
}
