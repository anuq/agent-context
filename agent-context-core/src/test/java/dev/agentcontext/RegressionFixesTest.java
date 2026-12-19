package dev.agentcontext;

import dev.agentcontext.build.AgentContextPipeline;
import dev.agentcontext.build.BuildRequest;
import dev.agentcontext.build.BuildResult;
import dev.agentcontext.build.ContextChecker;
import dev.agentcontext.model.EdgeKind;
import dev.agentcontext.parse.ConfigParser;
import dev.agentcontext.parse.ParsedFile;
import dev.agentcontext.parse.SqlParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RegressionFixesTest {
    @TempDir
    Path temp;

    @Test
    void packageMembersDoNotCrossLinkSiblingProceduresOrTables() throws Exception {
        Path root = temp.resolve("sql-repo");
        write(root.resolve("pom.xml"), """
                <project>
                  <modelVersion>4.0.0</modelVersion>
                  <artifactId>database</artifactId>
                  <packaging>pom</packaging>
                </project>
                """);
        write(root.resolve("sql/orders.pkb"), """
                CREATE TABLE orders_audit (id NUMBER);
                CREATE TABLE order_status (id NUMBER, status VARCHAR2(20));
                CREATE OR REPLACE PACKAGE BODY orders_pkg AS
                  PROCEDURE place_order(p_id IN NUMBER) IS
                  BEGIN
                    INSERT INTO orders_audit (id) VALUES (p_id);
                  END;
                  PROCEDURE cancel_order(p_id IN NUMBER) IS
                  BEGIN
                    UPDATE order_status SET status = 'CANCELLED' WHERE id = p_id;
                  END;
                END;
                /
                """);

        List<String> warnings = new ArrayList<>();
        ParsedFile parsed = new SqlParser().parse(root.resolve("sql/orders.pkb"), "sql/orders.pkb", "database", warnings)
                .orElseThrow();
        ParsedFile.Resource place = resource(parsed, "orders_pkg.place_order");
        ParsedFile.Resource cancel = resource(parsed, "orders_pkg.cancel_order");
        assertTrue(place.tables().stream().anyMatch(table -> table.equalsIgnoreCase("orders_audit")), place.tables().toString());
        assertFalse(place.tables().stream().anyMatch(table -> table.equalsIgnoreCase("order_status")), place.tables().toString());
        assertTrue(cancel.tables().stream().anyMatch(table -> table.equalsIgnoreCase("order_status")), cancel.tables().toString());
        assertFalse(cancel.tables().stream().anyMatch(table -> table.equalsIgnoreCase("orders_audit")), cancel.tables().toString());
        assertFalse(place.calls().stream().anyMatch(call -> call.toLowerCase(Locale.ROOT).contains("cancel_order")), place.calls().toString());
        assertFalse(cancel.calls().stream().anyMatch(call -> call.toLowerCase(Locale.ROOT).contains("place_order")), cancel.calls().toString());

        Path output = temp.resolve("sql-out");
        BuildResult result = new AgentContextPipeline().run(BuildRequest.builder(root)
                .outputDir(output)
                .tokenBudget(1024)
                .updateIdePointers(false)
                .includeTests(false)
                .build());
        String placeId = "procedure:database:orders_pkg.place_order";
        String cancelId = "procedure:database:orders_pkg.cancel_order";
        assertTrue(result.graph().findById(placeId).isPresent());
        assertTrue(result.graph().findById(cancelId).isPresent());
        assertTrue(persists(result, placeId, "orders_audit"));
        assertFalse(persists(result, placeId, "order_status"));
        assertTrue(persists(result, cancelId, "order_status"));
        assertFalse(persists(result, cancelId, "orders_audit"));
        assertFalse(result.graph().edgesOf(EdgeKind.CALLS).stream()
                .anyMatch(edge -> edge.from().equals(placeId) && edge.to().equals(cancelId)));
        assertFalse(result.graph().edgesOf(EdgeKind.CALLS).stream()
                .anyMatch(edge -> edge.from().equals(cancelId) && edge.to().equals(placeId)));
    }

    @Test
    void multiDocumentYamlKeepsEachDocumentsProfile() throws Exception {
        Path file = temp.resolve("application.yml");
        Files.writeString(file, """
                server:
                  port: 8080
                ---
                spring:
                  config:
                    activate:
                      on-profile: prod
                payment:
                  url: http://payments
                """);
        List<String> warnings = new ArrayList<>();
        ParsedFile parsed = new ConfigParser().parse(file, "application.yml", "config", warnings).orElseThrow();
        assertTrue(warnings.isEmpty(), warnings.toString());
        ParsedFile.Resource port = resource(parsed, "server.port");
        ParsedFile.Resource payment = resource(parsed, "payment.url");
        assertTrue(port.labels().contains("default"), port.labels().toString());
        assertFalse(port.labels().contains("prod"), port.labels().toString());
        assertTrue(payment.labels().contains("prod"), payment.labels().toString());
        assertFalse(payment.labels().contains("default"), payment.labels().toString());
        assertTrue(port.signature().contains("profile=default"), port.signature());
        assertTrue(payment.signature().contains("profile=prod"), payment.signature());
    }

    @Test
    void staleModuleSummaryFailsCheckAndFullBuildRemovesIt() throws Exception {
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
        Path stale = output.resolve("modules/removed-module.md");
        Files.writeString(stale, "# removed\n");

        ContextChecker.CheckReport report = ContextChecker.check(request);
        assertFalse(report.fresh(), report.message());
        assertTrue(report.message().contains("removed-module.md"), report.message());

        new AgentContextPipeline().run(request);
        assertFalse(Files.exists(stale));
        assertTrue(ContextChecker.check(request).fresh());
    }

    private static ParsedFile.Resource resource(ParsedFile parsed, String qualifiedName) {
        return parsed.resources().stream()
                .filter(resource -> resource.qualifiedName().equals(qualifiedName))
                .findFirst()
                .orElseThrow(() -> new AssertionError("missing " + qualifiedName + " in " + parsed.resources()));
    }

    private static boolean persists(BuildResult result, String from, String table) {
        return result.graph().edgesOf(EdgeKind.PERSISTS).stream()
                .anyMatch(edge -> edge.from().equals(from) && edge.to().toLowerCase(Locale.ROOT).contains(table));
    }

    private static void write(Path file, String contents) throws Exception {
        Files.createDirectories(file.getParent());
        Files.writeString(file, contents);
    }
}
