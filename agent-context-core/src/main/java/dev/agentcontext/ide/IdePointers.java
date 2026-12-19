package dev.agentcontext.ide;

import dev.agentcontext.render.TextFiles;

import java.io.IOException;
import java.nio.file.Path;

/**
 * Inserts a managed block into the instruction files read by coding agents.
 * Text outside the markers is preserved. A later build replaces only the text between
 * {@code agent-context:start} and {@code agent-context:end}.
 */
public final class IdePointers {
    public static final String START = "<!-- agent-context:start -->";
    public static final String END = "<!-- agent-context:end -->";

    public static final String CURSOR_FRONTMATTER = """
            ---
            description: Use .context/ code graph before searching or reading source files
            alwaysApply: true
            ---
            """;

    public static final String BODY = """
            ## Agent Context

            REQUIRED FIRST STEP. Read `.context/` before workspace search, grep, glob, or opening source files.

            1. Read `.context/repo-map.md` to locate relevant modules, types, and entry points.
            2. Read `.context/modules/<module>.md` for the relevant module(s): public APIs, Spring/Feign/Kafka/JPA endpoints, dependencies, and interface implementations.
            3. For call-graph tracing, impact analysis, or cross-module references, inspect `.context/graph.json`, or run `agent-context slice <repo> --target <Type> --task tests|trace|docs|change --budget <tokens>` when the CLI is available.
            4. Open full source files only after identifying the exact files and symbols to read or edit. Do not scan the whole repository when `.context/` already answers the question.

            - `.context/repo-map.md` — ranked outline of types and method signatures, trimmed to a token budget.
            - `.context/modules/<module>.md` — public API, framework endpoints, dependencies, and implementations for one module.
            - `.context/graph.json` — versioned symbol graph (schema 1.0.0) with resolved calls, type uses, and Spring, Feign, Kafka, and JPA edges.
            - `.context/token-savings.md` — context-token comparison after `agent-context bench`. Counts are context tokens served, not billed IDE session tokens.
            - `.context/.metrics.jsonl` — local slice telemetry summarized by `agent-context stats`. This file is gitignored.

            Freshness: `agent-context check <repo>`, or the Maven `agent-context:check` goal.
            Regenerate after a compile with `mvn process-test-classes`, or without Maven: `java -jar agent-context-cli.jar build .`
            """;

    private IdePointers() {
    }

    public static void updateRepository(Path repositoryRoot) throws IOException {
        updateFile(repositoryRoot.resolve("AGENTS.md"));
        updateFile(repositoryRoot.resolve(".github/copilot-instructions.md"));
        updateFile(repositoryRoot.resolve("CLAUDE.md"));
        updateCursorRule(repositoryRoot.resolve(".cursor/rules/agent-context.mdc"));
    }

    public static void updateFile(Path path) throws IOException {
        String existing = TextFiles.read(path);
        TextFiles.write(path, upsert(existing, BODY));
    }

    static void updateCursorRule(Path path) throws IOException {
        String existing = TextFiles.read(path);
        String updated = upsert(existing, BODY);
        // Cursor reads YAML frontmatter only at the top of the rule file.
        if (!updated.startsWith("---\n") || !updated.contains("alwaysApply: true")) {
            updated = CURSOR_FRONTMATTER + "\n" + updated;
        }
        TextFiles.write(path, updated);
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
