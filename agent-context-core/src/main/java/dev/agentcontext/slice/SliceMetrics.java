package dev.agentcontext.slice;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.agentcontext.bench.Benchmarker;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Append-only telemetry for {@code agent-context slice}. The file is local and gitignored.
 * Each line is one JSON object. Jackson writes and reads the log so field escaping stays consistent.
 */
public final class SliceMetrics {
    private static final ObjectMapper JSON = new ObjectMapper();

    private SliceMetrics() {
    }

    public static void append(Path file, Slice slice) throws IOException {
        if (file.getParent() != null) {
            Files.createDirectories(file.getParent());
        }
        Map<String, Object> line = new LinkedHashMap<>();
        line.put("timestamp", Instant.now().truncatedTo(ChronoUnit.MILLIS).toString());
        line.put("target", slice.targetId() == null ? "" : slice.targetId());
        line.put("task", slice.task() == null ? "" : slice.task());
        line.put("budget", slice.budget());
        line.put("tokensServed", slice.tokensServed());
        line.put("naiveTokens", slice.naiveTokens());
        line.put("tokensSaved", slice.tokensSaved());
        line.put("savingsPercent", Benchmarker.savings(slice.naiveTokens(), slice.tokensServed()));
        // Compact JSON keeps the CLI contract: "task":"tests" with no space after the colon.
        Files.writeString(file, JSON.writeValueAsString(line) + "\n", StandardCharsets.UTF_8,
                StandardOpenOption.CREATE, StandardOpenOption.WRITE, StandardOpenOption.APPEND);
    }

    public static String render(Path file) throws IOException {
        List<Record> records = read(file);
        Map<String, Mutable> byTask = new LinkedHashMap<>();
        Mutable all = new Mutable("all");
        for (Record record : records) {
            byTask.computeIfAbsent(record.task, Mutable::new).add(record);
            all.add(record);
        }
        StringBuilder out = new StringBuilder();
        out.append("# Agent Context stats\n\n");
        out.append("Records: ").append(records.size()).append(". ");
        out.append("Figures are **context tokens served**, not billed IDE session tokens.\n\n");
        // These counts measure the slice text. They are not the tokens an IDE bills for a chat session.
        out.append("| Task | Runs | Tokens served | Naive baseline | Saved | Savings |\n");
        out.append("| --- | ---: | ---: | ---: | ---: | ---: |\n");
        List<String> tasks = new ArrayList<>(byTask.keySet());
        tasks.sort(String::compareTo);
        for (String task : tasks) {
            out.append(byTask.get(task).row());
        }
        out.append(all.row());
        out.append('\n');
        return out.toString();
    }

    public static List<Record> read(Path file) throws IOException {
        if (!Files.isRegularFile(file)) {
            return List.of();
        }
        List<Record> records = new ArrayList<>();
        for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
            if (line.isBlank()) {
                continue;
            }
            JsonNode node = JSON.readTree(line);
            records.add(new Record(
                    text(node, "timestamp"),
                    text(node, "target"),
                    text(node, "task"),
                    number(node, "budget"),
                    number(node, "tokensServed"),
                    number(node, "naiveTokens"),
                    number(node, "tokensSaved")
            ));
        }
        return records;
    }

    private static String text(JsonNode node, String name) {
        JsonNode value = node.get(name);
        return value == null || value.isNull() ? "" : value.asText();
    }

    private static int number(JsonNode node, String name) {
        JsonNode value = node.get(name);
        return value == null || value.isNull() ? 0 : value.asInt();
    }

    public record Record(
            String timestamp,
            String target,
            String task,
            int budget,
            int tokensServed,
            int naiveTokens,
            int tokensSaved
    ) {
    }

    private static final class Mutable {
        private final String task;
        private int runs;
        private int served;
        private int naive;
        private int saved;

        private Mutable(String task) {
            this.task = task;
        }

        private void add(Record record) {
            runs++;
            served += record.tokensServed;
            naive += record.naiveTokens;
            saved += record.tokensSaved;
        }

        private String row() {
            return "| " + task + " | " + runs + " | " + served + " | " + naive + " | " + saved + " | "
                    + Benchmarker.savings(naive, served) + " |\n";
        }
    }
}
