package dev.agentcontext;

import dev.agentcontext.slice.Slice;
import dev.agentcontext.slice.SliceMetrics;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SliceMetricsTest {
    @TempDir
    Path temp;

    @Test
    void appendsJsonlAndSummarizesByTask() throws Exception {
        Path file = temp.resolve(".context/.metrics.jsonl");
        SliceMetrics.append(file, new Slice("orders.OrderServiceImpl", "tests", 2048, 400, 1000, "a"));
        SliceMetrics.append(file, new Slice("orders.OrderController", "trace", 2048, 300, 1000, "b"));
        SliceMetrics.append(file, new Slice("orders.OrderServiceImpl", "tests", 2048, 500, 1000, "c"));
        var records = SliceMetrics.read(file);
        assertEquals(3, records.size());
        assertEquals("tests", records.get(0).task());
        assertEquals(400, records.get(0).tokensServed());
        assertEquals(600, records.get(0).tokensSaved());
        String stats = SliceMetrics.render(file);
        assertTrue(stats.contains("# Agent Context stats"));
        assertTrue(stats.contains("| tests | 2 | 900 | 2000 | 1100 |"));
        assertTrue(stats.contains("| trace | 1 | 300 | 1000 | 700 |"));
        assertTrue(stats.contains("| all | 3 | 1200 | 3000 | 1800 |"));
        assertTrue(stats.contains("context tokens served"));
        assertEquals(0, SliceMetrics.read(temp.resolve("missing.jsonl")).size());
        assertTrue(SliceMetrics.render(temp.resolve("missing.jsonl")).contains("| all | 0 |"));
    }
}
