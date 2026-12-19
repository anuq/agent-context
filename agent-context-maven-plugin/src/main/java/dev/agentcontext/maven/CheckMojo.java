package dev.agentcontext.maven;

import dev.agentcontext.AgentContextInfo;
import dev.agentcontext.build.BuildRequest;
import dev.agentcontext.build.ContextChecker;
import org.apache.maven.plugin.AbstractMojo;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;
import org.apache.maven.plugins.annotations.ResolutionScope;
import org.apache.maven.project.MavenProject;

import java.io.File;

/**
 * Fails the build when committed {@code .context} files do not match the current sources and bytecode.
 * Bound to {@code verify}, after generate has had a chance to run at {@code process-test-classes}.
 * The check rebuilds into a temp directory and does not update IDE instruction files.
 * {@code threadSafe} matches generate: Maven may check modules in parallel, and the pipeline lock serializes the rebuild.
 */
@Mojo(
        name = "check",
        defaultPhase = LifecyclePhase.VERIFY,
        requiresDependencyResolution = ResolutionScope.COMPILE,
        // Same concurrency rule as generate: the rebuild takes the .context lock.
        threadSafe = true
)
public class CheckMojo extends AbstractMojo {
    @Parameter(defaultValue = "${project}", readonly = true, required = true)
    private MavenProject project;

    @Parameter(defaultValue = "${session.executionRootDirectory}", property = "agent-context.repoRoot")
    private File repositoryRoot;

    @Parameter(defaultValue = "${session.executionRootDirectory}/.context", property = "agent-context.outputDir")
    private File outputDir;

    @Parameter(property = "agent-context.repoMapTokenBudget", defaultValue = "" + AgentContextInfo.DEFAULT_TOKEN_BUDGET)
    private int repoMapTokenBudget;

    @Parameter(property = "agent-context.skip", defaultValue = "false")
    private boolean skip;

    @Parameter(property = "agent-context.tokenizer", defaultValue = AgentContextInfo.DEFAULT_ENCODING)
    private String tokenizer;

    @Parameter(property = "agent-context.includeTests", defaultValue = "true")
    private boolean includeTests;

    @Override
    public void execute() throws MojoExecutionException {
        if (skip) {
            MojoSupport.info(getLog(), "agent-context check skipped");
            return;
        }
        if (project != null && "pom".equals(project.getPackaging()) && GenerateMojo.skipPom(project, includeTests)) {
            MojoSupport.info(getLog(), "agent-context check skipped for pom packaging " + project.getArtifactId());
            return;
        }
        if (project == null || repositoryRoot == null) {
            throw new MojoExecutionException("agent-context check requires a Maven project and repository root");
        }
        try {
            ContextChecker.CheckReport report = ContextChecker.check(request());
            if (!report.fresh()) {
                // A stale graph fails verify so CI does not publish context that no longer matches the sources.
                throw new MojoExecutionException(report.message());
            }
            MojoSupport.info(getLog(), report.message());
        } catch (MojoExecutionException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new MojoExecutionException("agent-context check failed: " + exception.getMessage(), exception);
        }
    }

    private BuildRequest request() {
        // Check must not rewrite agent instruction files. ContextChecker also disables pointer updates on the temp rebuild.
        return MojoSupport.request(
                project,
                repositoryRoot,
                outputDir,
                repoMapTokenBudget,
                false,
                tokenizer,
                includeTests
        );
    }
}
