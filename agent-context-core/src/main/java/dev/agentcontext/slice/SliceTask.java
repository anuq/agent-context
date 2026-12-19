package dev.agentcontext.slice;

import java.util.Locale;

public enum SliceTask {
    TESTS,
    TRACE,
    DOCS,
    CHANGE;

    public static SliceTask parse(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("task is required: tests, trace, docs, or change");
        }
        return SliceTask.valueOf(raw.trim().toUpperCase(Locale.ROOT));
    }

    public String label() {
        return name().toLowerCase(Locale.ROOT);
    }
}
