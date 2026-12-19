package dev.agentcontext.render;

import dev.agentcontext.model.ContextGraph;
import dev.agentcontext.model.NodeKind;
import dev.agentcontext.model.SymbolNode;
import dev.agentcontext.rank.PageRanker;
import dev.agentcontext.rank.RankQuery;
import dev.agentcontext.rank.Ranker;
import dev.agentcontext.resolve.Names;
import dev.agentcontext.token.TokenCounter;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Aider-style outline: rank symbols, then keep the largest prefix that fits the token budget.
 * Rendering order is structural (module, file, source order), not rank order.
 * Rank decides which symbols survive. The outline is then rewritten in source order so a small
 * rank change does not reshuffle the whole file.
 */
public final class RepoMapRenderer {
    private RepoMapRenderer() {
    }

    public static String render(ContextGraph graph, TokenCounter counter, int budget) {
        return render(graph, counter, budget, new PageRanker());
    }

    static String render(ContextGraph graph, TokenCounter counter, int budget, Ranker ranker) {
        Map<String, Double> scores = ranker.score(graph, RankQuery.global());
        List<SymbolNode> ranked = graph.nodes().stream()
                .filter(node -> !node.external())
                .filter(node -> scores.containsKey(node.id()))
                .filter(node -> node.kind().isType() || node.kind() == NodeKind.METHOD
                        || node.kind() == NodeKind.CONSTRUCTOR || node.kind() == NodeKind.FIELD
                        || node.kind().isResource()
                        || (node.kind() == NodeKind.TABLE && node.id().startsWith("sql-table:")))
                .sorted(Comparator.comparingDouble((SymbolNode node) -> scores.getOrDefault(node.id(), 0d)).reversed()
                        .thenComparing(SymbolNode::id))
                .toList();
        int best = 0;
        String bestText = compose(graph, List.of(), counter, budget);
        if (counter.count(bestText) > budget) {
            // Even an empty outline can exceed a tiny budget. Return the header rather than an empty string.
            return bestText;
        }
        // Binary search the longest ranked prefix whose rendered outline still fits the budget.
        int low = 1;
        int high = ranked.size();
        while (low <= high) {
            int mid = (low + high) >>> 1;
            String text = compose(graph, ranked.subList(0, mid), counter, budget);
            if (counter.count(text) <= budget) {
                best = mid;
                bestText = text;
                low = mid + 1;
            } else {
                high = mid - 1;
            }
        }
        return bestText;
    }

    private static String compose(ContextGraph graph, List<SymbolNode> selected, TokenCounter counter, int budget) {
        String body = body(graph, selected);
        String draft = header(counter.name(), budget, 0) + body;
        int tokens = counter.count(draft);
        String text = header(counter.name(), budget, tokens) + body;
        int recounted = counter.count(text);
        if (recounted != tokens) {
            // Writing the count into the header can change the count. One correction is enough for the digit width used here.
            text = header(counter.name(), budget, recounted) + body;
        }
        return text;
    }

    private static String header(String encoding, int budget, int tokens) {
        return "# Repository map\n\n"
                + "Encoding: " + encoding + " (jtokkit). Budget: " + budget
                + ". Context tokens served: " + tokens + ".\n\n";
    }

    private static String body(ContextGraph graph, List<SymbolNode> selected) {
        Map<String, SymbolNode> byId = new LinkedHashMap<>();
        for (SymbolNode node : graph.nodes()) {
            byId.put(node.id(), node);
        }
        Map<String, List<SymbolNode>> byFile = groupByFile(selected, byId);
        List<String> files = new ArrayList<>(byFile.keySet());
        files.sort(String::compareTo);
        StringBuilder out = new StringBuilder();
        String currentModule = null;
        for (String file : files) {
            currentModule = appendFile(out, file, byFile.get(file), byId, currentModule);
        }
        return out.toString();
    }

    private static Map<String, List<SymbolNode>> groupByFile(List<SymbolNode> selected, Map<String, SymbolNode> byId) {
        Map<String, List<SymbolNode>> byFile = new LinkedHashMap<>();
        for (SymbolNode node : selected) {
            String file = displayFile(node, byId);
            if (file == null) {
                file = "(unknown)";
            }
            byFile.computeIfAbsent(file, ignored -> new ArrayList<>()).add(node);
        }
        return byFile;
    }

    private static String appendFile(
            StringBuilder out,
            String file,
            List<SymbolNode> nodes,
            Map<String, SymbolNode> byId,
            String currentModule
    ) {
        String module = moduleOf(nodes);
        if (!module.equals(currentModule)) {
            currentModule = module;
            out.append("## module `").append(module).append("`\n\n");
        }
        out.append("### `").append(file).append("`\n\n");
        Map<String, List<SymbolNode>> byType = new LinkedHashMap<>();
        for (SymbolNode node : nodes) {
            String typeId = outlineId(node);
            byType.computeIfAbsent(typeId, ignored -> new ArrayList<>()).add(node);
        }
        List<String> typeIds = new ArrayList<>(byType.keySet());
        typeIds.sort(Comparator.comparingInt((String id) -> lineOf(id, byId, byType)).thenComparing(id -> id));
        for (String typeId : typeIds) {
            appendType(out, typeId, byType.get(typeId), byId);
        }
        out.append('\n');
        return currentModule;
    }

    private static void appendType(
            StringBuilder out,
            String typeId,
            List<SymbolNode> nodes,
            Map<String, SymbolNode> byId
    ) {
        SymbolNode type = byId.get(typeId);
        List<SymbolNode> members = new ArrayList<>();
        boolean typeSelected = false;
        for (SymbolNode node : nodes) {
            if (node.isType() || node.kind().isResource()
                    || (node.kind() == NodeKind.TABLE && node.id().startsWith("sql-table:"))) {
                typeSelected = true;
            } else {
                members.add(node);
            }
        }
        if (type != null) {
            out.append("- ").append(type.signature());
            if (!type.annotations().isEmpty()) {
                for (String annotation : type.annotations()) {
                    out.append(" @").append(Names.simple(annotation));
                }
            }
            out.append('\n');
        } else if (!typeSelected) {
            out.append("- `").append(typeId).append("`\n");
        }
        members.sort(Comparator.comparingInt(SymbolNode::line).thenComparing(SymbolNode::signature));
        for (SymbolNode member : members) {
            out.append("  - ").append(member.signature()).append('\n');
        }
    }

    private static String displayFile(SymbolNode node, Map<String, SymbolNode> byId) {
        String file = node.file();
        String typeId = node.isType() ? node.id() : declaringType(node.id());
        if (file != null && file.endsWith(".class")) {
            // Nested types compile to Outer$Inner.class. Show them under the outer .java file when that source was indexed.
            int dollar = typeId.indexOf('$');
            if (dollar > 0) {
                SymbolNode outer = byId.get(typeId.substring(0, dollar));
                if (outer != null && outer.file() != null && outer.file().endsWith(".java")) {
                    return outer.file();
                }
            }
        }
        return file;
    }

    private static String outlineId(SymbolNode node) {
        if (node.isType() || node.kind().isResource()
                || (node.kind() == NodeKind.TABLE && node.id().startsWith("sql-table:"))) {
            return node.id();
        }
        return declaringType(node.id());
    }

    private static String declaringType(String id) {
        int hash = id.indexOf('#');
        return hash < 0 ? id : id.substring(0, hash);
    }

    private static String moduleOf(List<SymbolNode> nodes) {
        for (SymbolNode node : nodes) {
            if (node.module() != null && !node.module().isBlank()) {
                return node.module();
            }
        }
        return "(none)";
    }

    private static int lineOf(String typeId, Map<String, SymbolNode> byId, Map<String, List<SymbolNode>> byType) {
        SymbolNode type = byId.get(typeId);
        if (type != null) {
            return type.line();
        }
        return byType.get(typeId).stream().mapToInt(SymbolNode::line).min().orElse(0);
    }
}
