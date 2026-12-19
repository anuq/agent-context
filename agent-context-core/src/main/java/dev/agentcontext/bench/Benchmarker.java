package dev.agentcontext.bench;

import dev.agentcontext.framework.AnnotationValues;
import dev.agentcontext.model.ContextGraph;
import dev.agentcontext.model.EdgeKind;
import dev.agentcontext.model.NodeKind;
import dev.agentcontext.model.SymbolEdge;
import dev.agentcontext.model.SymbolNode;
import dev.agentcontext.model.Visibility;
import dev.agentcontext.slice.Slice;
import dev.agentcontext.slice.SliceTask;
import dev.agentcontext.slice.Slicer;
import dev.agentcontext.token.TokenCounter;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Compares naive source context with graph context.
 * Every figure is context tokens served, not billed IDE session tokens.
 */
public final class Benchmarker {
    private Benchmarker() {
    }

    public static BenchmarkReport run(
            Path repositoryRoot,
            ContextGraph graph,
            Map<String, String> moduleSummaries,
            TokenCounter counter,
            int budget
    ) throws IOException {
        List<BenchmarkReport.TaskResult> tasks = new ArrayList<>();
        SymbolNode service = focalService(graph);
        SymbolNode controller = controller(graph, service);
        String documentedModule = largestModule(graph);
        if (service != null) {
            tasks.add(fromSlice(
                    "Unit test generation for " + service.name(),
                    Slicer.slice(repositoryRoot, graph, moduleSummaries, service.id(), SliceTask.TESTS, budget, counter)
            ));
        }
        if (controller != null) {
            tasks.add(fromSlice(
                    "Trace request flow for " + controller.name(),
                    Slicer.slice(repositoryRoot, graph, moduleSummaries, controller.id(), SliceTask.TRACE, budget, counter)
            ));
        }
        if (documentedModule != null) {
            tasks.add(fromSlice(
                    "Document module " + documentedModule,
                    Slicer.slice(repositoryRoot, graph, moduleSummaries, documentedModule, SliceTask.DOCS, budget, counter)
            ));
        }
        String markdown = render(counter.name(), tasks);
        return new BenchmarkReport(counter.name(), markdown, tasks);
    }

    private static BenchmarkReport.TaskResult fromSlice(String name, Slice slice) {
        return new BenchmarkReport.TaskResult(
                name,
                slice.naiveTokens(),
                slice.tokensServed(),
                savings(slice.naiveTokens(), slice.tokensServed())
        );
    }

    public static String savings(int naiveTokens, int graphTokens) {
        if (naiveTokens <= 0) {
            return "0.0%";
        }
        double percent = (naiveTokens - graphTokens) * 100.0 / naiveTokens;
        return String.format(Locale.US, "%.1f%%", percent);
    }

    public static String render(String encoding, List<BenchmarkReport.TaskResult> tasks) {
        StringBuilder out = new StringBuilder();
        out.append("# Context token savings\n\n");
        out.append("Tokenizer: `").append(encoding).append("` (jtokkit). ");
        out.append("Figures are **context tokens served** to a coding agent, not billed IDE session tokens.\n\n");
        out.append("| Task | Naive context tokens served | Graph context tokens served | Savings |\n");
        out.append("| --- | ---: | ---: | ---: |\n");
        for (BenchmarkReport.TaskResult task : tasks) {
            out.append("| ").append(task.name()).append(" | ")
                    .append(task.naiveTokens()).append(" | ")
                    .append(task.graphTokens()).append(" | ")
                    .append(task.savings()).append(" |\n");
        }
        out.append("\nNaive context is the full `src/main/java` of the module.\n");
        out.append("Graph context is a Personalized PageRank slice packed to the token budget.\n");
        return out.toString();
    }

    private static SymbolNode focalService(ContextGraph graph) {
        return graph.nodes().stream()
                .filter(node -> !node.external() && node.kind() == NodeKind.CLASS)
                .filter(node -> node.name().endsWith("ServiceImpl"))
                .min(Comparator.comparingInt((SymbolNode node) -> -outgoing(graph, node.id())).thenComparing(SymbolNode::id))
                .orElseGet(() -> graph.nodes().stream()
                        .filter(node -> !node.external() && node.kind() == NodeKind.CLASS && node.visibility() == Visibility.PUBLIC)
                        .min(Comparator.comparing(SymbolNode::id))
                        .orElse(null));
    }

    private static SymbolNode controller(ContextGraph graph, SymbolNode fallback) {
        return graph.nodes().stream()
                .filter(node -> !node.external() && node.isType())
                .filter(node -> node.annotations().stream().anyMatch(annotation -> {
                    String simple = AnnotationValues.simple(annotation);
                    return simple.equals("RestController") || simple.equals("Controller");
                }))
                .min(Comparator.comparing(SymbolNode::id))
                .orElse(fallback);
    }

    private static String largestModule(ContextGraph graph) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (SymbolNode node : graph.nodes()) {
            if (node.external() || node.file() == null || !node.file().contains("src/main/java")) {
                continue;
            }
            counts.merge(node.module(), 1, Integer::sum);
        }
        return counts.entrySet().stream()
                .min(Comparator.<Map.Entry<String, Integer>>comparingInt(entry -> -entry.getValue()).thenComparing(Map.Entry::getKey))
                .map(Map.Entry::getKey)
                .orElseGet(() -> graph.modules().isEmpty() ? null : graph.modules().get(0).name());
    }

    private static int outgoing(ContextGraph graph, String typeId) {
        int count = 0;
        for (SymbolEdge edge : graph.edgesOf(EdgeKind.CALLS)) {
            if (edge.from().startsWith(typeId + "#")) {
                count++;
            }
        }
        return count;
    }
}
