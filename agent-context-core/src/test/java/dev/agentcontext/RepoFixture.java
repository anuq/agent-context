package dev.agentcontext;

import dev.agentcontext.build.BuildRequest;
import dev.agentcontext.build.BuildResult;
import dev.agentcontext.build.AgentContextPipeline;
import dev.agentcontext.build.ModuleSpec;

import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

final class RepoFixture {
    final Path root;
    final Path sourceRoot;
    final Path classRoot;
    final String moduleName;

    private RepoFixture(Path root, String moduleName) {
        this.root = root;
        this.moduleName = moduleName;
        this.sourceRoot = root.resolve("src/main/java");
        this.classRoot = root.resolve("target/classes");
    }

    static RepoFixture create(Path root, String moduleName) {
        return new RepoFixture(root, moduleName);
    }

    void write(String relativePath, String source) throws IOException {
        Path file = sourceRoot.resolve(relativePath);
        Files.createDirectories(file.getParent());
        Files.writeString(file, source, StandardCharsets.UTF_8);
    }

    void compile() throws IOException {
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        if (compiler == null) {
            throw new IllegalStateException("No system Java compiler");
        }
        Files.createDirectories(classRoot);
        List<String> files = new ArrayList<>();
        try (var stream = Files.walk(sourceRoot)) {
            stream.filter(path -> path.toString().endsWith(".java")).sorted().forEach(path -> files.add(path.toString()));
        }
        if (files.isEmpty()) {
            return;
        }
        List<String> args = new ArrayList<>();
        args.add("-d");
        args.add(classRoot.toString());
        args.add("--release");
        args.add("17");
        args.add("-encoding");
        args.add("UTF-8");
        args.add("-parameters");
        args.add("-g");
        args.addAll(files);
        ByteArrayOutputStream errors = new ByteArrayOutputStream();
        int result = compiler.run(null, null, errors, args.toArray(String[]::new));
        if (result != 0) {
            throw new IllegalStateException(errors.toString(StandardCharsets.UTF_8));
        }
    }

    ModuleSpec module() {
        List<Path> classes = Files.isDirectory(classRoot) ? List.of(classRoot) : List.of();
        return new ModuleSpec(moduleName, root, List.of(sourceRoot), classes, List.of());
    }

    BuildResult build(Path output, int budget, boolean idePointers) throws IOException {
        return new AgentContextPipeline().run(BuildRequest.builder(root)
                .outputDir(output)
                .modules(List.of(module()))
                .tokenBudget(budget)
                .updateIdePointers(idePointers)
                .includeTests(false)
                .build());
    }
}
