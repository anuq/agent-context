package dev.agentcontext.build;

import dev.agentcontext.cache.CachedModule;
import dev.agentcontext.cache.ContentCache;
import dev.agentcontext.PortablePaths;
import dev.agentcontext.cache.ContentHash;
import dev.agentcontext.ide.IdePointers;
import dev.agentcontext.model.ContextGraph;
import dev.agentcontext.model.ModuleInfo;
import dev.agentcontext.parse.BytecodeParser;
import dev.agentcontext.parse.ConfigParser;
import dev.agentcontext.parse.ParsedFile;
import dev.agentcontext.parse.ResourceScanner;
import dev.agentcontext.parse.SourceParser;
import dev.agentcontext.parse.SqlParser;
import dev.agentcontext.render.GraphJsonWriter;
import dev.agentcontext.render.ModuleSummaryRenderer;
import dev.agentcontext.render.RepoMapRenderer;
import dev.agentcontext.render.TextFiles;
import dev.agentcontext.resolve.GraphAssembler;
import dev.agentcontext.token.TokenCounter;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Builds a deterministic symbol graph for a repository and writes {@code .context/}.
 */
public final class AgentContextPipeline {
    public BuildResult run(BuildRequest request) throws IOException {
        Path root = request.repositoryRoot().toAbsolutePath().normalize();
        Path output = request.outputDir() == null ? root.resolve(".context") : request.outputDir().toAbsolutePath().normalize();
        Files.createDirectories(output);
        // Maven modules and an IDE can write .context at the same time. An exclusive lock on this file
        // makes the second writer wait until graph.json, the cache, and the markdown files are finished.
        // The lock file itself is left in place; the lock is released when the channel closes.
        Path lockPath = output.resolve(".lock");
        try (FileChannel channel = FileChannel.open(lockPath, StandardOpenOption.CREATE, StandardOpenOption.WRITE)) {
            try (FileLock ignored = channel.lock()) {
                return runLocked(request, root, output);
            }
        }
    }

    private BuildResult runLocked(BuildRequest request, Path root, Path output) throws IOException {
        List<String> warnings = new ArrayList<>();
        List<ModuleSpec> modules = request.modules() == null
                ? RepoDiscoverer.discover(root, request.includeTests(), warnings)
                : request.modules();
        ContentCache cache = ContentCache.load(output.resolve(".cache.json"), warnings);
        CacheCounter counter = new CacheCounter();
        Set<String> scannedModules = new LinkedHashSet<>();
        for (ModuleSpec module : modules) {
            scanModule(root, module, cache, warnings, counter, request.includeTests());
            scannedModules.add(module.name());
        }
        // A full CLI build scanned every module, so drop cache entries for modules that disappeared.
        // Maven generate runs one module at a time and sets mergeWithCache so sibling modules stay in the cache.
        if (!request.mergeWithCache()) {
            cache.retainModules(scannedModules);
        }
        cache.save();
        List<ModuleInfo> moduleInfos = new ArrayList<>();
        for (CachedModule module : cache.modules()) {
            moduleInfos.add(new ModuleInfo(module.name(), module.path(), module.dependencies()));
        }
        TokenCounter tokens = TokenCounter.of(request.encoding());
        ContextGraph graph = GraphAssembler.assemble(moduleInfos, cache.parsedFiles(), tokens.name(), warnings);
        String repoMap = RepoMapRenderer.render(graph, tokens, request.tokenBudget());
        Map<String, String> summaries = ModuleSummaryRenderer.renderAll(graph);
        GraphJsonWriter.write(output.resolve("graph.json"), graph);
        TextFiles.write(output.resolve("repo-map.md"), repoMap);
        for (Map.Entry<String, String> summary : summaries.entrySet()) {
            // Artifact ids are usually file-safe, but a module name can still contain characters that break a path.
            String safeName = summary.getKey().replaceAll("[^A-Za-z0-9._-]", "_");
            TextFiles.write(output.resolve("modules").resolve(safeName + ".md"), summary.getValue());
        }
        if (!request.mergeWithCache()) {
            // A full build knows every live module. Maven generate indexes one module at a time,
            // so pruning there would delete summaries written by sibling modules.
            pruneModuleSummaries(output.resolve("modules"), summaries.keySet());
        }
        if (request.updateIdePointers()) {
            IdePointers.updateRepository(root);
        }
        int repoMapTokens = tokens.count(repoMap);
        return new BuildResult(
                graph,
                new CacheStats(counter.hits, counter.misses, counter.missedPaths),
                output,
                warnings,
                repoMap,
                summaries,
                repoMapTokens
        );
    }

    private void scanModule(
            Path root,
            ModuleSpec module,
            ContentCache cache,
            List<String> warnings,
            CacheCounter counter,
            boolean includeTests
    ) throws IOException {
        String relativeModule = relative(root, module.directory());
        cache.putModule(new CachedModule(module.name(), relativeModule, module.dependencies()));
        Set<String> seen = new LinkedHashSet<>();
        List<Path> inputs = new ArrayList<>();
        for (Path sourceRoot : module.sourceRoots()) {
            inputs.addAll(walk(sourceRoot, ".java"));
        }
        for (Path classRoot : module.classRoots()) {
            inputs.addAll(walk(classRoot, ".class").stream()
                    .filter(path -> {
                        String name = path.getFileName().toString();
                        // These class files describe the module or package, not a type the graph indexes.
                        return !name.equals("module-info.class") && !name.equals("package-info.class");
                    })
                    .toList());
        }
        inputs.addAll(ResourceScanner.scan(module.directory(), includeTests));
        // Stable input order keeps cache-miss lists and parse warnings the same across machines.
        inputs.sort(Comparator.comparing(path -> relative(root, path)));
        SourceParser sourceParser = new SourceParser();
        BytecodeParser bytecodeParser = new BytecodeParser();
        SqlParser sqlParser = new SqlParser();
        ConfigParser configParser = new ConfigParser();
        for (Path input : inputs) {
            String relativePath = relative(root, input);
            seen.add(relativePath);
            String hash = ContentHash.sha256(input);
            ParsedFile cached = cache.reuse(relativePath, hash);
            if (cached != null) {
                // Same bytes as last time: reuse the parsed symbols. Assembly still runs afterward,
                // because a call in this file may now resolve to a type that changed in another file.
                counter.hits++;
                continue;
            }
            counter.misses++;
            counter.missedPaths.add(relativePath);
            ParsedFile parsed = parseInput(input, relativePath, module.name(), warnings, sourceParser, bytecodeParser, sqlParser, configParser);
            if (parsed != null) {
                cache.put(hash, parsed);
            } else {
                // The bytes changed and the new file did not parse. Drop the previous symbols
                // so a check cannot treat the old graph as fresh.
                cache.remove(relativePath);
            }
        }
        // Files deleted since the last scan must leave the cache, or the graph would keep stale symbols.
        cache.retainModuleFiles(module.name(), seen);
    }

    private static ParsedFile parseInput(
            Path input,
            String relativePath,
            String moduleName,
            List<String> warnings,
            SourceParser sourceParser,
            BytecodeParser bytecodeParser,
            SqlParser sqlParser,
            ConfigParser configParser
    ) {
        if (ResourceScanner.sql(input)) {
            return sqlParser.parse(input, relativePath, moduleName, warnings).orElse(null);
        }
        if (ResourceScanner.yaml(input)) {
            return configParser.parse(input, relativePath, moduleName, warnings).orElse(null);
        }
        if (input.toString().endsWith(".class")) {
            return bytecodeParser.parse(input, relativePath, moduleName, warnings).orElse(null);
        }
        return sourceParser.parse(input, relativePath, moduleName, warnings).orElse(null);
    }

    private static List<Path> walk(Path root, String suffix) throws IOException {
        if (!Files.isDirectory(root)) {
            return List.of();
        }
        try (Stream<Path> stream = Files.walk(root)) {
            return stream
                    .filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString().endsWith(suffix))
                    .sorted()
                    .toList();
        }
    }

    static String relative(Path root, Path path) {
        Path normalizedRoot = root.toAbsolutePath().normalize();
        Path normalizedPath = path.toAbsolutePath().normalize();
        String rendered;
        if (normalizedPath.startsWith(normalizedRoot)) {
            rendered = normalizedRoot.relativize(normalizedPath).toString();
        } else {
            rendered = normalizedPath.toString();
        }
        // Graph paths always use '/', including on Windows, so cache keys and graph.json stay portable.
        rendered = PortablePaths.unix(rendered);
        return rendered.isEmpty() ? "." : rendered;
    }

    private static void pruneModuleSummaries(Path modulesDir, Set<String> moduleNames) throws IOException {
        if (!Files.isDirectory(modulesDir)) {
            return;
        }
        Set<String> keep = new LinkedHashSet<>();
        for (String name : moduleNames) {
            keep.add(name.replaceAll("[^A-Za-z0-9._-]", "_") + ".md");
        }
        try (Stream<Path> stream = Files.list(modulesDir)) {
            for (Path file : stream.toList()) {
                if (Files.isRegularFile(file)
                        && file.getFileName().toString().endsWith(".md")
                        && !keep.contains(file.getFileName().toString())) {
                    Files.deleteIfExists(file);
                }
            }
        }
    }

    private static final class CacheCounter {
        private int hits;
        private int misses;
        private final List<String> missedPaths = new ArrayList<>();
    }
}
