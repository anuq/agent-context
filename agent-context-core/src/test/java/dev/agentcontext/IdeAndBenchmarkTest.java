package dev.agentcontext;

import dev.agentcontext.bench.Benchmarker;
import dev.agentcontext.ide.IdePointers;
import dev.agentcontext.render.TextFiles;
import dev.agentcontext.token.TokenCounter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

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
        TextFiles.write(repo.root.resolve("CLAUDE.md"), """
                Keep this custom Claude note.

                """);
        TextFiles.write(repo.root.resolve(".cursor/rules/agent-context.mdc"), """
                ---
                description: Use .context/ code graph before searching or reading source files
                alwaysApply: true
                ---

                Keep this custom Cursor note.

                """);
        repo.build(temp.resolve("out"), 400, true);
        assertManaged(repo.root.resolve("AGENTS.md"), "Keep this custom instruction.");
        assertManaged(repo.root.resolve(".github/copilot-instructions.md"), "Team custom copilot note.");
        assertManaged(repo.root.resolve("CLAUDE.md"), "Keep this custom Claude note.");
        Path cursorRule = repo.root.resolve(".cursor/rules/agent-context.mdc");
        assertManaged(cursorRule, "Keep this custom Cursor note.");
        String cursor = TextFiles.read(cursorRule);
        assertTrue(cursor.startsWith("---\n"));
        assertTrue(cursor.contains("alwaysApply: true"));
        assertTrue(cursor.contains("description: Use .context/ code graph before searching or reading source files"));
        assertTrue(cursor.indexOf("alwaysApply: true") < cursor.indexOf(IdePointers.START));

        List<Path> pointers = List.of(
                repo.root.resolve("AGENTS.md"),
                repo.root.resolve(".github/copilot-instructions.md"),
                repo.root.resolve("CLAUDE.md"),
                cursorRule
        );
        List<String> first = pointers.stream().map(IdeAndBenchmarkTest::read).toList();
        repo.build(temp.resolve("out"), 400, true);
        for (int i = 0; i < pointers.size(); i++) {
            assertEquals(first.get(i), TextFiles.read(pointers.get(i)));
        }
    }

    @Test
    void updateRepositoryCreatesMissingPointerFilesAndParentDirectories() throws Exception {
        Path root = temp.resolve("fresh-repo");
        Files.createDirectories(root);
        IdePointers.updateRepository(root);
        assertManaged(root.resolve("AGENTS.md"), null);
        assertManaged(root.resolve(".github/copilot-instructions.md"), null);
        assertManaged(root.resolve("CLAUDE.md"), null);
        String cursor = TextFiles.read(root.resolve(".cursor/rules/agent-context.mdc"));
        assertTrue(cursor.startsWith(IdePointers.CURSOR_FRONTMATTER));
        assertTrue(cursor.contains("alwaysApply: true"));
        assertManaged(root.resolve(".cursor/rules/agent-context.mdc"), null);
        IdePointers.updateRepository(root);
        assertEquals(cursor, TextFiles.read(root.resolve(".cursor/rules/agent-context.mdc")));
    }

    private static void assertManaged(Path path, String custom) throws Exception {
        String text = TextFiles.read(path);
        assertTrue(text.contains(IdePointers.START), path.toString());
        assertTrue(text.contains(IdePointers.END), path.toString());
        assertTrue(text.contains("REQUIRED FIRST STEP"), path.toString());
        assertTrue(text.contains(".context/repo-map.md"), path.toString());
        assertTrue(text.contains(".context/modules/<module>.md"), path.toString());
        assertTrue(text.contains(".context/graph.json"), path.toString());
        assertTrue(text.contains("mvn process-test-classes"), path.toString());
        assertFalse(text.contains("Prefer that graph over pasting"), path.toString());
        if (custom != null) {
            assertTrue(text.contains(custom), path.toString());
            assertTrue(text.indexOf(custom) < text.indexOf(IdePointers.START), path.toString());
        }
    }

    private static String read(Path path) {
        try {
            return TextFiles.read(path);
        } catch (Exception exception) {
            throw new IllegalStateException(path.toString(), exception);
        }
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
