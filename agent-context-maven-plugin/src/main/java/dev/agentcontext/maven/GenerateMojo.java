package dev.agentcontext.maven;

import dev.agentcontext.AgentContextInfo;
import dev.agentcontext.build.BuildRequest;
import dev.agentcontext.build.BuildResult;
import dev.agentcontext.build.AgentContextPipeline;
import org.apache.maven.plugin.AbstractMojo;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;
import org.apache.maven.plugins.annotations.ResolutionScope;
import org.apache.maven.project.MavenProject;

import java.io.File;
import java.nio.file.Path;
import java.util.Locale;

/**
 * Writes the symbol graph for the current module into the reactor's {@code .context} directory.
 * The goal's default phase is {@code process-test-classes}, so {@code target/classes} and
 * {@code target/test-classes} are already compiled when {@code includeTests} is true.
 * Maven may run modules in parallel. {@code threadSafe} allows that; the pipeline lock then
 * serializes writes to the shared output directory. Each module merges into the cache so a
 * later module does not erase symbols written by an earlier one.
 */
@Mojo(
        name = "generate",
        defaultPhase = LifecyclePhase.PROCESS_TEST_CLASSES,
        requiresDependencyResolution = ResolutionScope.COMPILE,
        // Parallel module builds are allowed. AgentContextPipeline takes a file lock before writing .context.
        threadSafe = true
)
public class GenerateMojo extends AbstractMojo {
    @Parameter(defaultValue = "${project}", readonly = true, required = true)
    private MavenProject project;

    // The reactor root, not the current module directory, so every module writes one shared .context tree.
    @Parameter(defaultValue = "${session.executionRootDirectory}", property = "agent-context.repoRoot")
    private File repositoryRoot;

    @Parameter(defaultValue = "${session.executionRootDirectory}/.context", property = "agent-context.outputDir")
    private File outputDir;

    @Parameter(property = "agent-context.repoMapTokenBudget", defaultValue = "" + AgentContextInfo.DEFAULT_TOKEN_BUDGET)
    private int repoMapTokenBudget;

    @Parameter(property = "agent-context.updateIdePointers", defaultValue = "true")
    private boolean updateIdePointers;

    @Parameter(property = "agent-context.skip", defaultValue = "false")
    private boolean skip;

    @Parameter(property = "agent-context.tokenizer", defaultValue = AgentContextInfo.DEFAULT_ENCODING)
    private String tokenizer;

    @Parameter(property = "agent-context.includeTests", defaultValue = "true")
    private boolean includeTests;

    @Override
    public void execute() throws MojoExecutionException {
        if (skip) {
            MojoSupport.info(getLog(), "agent-context generate skipped");
            return;
        }
        if (project != null && "pom".equals(project.getPackaging()) && skipPom(project, includeTests)) {
            // Aggregator POMs have no sources of their own. A pom-packaged module with SQL or YAML is still indexed.
            MojoSupport.info(getLog(), "agent-context generate skipped for pom packaging " + project.getArtifactId());
            return;
        }
        if (project == null || repositoryRoot == null) {
            throw new MojoExecutionException("agent-context generate requires a Maven project and repository root");
        }
        try {
            BuildResult result = new AgentContextPipeline().run(request());
            MojoSupport.info(getLog(), String.format(
                    Locale.US,
                    "agent-context: modules=%d nodes=%d edges=%d cacheHits=%d cacheMisses=%d repoMapTokens=%d",
                    result.graph().modules().size(),
                    result.graph().nodes().size(),
                    result.graph().edges().size(),
                    result.cacheStats().hits(),
                    result.cacheStats().misses(),
                    result.repoMapTokens()
            ));
            for (String warning : result.warnings()) {
                MojoSupport.warn(getLog(), warning);
            }
        } catch (Exception exception) {
            throw new MojoExecutionException("agent-context generate failed: " + exception.getMessage(), exception);
        }
    }

    private BuildRequest request() {
        return MojoSupport.request(
                project,
                repositoryRoot,
                outputDir,
                repoMapTokenBudget,
                updateIdePointers,
                tokenizer,
                includeTests
        );
    }

    static boolean skipPom(MavenProject project, boolean includeTests) {
        if (project.getModules() != null && !project.getModules().isEmpty()) {
            // Child modules run the goal themselves. Running it again on the aggregator would duplicate work.
            return true;
        }
        Path basedir = project.getBasedir() == null ? null : project.getBasedir().toPath();
        return basedir == null || !dev.agentcontext.parse.ResourceScanner.hasIndexableResources(basedir, includeTests);
    }
}
