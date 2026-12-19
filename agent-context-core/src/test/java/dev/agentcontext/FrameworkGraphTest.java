package dev.agentcontext;

import dev.agentcontext.model.EdgeKind;
import dev.agentcontext.model.NodeKind;
import dev.agentcontext.model.SymbolNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertTrue;

class FrameworkGraphTest {
    @TempDir
    Path temp;

    @Test
    void extractsRestFeignKafkaJpaAndWiring() throws Exception {
        RepoFixture repo = RepoFixture.create(temp.resolve("repo"), "shop");
        repo.write("shop/OrderEntity.java", """
                package shop;
                import jakarta.persistence.Entity;
                import jakarta.persistence.Table;
                @Entity
                @Table(name = "orders")
                public class OrderEntity {
                    public String id;
                }
                """);
        repo.write("shop/OrderJpaRepository.java", """
                package shop;
                import org.springframework.data.jpa.repository.JpaRepository;
                public interface OrderJpaRepository extends JpaRepository<OrderEntity, String> {
                    OrderEntity findByIdempotencyKey(String key);
                }
                """);
        repo.write("shop/PaymentClient.java", """
                package shop;
                import org.springframework.cloud.openfeign.FeignClient;
                import org.springframework.web.bind.annotation.PostMapping;
                @FeignClient(name = "payment", url = "${payment.url}", path = "/payments")
                public interface PaymentClient {
                    @PostMapping("/authorizations")
                    String authorize(String body);
                }
                """);
        repo.write("shop/OrderController.java", """
                package shop;
                import org.springframework.web.bind.annotation.GetMapping;
                import org.springframework.web.bind.annotation.RequestMapping;
                import org.springframework.web.bind.annotation.RestController;
                @RestController
                @RequestMapping("/orders")
                public class OrderController {
                    @GetMapping("/{id}")
                    public String get(String id) { return id; }
                }
                """);
        repo.write("shop/OrderEvents.java", """
                package shop;
                import org.springframework.kafka.annotation.KafkaListener;
                import org.springframework.kafka.core.KafkaTemplate;
                import org.springframework.stereotype.Service;
                @Service
                public class OrderEvents {
                    private final KafkaTemplate<String, String> kafka;
                    public OrderEvents(KafkaTemplate<String, String> kafka) { this.kafka = kafka; }
                    public void publishPaid(String orderId) {
                        if (kafka != null) {
                            kafka.send("orders.paid", orderId);
                        }
                    }
                    @KafkaListener(topics = "orders.paid")
                    public void onPaid(String orderId) {}
                }
                """);
        repo.write("shop/OrderCommandListener.java", """
                package shop;
                import org.springframework.kafka.annotation.KafkaHandler;
                import org.springframework.kafka.annotation.KafkaListener;
                import org.springframework.stereotype.Component;
                @Component
                @KafkaListener(topics = {"orders.commands", "orders.failed"})
                public class OrderCommandListener {
                    @KafkaHandler
                    public void onCommand(String payload) {}
                }
                """);
        repo.write("shop/InventoryHttpClient.java", """
                package shop;
                import org.springframework.stereotype.Component;
                import org.springframework.web.client.RestTemplate;
                @Component
                public class InventoryHttpClient {
                    private final RestTemplate rest;
                    public InventoryHttpClient(RestTemplate rest) { this.rest = rest; }
                    public String stock(String sku) {
                        return rest.getForObject("http://inventory/stock/" + sku, String.class);
                    }
                }
                """);
        repo.write("shop/TaxQuoteClient.java", """
                package shop;
                import org.springframework.stereotype.Component;
                import org.springframework.web.reactive.function.client.WebClient;
                @Component
                public class TaxQuoteClient {
                    private final WebClient web;
                    public TaxQuoteClient(WebClient web) { this.web = web; }
                    public String rate(String region) {
                        return web.get().uri("http://tax/rates/" + region).retrieve().bodyToMono(String.class).block();
                    }
                }
                """);
        var graph = repo.build(temp.resolve("out"), 2048, false).graph();
        assertTrue(signature(graph, NodeKind.ENDPOINT, "GET /orders/{id}"));
        assertTrue(signature(graph, NodeKind.ENDPOINT, "POST /payments/authorizations"));
        assertTrue(signature(graph, NodeKind.CLIENT, "FeignClient payment"));
        assertTrue(signature(graph, NodeKind.TOPIC, "topic orders.paid"));
        assertTrue(signature(graph, NodeKind.TOPIC, "topic orders.commands"));
        assertTrue(signature(graph, NodeKind.TOPIC, "topic orders.failed"));
        assertTrue(signature(graph, NodeKind.TABLE, "table orders"));
        assertTrue(edgeTo(graph, EdgeKind.EXPOSES, "GET /orders/{id}"));
        assertTrue(edgeTo(graph, EdgeKind.INVOKES, "POST /payments/authorizations"));
        assertTrue(edgeTo(graph, EdgeKind.INVOKES, "GET http://inventory/stock/{sku}"));
        assertTrue(edgeTo(graph, EdgeKind.INVOKES, "GET http://tax/rates/{region}"));
        assertTrue(edgeTo(graph, EdgeKind.CONSUMES, "topic orders.paid"));
        assertTrue(edgeTo(graph, EdgeKind.CONSUMES, "topic orders.commands"));
        assertTrue(edgeTo(graph, EdgeKind.PRODUCES, "topic orders.paid"));
        assertTrue(graph.edgesOf(EdgeKind.PERSISTS).stream().anyMatch(edge -> edge.from().endsWith("OrderEntity")
                && edge.to().equals("table:shop:orders")));
        assertTrue(graph.edgesOf(EdgeKind.PERSISTS).stream().anyMatch(edge -> edge.from().endsWith("OrderJpaRepository")
                && edge.to().endsWith("OrderEntity")));
        assertTrue(graph.edgesOf(EdgeKind.WIRES).stream().anyMatch(edge -> edge.from().endsWith("OrderEvents")
                && edge.to().contains("KafkaTemplate")));
        String summary = repo.build(temp.resolve("out"), 2048, false).moduleSummaries().get("shop");
        assertTrue(summary.contains("## Framework"));
        assertTrue(summary.contains("GET /orders/{id}"));
        assertTrue(summary.contains("orders.paid"));
    }

    private static boolean signature(dev.agentcontext.model.ContextGraph graph, NodeKind kind, String text) {
        return graph.nodesOf(kind).stream().anyMatch(node -> node.signature().contains(text));
    }

    private static boolean edgeTo(dev.agentcontext.model.ContextGraph graph, EdgeKind kind, String signature) {
        return graph.edgesOf(kind).stream().anyMatch(edge -> {
            SymbolNode target = graph.findById(edge.to()).orElse(null);
            return target != null && target.signature().contains(signature);
        });
    }
}
