package dev.agentcontext.parse;

import java.util.Locale;

/**
 * Detects config keys whose values must never be written into {@code .context/}.
 * ConfigParser already drops every value. A match here only adds a {@code redacted} marker.
 */
public final class SensitiveKeys {
    private SensitiveKeys() {
    }

    public static boolean matches(String key) {
        if (key == null || key.isBlank()) {
            return false;
        }
        String normalized = key.toLowerCase(Locale.ROOT).replace('_', '-');
        // These fragments are distinctive enough to match anywhere in the key, including apiKey and db_password.
        if (contains(normalized, "password")
                || contains(normalized, "secret")
                || contains(normalized, "token")
                || contains(normalized, "apikey")
                || contains(normalized, "api-key")
                || contains(normalized, "credential")
                || contains(normalized, "private-key")
                || contains(normalized, "passphrase")) {
            return true;
        }
        // auth is matched as a whole segment. A substring match would also flag keys such as author.
        for (String segment : normalized.split("[^a-z0-9]+")) {
            if (segment.equals("auth")
                    || segment.equals("oauth")
                    || segment.equals("authorization")
                    || segment.equals("authentication")) {
                return true;
            }
        }
        return false;
    }

    private static boolean contains(String key, String pattern) {
        return key.contains(pattern);
    }
}
