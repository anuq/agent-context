package dev.agentcontext.token;

import com.knuddels.jtokkit.Encodings;
import com.knuddels.jtokkit.api.Encoding;
import com.knuddels.jtokkit.api.EncodingType;

/**
 * Counts context tokens with jtokkit. These are tokens served to a coding agent,
 * not billed IDE session tokens.
 */
public final class TokenCounter {
    private final Encoding encoding;
    private final String name;

    private TokenCounter(Encoding encoding, String name) {
        this.encoding = encoding;
        this.name = name;
    }

    public static TokenCounter of(String encodingName) {
        EncodingType type = switch (encodingName) {
            case "o200k_base" -> EncodingType.O200K_BASE;
            case "cl100k_base" -> EncodingType.CL100K_BASE;
            default -> throw new IllegalArgumentException(
                    "Unsupported tokenizer encoding '" + encodingName + "'. Use o200k_base or cl100k_base.");
        };
        Encoding encoding = Encodings.newDefaultEncodingRegistry().getEncoding(type);
        return new TokenCounter(encoding, type.getName());
    }

    public String name() {
        return name;
    }

    public int count(String text) {
        if (text == null || text.isEmpty()) {
            return 0;
        }
        return encoding.countTokens(text);
    }
}
