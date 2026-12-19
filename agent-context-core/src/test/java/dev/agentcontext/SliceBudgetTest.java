package dev.agentcontext;

import dev.agentcontext.slice.Slice;
import dev.agentcontext.slice.SliceTask;
import dev.agentcontext.slice.Slicer;
import dev.agentcontext.token.TokenCounter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertTrue;

class SliceBudgetTest {
    @TempDir
    Path temp;

    @Test
    void personalizedSlicesStayInsideTheBudget() throws Exception {
        RepoFixture repo = RepoFixture.create(temp.resolve("repo"), "orders");
        StringBuilder body = new StringBuilder();
        body.append("package orders;\n");
        body.append("public class OrderServiceImpl implements OrderService {\n");
        body.append("    public String create(String request) {\n");
        body.append("        String value = request;\n");
        for (int i = 0; i < 80; i++) {
            body.append("        value = value + \"-step-").append(i).append("\";\n");
        }
        body.append("        return value;\n    }\n}\n");
        repo.write("orders/OrderService.java", """
                package orders;
                public interface OrderService {
                    String create(String request);
                }
                """);
        repo.write("orders/OrderServiceImpl.java", body.toString());
        repo.write("orders/OrderController.java", """
                package orders;
                import org.springframework.web.bind.annotation.GetMapping;
                import org.springframework.web.bind.annotation.RequestMapping;
                import org.springframework.web.bind.annotation.RestController;
                @RestController
                @RequestMapping("/orders")
                public class OrderController {
                    private final OrderService orders;
                    public OrderController(OrderService orders) { this.orders = orders; }
                    @GetMapping("/{id}")
                    public String get(String id) { return orders.create(id); }
                }
                """);
        var built = repo.build(temp.resolve("out"), 2048, false);
        TokenCounter counter = TokenCounter.of("o200k_base");
        Slice tests = Slicer.slice(repo.root, built.graph(), built.moduleSummaries(), "OrderServiceImpl", SliceTask.TESTS, 180, counter);
        assertTrue(tests.tokensServed() <= 180, tests.markdown());
        assertTrue(counter.count(tests.markdown()) <= 180);
        Slice trace = Slicer.slice(repo.root, built.graph(), built.moduleSummaries(), "OrderController", SliceTask.TRACE, 512, counter);
        assertTrue(trace.tokensServed() <= 512, trace.markdown());
        assertTrue(trace.markdown().contains("GET /orders/{id}"));
        Slice roomy = Slicer.slice(repo.root, built.graph(), built.moduleSummaries(), "OrderServiceImpl", SliceTask.TESTS, 4000, counter);
        assertTrue(roomy.tokensServed() <= 4000);
        assertTrue(roomy.markdown().contains("class OrderServiceImpl"));
        assertTrue(roomy.naiveTokens() > roomy.tokensServed());
        Slice change = Slicer.slice(repo.root, built.graph(), built.moduleSummaries(), "OrderServiceImpl", SliceTask.CHANGE, 4000, counter);
        assertTrue(change.tokensServed() <= 4000);
        assertTrue(change.markdown().contains("OrderServiceImpl"));
        Slice docs = Slicer.slice(repo.root, built.graph(), built.moduleSummaries(), "orders", SliceTask.DOCS, 4000, counter);
        assertTrue(docs.tokensServed() <= 4000);
        assertTrue(docs.markdown().contains("Framework") || docs.markdown().contains("Public API"));
    }
}
