package dev.agentcontext.cli;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CliJarIT {
    @TempDir
    Path temp;

    @Test
    void shadedJarBuildsARepository() throws Exception {
        Path jar = Path.of("target/agent-context-cli-0.1.0.jar").toAbsolutePath();
        assertTrue(Files.isRegularFile(jar), "shaded jar missing: " + jar);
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
        Files.writeString(source.resolve("App.java"), """
                package demo;
                public class App {
                    public String hello() { return "ok"; }
                }
                """);
        String output = run(jar, "build", repo.toString(), "--no-ide-pointers");
        assertTrue(output.contains("agent-context build"));
        assertTrue(Files.readString(repo.resolve(".context/graph.json")).contains("demo.App"));
        String bench = run(jar, "bench", repo.toString(), "--no-ide-pointers");
        assertTrue(bench.contains("context tokens served"));
        assertTrue(Files.exists(repo.resolve(".context/token-savings.md")));
    }

    private static String run(Path jar, String... args) throws Exception {
        String[] command = new String[args.length + 3];
        command[0] = "java";
        command[1] = "-jar";
        command[2] = jar.toString();
        System.arraycopy(args, 0, command, 3, args.length);
        Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
        String output = new String(process.getInputStream().readAllBytes());
        assertTrue(process.waitFor(60, TimeUnit.SECONDS));
        assertEquals(0, process.exitValue(), output);
        return output;
    }
}
