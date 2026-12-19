package dev.agentcontext.maven;

import org.apache.maven.model.Build;
import org.apache.maven.plugin.logging.SystemStreamLog;
import org.apache.maven.project.MavenProject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GenerateMojoTest {
    @TempDir
    Path temp;

    @Test
    void skipAndPomPackagingDoNotWriteAGraph() throws Exception {
        Path output = temp.resolve("out");
        GenerateMojo skipped = mojo(project("jar"), temp, output, true);
        skipped.execute();
        assertFalse(Files.exists(output.resolve("graph.json")));

        GenerateMojo aggregator = mojo(project("pom"), temp, output, false);
        aggregator.execute();
        assertFalse(Files.exists(output.resolve("graph.json")));
    }

    @Test
    void generateWritesAResolvedGraph() throws Exception {
        Path repo = temp.resolve("repo");
        Path source = repo.resolve("src/main/java/demo");
        Files.createDirectories(source);
        Files.writeString(source.resolve("Greeter.java"), """
                package demo;
                public interface Greeter {
                    String greet(String name);
                }
                """);
        Files.writeString(source.resolve("GreeterImpl.java"), """
                package demo;
                public class GreeterImpl implements Greeter {
                    @Override
                    public String greet(String name) {
                        return "Hello, " + name;
                    }
                }
                """);
        Path output = repo.resolve("target/agent-context");
        MavenProject project = project("jar");
        project.setFile(repo.resolve("pom.xml").toFile());
        project.addCompileSourceRoot(repo.resolve("src/main/java").toString());
        Build build = new Build();
        build.setOutputDirectory(repo.resolve("target/classes").toString());
        build.setTestOutputDirectory(repo.resolve("target/test-classes").toString());
        project.setBuild(build);
        project.setArtifactId("demo");

        GenerateMojo mojo = mojo(project, repo, output, false);
        mojo.execute();

        String graph = Files.readString(output.resolve("graph.json"));
        assertTrue(graph.contains("\"schemaVersion\" : \"1.0.0\""));
        assertTrue(graph.contains("IMPLEMENTS"));
        assertTrue(graph.contains("GreeterImpl"));
        assertTrue(Files.exists(output.resolve("repo-map.md")));
    }

    private static MavenProject project(String packaging) {
        MavenProject project = new MavenProject();
        project.setGroupId("demo");
        project.setArtifactId("demo");
        project.setVersion("1.0.0");
        project.setPackaging(packaging);
        return project;
    }

    private static GenerateMojo mojo(MavenProject project, Path root, Path output, boolean skip) throws Exception {
        GenerateMojo mojo = new GenerateMojo();
        mojo.setLog(new SystemStreamLog());
        set(mojo, "project", project);
        set(mojo, "repositoryRoot", root.toFile());
        set(mojo, "outputDir", output.toFile());
        set(mojo, "repoMapTokenBudget", 512);
        set(mojo, "updateIdePointers", false);
        set(mojo, "skip", skip);
        set(mojo, "tokenizer", "o200k_base");
        set(mojo, "includeTests", false);
        return mojo;
    }

    private static void set(Object target, String name, Object value) throws Exception {
        Field field = GenerateMojo.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }
}
