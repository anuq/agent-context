package dev.agentcontext.rank;

import dev.agentcontext.framework.AnnotationValues;
import dev.agentcontext.model.ContextGraph;
import dev.agentcontext.model.EdgeKind;
import dev.agentcontext.model.NodeKind;
import dev.agentcontext.model.SymbolEdge;
import dev.agentcontext.model.SymbolNode;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Deterministic PageRank over project types and members.
 * Edge accumulation follows a sorted node order so repeated builds do not reshuffle ties.
 * Rank edges are unweighted: each outgoing edge carries an equal share of the source score.
 * Importance differs in the restart vector instead. Public types, framework stereotypes,
 * and slice seeds receive more of the probability that PageRank jumps back to.
 */
public final class PageRanker implements Ranker {
    // 85% of the score follows edges; 15% restarts from the personalization vector. This is the usual PageRank split.
    private static final double DAMPING = 0.85;
    // A fixed count keeps the result deterministic. 25 passes is enough for these graphs to settle.
    private static final int ITERATIONS = 25;
    // Structural edges such as CONTAINS and DECLARED_IN are omitted. Otherwise packages and files would outrank the symbols they hold.
    private static final Set<EdgeKind> RANK_EDGES = Set.of(
            EdgeKind.CALLS,
            EdgeKind.USES_TYPE,
            EdgeKind.IMPLEMENTS,
            EdgeKind.EXTENDS,
            EdgeKind.OVERRIDES,
            EdgeKind.EXPOSES,
            EdgeKind.INVOKES,
            EdgeKind.CONSUMES,
            EdgeKind.PRODUCES,
            EdgeKind.PERSISTS,
            EdgeKind.WIRES,
            EdgeKind.TESTS,
            EdgeKind.CONFIGURES
    );

    @Override
    public Map<String, Double> score(ContextGraph graph, RankQuery query) {
        List<SymbolNode> nodes = graph.nodes().stream()
                .filter(node -> !node.external())
                .filter(node -> node.kind().isType() || node.kind() == NodeKind.METHOD
                        || node.kind() == NodeKind.CONSTRUCTOR || node.kind() == NodeKind.FIELD
                        || node.kind() == NodeKind.ENDPOINT || node.kind() == NodeKind.CLIENT
                        || node.kind() == NodeKind.TOPIC || node.kind() == NodeKind.TABLE
                        || node.kind().isResource()
                        || (node.kind() == NodeKind.TABLE && node.id().startsWith("sql-table:")))
                .sorted(Comparator.comparing(SymbolNode::id))
                .toList();
        int count = nodes.size();
        Map<String, Double> scores = new LinkedHashMap<>();
        if (count == 0) {
            return scores;
        }
        Map<String, Integer> index = new LinkedHashMap<>();
        for (int i = 0; i < count; i++) {
            index.put(nodes.get(i).id(), i);
        }
        List<List<Integer>> incoming = new ArrayList<>();
        int[] outgoing = new int[count];
        for (int i = 0; i < count; i++) {
            incoming.add(new ArrayList<>());
        }
        List<SymbolEdge> edges = new ArrayList<>(graph.edges());
        edges.sort(SymbolEdge.ORDER);
        for (SymbolEdge edge : edges) {
            if (!RANK_EDGES.contains(edge.kind())) {
                continue;
            }
            Integer from = index.get(edge.from());
            Integer to = index.get(edge.to());
            if (from == null || to == null || from.equals(to)) {
                continue;
            }
            incoming.get(to).add(from);
            outgoing[from]++;
        }
        double[] personalization = new double[count];
        double weightSum = 0;
        Set<String> seeds = Set.copyOf(query.seedNodeIds());
        for (int i = 0; i < count; i++) {
            personalization[i] = weight(nodes.get(i), seeds);
            weightSum += personalization[i];
        }
        if (weightSum == 0) {
            // No node received a weight. Fall back to a uniform restart so the iteration still has somewhere to go.
            Arrays.fill(personalization, 1.0 / count);
        } else {
            for (int i = 0; i < count; i++) {
                personalization[i] /= weightSum;
            }
        }
        double[] rank = Arrays.copyOf(personalization, count);
        for (int iteration = 0; iteration < ITERATIONS; iteration++) {
            double[] next = new double[count];
            double dangling = 0;
            for (int i = 0; i < count; i++) {
                if (outgoing[i] == 0) {
                    // A node with no rank edges cannot pass its score onward. That mass is redistributed below.
                    dangling += rank[i];
                }
            }
            for (int i = 0; i < count; i++) {
                double incomingSum = 0;
                for (int source : incoming.get(i)) {
                    incomingSum += rank[source] / outgoing[source];
                }
                // Restart, plus score arriving on edges, plus the dangling mass shared by the same personalization weights.
                next[i] = (1 - DAMPING) * personalization[i] + DAMPING * (incomingSum + dangling * personalization[i]);
            }
            rank = next;
        }
        for (int i = 0; i < count; i++) {
            // Round away tiny floating-point noise so two builds of the same graph rank ties in the same order.
            scores.put(nodes.get(i).id(), Math.rint(rank[i] * 1_000_000_000_000d) / 1_000_000_000_000d);
        }
        return scores;
    }

    private static double weight(SymbolNode node, Set<String> seeds) {
        double visibility = switch (node.visibility()) {
            case PUBLIC -> 4;
            case PROTECTED -> 2;
            case PACKAGE -> 1;
            case PRIVATE -> 0.4;
        };
        double kind = switch (node.kind()) {
            case INTERFACE -> 3;
            case CLASS, RECORD, ENUM, ANNOTATION_TYPE -> 2;
            case CONSTRUCTOR, METHOD -> 1;
            case ENDPOINT, CLIENT -> 2.5;
            case TOPIC, TABLE -> 2;
            case FIELD -> 0.35;
            default -> 0.2;
        };
        double score = visibility * kind;
        for (String annotation : node.annotations()) {
            String simple = AnnotationValues.simple(annotation);
            if (simple.equals("RestController") || simple.equals("Controller")
                    || simple.equals("Service") || simple.equals("Repository")
                    || simple.equals("Component")) {
                score += 8;
            }
        }
        if (seeds.contains(node.id())) {
            // Slice seeds dominate the restart vector so the walk stays near the requested type.
            score += 50;
        }
        return score;
    }
}
