package dev.agentcontext.render;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Writes generated text with LF endings and a trailing newline.
 * Callers hold the pipeline lock, so this direct write is not interleaved with another generator.
 */
public final class TextFiles {
    private TextFiles() {
    }

    public static void write(Path path, String content) throws IOException {
        if (path.getParent() != null) {
            Files.createDirectories(path.getParent());
        }
        // Normalize newlines so the same graph does not produce a different diff on Windows.
        String normalized = content.replace("\r\n", "\n").replace('\r', '\n');
        if (!normalized.endsWith("\n")) {
            normalized = normalized + "\n";
        }
        Files.writeString(path, normalized, StandardCharsets.UTF_8);
    }

    public static String read(Path path) throws IOException {
        if (!Files.isRegularFile(path)) {
            return null;
        }
        return Files.readString(path, StandardCharsets.UTF_8);
    }
}
