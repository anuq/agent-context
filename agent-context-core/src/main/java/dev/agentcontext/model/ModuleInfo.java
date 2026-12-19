package dev.agentcontext.model;

import java.util.ArrayList;
import java.util.List;

/**
 * One indexed module in the context graph.
 *
 * @param name module artifact id, used as the module node name
 * @param path module directory relative to the repository root, or {@code .} for the root module
 * @param dependencies declared Maven dependencies as {@code groupId:artifactId}, sorted
 */
public record ModuleInfo(String name, String path, List<String> dependencies) {
    public ModuleInfo {
        path = path == null || path.isBlank() ? "." : path;
        if (dependencies == null || dependencies.isEmpty()) {
            dependencies = List.of();
        } else {
            List<String> copy = new ArrayList<>(dependencies);
            copy.sort(String::compareTo);
            dependencies = List.copyOf(copy);
        }
    }
}
