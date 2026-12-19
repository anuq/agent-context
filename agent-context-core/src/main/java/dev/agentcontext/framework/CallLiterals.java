package dev.agentcontext.framework;

import java.util.List;

final class CallLiterals {
    private CallLiterals() {
    }

    static String first(List<String> literals) {
        if (literals == null) {
            return null;
        }
        for (String literal : literals) {
            if (literal != null && !literal.isBlank()) {
                return literal;
            }
        }
        return null;
    }
}
