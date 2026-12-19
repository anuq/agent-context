package dev.agentcontext.resolve;

/**
 * JVM type and method descriptors. A method descriptor looks like {@code (Ljava/lang/String;I)V}:
 * parameter types inside the parentheses, then the return type. {@code L...;} is a class,
 * {@code [} is one array dimension, and primitives use letters such as {@code I} for int and {@code V} for void.
 */
public final class Descriptors {
    private Descriptors() {
    }

    public static String field(String type) {
        if (type == null || type.isBlank()) {
            return null;
        }
        int dims = 0;
        String scalar = type;
        while (scalar.endsWith("[]")) {
            dims++;
            scalar = scalar.substring(0, scalar.length() - 2);
        }
        String encoded = switch (scalar) {
            case "void" -> "V";
            case "boolean" -> "Z";
            case "byte" -> "B";
            case "char" -> "C";
            case "short" -> "S";
            case "int" -> "I";
            case "long" -> "J";
            case "float" -> "F";
            case "double" -> "D";
            default -> "L" + scalar.replace('.', '/') + ";";
        };
        return "[".repeat(dims) + encoded;
    }

    public static String method(String returnType, java.util.List<String> parameterTypes) {
        if (returnType == null) {
            return null;
        }
        StringBuilder descriptor = new StringBuilder("(");
        for (String parameter : parameterTypes) {
            String encoded = field(parameter);
            if (encoded == null) {
                return null;
            }
            descriptor.append(encoded);
        }
        String encodedReturn = field(returnType);
        if (encodedReturn == null) {
            return null;
        }
        descriptor.append(')').append(encodedReturn);
        return descriptor.toString();
    }

    public static int arity(String methodDescriptor) {
        if (methodDescriptor == null || !methodDescriptor.startsWith("(")) {
            return -1;
        }
        int count = 0;
        for (int i = 1; i < methodDescriptor.length(); i++) {
            char c = methodDescriptor.charAt(i);
            if (c == ')') {
                break;
            }
            if (c == '[') {
                // Array dimensions are not separate parameters. The element type that follows is.
                continue;
            }
            if (c == 'L') {
                int end = methodDescriptor.indexOf(';', i);
                if (end < 0) {
                    return -1;
                }
                i = end;
            }
            count++;
        }
        return count;
    }

    public static String decodeType(String descriptor) {
        if (descriptor == null || descriptor.isBlank()) {
            return null;
        }
        return decode(descriptor, new int[]{0});
    }

    private static String decode(String descriptor, int[] cursor) {
        int dims = 0;
        while (cursor[0] < descriptor.length() && descriptor.charAt(cursor[0]) == '[') {
            dims++;
            cursor[0]++;
        }
        if (cursor[0] >= descriptor.length()) {
            return null;
        }
        char c = descriptor.charAt(cursor[0]++);
        String scalar = switch (c) {
            case 'V' -> "void";
            case 'Z' -> "boolean";
            case 'B' -> "byte";
            case 'C' -> "char";
            case 'S' -> "short";
            case 'I' -> "int";
            case 'J' -> "long";
            case 'F' -> "float";
            case 'D' -> "double";
            case 'L' -> {
                int end = descriptor.indexOf(';', cursor[0]);
                if (end < 0) {
                    yield null;
                }
                String internal = descriptor.substring(cursor[0], end);
                cursor[0] = end + 1;
                yield internal.replace('/', '.');
            }
            default -> null;
        };
        if (scalar == null) {
            return null;
        }
        return scalar + "[]".repeat(dims);
    }

    public static String annotationName(String descriptor) {
        if (descriptor == null || descriptor.length() < 3 || descriptor.charAt(0) != 'L') {
            return descriptor;
        }
        String decoded = decodeType(descriptor);
        return decoded == null ? descriptor : decoded;
    }
}
