package dev.agentcontext.ide;

import dev.agentcontext.render.TextFiles;

import java.io.IOException;
import java.nio.file.Path;

/**
 * Inserts a managed block into the instruction files read by Copilot and Claude.
 * Text outside the markers is preserved. A later build replaces only the text between
 * {@code agent-context:start} and {@code agent-context:end}.
 */
public final class IdePointers {
    public static final String START = "<!-- agent-context:start -->";
    public static final String END = "<!-- agent-context:end -->";

    public static final String BODY = """
            ## Agent Context

            This repository publishes a symbol-level code graph under `.context/`.
            Prefer that graph over pasting entire source files into a chat.

            - `.context/repo-map.md` — ranked outline of the types and method signatures that matter most, trimmed to a token budget.
            - `.context/modules/<module>.md` — public API, framework endpoints, dependencies, and interface implementations for one module.
            - `.context/graph.json` — versioned symbol graph (schema 1.0.0) with resolved calls, type uses, interface implementations, and Spring, Feign, Kafka, and JPA edges.
            - `.context/token-savings.md` — context-token comparison after `agent-context bench`. Counts are context tokens served, not billed IDE session tokens.
            - `.context/.metrics.jsonl` — local slice telemetry summarized by `agent-context stats`. This file is gitignored.

            Task slices: `agent-context slice <repo> --target <Type> --task tests|trace|docs|change --budget <tokens>`.
            Freshness: `agent-context check <repo>`, or the Maven `agent-context:check` goal.

            Regenerate after a compile with `mvn process-classes`, or without Maven: `java -jar agent-context-cli.jar build .`

            VS Code Copilot Chat and JetBrains Copilot Chat read `.github/copilot-instructions.md`.
            VS Code Copilot Chat and Claude Code read `AGENTS.md`.
            """;

    private IdePointers() {
    }

    public static void updateRepository(Path repositoryRoot) throws IOException {
        updateFile(repositoryRoot.resolve("AGENTS.md"));
        updateFile(repositoryRoot.resolve(".github/copilot-instructions.md"));
    }

    public static void updateFile(Path path) throws IOException {
        String existing = TextFiles.read(path);
        TextFiles.write(path, upsert(existing, BODY));
    }

    public static String upsert(String existing, String body) {
        String block = START + "\n" + body.strip() + "\n" + END;
        if (existing == null || existing.isBlank()) {
            return block + "\n";
        }
        int start = existing.indexOf(START);
        int end = existing.indexOf(END);
        if (start >= 0 && end > start) {
            // Keep the user's text before the start marker and after the end marker.
            int after = end + END.length();
            if (after < existing.length() && existing.charAt(after) == '\r') {
                after++;
            }
            if (after < existing.length() && existing.charAt(after) == '\n') {
                after++;
            }
            // The replacement already ends with a newline. Drop the old one so repeated updates do not add blank lines.
            return existing.substring(0, start) + block + "\n" + existing.substring(after);
        }
        // No markers yet: append the block and leave the existing instructions untouched.
        String separator = existing.endsWith("\n") ? "\n" : "\n\n";
        return existing + separator + block + "\n";
    }
}
