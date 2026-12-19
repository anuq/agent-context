package dev.agentcontext.framework;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Packs annotation attributes next to the type name so the cache can keep them
 * without a second source pass. The published form is {@code name(key=value)}.
 * The cached form uses unit-separator characters, so an attribute value may contain
 * commas or parentheses without being split incorrectly.
 */
public final class AnnotationValues {
    // Control characters that cannot appear in a Java annotation name or in the attribute text this parser stores.
    private static final char SEP = '\u001f';
    private static final char PAIR = '\u001e';

    private AnnotationValues() {
    }

    public static String pack(String name, Map<String, String> attributes) {
        String typeName = name == null ? "" : name;
        if (attributes == null || attributes.isEmpty()) {
            return typeName;
        }
        List<String> keys = new ArrayList<>(attributes.keySet());
        keys.sort(String::compareTo);
        StringBuilder packed = new StringBuilder(typeName).append(SEP);
        for (int i = 0; i < keys.size(); i++) {
            if (i > 0) {
                packed.append(PAIR);
            }
            String value = attributes.get(keys.get(i));
            packed.append(keys.get(i)).append('=').append(value == null ? "" : value);
        }
        return packed.toString();
    }

    public static String name(String stored) {
        if (stored == null || stored.isEmpty()) {
            return "";
        }
        int cut = stored.length();
        int separator = stored.indexOf(SEP);
        int parenthesis = stored.indexOf('(');
        if (separator >= 0) {
            cut = Math.min(cut, separator);
        }
        if (parenthesis >= 0) {
            cut = Math.min(cut, parenthesis);
        }
        return stored.substring(0, cut);
    }

    public static Map<String, String> attributes(String stored) {
        if (stored == null) {
            return Map.of();
        }
        int separator = stored.indexOf(SEP);
        if (separator >= 0) {
            return split(stored.substring(separator + 1), String.valueOf(PAIR));
        }
        int parenthesis = stored.indexOf('(');
        if (parenthesis >= 0 && stored.endsWith(")")) {
            // Older or display-form annotations use name(key=value, key=value).
            return split(stored.substring(parenthesis + 1, stored.length() - 1), ", ");
        }
        return Map.of();
    }

    public static String display(String stored) {
        String typeName = name(stored);
        Map<String, String> values = attributes(stored);
        if (values.isEmpty()) {
            return typeName;
        }
        List<String> keys = new ArrayList<>(values.keySet());
        keys.sort(String::compareTo);
        StringBuilder body = new StringBuilder();
        for (String key : keys) {
            if (!body.isEmpty()) {
                body.append(", ");
            }
            body.append(key).append('=').append(values.get(key));
        }
        return typeName + "(" + body + ")";
    }

    public static String simple(String stored) {
        String typeName = name(stored);
        int dot = typeName.lastIndexOf('.');
        return dot < 0 ? typeName : typeName.substring(dot + 1);
    }

    private static Map<String, String> split(String body, String separator) {
        Map<String, String> values = new LinkedHashMap<>();
        if (body == null || body.isBlank()) {
            return values;
        }
        for (String pair : body.split(java.util.regex.Pattern.quote(separator), -1)) {
            int equals = pair.indexOf('=');
            if (equals <= 0) {
                continue;
            }
            values.put(pair.substring(0, equals).trim(), pair.substring(equals + 1).trim());
        }
        return values;
    }
}
