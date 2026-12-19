package dev.agentcontext.sample.order;

import dev.agentcontext.bench.Benchmarker;
import dev.agentcontext.build.BuildRequest;
import dev.agentcontext.build.BuildResult;
import dev.agentcontext.build.AgentContextPipeline;
import dev.agentcontext.model.EdgeKind;
import dev.agentcontext.model.NodeKind;
import dev.agentcontext.model.Origin;
import dev.agentcontext.model.SymbolNode;
import dev.agentcontext.token.TokenCounter;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OrderGraphEndToEndTest {
    @Test
    void pluginPipelineSeesBytecodeLinksAndSavesTokens() throws Exception {
        Path module = Path.of("").toAbsolutePath().normalize();
        Path output = module.resolve("target/agent-context-context");
        BuildResult first = new AgentContextPipeline().run(request(module, output));
        SymbolNode email = first.graph().nodes().stream()
                .filter(node -> node.qualifiedName().endsWith("CustomerSnapshot.getEmail"))
                .findFirst()
                .orElseThrow();
        assertEquals(Origin.BYTECODE, email.origin());
        assertTrue(first.graph().edges().stream().anyMatch(edge ->
                edge.kind() == EdgeKind.IMPLEMENTS
                        && edge.from().contains("OrderServiceImpl")
                        && edge.to().contains("OrderService")));
        assertTrue(first.graph().edges().stream().anyMatch(edge -> edge.kind() == EdgeKind.CALLS));
        assertTrue(first.graph().nodesOf(NodeKind.ENDPOINT).stream()
                .anyMatch(node -> node.signature().contains("GET /orders/{orderId}")));
        assertTrue(first.graph().nodesOf(NodeKind.ENDPOINT).stream()
                .anyMatch(node -> node.signature().contains("POST /payments/authorizations")));
        assertTrue(first.graph().edgesOf(EdgeKind.CONSUMES).stream()
                .anyMatch(edge -> edge.to().equals("topic:orders.paid")));
        assertTrue(first.graph().edgesOf(EdgeKind.PRODUCES).stream()
                .anyMatch(edge -> edge.to().equals("topic:orders.paid")));
        assertTrue(first.graph().edgesOf(EdgeKind.PERSISTS).stream()
                .anyMatch(edge -> edge.to().contains("OrderEntity") || edge.to().contains("table:")));
        assertTrue(first.moduleSummaries().get("agent-context-sample-service").contains("## Framework"));
        assertTrue(Files.exists(output.resolve("graph.json")));
        assertTrue(Files.exists(output.resolve("repo-map.md")));
        assertTrue(Files.exists(output.resolve("modules/agent-context-sample-service.md")));

        String graph = Files.readString(output.resolve("graph.json"));
        String map = Files.readString(output.resolve("repo-map.md"));
        BuildResult second = new AgentContextPipeline().run(request(module, output));
        assertEquals(0, second.cacheStats().misses(), second.warnings().toString());
        assertTrue(second.cacheStats().hits() > 0);
        assertEquals(graph, Files.readString(output.resolve("graph.json")));
        assertEquals(map, Files.readString(output.resolve("repo-map.md")));

        var report = Benchmarker.run(
                module,
                second.graph(),
                second.moduleSummaries(),
                TokenCounter.of("o200k_base"),
                2048
        );
        assertEquals("o200k_base", report.encoding());
        assertFalse(report.tasks().isEmpty());
        assertTrue(report.markdown().contains("context tokens served"));
        assertTrue(report.markdown().contains("not billed IDE session tokens"));
        assertTrue(
                report.tasks().stream().allMatch(task -> task.naiveTokens() > task.graphTokens()),
                report.markdown()
        );
    }

    private static BuildRequest request(Path module, Path output) {
        return BuildRequest.builder(module)
                .outputDir(output)
                .updateIdePointers(false)
                .includeTests(true)
                .tokenBudget(2048)
                .encoding("o200k_base")
                .build();
    }
}
