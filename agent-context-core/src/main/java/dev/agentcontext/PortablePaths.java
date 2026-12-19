package dev.agentcontext;

import java.nio.file.Path;

/**
 * Repository paths are stored with {@code /} so cache keys and graph output stay the same on Windows.
 */
public final class PortablePaths {
    private PortablePaths() {
    }

    public static String unix(String path) {
        return path == null ? null : path.replace('\\', '/');
    }

    public static String unix(Path path) {
        return path == null ? null : unix(path.toString());
    }
}
