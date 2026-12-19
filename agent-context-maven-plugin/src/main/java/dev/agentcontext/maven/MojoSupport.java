package dev.agentcontext.maven;

import dev.agentcontext.build.BuildRequest;
import dev.agentcontext.build.ModuleSpec;
import org.apache.maven.model.Dependency;
import org.apache.maven.plugin.logging.Log;
import org.apache.maven.project.MavenProject;

import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Shared request construction and logging for the generate and check goals.
 * Both goals index the current module and merge into the reactor cache.
 */
final class MojoSupport {
    private MojoSupport() {
    }

    static BuildRequest request(
            MavenProject project,
            File repositoryRoot,
            File outputDir,
            int repoMapTokenBudget,
            boolean updateIdePointers,
            String tokenizer,
            boolean includeTests
    ) {
        List<Path> sources = new ArrayList<>();
        for (String sourceRoot : project.getCompileSourceRoots()) {
            sources.add(Path.of(sourceRoot));
        }
        List<Path> classes = new ArrayList<>();
        classes.add(Path.of(project.getBuild().getOutputDirectory()));
        if (includeTests) {
            for (String sourceRoot : project.getTestCompileSourceRoots()) {
                sources.add(Path.of(sourceRoot));
            }
            if (project.getBuild().getTestOutputDirectory() != null) {
                classes.add(Path.of(project.getBuild().getTestOutputDirectory()));
            }
        }
        List<String> dependencies = new ArrayList<>();
        for (Dependency dependency : project.getDependencies()) {
            if ("test".equals(dependency.getScope())) {
                // Test-scoped dependencies are not part of the module's published dependency list.
                continue;
            }
            dependencies.add(dependency.getGroupId() + ":" + dependency.getArtifactId());
        }
        dependencies.sort(String::compareTo);
        ModuleSpec module = new ModuleSpec(
                project.getArtifactId(),
                project.getBasedir() == null ? repositoryRoot.toPath() : project.getBasedir().toPath(),
                sources,
                classes,
                dependencies
        );
        return BuildRequest.builder(repositoryRoot.toPath())
                .outputDir(outputDir.toPath())
                .modules(List.of(module))
                // This invocation indexes one module. Merging keeps cache entries from modules that already ran.
                .mergeWithCache(true)
                .tokenBudget(repoMapTokenBudget)
                .updateIdePointers(updateIdePointers)
                .encoding(tokenizer)
                .includeTests(includeTests)
                .build();
    }

    static void info(Log log, String message) {
        if (log != null) {
            log.info(message);
        }
    }

    static void warn(Log log, String message) {
        if (log != null) {
            log.warn(message);
        }
    }
}
