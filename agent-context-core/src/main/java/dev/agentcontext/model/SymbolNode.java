package dev.agentcontext.model;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * One symbol in the context graph: a module, package, file, type, member, or resource.
 * Nodes are sorted by {@link #ORDER} so {@code graph.json} stays stable across builds.
 *
 * @param id stable node id. Types use the binary FQN; members use {@code type#name} plus a descriptor
 *           or raw parameter list; files, modules, packages, and resources use a kind prefix
 * @param kind symbol kind
 * @param name simple name
 * @param qualifiedName dotted or resource-qualified name
 * @param module owning module artifact id, or empty for an external type
 * @param packageName declaring package, or empty when the symbol has none
 * @param file repository-relative path with {@code /} separators, or {@code null} when unknown
 * @param line 1-based declaration line, or {@code 0} when unknown
 * @param signature human-readable declaration used in markdown output
 * @param visibility Java access level; resources and files are {@link Visibility#PUBLIC}
 * @param origin whether the symbol came from source, bytecode, both, or an external reference
 * @param descriptor JVM descriptor when known, otherwise {@code null}. Source-only methods may lack one
 *                   until names resolve
 * @param annotations annotations in display form, sorted and de-duplicated
 * @param imports file-level imports; empty except on {@link NodeKind#FILE} nodes
 * @param external {@code true} when the symbol is referenced but not declared in the repository
 * @param isStatic {@code true} when the type or member is static
 * @param isFinal {@code true} when the type or member is final
 * @param isAbstract {@code true} when the type or member is abstract
 */
public record SymbolNode(
        String id,
        NodeKind kind,
        String name,
        String qualifiedName,
        String module,
        String packageName,
        String file,
        int line,
        String signature,
        Visibility visibility,
        Origin origin,
        String descriptor,
        List<String> annotations,
        List<String> imports,
        boolean external,
        boolean isStatic,
        boolean isFinal,
        boolean isAbstract
) {
    public static final Comparator<SymbolNode> ORDER = Comparator
            .comparing(SymbolNode::module, Comparator.nullsFirst(String::compareTo))
            .thenComparing(node -> node.kind().name())
            .thenComparing(SymbolNode::qualifiedName, Comparator.nullsFirst(String::compareTo))
            .thenComparing(SymbolNode::id);

    public SymbolNode {
        annotations = copySorted(annotations);
        imports = copySorted(imports);
        module = module == null ? "" : module;
        packageName = packageName == null ? "" : packageName;
        qualifiedName = qualifiedName == null ? name : qualifiedName;
        signature = signature == null ? name : signature;
        visibility = visibility == null ? Visibility.PACKAGE : visibility;
        origin = origin == null ? Origin.SOURCE : origin;
    }

    public boolean isType() {
        return kind.isType();
    }

    public static SymbolNode file(String relativePath, String module, List<String> imports) {
        String name = relativePath;
        int slash = relativePath.lastIndexOf('/');
        if (slash >= 0 && slash + 1 < relativePath.length()) {
            name = relativePath.substring(slash + 1);
        }
        return new SymbolNode(
                "file:" + relativePath,
                NodeKind.FILE,
                name,
                relativePath,
                module,
                "",
                relativePath,
                0,
                relativePath,
                Visibility.PUBLIC,
                Origin.SOURCE,
                null,
                List.of(),
                imports,
                false,
                false,
                false,
                false
        );
    }

    private static List<String> copySorted(List<String> values) {
        if (values == null || values.isEmpty()) {
            return List.of();
        }
        List<String> copy = new ArrayList<>(values);
        copy.sort(String::compareTo);
        List<String> unique = new ArrayList<>();
        String previous = null;
        for (String value : copy) {
            if (value != null && !value.equals(previous)) {
                unique.add(value);
            }
            previous = value;
        }
        return List.copyOf(unique);
    }
}
