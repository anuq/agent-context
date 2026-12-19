package dev.agentcontext.resolve;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Binds a type name as it appears in source to a binary FQN.
 * Resolution follows the JLS order: enclosing types, single-type imports,
 * the same package, then on-demand imports (including {@code java.lang}).
 */
public final class TypeNames {
    private final Set<String> projectTypes;

    public TypeNames(Set<String> projectTypes) {
        this.projectTypes = projectTypes;
    }

    public String resolve(
            String raw,
            String packageName,
            String enclosingFqn,
            List<String> imports,
            Set<String> typeParameters
    ) {
        String normalized = Names.normalizeTypeText(raw);
        if (normalized == null || normalized.isBlank()) {
            return null;
        }
        int dimensions = 0;
        while (normalized.endsWith("[]")) {
            dimensions++;
            normalized = normalized.substring(0, normalized.length() - 2);
        }
        String base = resolveBase(normalized, packageName == null ? "" : packageName, enclosingFqn, imports, typeParameters);
        if (base == null) {
            return null;
        }
        return base + "[]".repeat(dimensions);
    }

    private String resolveBase(
            String name,
            String packageName,
            String enclosingFqn,
            List<String> imports,
            Set<String> typeParameters
    ) {
        if (Names.isPrimitive(name)) {
            return name;
        }
        if (typeParameters != null && typeParameters.contains(name)) {
            // Erasure: an unresolved type variable is treated as Object so a descriptor can still be built.
            return "java.lang.Object";
        }
        if (name.indexOf('.') >= 0 || name.indexOf('$') >= 0) {
            // Already qualified. Convert Outer.Inner to the binary form Outer$Inner.
            return Names.binaryName(name);
        }
        String nested = resolveEnclosing(name, enclosingFqn);
        if (nested != null) {
            return nested;
        }
        String imported = explicitImport(name, imports);
        if (imported != null) {
            return imported;
        }
        String samePackage = packageName.isEmpty() ? name : packageName + "." + name;
        if (projectTypes.contains(samePackage)) {
            return samePackage;
        }
        return resolveOnDemand(name, imports);
    }

    private String resolveEnclosing(String name, String enclosingFqn) {
        String enclosing = enclosingFqn;
        while (enclosing != null && !enclosing.isBlank()) {
            String nested = enclosing + "$" + name;
            if (projectTypes.contains(nested)) {
                return nested;
            }
            if (name.equals(Names.simple(enclosing)) && projectTypes.contains(enclosing)) {
                return enclosing;
            }
            int dollar = enclosing.lastIndexOf('$');
            enclosing = dollar < 0 ? null : enclosing.substring(0, dollar);
        }
        return null;
    }

    private String resolveOnDemand(String name, List<String> imports) {
        LinkedHashSet<String> candidates = new LinkedHashSet<>();
        if (javaLang(name)) {
            candidates.add("java.lang." + name);
        }
        if (imports != null) {
            for (String item : imports) {
                addOnDemandCandidate(candidates, name, item);
            }
        }
        if (candidates.size() == 1) {
            return candidates.iterator().next();
        }
        // Two on-demand imports can both offer the same simple name. Leaving it unresolved avoids a wrong edge.
        return null;
    }

    private void addOnDemandCandidate(LinkedHashSet<String> candidates, String name, String item) {
        if (item.startsWith("static ") || !item.endsWith(".*")) {
            return;
        }
        String star = item.substring(0, item.length() - 2);
        for (String type : projectTypes) {
            if (type.indexOf('$') < 0 && star.equals(Names.packageOf(type)) && name.equals(Names.simple(type))) {
                candidates.add(type);
            }
        }
        if (star.startsWith("java.")) {
            // JDK types are not in the project index. Loading the class is how an on-demand java.* import is confirmed.
            try {
                Class.forName(star + "." + name);
                candidates.add(star + "." + name);
            } catch (ClassNotFoundException ignored) {
                // Not a JDK type in this on-demand import.
            }
        }
    }

    private static String explicitImport(String simpleName, List<String> imports) {
        if (imports == null) {
            return null;
        }
        String found = null;
        for (String item : imports) {
            if (item.startsWith("static ") || item.endsWith(".*")) {
                continue;
            }
            String binary = Names.binaryName(item);
            if (simpleName.equals(Names.simple(binary))) {
                found = binary;
            }
        }
        return found;
    }

    private static boolean javaLang(String simpleName) {
        try {
            Class.forName("java.lang." + simpleName);
            return true;
        } catch (ClassNotFoundException exception) {
            return false;
        }
    }

    public static Set<String> typeParameters(List<String> names) {
        if (names == null || names.isEmpty()) {
            return Set.of();
        }
        return Set.copyOf(new ArrayList<>(names));
    }
}
