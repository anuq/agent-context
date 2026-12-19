package dev.agentcontext.resolve;

public final class Names {
    private Names() {
    }

    public static boolean isPrimitive(String type) {
        return switch (type) {
            case "void", "boolean", "byte", "short", "int", "long", "char", "float", "double" -> true;
            default -> false;
        };
    }

    /** Last segment of a dotted name. Unlike {@link #simple}, this does not treat {@code $} as a separator. */
    public static String leaf(String name) {
        if (name == null || name.isBlank()) {
            return "";
        }
        int dot = name.lastIndexOf('.');
        return dot < 0 ? name : name.substring(dot + 1);
    }

    public static String simple(String typeName) {
        if (typeName == null || typeName.isBlank()) {
            return "";
        }
        int dims = 0;
        String name = typeName;
        while (name.endsWith("[]")) {
            dims++;
            name = name.substring(0, name.length() - 2);
        }
        int cut = Math.max(name.lastIndexOf('.'), name.lastIndexOf('$'));
        String simple = cut < 0 ? name : name.substring(cut + 1);
        return simple + "[]".repeat(dims);
    }

    public static String packageOf(String binaryFqn) {
        if (binaryFqn == null || binaryFqn.isBlank()) {
            return "";
        }
        // Nested types are pkg.Outer$Inner. The package is taken from the outermost type only.
        int dollar = binaryFqn.indexOf('$');
        String top = dollar < 0 ? binaryFqn : binaryFqn.substring(0, dollar);
        int dot = top.lastIndexOf('.');
        return dot < 0 ? "" : top.substring(0, dot);
    }

    public static String outerType(String binaryFqn) {
        if (binaryFqn == null) {
            return null;
        }
        int dollar = binaryFqn.lastIndexOf('$');
        return dollar < 0 ? null : binaryFqn.substring(0, dollar);
    }

    /**
     * Turns a source type name into a binary name ({@code pkg.Outer$Inner}).
     * Package segments start with a lowercase letter; later segments are nested types.
     * The JVM stores nested classes with {@code $}, while source writes {@code Outer.Inner}.
     */
    public static String binaryName(String dotted) {
        if (dotted == null || dotted.isBlank() || !dotted.contains(".")) {
            return dotted;
        }
        String[] parts = dotted.split("\\.");
        int firstClass = 0;
        while (firstClass < parts.length && !startsWithUpper(parts[firstClass])) {
            firstClass++;
        }
        if (firstClass == 0 || firstClass >= parts.length) {
            return dotted;
        }
        String pkg = String.join(".", java.util.Arrays.copyOf(parts, firstClass));
        String binaryClass = String.join("$", java.util.Arrays.copyOfRange(parts, firstClass, parts.length));
        return pkg + "." + binaryClass;
    }

    public static String normalizeTypeText(String raw) {
        if (raw == null) {
            return null;
        }
        String stripped = stripAnnotations(raw).replace(" ", "");
        if (stripped.endsWith("...")) {
            stripped = stripped.substring(0, stripped.length() - 3) + "[]";
        }
        return stripGenerics(stripped);
    }

    private static boolean startsWithUpper(String part) {
        return !part.isEmpty() && Character.isUpperCase(part.charAt(0));
    }

    private static String stripAnnotations(String raw) {
        StringBuilder out = new StringBuilder(raw.length());
        int i = 0;
        while (i < raw.length()) {
            if (raw.charAt(i) == '@') {
                i = skipAnnotation(raw, i);
                continue;
            }
            out.append(raw.charAt(i));
            i++;
        }
        return out.toString();
    }

    private static int skipAnnotation(String raw, int start) {
        int i = start + 1;
        while (i < raw.length()) {
            char c = raw.charAt(i);
            if (Character.isLetterOrDigit(c) || c == '_' || c == '.' || c == '$') {
                i++;
                continue;
            }
            break;
        }
        if (i < raw.length() && raw.charAt(i) == '(') {
            int depth = 1;
            i++;
            while (i < raw.length() && depth > 0) {
                char c = raw.charAt(i++);
                if (c == '(') {
                    depth++;
                } else if (c == ')') {
                    depth--;
                }
            }
        }
        return i;
    }

    private static String stripGenerics(String raw) {
        StringBuilder out = new StringBuilder(raw.length());
        int depth = 0;
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (c == '<') {
                depth++;
            } else if (c == '>') {
                if (depth > 0) {
                    depth--;
                }
            } else if (depth == 0) {
                out.append(c);
            }
        }
        return out.toString();
    }
}
