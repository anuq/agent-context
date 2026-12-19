package dev.agentcontext.rank;

import dev.agentcontext.model.ContextGraph;

import java.util.Map;

/**
 * Scores symbol ids. Higher is more important.
 * Phase 2 replaces {@link dev.agentcontext.rank.PageRanker} with personalized PageRank
 * that restarts from {@link RankQuery} seeds.
 */
public interface Ranker {
    Map<String, Double> score(ContextGraph graph, RankQuery query);
}
