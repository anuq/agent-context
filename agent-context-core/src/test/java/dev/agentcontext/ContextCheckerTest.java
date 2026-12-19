package dev.agentcontext;

import dev.agentcontext.build.BuildRequest;
import dev.agentcontext.build.AgentContextPipeline;
import dev.agentcontext.build.ContextChecker;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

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
                .modules(java.util.List.of(repo.module()))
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
}
