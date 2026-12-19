package dev.agentcontext.parse;

import dev.agentcontext.PortablePaths;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Finds SQL and YAML inputs inside a module without walking build output.
 */
public final class ResourceScanner {
    // Oracle package specs and bodies often use .pks and .pkb instead of .sql.
    private static final Set<String> SQL_EXTENSIONS = Set.of("sql", "pks", "pkb", "pls", "prc", "fnc");
    private static final Set<String> YAML_EXTENSIONS = Set.of("yml", "yaml");

    private ResourceScanner() {
    }

    public static boolean hasIndexableResources(Path moduleDirectory, boolean includeTests) {
        return !scan(moduleDirectory, includeTests).isEmpty();
    }

    public static List<Path> scan(Path moduleDirectory, boolean includeTests) {
        if (moduleDirectory == null || !Files.isDirectory(moduleDirectory)) {
            return List.of();
        }
        boolean configModule = looksLikeConfigModule(moduleDirectory);
        List<Path> found = new ArrayList<>();
        try (Stream<Path> stream = Files.walk(moduleDirectory)) {
            stream.filter(Files::isRegularFile)
                    .filter(path -> !skipped(moduleDirectory, path, includeTests))
                    .filter(path -> sql(path) || yaml(path, moduleDirectory, configModule))
                    .sorted()
                    .forEach(found::add);
        } catch (IOException exception) {
            // Discovery treats an unreadable module as having no resources rather than failing the whole repository.
            return List.of();
        }
        return List.copyOf(found);
    }

    public static boolean sql(Path path) {
        return SQL_EXTENSIONS.contains(extension(path));
    }

    public static boolean yaml(Path path) {
        return YAML_EXTENSIONS.contains(extension(path));
    }

    private static boolean yaml(Path path, Path moduleDirectory, boolean configModule) {
        if (!yaml(path)) {
            return false;
        }
        if (configModule) {
            // Config repositories often keep YAML at the module root, not under src/main/resources.
            return true;
        }
        String relative = PortablePaths.unix(moduleDirectory.relativize(path));
        // In a Java module, YAML outside the resource roots is usually fixtures or tooling, not application config.
        return relative.startsWith("src/main/resources/") || relative.startsWith("src/test/resources/");
    }

    private static boolean looksLikeConfigModule(Path moduleDirectory) {
        Path name = moduleDirectory.getFileName();
        if (name != null && name.toString().toLowerCase(Locale.ROOT).contains("config")) {
            return true;
        }
        // No Java source roots is the other signal that this module exists to hold configuration.
        return !Files.isDirectory(moduleDirectory.resolve("src/main/java"))
                && !Files.isDirectory(moduleDirectory.resolve("src/test/java"));
    }

    private static boolean skipped(Path moduleDirectory, Path path, boolean includeTests) {
        String relative = PortablePaths.unix(moduleDirectory.relativize(path));
        // Walking the module directory would otherwise reindex copied resources, VCS metadata, and our own output.
        if (relative.startsWith("target/") || relative.contains("/target/")
                || relative.startsWith(".git/") || relative.contains("/.git/")
                || relative.startsWith(".context/") || relative.contains("/.context/")) {
            return true;
        }
        if (!includeTests && (relative.startsWith("src/test/") || relative.contains("/src/test/"))) {
            return true;
        }
        return false;
    }

    private static String extension(Path path) {
        String name = path.getFileName().toString();
        int dot = name.lastIndexOf('.');
        if (dot < 0 || dot == name.length() - 1) {
            return "";
        }
        return name.substring(dot + 1).toLowerCase(Locale.ROOT);
    }
}
