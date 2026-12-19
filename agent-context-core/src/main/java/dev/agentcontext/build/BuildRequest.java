package dev.agentcontext.build;

import dev.agentcontext.AgentContextInfo;

import java.nio.file.Path;
import java.util.List;

public final class BuildRequest {
    private final Path repositoryRoot;
    private final Path outputDir;
    private final int tokenBudget;
    private final boolean updateIdePointers;
    private final String encoding;
    private final boolean includeTests;
    private final List<ModuleSpec> modules;
    private final boolean mergeWithCache;

    private BuildRequest(Builder builder) {
        this.repositoryRoot = builder.repositoryRoot;
        this.outputDir = builder.outputDir;
        this.tokenBudget = builder.tokenBudget;
        this.updateIdePointers = builder.updateIdePointers;
        this.encoding = builder.encoding;
        this.includeTests = builder.includeTests;
        this.modules = builder.modules == null ? null : List.copyOf(builder.modules);
        this.mergeWithCache = builder.mergeWithCache;
    }

    public static Builder builder(Path repositoryRoot) {
        return new Builder(repositoryRoot);
    }

    public Path repositoryRoot() {
        return repositoryRoot;
    }

    public Path outputDir() {
        return outputDir;
    }

    public int tokenBudget() {
        return tokenBudget;
    }

    public boolean updateIdePointers() {
        return updateIdePointers;
    }

    public String encoding() {
        return encoding;
    }

    public boolean includeTests() {
        return includeTests;
    }

    public List<ModuleSpec> modules() {
        return modules;
    }

    public boolean mergeWithCache() {
        return mergeWithCache;
    }

    public BuildRequest forCheck(Path tempOutput) {
        // Check writes a throwaway graph and must not touch agent instruction files.
        // Maven checks keep mergeWithCache so a seeded sibling-module cache stays in the comparison.
        // CLI checks leave mergeWithCache false and rebuild every discovered module from sources.
        return builder(repositoryRoot)
                .outputDir(tempOutput)
                .tokenBudget(tokenBudget)
                .updateIdePointers(false)
                .encoding(encoding)
                .includeTests(includeTests)
                .modules(modules)
                .mergeWithCache(mergeWithCache)
                .build();
    }

    public static final class Builder {
        private final Path repositoryRoot;
        private Path outputDir;
        private int tokenBudget = AgentContextInfo.DEFAULT_TOKEN_BUDGET;
        private boolean updateIdePointers = true;
        private String encoding = AgentContextInfo.DEFAULT_ENCODING;
        private boolean includeTests = true;
        private List<ModuleSpec> modules;
        private boolean mergeWithCache;

        private Builder(Path repositoryRoot) {
            this.repositoryRoot = repositoryRoot;
        }

        public Builder outputDir(Path outputDir) {
            this.outputDir = outputDir;
            return this;
        }

        public Builder tokenBudget(int tokenBudget) {
            this.tokenBudget = tokenBudget;
            return this;
        }

        public Builder updateIdePointers(boolean updateIdePointers) {
            this.updateIdePointers = updateIdePointers;
            return this;
        }

        public Builder encoding(String encoding) {
            this.encoding = encoding;
            return this;
        }

        public Builder includeTests(boolean includeTests) {
            this.includeTests = includeTests;
            return this;
        }

        public Builder modules(List<ModuleSpec> modules) {
            this.modules = modules;
            return this;
        }

        public Builder mergeWithCache(boolean mergeWithCache) {
            this.mergeWithCache = mergeWithCache;
            return this;
        }

        public BuildRequest build() {
            return new BuildRequest(this);
        }
    }
}
