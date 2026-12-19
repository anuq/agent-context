package dev.agentcontext.slice;

public record Slice(
        String targetId,
        String task,
        int budget,
        int tokensServed,
        int naiveTokens,
        String markdown
) {
    public int tokensSaved() {
        return Math.max(0, naiveTokens - tokensServed);
    }
}
