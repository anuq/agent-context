package dev.agentcontext;

import dev.agentcontext.build.BuildRequest;
import dev.agentcontext.build.BuildResult;
import dev.agentcontext.build.AgentContextPipeline;
import dev.agentcontext.build.ModuleSpec;
import dev.agentcontext.model.NodeKind;
import dev.agentcontext.model.SymbolNode;
import dev.agentcontext.model.Visibility;
import dev.agentcontext.model.ContextGraph;
import dev.agentcontext.model.ModuleInfo;
import dev.agentcontext.model.SymbolEdge;
import dev.agentcontext.model.EdgeKind;
import dev.agentcontext.rank.PageRanker;
import dev.agentcontext.rank.RankQuery;
import dev.agentcontext.render.GraphJsonWriter;
import dev.agentcontext.render.TextFiles;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CacheDeterminismTest {
    @TempDir
    Path temp;

    @Test
    void secondBuildSkipsUnchangedFilesAndInvalidatesEdits() throws Exception {
        RepoFixture repo = RepoFixture.create(temp.resolve("repo"), "demo");
        repo.write("demo/Alpha.java", """
                package demo;
                public class Alpha {
                    public int left() { return 1; }
                }
                """);
        repo.write("demo/Beta.java", """
                package demo;
                public class Beta {
                    public int right() { return 2; }
                }
                """);
        Path output = temp.resolve("out");
        BuildResult first = repo.build(output, 800, false);
        assertEquals(0, first.cacheStats().hits());
        assertTrue(first.cacheStats().misses() >= 2);
        BuildResult second = repo.build(output, 800, false);
        assertEquals(0, second.cacheStats().misses());
        assertEquals(first.cacheStats().misses(), second.cacheStats().hits());
        repo.write("demo/Beta.java", """
                package demo;
                public class Beta {
                    public int right() { return 3; }
                    public int extra() { return 4; }
                }
                """);
        BuildResult third = repo.build(output, 800, false);
        assertEquals(1, third.cacheStats().misses());
        assertTrue(third.cacheStats().missedPaths().get(0).endsWith("Beta.java"));
        assertTrue(third.graph().nodes().stream().anyMatch(node -> "extra".equals(node.name())));
    }

    @Test
    void repeatedRendersAreByteIdenticalAndWithinBudget() throws Exception {
        RepoFixture repo = RepoFixture.create(temp.resolve("repo"), "demo");
        repo.write("demo/Widget.java", """
                package demo;
                public class Widget {
                    public String name() { return "widget"; }
                }
                """);
        BuildResult left = repo.build(temp.resolve("left"), 256, false);
        BuildResult right = repo.build(temp.resolve("right"), 256, false);
        assertEquals(Files.readString(temp.resolve("left/graph.json")), Files.readString(temp.resolve("right/graph.json")));
        assertEquals(Files.readString(temp.resolve("left/repo-map.md")), Files.readString(temp.resolve("right/repo-map.md")));
        assertEquals(left.repoMap(), right.repoMap());
        assertTrue(left.repoMapTokens() <= 256);
        String json = GraphJsonWriter.toJson(left.graph());
        assertTrue(json.contains("\"schemaVersion\" : \"1.0.0\"") || json.contains("\"schemaVersion\":"));
        assertTrue(json.contains("symbol-resolution"));
        assertTrue(left.moduleSummaries().containsKey("demo"));
    }

    @Test
    void mergedModulesKeepEarlierSymbols() throws Exception {
        Path root = temp.resolve("repo");
        RepoFixture left = RepoFixture.create(root.resolve("left"), "left");
        left.write("left/Left.java", """
                package left;
                public class Left {
                    public int value() { return 1; }
                }
                """);
        RepoFixture right = RepoFixture.create(root.resolve("right"), "right");
        right.write("right/Right.java", """
                package right;
                public class Right {
                    public int value() { return 2; }
                }
                """);
        Path output = temp.resolve("out");
        new AgentContextPipeline().run(BuildRequest.builder(root)
                .outputDir(output)
                .modules(List.of(left.module()))
                .mergeWithCache(true)
                .updateIdePointers(false)
                .build());
        BuildResult merged = new AgentContextPipeline().run(BuildRequest.builder(root)
                .outputDir(output)
                .modules(List.of(right.module()))
                .mergeWithCache(true)
                .updateIdePointers(false)
                .build());
        assertTrue(merged.graph().findById("left.Left").isPresent());
        assertTrue(merged.graph().findById("right.Right").isPresent());
    }

    @Test
    void seedRaisesRank() {
        SymbolNode alpha = type("alpha.Alpha");
        SymbolNode beta = type("beta.Beta");
        ContextGraph graph = new ContextGraph(
                "1.0.0",
                "0.1.0",
                "o200k_base",
                List.of(new ModuleInfo("demo", ".", List.of())),
                List.of(alpha, beta),
                List.of(new SymbolEdge(alpha.id(), beta.id(), EdgeKind.CALLS, 1))
        );
        var global = new PageRanker().score(graph, RankQuery.global());
        assertTrue(global.get(beta.id()) > global.get(alpha.id()));
        var seeded = new PageRanker().score(graph, new RankQuery(List.of(alpha.id())));
        assertTrue(seeded.get(alpha.id()) > global.get(alpha.id()));
    }

    @Test
    void sha256MatchesKnownVector() {
        assertEquals(
                "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
                dev.agentcontext.cache.ContentHash.sha256("abc".getBytes(StandardCharsets.UTF_8))
        );
    }

    private static SymbolNode type(String id) {
        return new SymbolNode(
                id,
                NodeKind.CLASS,
                id.substring(id.lastIndexOf('.') + 1),
                id,
                "demo",
                id.substring(0, id.lastIndexOf('.')),
                "src/A.java",
                1,
                "public class " + id,
                Visibility.PUBLIC,
                dev.agentcontext.model.Origin.SOURCE,
                null,
                List.of(),
                List.of(),
                false,
                false,
                false,
                false
        );
    }
}
