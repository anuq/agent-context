package dev.agentcontext;

import dev.agentcontext.build.AgentContextPipeline;
import dev.agentcontext.build.BuildRequest;
import dev.agentcontext.build.BuildResult;
import dev.agentcontext.build.RepoDiscoverer;
import dev.agentcontext.model.EdgeKind;
import dev.agentcontext.model.NodeKind;
import dev.agentcontext.parse.ConfigParser;
import dev.agentcontext.parse.ParsedFile;
import dev.agentcontext.parse.SensitiveKeys;
import dev.agentcontext.parse.SqlParser;
import dev.agentcontext.slice.Slice;
import dev.agentcontext.slice.SliceTask;
import dev.agentcontext.slice.Slicer;
import dev.agentcontext.token.TokenCounter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ResourceIndexTest {
    @TempDir
    Path temp;

    @Test
    void sqlParserExtractsProceduresPackagesAndUtPlsql() throws Exception {
        Path file = temp.resolve("orders.pkb");
        Files.writeString(file, """
                CREATE OR REPLACE PACKAGE BODY orders_pkg AS
                  PROCEDURE place_order(p_id IN NUMBER, p_note IN VARCHAR2) IS
                  BEGIN
                    INSERT INTO orders (id) VALUES (p_id);
                    audit_pkg.write_note(p_note);
                  END;
                END;
                /
                --%suite(orders_pkg)
                --%suitepath(orders)
                --%test(places an order)
                """);
        List<String> warnings = new ArrayList<>();
        ParsedFile parsed = new SqlParser().parse(file, "orders.pkb", "database", warnings).orElseThrow();
        assertTrue(warnings.isEmpty(), warnings.toString());
        assertTrue(parsed.resources().stream().anyMatch(resource ->
                resource.kind() == NodeKind.SQL_PACKAGE && resource.qualifiedName().equals("orders_pkg")));
        assertTrue(parsed.resources().stream().anyMatch(resource ->
                resource.kind() == NodeKind.PROCEDURE
                        && resource.qualifiedName().equals("orders_pkg.place_order")
                        && resource.signature().contains("p_id IN NUMBER")));
        assertTrue(parsed.resources().stream().anyMatch(resource ->
                resource.kind() == NodeKind.SQL_TEST && resource.name().equals("places an order")
                        && resource.testsTarget().equals("orders_pkg")));
    }

    @Test
    void configParserFlattensKeysAndNeverKeepsValues() throws Exception {
        Path file = temp.resolve("application-prod.yml");
        Files.writeString(file, """
                spring:
                  datasource:
                    url: jdbc:oracle:thin:@db
                    password: super-secret-value
                payment:
                  url: http://payments
                  api-key: live-api-key-value
                """);
        List<String> warnings = new ArrayList<>();
        ParsedFile parsed = new ConfigParser().parse(file, "application-prod.yml", "config", warnings).orElseThrow();
        assertTrue(warnings.isEmpty(), warnings.toString());
        assertTrue(parsed.resources().stream().anyMatch(resource -> resource.qualifiedName().equals("spring.datasource.url")));
        assertTrue(parsed.resources().stream().anyMatch(resource ->
                resource.qualifiedName().equals("spring.datasource.password") && resource.signature().contains("redacted")));
        String rendered = parsed.resources().toString();
        assertFalse(rendered.contains("super-secret-value"));
        assertFalse(rendered.contains("live-api-key-value"));
        assertFalse(rendered.contains("jdbc:oracle"));
        assertTrue(SensitiveKeys.matches("spring.datasource.password"));
        assertTrue(SensitiveKeys.matches("payment.api-key"));
        assertFalse(SensitiveKeys.matches("payment.url"));
        assertEquals("prod", ConfigParser.profileOf("application-prod.yml"));
    }

    @Test
    void multiModuleRepoIndexesDatabaseAndConfigAndSkipsEmptyVersion() throws Exception {
        Path root = temp.resolve("enterprise");
        write(root.resolve("pom.xml"), """
                <project>
                  <modelVersion>4.0.0</modelVersion>
                  <groupId>demo</groupId>
                  <artifactId>parent</artifactId>
                  <version>1.0.0</version>
                  <packaging>pom</packaging>
                  <modules>
                    <module>service</module>
                    <module>database</module>
                    <module>config</module>
                    <module>version</module>
                  </modules>
                </project>
                """);
        write(root.resolve("service/pom.xml"), """
                <project>
                  <modelVersion>4.0.0</modelVersion>
                  <artifactId>service</artifactId>
                  <packaging>jar</packaging>
                </project>
                """);
        write(root.resolve("service/src/main/java/demo/OrderGateway.java"), """
                package demo;
                import org.springframework.beans.factory.annotation.Value;
                import org.springframework.jdbc.core.simple.SimpleJdbcCall;
                public class OrderGateway {
                    @Value("${payment.url}")
                    private String paymentUrl;
                    public void place(SimpleJdbcCall call) {
                        call.withProcedureName("place_order");
                    }
                }
                """);
        write(root.resolve("service/src/main/java/demo/PaymentProperties.java"), """
                package demo;
                import org.springframework.boot.context.properties.ConfigurationProperties;
                @ConfigurationProperties(prefix = "payment")
                public class PaymentProperties {
                    private String url;
                }
                """);
        write(root.resolve("database/pom.xml"), """
                <project>
                  <modelVersion>4.0.0</modelVersion>
                  <artifactId>database</artifactId>
                  <packaging>pom</packaging>
                </project>
                """);
        write(root.resolve("database/sql/orders.prc"), """
                CREATE OR REPLACE PROCEDURE place_order(p_id IN NUMBER) IS
                BEGIN
                  INSERT INTO orders (id) VALUES (p_id);
                END;
                /
                """);
        write(root.resolve("database/sql/orders_test.sql"), """
                --%suite(place_order)
                --%test(places an order)
                BEGIN
                  place_order(1);
                END;
                """);
        write(root.resolve("config/pom.xml"), """
                <project>
                  <modelVersion>4.0.0</modelVersion>
                  <artifactId>config</artifactId>
                  <packaging>pom</packaging>
                </project>
                """);
        write(root.resolve("config/application.yml"), """
                payment:
                  url: http://payments
                spring:
                  datasource:
                    password: super-secret-value
                """);
        write(root.resolve("config/application-prod.yml"), """
                payment:
                  url: http://payments-prod
                kafka:
                  topics:
                    orders: orders.paid
                """);
        write(root.resolve("version/pom.xml"), """
                <project>
                  <modelVersion>4.0.0</modelVersion>
                  <artifactId>version</artifactId>
                  <packaging>pom</packaging>
                </project>
                """);
        write(root.resolve("version/VERSION"), "1.0.0\n");

        List<String> modules = RepoDiscoverer.discover(root, true).stream().map(module -> module.name()).toList();
        assertEquals(List.of("config", "database", "service"), modules);

        Path output = temp.resolve("out");
        BuildResult result = new AgentContextPipeline().run(BuildRequest.builder(root)
                .outputDir(output)
                .tokenBudget(2048)
                .updateIdePointers(false)
                .includeTests(true)
                .build());
        assertTrue(result.graph().nodesOf(NodeKind.PROCEDURE).stream()
                .anyMatch(node -> node.qualifiedName().equals("place_order")));
        assertTrue(result.graph().nodesOf(NodeKind.SQL_TEST).stream()
                .anyMatch(node -> node.name().equals("places an order")));
        assertTrue(result.graph().edgesOf(EdgeKind.TESTS).stream()
                .anyMatch(edge -> edge.to().equals("procedure:database:place_order")));
        assertTrue(result.graph().edgesOf(EdgeKind.CALLS).stream()
                .anyMatch(edge -> edge.to().equals("procedure:database:place_order")
                        && edge.from().contains("OrderGateway")));
        assertTrue(result.graph().edgesOf(EdgeKind.CONFIGURES).stream()
                .anyMatch(edge -> edge.to().equals("config:config:payment.url")));
        assertTrue(result.graph().nodesOf(NodeKind.CONFIG).stream()
                .anyMatch(node -> node.qualifiedName().equals("spring.datasource.password")
                        && node.signature().contains("redacted")));
        assertTrue(result.graph().modules().stream().noneMatch(module -> module.name().equals("version")));
        assertTrue(result.moduleSummaries().get("database").contains("## SQL"));
        assertTrue(result.moduleSummaries().get("config").contains("## Config"));
        assertTrue(result.repoMap().contains("place_order") || result.repoMap().contains("payment.url"));

        String graph = Files.readString(output.resolve("graph.json"));
        String map = Files.readString(output.resolve("repo-map.md"));
        String database = Files.readString(output.resolve("modules/database.md"));
        String config = Files.readString(output.resolve("modules/config.md"));
        String service = Files.readString(output.resolve("modules/service.md"));
        for (String text : List.of(graph, map, database, config, service)) {
            assertFalse(text.contains("super-secret-value"), text);
            assertFalse(text.contains("http://payments"), text);
        }

        Slice slice = Slicer.slice(root, result.graph(), result.moduleSummaries(), "demo.OrderGateway",
                SliceTask.TRACE, 2048, TokenCounter.of("o200k_base"));
        assertTrue(slice.markdown().contains("place_order") || slice.markdown().contains("payment.url"), slice.markdown());
        assertFalse(slice.markdown().contains("super-secret-value"));

        BuildResult second = new AgentContextPipeline().run(BuildRequest.builder(root)
                .outputDir(output)
                .tokenBudget(2048)
                .updateIdePointers(false)
                .includeTests(true)
                .build());
        assertEquals(0, second.cacheStats().misses(), second.warnings().toString());
        assertTrue(second.cacheStats().hits() > 0);
    }

    private static void write(Path file, String contents) throws Exception {
        Files.createDirectories(file.getParent());
        Files.writeString(file, contents);
    }
}
