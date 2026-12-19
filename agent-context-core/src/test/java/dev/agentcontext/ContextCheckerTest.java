package dev.agentcontext;

import dev.agentcontext.build.AgentContextPipeline;
import dev.agentcontext.build.BuildRequest;
import dev.agentcontext.build.ContextChecker;
import dev.agentcontext.build.ModuleSpec;
import dev.agentcontext.ide.IdePointers;
import dev.agentcontext.render.TextFiles;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ContextCheckerTest {
    @TempDir
    Path temp;

    @Test
    void freshContextPassesAndAChangedGraphFails() throws Exception {
        RepoFixture repo = RepoFixture.create(temp.resolve("repo"), "demo");
        repo.write("demo/Greeter.java", """
                package demo;
                public class Greeter {
                    public String hello() { return "hi"; }
                }
                """);
        Path output = temp.resolve("out");
        BuildRequest request = BuildRequest.builder(repo.root)
                .outputDir(output)
                .modules(List.of(repo.module()))
                .tokenBudget(256)
                .updateIdePointers(false)
                .includeTests(false)
                .build();
        new AgentContextPipeline().run(request);
        ContextChecker.CheckReport fresh = ContextChecker.check(request);
        assertTrue(fresh.fresh(), fresh.message());
        assertTrue(fresh.message().contains("fresh"));
        Files.writeString(output.resolve("graph.json"), Files.readString(output.resolve("graph.json")) + "\n");
        ContextChecker.CheckReport stale = ContextChecker.check(request);
        assertFalse(stale.fresh());
        assertTrue(stale.message().contains("graph.json is stale"), stale.message());
        Files.delete(output.resolve("repo-map.md"));
        ContextChecker.CheckReport missing = ContextChecker.check(request);
        assertTrue(missing.message().contains("repo-map.md is missing"), missing.message());
    }

    @Test
    void checkDoesNotModifyAgentInstructionFiles() throws Exception {
        RepoFixture repo = RepoFixture.create(temp.resolve("check-pointers"), "demo");
        repo.write("demo/Greeter.java", """
                package demo;
                public class Greeter {
                    public String hello() { return "hi"; }
                }
                """);
        Path output = temp.resolve("check-out");
        IdePointers.updateRepository(repo.root);
        TextFiles.write(repo.root.resolve("AGENTS.md"), TextFiles.read(repo.root.resolve("AGENTS.md")) + "\nKeep agents.\n");
        TextFiles.write(repo.root.resolve("CLAUDE.md"), TextFiles.read(repo.root.resolve("CLAUDE.md")) + "\nKeep claude.\n");
        List<Path> pointers = List.of(
                repo.root.resolve("AGENTS.md"),
                repo.root.resolve(".github/copilot-instructions.md"),
                repo.root.resolve("CLAUDE.md"),
                repo.root.resolve(".cursor/rules/agent-context.mdc")
        );
        List<String> before = pointers.stream().map(path -> {
            try {
                return Files.readString(path);
            } catch (Exception exception) {
                throw new IllegalStateException(path.toString(), exception);
            }
        }).toList();

        BuildRequest request = BuildRequest.builder(repo.root)
                .outputDir(output)
                .modules(List.of(repo.module()))
                .tokenBudget(256)
                .updateIdePointers(true)
                .includeTests(false)
                .build();
        new AgentContextPipeline().run(BuildRequest.builder(repo.root)
                .outputDir(output)
                .modules(List.of(repo.module()))
                .tokenBudget(256)
                .updateIdePointers(false)
                .includeTests(false)
                .build());
        ContextChecker.CheckReport report = ContextChecker.check(request);
        assertTrue(report.fresh(), report.message());
        for (int i = 0; i < pointers.size(); i++) {
            assertEquals(before.get(i), Files.readString(pointers.get(i)), pointers.get(i).toString());
        }
    }

    @Test
    void mergedMultiModuleCheckIsFreshUntilSourcesOrOutputsChange() throws Exception {
        Path root = temp.resolve("reactor");
        RepoFixture left = module(root, "left", "left.Left", "1");
        RepoFixture right = module(root, "right", "right.Right", "2");
        left.compile();
        right.compile();
        Path output = temp.resolve("merged");
        generate(root, output, left.module());
        generate(root, output, right.module());

        BuildRequest leftCheck = checkRequest(root, output, left.module());
        BuildRequest rightCheck = checkRequest(root, output, right.module());
        ContextChecker.CheckReport leftFresh = ContextChecker.check(leftCheck);
        ContextChecker.CheckReport rightFresh = ContextChecker.check(rightCheck);
        assertTrue(leftFresh.fresh(), leftFresh.message());
        assertTrue(rightFresh.fresh(), rightFresh.message());
        assertTrue(Files.readString(output.resolve("graph.json")).contains("left.Left"));
        assertTrue(Files.readString(output.resolve("graph.json")).contains("right.Right"));

        left.write("left/Left.java", """
                package left;
                public class Left {
                    public int value() { return 9; }
                    public int extra() { return 3; }
                }
                """);
        left.compile();
        ContextChecker.CheckReport editedSource = ContextChecker.check(leftCheck);
        assertFalse(editedSource.fresh(), editedSource.message());
        assertTrue(editedSource.message().contains("stale"), editedSource.message());

        generate(root, output, left.module());
        generate(root, output, right.module());
        assertTrue(ContextChecker.check(leftCheck).fresh());

        Files.writeString(left.classRoot.resolve("left/Left.class"), "not-a-class");
        ContextChecker.CheckReport editedClass = ContextChecker.check(leftCheck);
        assertFalse(editedClass.fresh(), editedClass.message());
        assertTrue(editedClass.message().contains("stale"), editedClass.message());

        left.compile();
        generate(root, output, left.module());
        generate(root, output, right.module());
        Files.delete(left.classRoot.resolve("left/Left.class"));
        ContextChecker.CheckReport deletedClass = ContextChecker.check(leftCheck);
        assertFalse(deletedClass.fresh(), deletedClass.message());

        left.compile();
        generate(root, output, left.module());
        generate(root, output, right.module());

        Files.writeString(output.resolve("graph.json"), Files.readString(output.resolve("graph.json")) + "\n");
        ContextChecker.CheckReport editedGraph = ContextChecker.check(rightCheck);
        assertFalse(editedGraph.fresh());
        assertTrue(editedGraph.message().contains("graph.json is stale"), editedGraph.message());

        generate(root, output, left.module());
        generate(root, output, right.module());
        Files.writeString(output.resolve("repo-map.md"), Files.readString(output.resolve("repo-map.md")) + "\n");
        ContextChecker.CheckReport editedMap = ContextChecker.check(rightCheck);
        assertFalse(editedMap.fresh());
        assertTrue(editedMap.message().contains("repo-map.md is stale"), editedMap.message());

        generate(root, output, left.module());
        generate(root, output, right.module());
        Path summary = output.resolve("modules/left.md");
        Files.writeString(summary, Files.readString(summary) + "\n");
        ContextChecker.CheckReport editedModule = ContextChecker.check(leftCheck);
        assertFalse(editedModule.fresh());
        assertTrue(editedModule.message().contains("modules/left.md is stale"), editedModule.message());
    }

    @Test
    void removedModuleMakesAFullCheckStale() throws Exception {
        Path root = temp.resolve("removed");
        write(root.resolve("pom.xml"), """
                <project>
                  <modelVersion>4.0.0</modelVersion>
                  <artifactId>removed-parent</artifactId>
                  <packaging>pom</packaging>
                  <modules>
                    <module>left</module>
                    <module>right</module>
                  </modules>
                </project>
                """);
        RepoFixture left = module(root, "left", "left.Left", "1");
        RepoFixture right = module(root, "right", "right.Right", "2");
        writeModulePom(root.resolve("left"), "left");
        writeModulePom(root.resolve("right"), "right");
        Path output = root.resolve(".context");
        BuildRequest build = BuildRequest.builder(root)
                .outputDir(output)
                .modules(List.of(left.module(), right.module()))
                .tokenBudget(256)
                .updateIdePointers(false)
                .includeTests(false)
                .build();
        new AgentContextPipeline().run(build);
        assertTrue(Files.isRegularFile(output.resolve("modules/right.md")));

        write(root.resolve("pom.xml"), """
                <project>
                  <modelVersion>4.0.0</modelVersion>
                  <artifactId>removed-parent</artifactId>
                  <packaging>pom</packaging>
                  <modules>
                    <module>left</module>
                  </modules>
                </project>
                """);
        deleteTree(root.resolve("right"));

        ContextChecker.CheckReport report = ContextChecker.check(BuildRequest.builder(root)
                .outputDir(output)
                .tokenBudget(256)
                .updateIdePointers(false)
                .includeTests(false)
                .build());
        assertFalse(report.fresh(), report.message());
        assertTrue(
                report.message().contains("modules/right.md is unexpected")
                        || report.message().contains("graph.json is stale"),
                report.message()
        );
    }

    private static RepoFixture module(Path root, String name, String type, String value) throws Exception {
        RepoFixture fixture = RepoFixture.create(root.resolve(name), name);
        String pkg = type.substring(0, type.indexOf('.'));
        String simple = type.substring(type.indexOf('.') + 1);
        fixture.write(pkg + "/" + simple + ".java", """
                package %s;
                public class %s {
                    public int value() { return %s; }
                }
                """.formatted(pkg, simple, value));
        return fixture;
    }

    private static void generate(Path root, Path output, ModuleSpec module) throws Exception {
        new AgentContextPipeline().run(BuildRequest.builder(root)
                .outputDir(output)
                .modules(List.of(module))
                .mergeWithCache(true)
                .tokenBudget(256)
                .updateIdePointers(false)
                .includeTests(false)
                .build());
    }

    private static BuildRequest checkRequest(Path root, Path output, ModuleSpec module) {
        return BuildRequest.builder(root)
                .outputDir(output)
                .modules(List.of(module))
                .mergeWithCache(true)
                .tokenBudget(256)
                .updateIdePointers(false)
                .includeTests(false)
                .build();
    }

    private static void writeModulePom(Path directory, String artifactId) throws Exception {
        write(directory.resolve("pom.xml"), """
                <project>
                  <modelVersion>4.0.0</modelVersion>
                  <artifactId>%s</artifactId>
                </project>
                """.formatted(artifactId));
    }

    private static void write(Path file, String contents) throws Exception {
        Files.createDirectories(file.getParent());
        Files.writeString(file, contents);
    }

    private static void deleteTree(Path root) throws Exception {
        if (!Files.exists(root)) {
            return;
        }
        try (var stream = Files.walk(root)) {
            for (Path path : stream.sorted((left, right) -> right.compareTo(left)).toList()) {
                Files.deleteIfExists(path);
            }
        }
    }
}
