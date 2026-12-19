package dev.agentcontext.build;

import java.nio.file.Path;
import java.util.List;

public record ModuleSpec(
        String name,
        Path directory,
        List<Path> sourceRoots,
        List<Path> classRoots,
        List<String> dependencies
) {
    public ModuleSpec {
        sourceRoots = sourceRoots == null ? List.of() : List.copyOf(sourceRoots);
        classRoots = classRoots == null ? List.of() : List.copyOf(classRoots);
        dependencies = dependencies == null ? List.of() : List.copyOf(dependencies);
    }
}
