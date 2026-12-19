package dev.agentcontext;

import dev.agentcontext.bench.Benchmarker;
import dev.agentcontext.ide.IdePointers;
import dev.agentcontext.render.TextFiles;
import dev.agentcontext.token.TokenCounter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IdeAndBenchmarkTest {
    @TempDir
    Path temp;

    @Test
    void managedBlocksPreserveSurroundingInstructions() {
        String original = """
                # Team guide

                Do not touch this.

                <!-- agent-context:start -->
                old block that should be replaced
                <!-- agent-context:end -->

                ## Footer

                Keep me.
                """;
        String updated = IdePointers.upsert(original, "fresh graph instructions");
        assertTrue(updated.contains("Do not touch this."));
        assertTrue(updated.contains("Keep me."));
        assertTrue(updated.contains("fresh graph instructions"));
        assertFalse(updated.contains("old block that should be replaced"));
        assertTrue(updated.indexOf("Do not touch this.") < updated.indexOf(IdePointers.START));
        assertTrue(updated.indexOf(IdePointers.END) < updated.indexOf("Keep me."));
        String appended = IdePointers.upsert("# Custom only\n", "body");
        assertTrue(appended.startsWith("# Custom only\n"));
        assertTrue(appended.contains(IdePointers.START));
    }

    @Test
    void pipelineUpdatesIdeFilesWithoutClobberingCustomText() throws Exception {
        RepoFixture repo = RepoFixture.create(temp.resolve("repo"), "demo");
        repo.write("demo/Item.java", """
                package demo;
                public class Item {
                    public String sku() { return "sku"; }
                }
                """);
        TextFiles.write(repo.root.resolve("AGENTS.md"), """
                # Agents

                Keep this custom instruction.

                """);
        TextFiles.write(repo.root.resolve(".github/copilot-instructions.md"), """
                Team custom copilot note.

                """);
        repo.build(temp.resolve("out"), 400, true);
        String agents = TextFiles.read(repo.root.resolve("AGENTS.md"));
        String copilot = TextFiles.read(repo.root.resolve(".github/copilot-instructions.md"));
        assertTrue(agents.contains("Keep this custom instruction."));
        assertTrue(agents.contains(IdePointers.START));
        assertTrue(agents.contains("## Agent Context"));
        assertFalse(agents.contains("## Code graph"));
        assertTrue(agents.contains(".context/repo-map.md"));
        assertTrue(copilot.contains("Team custom copilot note."));
        assertTrue(copilot.contains(IdePointers.END));
        assertTrue(copilot.contains("## Agent Context"));
        assertFalse(copilot.contains("## Code graph"));
        String agentsAgain = agents;
        repo.build(temp.resolve("out"), 400, true);
        assertEquals(agentsAgain, TextFiles.read(repo.root.resolve("AGENTS.md")));
    }

    @Test
    void benchmarkReportsContextTokensServed() throws Exception {
        RepoFixture repo = RepoFixture.create(temp.resolve("repo"), "orders");
        repo.write("orders/OrderService.java", """
                package orders;
                public interface OrderService {
                    String create(String request);
                }
                """);
        StringBuilder body = new StringBuilder();
        body.append("package orders;\npublic class OrderServiceImpl implements OrderService {\n");
        body.append("    public String create(String request) {\n");
        body.append("        String value = request;\n");
        for (int i = 0; i < 40; i++) {
            body.append("        value = value + \"-step-").append(i).append("\";\n");
        }
        body.append("        return value;\n    }\n}\n");
        repo.write("orders/OrderServiceImpl.java", body.toString());
        repo.write("orders/OrderController.java", """
                package orders;
                import org.springframework.web.bind.annotation.RestController;
                @RestController
                public class OrderController {
                    private final OrderService orders;
                    public OrderController(OrderService orders) { this.orders = orders; }
                    public String create(String request) { return orders.create(request); }
                }
                """);
        var built = repo.build(temp.resolve("out"), 180, false);
        var report = Benchmarker.run(repo.root, built.graph(), built.moduleSummaries(), TokenCounter.of("o200k_base"), 180);
        assertEquals("o200k_base", report.encoding());
        assertTrue(report.markdown().contains("context tokens served"));
        assertTrue(report.markdown().contains("not billed IDE session tokens"));
        assertFalse(report.tasks().isEmpty());
        assertTrue(
                report.tasks().stream().allMatch(task -> task.naiveTokens() > task.graphTokens()),
                report.markdown()
        );
        TokenCounter other = TokenCounter.of("cl100k_base");
        assertTrue(other.count("hello world from agent-context") > 0);
        assertEquals("cl100k_base", other.name());
    }
}
