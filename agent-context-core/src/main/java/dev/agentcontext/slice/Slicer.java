package dev.agentcontext.slice;

import dev.agentcontext.PortablePaths;
import dev.agentcontext.model.ContextGraph;
import dev.agentcontext.model.EdgeKind;
import dev.agentcontext.model.NodeKind;
import dev.agentcontext.model.SymbolEdge;
import dev.agentcontext.model.SymbolNode;
import dev.agentcontext.model.Visibility;
import dev.agentcontext.rank.PageRanker;
import dev.agentcontext.rank.RankQuery;
import dev.agentcontext.token.TokenCounter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Personalized PageRank selects the symbols. Task-shaped sections decide how they are packed
 * into the token budget.
 * Lookup accepts a symbol id, a qualified name, a unique simple name, or a unique name suffix.
 * The docs task may also name a module. Sections are appended in task order until the
 * jtokkit count would exceed the budget; the overflowing section is then cut on a line boundary.
 */
public final class Slicer {
    private Slicer() {
    }

    public static Slice slice(
            Path repositoryRoot,
            ContextGraph graph,
            Map<String, String> moduleSummaries,
            String target,
            SliceTask task,
            int budget,
            TokenCounter counter
    ) throws IOException {
        SymbolNode node = findTarget(graph, target);
        String module = node != null ? node.module() : moduleName(graph, target);
        if (module == null) {
            throw new IllegalArgumentException("target not found: " + target);
        }
        if (node == null && task != SliceTask.DOCS) {
            // Only docs can target a module name. Other tasks need a concrete symbol.
            throw new IllegalArgumentException("target not found: " + target);
        }
        SymbolNode anchor = node != null ? node : firstType(graph, module);
        List<String> seeds = seeds(graph, anchor, task);
        Map<String, Double> scores = new PageRanker().score(graph, new RankQuery(seeds));
        List<String> blocks = switch (task) {
            case TESTS -> testBlocks(repositoryRoot, graph, anchor, scores);
            case TRACE -> traceBlocks(graph, anchor, scores);
            case DOCS -> docBlocks(graph, moduleSummaries, module, scores);
            case CHANGE -> changeBlocks(repositoryRoot, graph, anchor, scores);
        };
        String label = targetLabel(anchor, module);
        String markdown = pack(blocks, counter, budget, task, label);
        int served = counter.count(markdown);
        // The baseline is the module's full main sources, which is what a naive prompt would paste.
        int naive = counter.count(readFiles(mainSources(repositoryRoot, graph, module), repositoryRoot));
        return new Slice(anchor == null ? module : anchor.id(), task.label(), budget, served, naive, markdown);
    }

    public static SymbolNode findTarget(ContextGraph graph, String query) {
        if (query == null || query.isBlank()) {
            return null;
        }
        // Try the most specific match first. A later match is used only when it is unique.
        SymbolNode exactId = graph.findById(query).orElse(null);
        if (exactId != null) {
            return exactId;
        }
        List<SymbolNode> qualified = graph.nodes().stream()
                .filter(node -> query.equals(node.qualifiedName()))
                .toList();
        if (qualified.size() == 1) {
            return qualified.get(0);
        }
        List<SymbolNode> names = graph.nodes().stream()
                .filter(node -> !node.external() && (node.isType() || node.kind().isResource()) && query.equals(node.name()))
                .toList();
        if (names.size() == 1) {
            return names.get(0);
        }
        List<SymbolNode> suffix = graph.nodes().stream()
                .filter(node -> !node.external() && node.isType() && node.qualifiedName().endsWith("." + query))
                .toList();
        if (suffix.size() == 1) {
            return suffix.get(0);
        }
        return null;
    }

    private static String moduleName(ContextGraph graph, String query) {
        for (var module : graph.modules()) {
            if (module.name().equals(query)) {
                return module.name();
            }
        }
        return null;
    }

    private static SymbolNode firstType(ContextGraph graph, String module) {
        return graph.nodes().stream()
                .filter(node -> module.equals(node.module()) && node.isType() && !node.external())
                .min(Comparator.comparing(SymbolNode::id))
                .orElse(null);
    }

    private static List<String> seeds(ContextGraph graph, SymbolNode anchor, SliceTask task) {
        if (anchor == null) {
            return List.of();
        }
        Set<String> seeds = new LinkedHashSet<>();
        String typeId = anchor.isType() ? anchor.id() : declaring(anchor.id());
        seeds.add(typeId);
        seeds.add(anchor.id());
        if (task == SliceTask.TRACE || task == SliceTask.CHANGE || task == SliceTask.TESTS) {
            // Neighbors of the target restart the walk, so callers and callees rank above unrelated types.
            for (SymbolEdge edge : graph.edges()) {
                if (edge.from().equals(typeId) || edge.from().startsWith(typeId + "#")
                        || edge.to().equals(typeId) || edge.to().startsWith(typeId + "#")) {
                    seeds.add(edge.from());
                    seeds.add(edge.to());
                }
            }
        }
        return List.copyOf(seeds);
    }

    private static List<String> testBlocks(Path root, ContextGraph graph, SymbolNode anchor, Map<String, Double> scores) throws IOException {
        List<String> blocks = new ArrayList<>();
        String source = sourceOf(root, graph, anchor);
        if (!source.isBlank()) {
            blocks.add("## Target source\n\n```java\n" + source.strip() + "\n```\n");
        }
        blocks.add("## Contracts\n");
        blocks.addAll(signatureBlocks(graph, relatedTypes(graph, anchor, true), scores, true));
        String tests = testSources(root, graph, anchor);
        if (!tests.isBlank()) {
            blocks.add("## Existing tests\n\n```java\n" + tests.strip() + "\n```\n");
        }
        return blocks;
    }

    private static List<String> traceBlocks(ContextGraph graph, SymbolNode anchor, Map<String, Double> scores) {
        List<String> blocks = new ArrayList<>();
        Set<String> chain = callChain(graph, anchor);
        blocks.add("## Target\n\n" + typeHeading(declaringNode(graph, anchor)));
        blocks.add("## Framework\n\n" + frameworkLines(graph, chain));
        String resources = resourceLines(graph, chain);
        if (!resources.startsWith("None.")) {
            blocks.add("## Resources\n\n" + resources);
        }
        blocks.add("## Call chain\n");
        blocks.addAll(signatureBlocks(graph, chain, scores, false));
        return blocks;
    }

    private static List<String> docBlocks(
            ContextGraph graph,
            Map<String, String> summaries,
            String module,
            Map<String, Double> scores
    ) {
        List<String> blocks = new ArrayList<>();
        String summary = summaries.getOrDefault(module, "");
        if (summary.isBlank()) {
            blocks.add("# Module `" + module + "`\n");
            return blocks;
        }
        String[] parts = summary.split("(?m)^## ");
        blocks.add(parts[0].strip() + "\n");
        List<String> framework = new ArrayList<>();
        List<String> dependencies = new ArrayList<>();
        List<String> apis = new ArrayList<>();
        List<String> rest = new ArrayList<>();
        for (int i = 1; i < parts.length; i++) {
            String section = "## " + parts[i].strip() + "\n";
            if (section.startsWith("## Framework") || section.startsWith("## SQL") || section.startsWith("## Config")) {
                framework.add(section);
            } else if (section.startsWith("## Internal dependencies")
                    || section.startsWith("## External dependencies")
                    || section.startsWith("## Interface implementations")) {
                dependencies.add(section);
            } else if (section.startsWith("## Public API")) {
                apis.addAll(splitPublicApi(section, graph, scores));
            } else {
                rest.add(section);
            }
        }
        blocks.addAll(framework);
        blocks.addAll(dependencies);
        blocks.addAll(apis);
        blocks.addAll(rest);
        return blocks;
    }

    private static List<String> splitPublicApi(String section, ContextGraph graph, Map<String, Double> scores) {
        String[] types = section.split("(?m)^### ");
        List<String> blocks = new ArrayList<>();
        if (types.length == 0) {
            return blocks;
        }
        blocks.add(types[0].strip() + "\n");
        List<String> typeBlocks = new ArrayList<>();
        for (int i = 1; i < types.length; i++) {
            typeBlocks.add("### " + types[i].strip() + "\n");
        }
        typeBlocks.sort(Comparator.comparingDouble((String block) -> -scoreOf(graph, scores, block))
                .thenComparing(block -> block));
        blocks.addAll(typeBlocks);
        return blocks;
    }

    private static double scoreOf(ContextGraph graph, Map<String, Double> scores, String block) {
        int start = block.indexOf('`');
        int end = start < 0 ? -1 : block.indexOf('`', start + 1);
        if (start < 0 || end < 0) {
            return 0;
        }
        String name = block.substring(start + 1, end);
        SymbolNode node = graph.nodes().stream()
                .filter(candidate -> name.equals(candidate.qualifiedName()))
                .findFirst()
                .orElse(null);
        return node == null ? 0 : scores.getOrDefault(node.id(), 0d);
    }

    private static List<String> changeBlocks(Path root, ContextGraph graph, SymbolNode anchor, Map<String, Double> scores) throws IOException {
        List<String> blocks = new ArrayList<>();
        String source = sourceOf(root, graph, anchor);
        if (!source.isBlank()) {
            blocks.add("## Target source\n\n```java\n" + source.strip() + "\n```\n");
        }
        blocks.add("## Callers\n");
        blocks.addAll(signatureBlocks(graph, callers(graph, anchor), scores, false));
        blocks.add("## Contracts\n");
        blocks.addAll(signatureBlocks(graph, relatedTypes(graph, anchor, false), scores, true));
        String tests = testSources(root, graph, anchor);
        if (!tests.isBlank()) {
            blocks.add("## Impacted tests\n\n```java\n" + tests.strip() + "\n```\n");
        }
        return blocks;
    }

    private static String frameworkLines(ContextGraph graph, Set<String> typeIds) {
        List<String> lines = new ArrayList<>();
        for (SymbolEdge edge : graph.edges()) {
            if (edge.kind() != EdgeKind.EXPOSES && edge.kind() != EdgeKind.INVOKES
                    && edge.kind() != EdgeKind.CONSUMES && edge.kind() != EdgeKind.PRODUCES
                    && edge.kind() != EdgeKind.PERSISTS) {
                continue;
            }
            if (!touches(edge, typeIds)) {
                continue;
            }
            SymbolNode from = graph.findById(edge.from()).orElse(null);
            SymbolNode to = graph.findById(edge.to()).orElse(null);
            if (from == null || to == null) {
                continue;
            }
            lines.add("- `" + from.qualifiedName() + "` " + edge.kind().name().toLowerCase(Locale.ROOT) + " `" + to.signature() + "`");
        }
        lines.sort(String::compareTo);
        if (lines.isEmpty()) {
            return "None.\n";
        }
        return String.join("\n", lines) + "\n";
    }

    private static String resourceLines(ContextGraph graph, Set<String> typeIds) {
        List<String> lines = new ArrayList<>();
        for (SymbolEdge edge : graph.edges()) {
            if (edge.kind() != EdgeKind.CALLS && edge.kind() != EdgeKind.CONFIGURES && edge.kind() != EdgeKind.TESTS
                    && edge.kind() != EdgeKind.PERSISTS) {
                continue;
            }
            SymbolNode to = graph.findById(edge.to()).orElse(null);
            if (to == null || !(to.kind().isResource() || to.id().startsWith("sql-table:"))) {
                continue;
            }
            if (!touches(edge, typeIds)) {
                continue;
            }
            SymbolNode from = graph.findById(edge.from()).orElse(null);
            if (from == null) {
                continue;
            }
            lines.add("- `" + from.qualifiedName() + "` " + edge.kind().name().toLowerCase(Locale.ROOT) + " `" + to.signature() + "`");
        }
        lines.sort(String::compareTo);
        if (lines.isEmpty()) {
            return "None.\n";
        }
        return String.join("\n", lines) + "\n";
    }

    private static boolean touches(SymbolEdge edge, Set<String> typeIds) {
        return typeIds.contains(declaring(edge.from())) || typeIds.contains(declaring(edge.to()))
                || typeIds.contains(edge.from()) || typeIds.contains(edge.to());
    }

    private static Set<String> relatedTypes(ContextGraph graph, SymbolNode anchor, boolean dependencies) {
        String typeId = anchor.isType() ? anchor.id() : declaring(anchor.id());
        Set<String> types = new LinkedHashSet<>();
        types.add(typeId);
        for (SymbolEdge edge : graph.edges()) {
            if (edge.kind() == EdgeKind.IMPLEMENTS) {
                if (edge.from().equals(typeId) || edge.to().equals(typeId)) {
                    types.add(edge.from());
                    types.add(edge.to());
                }
            }
            if (!dependencies) {
                continue;
            }
            if ((edge.kind() == EdgeKind.CALLS || edge.kind() == EdgeKind.USES_TYPE || edge.kind() == EdgeKind.WIRES)
                    && (edge.from().equals(typeId) || edge.from().startsWith(typeId + "#"))) {
                types.add(declaring(edge.to()));
            }
        }
        return types;
    }

    private static Set<String> callers(ContextGraph graph, SymbolNode anchor) {
        String typeId = anchor.isType() ? anchor.id() : declaring(anchor.id());
        Set<String> types = new LinkedHashSet<>();
        for (SymbolEdge edge : graph.edgesOf(EdgeKind.CALLS)) {
            if (declaring(edge.to()).equals(typeId)) {
                types.add(declaring(edge.from()));
            }
        }
        return types;
    }

    private static Set<String> callChain(ContextGraph graph, SymbolNode anchor) {
        String typeId = anchor.isType() ? anchor.id() : declaring(anchor.id());
        Set<String> types = new LinkedHashSet<>();
        types.add(typeId);
        ArrayDeque<String> methods = new ArrayDeque<>();
        for (SymbolNode node : graph.nodes()) {
            if ((node.kind() == NodeKind.METHOD || node.kind() == NodeKind.CONSTRUCTOR)
                    && node.id().startsWith(typeId + "#")) {
                methods.add(node.id());
            }
        }
        for (SymbolEdge edge : graph.edgesOf(EdgeKind.CALLS)) {
            if (declaring(edge.to()).equals(typeId)) {
                methods.add(edge.from());
            }
        }
        Set<String> seen = new LinkedHashSet<>();
        int depth = 0;
        // Six hops covers a typical controller-to-repository path without pulling in the whole module.
        while (!methods.isEmpty() && depth < 6) {
            int level = methods.size();
            for (int i = 0; i < level; i++) {
                String method = methods.removeFirst();
                if (!seen.add(method)) {
                    continue;
                }
                types.add(declaring(method));
                for (SymbolEdge edge : graph.edgesOf(EdgeKind.CALLS)) {
                    if (edge.from().equals(method)) {
                        methods.add(edge.to());
                    } else if (edge.to().equals(method)) {
                        methods.add(edge.from());
                    }
                }
            }
            depth++;
        }
        return types;
    }

    private static List<String> signatureBlocks(
            ContextGraph graph,
            Set<String> typeIds,
            Map<String, Double> scores,
            boolean contractsOnly
    ) {
        List<String> ids = new ArrayList<>(typeIds);
        ids.sort(Comparator.comparingDouble((String id) -> scores.getOrDefault(id, 0d)).reversed().thenComparing(id -> id));
        // The highest-ranked type keeps private members. Collaborators contribute only their public contract.
        String focalTypeId = ids.isEmpty() ? null : ids.get(0);
        List<String> blocks = new ArrayList<>();
        for (String typeId : ids) {
            String rendered = signatures(graph, typeId, scores, contractsOnly, focalTypeId);
            if (!rendered.isBlank() && !"None.\n".equals(rendered)) {
                blocks.add(rendered);
            }
        }
        return blocks;
    }

    private static String signatures(
            ContextGraph graph,
            String typeId,
            Map<String, Double> scores,
            boolean contractsOnly,
            String focalTypeId
    ) {
        SymbolNode type = graph.findById(typeId).orElse(null);
        if (type == null || !type.isType() || type.external()) {
            return "None.\n";
        }
        StringBuilder out = new StringBuilder();
        out.append("### `").append(type.qualifiedName()).append("`\n\n");
        out.append(type.signature()).append("\n\n");
        List<SymbolNode> methods = new ArrayList<>();
        for (SymbolNode node : graph.nodes()) {
            if ((node.kind() == NodeKind.METHOD || node.kind() == NodeKind.CONSTRUCTOR)
                    && node.id().startsWith(type.id() + "#")) {
                methods.add(node);
            }
        }
        methods.sort(rankOrder(scores));
        for (SymbolNode method : methods) {
            // Collaborators contribute only their public contract. The highest-ranked type keeps private members too.
            if (contractsOnly && method.visibility() != Visibility.PUBLIC && method.visibility() != Visibility.PROTECTED
                    && (focalTypeId == null || !method.id().startsWith(focalTypeId + "#"))) {
                continue;
            }
            out.append("- `").append(method.signature()).append("`\n");
        }
        out.append('\n');
        return out.toString();
    }

    private static String typeHeading(SymbolNode type) {
        if (type == null) {
            return "None.\n";
        }
        return "### `" + type.qualifiedName() + "`\n\n" + type.signature() + "\n";
    }

    private static SymbolNode declaringNode(ContextGraph graph, SymbolNode anchor) {
        if (anchor.isType()) {
            return anchor;
        }
        return graph.findById(declaring(anchor.id())).orElse(anchor);
    }

    private static String sourceOf(Path root, ContextGraph graph, SymbolNode anchor) throws IOException {
        SymbolNode type = declaringNode(graph, anchor);
        if (type.file() == null || !type.file().endsWith(".java")) {
            return "";
        }
        Path path = root.resolve(type.file());
        if (!Files.isRegularFile(path)) {
            return "";
        }
        return Files.readString(path, StandardCharsets.UTF_8);
    }

    private static String testSources(Path root, ContextGraph graph, SymbolNode anchor) throws IOException {
        String simple = declaringNode(graph, anchor).name();
        StringBuilder out = new StringBuilder();
        List<Path> files = new ArrayList<>();
        for (SymbolNode node : graph.nodes()) {
            if (node.file() == null || !node.file().contains("src/test/java") || !node.file().endsWith(".java")) {
                continue;
            }
            if (node.file().contains(simple) || node.name().contains(simple)) {
                files.add(root.resolve(node.file()));
            }
        }
        files.sort(Comparator.comparing(Path::toString));
        Set<Path> seen = new LinkedHashSet<>();
        for (Path file : files) {
            if (!seen.add(file) || !Files.isRegularFile(file)) {
                continue;
            }
            out.append("// file: ").append(PortablePaths.unix(root.relativize(file))).append('\n');
            out.append(Files.readString(file, StandardCharsets.UTF_8)).append("\n\n");
        }
        return out.toString();
    }

    private static List<Path> mainSources(Path root, ContextGraph graph, String module) {
        Set<Path> files = new LinkedHashSet<>();
        for (SymbolNode node : graph.nodes()) {
            if (!module.equals(node.module()) || node.file() == null || !node.file().contains("src/main/java")
                    || !node.file().endsWith(".java")) {
                continue;
            }
            files.add(root.resolve(node.file()).normalize());
        }
        List<Path> sorted = new ArrayList<>(files);
        sorted.sort(Comparator.comparing(path -> PortablePaths.unix(root.relativize(path))));
        return sorted;
    }

    private static String readFiles(List<Path> files, Path root) throws IOException {
        StringBuilder naive = new StringBuilder();
        for (Path file : files) {
            if (!Files.isRegularFile(file)) {
                continue;
            }
            naive.append("// file: ").append(PortablePaths.unix(root.relativize(file))).append('\n');
            naive.append(Files.readString(file, StandardCharsets.UTF_8)).append("\n\n");
        }
        return naive.toString();
    }

    private static String pack(List<String> blocks, TokenCounter counter, int budget, SliceTask task, String target) {
        String body = "";
        for (String block : blocks) {
            if (block == null || block.isBlank()) {
                continue;
            }
            String next = join(body, block);
            if (countDocument(next, counter, budget, task, target) <= budget) {
                body = next;
                continue;
            }
            // Earlier sections stay whole. Only the section that crosses the budget is shortened, and packing then stops
            // so a later, lower-priority section cannot jump ahead of it.
            String partial = fitBlock(body, block, counter, budget, task, target);
            if (!partial.isBlank()) {
                body = join(body, partial);
            }
            break;
        }
        while (!body.isEmpty() && countDocument(body, counter, budget, task, target) > budget) {
            int cut = body.lastIndexOf('\n');
            if (cut < 0) {
                body = "";
                break;
            }
            body = body.substring(0, cut);
        }
        String document = document(body, counter, budget, task, target);
        if (counter.count(document) > budget) {
            document = fitText(document, counter, budget);
        }
        return document;
    }

    private static String fitBlock(
            String body,
            String block,
            TokenCounter counter,
            int budget,
            SliceTask task,
            String target
    ) {
        String[] lines = block.split("\n", -1);
        int low = 1;
        int high = lines.length;
        String best = "";
        while (low <= high) {
            int mid = (low + high) >>> 1;
            String partial = String.join("\n", java.util.Arrays.copyOf(lines, mid)).stripTrailing();
            if (partial.isBlank()) {
                low = mid + 1;
                continue;
            }
            if (countDocument(join(body, partial), counter, budget, task, target) <= budget) {
                best = partial;
                low = mid + 1;
            } else {
                high = mid - 1;
            }
        }
        return best;
    }

    private static int countDocument(String body, TokenCounter counter, int budget, SliceTask task, String target) {
        return counter.count(document(body, counter, budget, task, target));
    }

    private static String document(String body, TokenCounter counter, int budget, SliceTask task, String target) {
        int tokens = 0;
        String text = header(counter.name(), task, target, budget, 0) + body;
        // The header prints the token count of the document that contains the header, so the count can change
        // when the number of digits changes. A few recounts are enough for it to stabilize.
        for (int attempt = 0; attempt < 4; attempt++) {
            tokens = counter.count(text);
            String updated = header(counter.name(), task, target, budget, tokens) + body;
            if (updated.equals(text)) {
                return updated;
            }
            text = updated;
        }
        return text;
    }

    private static String join(String body, String block) {
        if (body == null || body.isBlank()) {
            return block;
        }
        return body + "\n" + block;
    }

    private static String header(String encoding, SliceTask task, String target, int budget, int tokens) {
        return "# Slice\n\n"
                + "Task: " + task.label() + ". Target: `" + target + "`.\n\n"
                + "Encoding: " + encoding + " (jtokkit). Budget: " + budget
                + ". Context tokens served: " + tokens + ".\n\n";
    }

    private static String fitText(String text, TokenCounter counter, int budget) {
        if (budget <= 0) {
            return "";
        }
        List<String> lines = new ArrayList<>(List.of(text.split("\n", -1)));
        while (lines.size() > 1 && counter.count(String.join("\n", lines)) > budget) {
            lines.remove(lines.size() - 1);
        }
        String trimmed = String.join("\n", lines);
        if (counter.count(trimmed) <= budget) {
            return trimmed;
        }
        int low = 0;
        int high = trimmed.length();
        String best = "";
        while (low <= high) {
            int mid = (low + high) >>> 1;
            String candidate = trimmed.substring(0, mid);
            if (counter.count(candidate) <= budget) {
                best = candidate;
                low = mid + 1;
            } else {
                high = mid - 1;
            }
        }
        return best;
    }

    private static Comparator<SymbolNode> rankOrder(Map<String, Double> scores) {
        return Comparator.comparingDouble((SymbolNode node) -> scores.getOrDefault(node.id(), 0d)).reversed()
                .thenComparing(SymbolNode::id);
    }

    private static String targetLabel(SymbolNode anchor, String module) {
        return anchor == null ? module : anchor.qualifiedName();
    }

    private static String declaring(String memberId) {
        int hash = memberId.indexOf('#');
        int pipe = memberId.indexOf('|');
        int end = hash < 0 ? memberId.length() : hash;
        if (pipe >= 0 && pipe < end) {
            end = pipe;
        }
        return memberId.substring(0, end);
    }

}
