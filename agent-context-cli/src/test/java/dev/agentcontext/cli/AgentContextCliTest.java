package dev.agentcontext.cli;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import picocli.CommandLine;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AgentContextCliTest {
    @TempDir
    Path temp;

    @Test
    void buildAndBenchWriteContextFiles() throws Exception {
        Path repo = temp.resolve("repo");
        Path source = repo.resolve("src/main/java/demo");
        Files.createDirectories(source);
        Files.writeString(repo.resolve("pom.xml"), """
                <project>
                  <modelVersion>4.0.0</modelVersion>
                  <groupId>demo</groupId>
                  <artifactId>demo</artifactId>
                  <version>1.0.0</version>
                </project>
                """);
        Files.writeString(source.resolve("Greeter.java"), """
                package demo;
                public interface Greeter { String greet(String name); }
                """);
        Files.writeString(source.resolve("GreeterImpl.java"), """
                package demo;
                public class GreeterImpl implements Greeter {
                    public String greet(String name) { return "Hello, " + name; }
                }
                """);
        int build = new CommandLine(new AgentContextCli()).execute(
                "build", repo.toString(), "--no-ide-pointers", "--budget", "256");
        assertEquals(0, build);
        assertTrue(Files.exists(repo.resolve(".context/graph.json")));
        assertTrue(Files.readString(repo.resolve(".context/graph.json")).contains("GreeterImpl"));

        int bench = new CommandLine(new AgentContextCli()).execute(
                "bench", repo.toString(), "--no-ide-pointers", "--budget", "256");
        assertEquals(0, bench);
        String report = Files.readString(repo.resolve(".context/token-savings.md"));
        assertTrue(report.contains("o200k_base"));
        assertTrue(report.contains("context tokens served"));
        assertTrue(report.contains("not billed IDE session tokens"));

        int slice = new CommandLine(new AgentContextCli()).execute(
                "slice", repo.toString(), "--target", "GreeterImpl", "--task", "tests", "--budget", "256", "--no-tests");
        assertEquals(0, slice);
        assertTrue(Files.readString(repo.resolve(".context/.metrics.jsonl")).contains("\"task\":\"tests\""));
        int stats = new CommandLine(new AgentContextCli()).execute("stats", repo.toString());
        assertEquals(0, stats);
        int check = new CommandLine(new AgentContextCli()).execute(
                "check", repo.toString(), "--budget", "256", "--no-tests");
        assertEquals(0, check);
        Files.writeString(repo.resolve(".context/graph.json"), "{}\n");
        int stale = new CommandLine(new AgentContextCli()).execute(
                "check", repo.toString(), "--budget", "256", "--no-tests");
        assertEquals(1, stale);
    }
}
