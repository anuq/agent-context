package dev.agentcontext.parse;

import com.github.javaparser.ast.Modifier;
import com.github.javaparser.JavaParser;
import com.github.javaparser.ParseProblemException;
import com.github.javaparser.ParseResult;
import com.github.javaparser.ParserConfiguration;
import com.github.javaparser.Problem;
import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.ImportDeclaration;
import com.github.javaparser.ast.Node;
import com.github.javaparser.ast.body.AnnotationDeclaration;
import com.github.javaparser.ast.body.BodyDeclaration;
import com.github.javaparser.ast.body.ClassOrInterfaceDeclaration;
import com.github.javaparser.ast.body.CompactConstructorDeclaration;
import com.github.javaparser.ast.body.ConstructorDeclaration;
import com.github.javaparser.ast.body.EnumConstantDeclaration;
import com.github.javaparser.ast.body.EnumDeclaration;
import com.github.javaparser.ast.body.FieldDeclaration;
import com.github.javaparser.ast.body.MethodDeclaration;
import com.github.javaparser.ast.body.Parameter;
import com.github.javaparser.ast.body.RecordDeclaration;
import com.github.javaparser.ast.body.TypeDeclaration;
import com.github.javaparser.ast.body.VariableDeclarator;
import com.github.javaparser.ast.expr.AnnotationExpr;
import com.github.javaparser.ast.expr.ArrayInitializerExpr;
import com.github.javaparser.ast.expr.BinaryExpr;
import com.github.javaparser.ast.expr.ClassExpr;
import com.github.javaparser.ast.expr.MemberValuePair;
import com.github.javaparser.ast.expr.NormalAnnotationExpr;
import com.github.javaparser.ast.expr.SingleMemberAnnotationExpr;
import com.github.javaparser.ast.expr.BooleanLiteralExpr;
import com.github.javaparser.ast.expr.CastExpr;
import com.github.javaparser.ast.expr.CharLiteralExpr;
import com.github.javaparser.ast.expr.DoubleLiteralExpr;
import com.github.javaparser.ast.expr.EnclosedExpr;
import com.github.javaparser.ast.expr.Expression;
import com.github.javaparser.ast.expr.FieldAccessExpr;
import com.github.javaparser.ast.expr.IntegerLiteralExpr;
import com.github.javaparser.ast.expr.LongLiteralExpr;
import com.github.javaparser.ast.expr.MethodCallExpr;
import com.github.javaparser.ast.expr.NameExpr;
import com.github.javaparser.ast.expr.NullLiteralExpr;
import com.github.javaparser.ast.expr.ObjectCreationExpr;
import com.github.javaparser.ast.expr.StringLiteralExpr;
import com.github.javaparser.ast.expr.SuperExpr;
import com.github.javaparser.ast.expr.TextBlockLiteralExpr;
import com.github.javaparser.ast.expr.ThisExpr;
import com.github.javaparser.ast.nodeTypes.NodeWithAnnotations;
import com.github.javaparser.ast.stmt.ExplicitConstructorInvocationStmt;
import dev.agentcontext.framework.AnnotationValues;
import dev.agentcontext.model.NodeKind;
import dev.agentcontext.model.Visibility;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Extracts symbols and unresolved call sites from Java source. Names stay as written;
 * {@code GraphAssembler} binds them against imports and the project type index.
 * Bytecode supplies exact descriptors and generated members, but source is still required
 * for declaration lines, parameter names, generic signatures, and the string literals
 * that framework linking uses for URLs, topics, and SQL.
 */
public final class SourceParser {
    private final JavaParser parser;

    public SourceParser() {
        ParserConfiguration configuration = new ParserConfiguration();
        // The tool itself compiles for Java 17, but repositories may contain newer syntax, including Java 25 and 26.
        configuration.setLanguageLevel(ParserConfiguration.LanguageLevel.BLEEDING_EDGE);
        this.parser = new JavaParser(configuration);
    }

    public Optional<ParsedFile> parse(Path path, String relativePath, String moduleName, List<String> warnings) {
        ParseResult<CompilationUnit> result;
        try {
            result = parser.parse(path);
        } catch (IOException | ParseProblemException exception) {
            warnings.add(relativePath + ": " + exception.getMessage());
            return Optional.empty();
        }
        if (!result.getProblems().isEmpty()) {
            // A partial AST is still useful. Record the problem and extract whatever JavaParser recovered.
            warnings.add(relativePath + ": " + problems(result));
        }
        if (result.getResult().isEmpty()) {
            if (result.getProblems().isEmpty()) {
                warnings.add(relativePath + ": no compilation unit");
            }
            return Optional.empty();
        }
        try {
            return Optional.of(extract(result.getResult().get(), relativePath, moduleName));
        } catch (RuntimeException exception) {
            warnings.add(relativePath + ": " + exception.getClass().getSimpleName()
                    + (exception.getMessage() == null ? "" : ": " + exception.getMessage()));
            return Optional.empty();
        }
    }

    private static ParsedFile extract(CompilationUnit unit, String relativePath, String moduleName) {
        String packageName = unit.getPackageDeclaration().map(declaration -> declaration.getNameAsString()).orElse("");
        List<String> imports = new ArrayList<>();
        for (ImportDeclaration declaration : unit.getImports()) {
            String name = declaration.getNameAsString();
            if (declaration.isAsterisk()) {
                name = name + ".*";
            }
            if (declaration.isStatic()) {
                name = "static " + name;
            }
            imports.add(name);
        }
        List<ParsedFile.Type> types = new ArrayList<>();
        for (TypeDeclaration<?> type : unit.getTypes()) {
            walkType(type, packageName, null, false, types);
        }
        return new ParsedFile(relativePath, moduleName, ParsedFile.FileKind.SOURCE, packageName, imports, types);
    }

    private static void walkType(
            TypeDeclaration<?> type,
            String packageName,
            String parentFqn,
            boolean parentIsInterface,
            List<ParsedFile.Type> sink
    ) {
        String simpleName = type.getNameAsString();
        String fqn = parentFqn == null
                ? (packageName.isEmpty() ? simpleName : packageName + "." + simpleName)
                : parentFqn + "$" + simpleName;
        boolean isInterface = type instanceof ClassOrInterfaceDeclaration declaration && declaration.isInterface();
        boolean isAnnotation = type instanceof AnnotationDeclaration;
        NodeKind kind = kindOf(type);
        // Nested types in an interface are implicitly public and static, even when the source omits those keywords.
        boolean impliedPublic = parentIsInterface;
        boolean impliedStatic = parentFqn != null && (parentIsInterface || isInterface);
        Supertypes supertypes = supertypesOf(type);

        Map<String, String> fields = new LinkedHashMap<>();
        List<ParsedFile.Field> fieldNodes = new ArrayList<>();
        List<ParsedFile.Method> methods = new ArrayList<>();
        addEnumConstants(type, simpleName, fields, fieldNodes);
        addRecordComponents(type, fields, fieldNodes, methods);

        boolean memberImpliedPublic = isInterface || isAnnotation;
        for (BodyDeclaration<?> member : type.getMembers()) {
            if (member instanceof TypeDeclaration<?> nested) {
                walkType(nested, packageName, fqn, isInterface || isAnnotation, sink);
            } else if (member instanceof FieldDeclaration field) {
                addFields(field, memberImpliedPublic, fields, fieldNodes);
            } else if (member instanceof MethodDeclaration method) {
                methods.add(methodNode(method, fields, supertypes.superName(), memberImpliedPublic));
            } else if (member instanceof CompactConstructorDeclaration compact && type instanceof RecordDeclaration record) {
                addCompactConstructor(compact, record, fields, supertypes.superName(), kind, methods);
            } else if (member instanceof ConstructorDeclaration constructor) {
                addConstructor(constructor, fields, supertypes.superName(), kind, methods);
            }
        }

        sink.add(new ParsedFile.Type(
                fqn,
                simpleName,
                kind,
                visibility(type.isPublic(), type.isProtected(), type.isPrivate(), impliedPublic),
                type.isStatic() || impliedStatic,
                modifier(type, Modifier.Keyword.FINAL) || kind == NodeKind.RECORD || kind == NodeKind.ENUM,
                modifier(type, Modifier.Keyword.ABSTRACT) || isInterface || isAnnotation,
                lineOf(type),
                annotationNames(type),
                supertypes.superName(),
                supertypes.interfaces(),
                typeParametersOf(type),
                fieldNodes,
                methods
        ));
    }

    private static Supertypes supertypesOf(TypeDeclaration<?> type) {
        String superName = null;
        List<String> interfaces = new ArrayList<>();
        if (type instanceof ClassOrInterfaceDeclaration declaration) {
            if (!declaration.isInterface()) {
                if (!declaration.getExtendedTypes().isEmpty()) {
                    superName = declaration.getExtendedTypes().get(0).asString();
                }
                for (var implemented : declaration.getImplementedTypes()) {
                    interfaces.add(implemented.asString());
                }
            } else {
                for (var extended : declaration.getExtendedTypes()) {
                    interfaces.add(extended.asString());
                }
            }
        } else if (type instanceof EnumDeclaration enumeration) {
            for (var implemented : enumeration.getImplementedTypes()) {
                interfaces.add(implemented.asString());
            }
        } else if (type instanceof RecordDeclaration record) {
            for (var implemented : record.getImplementedTypes()) {
                interfaces.add(implemented.asString());
            }
        }
        return new Supertypes(superName, interfaces);
    }

    private static void addEnumConstants(
            TypeDeclaration<?> type,
            String simpleName,
            Map<String, String> fields,
            List<ParsedFile.Field> fieldNodes
    ) {
        if (!(type instanceof EnumDeclaration enumeration)) {
            return;
        }
        for (EnumConstantDeclaration constant : enumeration.getEntries()) {
            fieldNodes.add(new ParsedFile.Field(
                    constant.getNameAsString(),
                    simpleName,
                    null,
                    Visibility.PUBLIC,
                    true,
                    true,
                    lineOf(constant),
                    annotationNames(constant),
                    true
            ));
            fields.put(constant.getNameAsString(), simpleName);
        }
    }

    private static void addRecordComponents(
            TypeDeclaration<?> type,
            Map<String, String> fields,
            List<ParsedFile.Field> fieldNodes,
            List<ParsedFile.Method> methods
    ) {
        if (!(type instanceof RecordDeclaration record)) {
            return;
        }
        for (Parameter component : record.getParameters()) {
            if (fieldNodes.stream().noneMatch(field -> field.name().equals(component.getNameAsString()))) {
                fieldNodes.add(new ParsedFile.Field(
                        component.getNameAsString(),
                        component.getType().asString(),
                        null,
                        Visibility.PRIVATE,
                        false,
                        true,
                        lineOf(component),
                        annotationNames(component),
                        false
                ));
            }
            fields.put(component.getNameAsString(), component.getType().asString());
            boolean accessorExists = type.getMethods().stream()
                    .anyMatch(method -> method.getNameAsString().equals(component.getNameAsString())
                            && method.getParameters().isEmpty());
            // Record components imply accessors unless the source already declares one with the same name.
            if (!accessorExists) {
                methods.add(new ParsedFile.Method(
                        component.getNameAsString(),
                        component.getType().asString(),
                        null,
                        Visibility.PUBLIC,
                        false,
                        false,
                        false,
                        false,
                        false,
                        lineOf(component),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of()
                ));
            }
        }
    }

    private static void addFields(
            FieldDeclaration field,
            boolean memberImpliedPublic,
            Map<String, String> fields,
            List<ParsedFile.Field> fieldNodes
    ) {
        for (VariableDeclarator variable : field.getVariables()) {
            if (fieldNodes.stream().anyMatch(existing -> existing.name().equals(variable.getNameAsString()))) {
                continue;
            }
            boolean isStatic = field.isStatic() || memberImpliedPublic;
            boolean isFinal = field.isFinal() || memberImpliedPublic;
            fieldNodes.add(new ParsedFile.Field(
                    variable.getNameAsString(),
                    variable.getType().asString(),
                    null,
                    visibility(field.isPublic(), field.isProtected(), field.isPrivate(), memberImpliedPublic),
                    isStatic,
                    isFinal,
                    lineOf(variable),
                    annotationNames(field),
                    false
            ));
            fields.put(variable.getNameAsString(), variable.getType().asString());
        }
    }

    private static void addCompactConstructor(
            CompactConstructorDeclaration compact,
            RecordDeclaration record,
            Map<String, String> fields,
            String superName,
            NodeKind kind,
            List<ParsedFile.Method> methods
    ) {
        methods.add(constructorNode(
                compact,
                record.getParameters(),
                fields,
                superName,
                kind,
                compact.isPublic(),
                compact.isProtected(),
                compact.isPrivate()
        ));
    }

    private static void addConstructor(
            ConstructorDeclaration constructor,
            Map<String, String> fields,
            String superName,
            NodeKind kind,
            List<ParsedFile.Method> methods
    ) {
        methods.add(constructorNode(
                constructor,
                constructor.getParameters(),
                fields,
                superName,
                kind,
                constructor.isPublic(),
                constructor.isProtected(),
                constructor.isPrivate()
        ));
    }

    private record Supertypes(String superName, List<String> interfaces) {
    }

    private static ParsedFile.Method methodNode(
            MethodDeclaration method,
            Map<String, String> fields,
            String superName,
            boolean impliedPublic
    ) {
        Map<String, String> locals = localsIn(method);
        return new ParsedFile.Method(
                method.getNameAsString(),
                method.getType().asString(),
                null,
                visibility(method.isPublic(), method.isProtected(), method.isPrivate(), impliedPublic),
                method.isStatic(),
                method.isFinal(),
                method.isAbstract() || !method.getBody().isPresent() && impliedPublic,
                method.isDefault(),
                false,
                lineOf(method),
                annotationNames(method),
                method.getTypeParameters().stream().map(parameter -> parameter.getNameAsString()).toList(),
                parameters(method.getParameters()),
                callsIn(method, locals, fields, superName)
        );
    }

    private static ParsedFile.Method constructorNode(
            NodeWithAnnotations<?> constructor,
            List<Parameter> rawParameters,
            Map<String, String> fields,
            String superName,
            NodeKind kind,
            boolean isPublic,
            boolean isProtected,
            boolean isPrivate
    ) {
        // Enum constructors are private unless the source says otherwise. JavaParser does not always report that.
        boolean impliedPrivate = kind == NodeKind.ENUM && !isPublic && !isProtected;
        Map<String, String> locals = new LinkedHashMap<>();
        for (Parameter parameter : rawParameters) {
            locals.put(parameter.getNameAsString(), parameter.getType().asString());
        }
        locals.putAll(localsIn((Node) constructor));
        return new ParsedFile.Method(
                "<init>",
                "void",
                null,
                impliedPrivate ? Visibility.PRIVATE : visibility(isPublic, isProtected, isPrivate, false),
                false,
                false,
                false,
                false,
                true,
                lineOf((Node) constructor),
                annotationNames(constructor),
                List.of(),
                parameters(rawParameters),
                callsIn((Node) constructor, locals, fields, superName)
        );
    }

    private static boolean modifier(TypeDeclaration<?> type, Modifier.Keyword keyword) {
        return type.getModifiers().stream().anyMatch(modifier -> modifier.getKeyword() == keyword);
    }

    private static List<String> typeParametersOf(TypeDeclaration<?> type) {
        List<com.github.javaparser.ast.type.TypeParameter> parameters = List.of();
        if (type instanceof ClassOrInterfaceDeclaration declaration) {
            parameters = declaration.getTypeParameters();
        } else if (type instanceof RecordDeclaration record) {
            parameters = record.getTypeParameters();
        }
        return parameters.stream().map(parameter -> parameter.getNameAsString()).toList();
    }

    private static List<ParsedFile.Param> parameters(List<Parameter> parameters) {
        List<ParsedFile.Param> result = new ArrayList<>();
        for (Parameter parameter : parameters) {
            String type = parameter.getType().asString();
            if (parameter.isVarArgs() && !type.endsWith("[]") && !type.endsWith("...")) {
                type = type + "...";
            }
            result.add(new ParsedFile.Param(parameter.getNameAsString(), type));
        }
        return result;
    }

    private static Map<String, String> localsIn(Node root) {
        Map<String, String> locals = new LinkedHashMap<>();
        forEach(root, node -> {
            if (node instanceof Parameter parameter) {
                locals.put(parameter.getNameAsString(), parameter.getType().asString());
            } else if (node instanceof VariableDeclarator variable) {
                locals.put(variable.getNameAsString(), variable.getType().asString());
            }
        });
        return locals;
    }

    private static List<ParsedFile.Call> callsIn(
            Node root,
            Map<String, String> locals,
            Map<String, String> fields,
            String superName
    ) {
        List<ParsedFile.Call> calls = new ArrayList<>();
        forEach(root, node -> {
            if (node instanceof MethodCallExpr call) {
                Receiver receiver = receiverOf(call.getScope().orElse(null), locals, fields, superName);
                calls.add(new ParsedFile.Call(
                        call.getNameAsString(),
                        call.getArguments().size(),
                        receiver.typeName(),
                        receiver.currentType(),
                        lineOf(call),
                        null,
                        null,
                        argumentTypes(call.getArguments(), locals, fields),
                        argumentLiterals(call.getArguments())
                ));
            } else if (node instanceof ObjectCreationExpr creation) {
                calls.add(new ParsedFile.Call(
                        "<init>",
                        creation.getArguments().size(),
                        creation.getType().asString(),
                        false,
                        lineOf(creation),
                        null,
                        null,
                        argumentTypes(creation.getArguments(), locals, fields),
                        argumentLiterals(creation.getArguments())
                ));
            } else if (node instanceof ExplicitConstructorInvocationStmt invocation) {
                calls.add(new ParsedFile.Call(
                        "<init>",
                        invocation.getArguments().size(),
                        invocation.isThis() ? null : superName,
                        invocation.isThis(),
                        lineOf(invocation),
                        null,
                        null,
                        argumentTypes(invocation.getArguments(), locals, fields),
                        argumentLiterals(invocation.getArguments())
                ));
            }
        });
        return calls;
    }

    private static List<String> argumentTypes(List<Expression> arguments, Map<String, String> locals, Map<String, String> fields) {
        List<String> types = new ArrayList<>();
        for (Expression argument : arguments) {
            types.add(inferType(argument, locals, fields));
        }
        return types;
    }

    private static Receiver receiverOf(
            Expression scope,
            Map<String, String> locals,
            Map<String, String> fields,
            String superName
    ) {
        if (scope == null || scope instanceof ThisExpr) {
            return new Receiver(null, true);
        }
        if (scope instanceof SuperExpr) {
            return new Receiver(superName, false);
        }
        if (scope instanceof NameExpr name) {
            String identifier = name.getNameAsString();
            if (locals.containsKey(identifier)) {
                return new Receiver(locals.get(identifier), false);
            }
            if (fields.containsKey(identifier)) {
                return new Receiver(fields.get(identifier), false);
            }
            return new Receiver(identifier, false);
        }
        if (scope instanceof FieldAccessExpr field && field.getScope() instanceof ThisExpr) {
            return new Receiver(fields.get(field.getNameAsString()), false);
        }
        return new Receiver(inferType(scope, locals, fields), false);
    }

    private static String inferType(Expression expression, Map<String, String> locals, Map<String, String> fields) {
        if (expression instanceof StringLiteralExpr || expression instanceof TextBlockLiteralExpr) {
            return "java.lang.String";
        }
        if (expression instanceof CharLiteralExpr) {
            return "char";
        }
        if (expression instanceof BooleanLiteralExpr) {
            return "boolean";
        }
        if (expression instanceof IntegerLiteralExpr) {
            return "int";
        }
        if (expression instanceof LongLiteralExpr) {
            return "long";
        }
        if (expression instanceof DoubleLiteralExpr) {
            return "double";
        }
        if (expression instanceof NullLiteralExpr) {
            return null;
        }
        if (expression instanceof CastExpr cast) {
            return cast.getType().asString();
        }
        if (expression instanceof ObjectCreationExpr creation) {
            return creation.getType().asString();
        }
        if (expression instanceof EnclosedExpr enclosed) {
            return inferType(enclosed.getInner(), locals, fields);
        }
        if (expression instanceof NameExpr name) {
            String identifier = name.getNameAsString();
            if (locals.containsKey(identifier)) {
                return locals.get(identifier);
            }
            return fields.get(identifier);
        }
        if (expression instanceof FieldAccessExpr field && field.getScope() instanceof ThisExpr) {
            return fields.get(field.getNameAsString());
        }
        return null;
    }

    private static void forEach(Node root, java.util.function.Consumer<Node> consumer) {
        ArrayList<Node> stack = new ArrayList<>();
        stack.add(root);
        while (!stack.isEmpty()) {
            Node node = stack.remove(stack.size() - 1);
            consumer.accept(node);
            List<Node> children = node.getChildNodes();
            for (int i = children.size() - 1; i >= 0; i--) {
                Node child = children.get(i);
                // Nested types are extracted by walkType. Including them here would attribute their calls to the outer type.
                if (child != root && child instanceof TypeDeclaration<?>) {
                    continue;
                }
                stack.add(child);
            }
        }
    }

    private static NodeKind kindOf(TypeDeclaration<?> type) {
        if (type instanceof AnnotationDeclaration) {
            return NodeKind.ANNOTATION_TYPE;
        }
        if (type instanceof EnumDeclaration) {
            return NodeKind.ENUM;
        }
        if (type instanceof RecordDeclaration) {
            return NodeKind.RECORD;
        }
        if (type instanceof ClassOrInterfaceDeclaration declaration && declaration.isInterface()) {
            return NodeKind.INTERFACE;
        }
        return NodeKind.CLASS;
    }

    private static Visibility visibility(boolean isPublic, boolean isProtected, boolean isPrivate, boolean impliedPublic) {
        if (isPrivate) {
            return Visibility.PRIVATE;
        }
        if (isProtected) {
            return Visibility.PROTECTED;
        }
        if (isPublic || impliedPublic) {
            return Visibility.PUBLIC;
        }
        return Visibility.PACKAGE;
    }

    private static List<String> annotationNames(NodeWithAnnotations<?> node) {
        List<String> names = new ArrayList<>();
        for (AnnotationExpr annotation : node.getAnnotations()) {
            names.add(annotationValue(annotation));
        }
        return names;
    }

    private static String annotationValue(AnnotationExpr annotation) {
        Map<String, String> attributes = new LinkedHashMap<>();
        if (annotation instanceof SingleMemberAnnotationExpr single) {
            attributes.put("value", renderAnnotationValue(single.getMemberValue()));
        } else if (annotation instanceof NormalAnnotationExpr normal) {
            for (MemberValuePair pair : normal.getPairs()) {
                attributes.put(pair.getNameAsString(), renderAnnotationValue(pair.getValue()));
            }
        }
        return AnnotationValues.pack(annotation.getNameAsString(), attributes);
    }

    private static String renderAnnotationValue(Expression expression) {
        List<String> parts = new ArrayList<>();
        collectAnnotationValues(expression, parts);
        return String.join("|", parts);
    }

    private static void collectAnnotationValues(Expression expression, List<String> parts) {
        if (expression instanceof StringLiteralExpr literal) {
            parts.add(literal.getValue());
        } else if (expression instanceof TextBlockLiteralExpr literal) {
            parts.add(literal.getValue());
        } else if (expression instanceof FieldAccessExpr field) {
            parts.add(field.getNameAsString());
        } else if (expression instanceof NameExpr name) {
            parts.add(name.getNameAsString());
        } else if (expression instanceof ClassExpr clazz) {
            parts.add(clazz.getType().asString());
        } else if (expression instanceof ArrayInitializerExpr array) {
            for (Expression value : array.getValues()) {
                collectAnnotationValues(value, parts);
            }
        } else if (expression != null) {
            parts.add(expression.toString());
        }
    }

    private static List<String> argumentLiterals(List<Expression> arguments) {
        List<String> literals = new ArrayList<>();
        for (Expression argument : arguments) {
            literals.add(literalText(argument));
        }
        return literals;
    }

    private static String literalText(Expression expression) {
        if (expression instanceof StringLiteralExpr literal) {
            return literal.getValue();
        }
        if (expression instanceof TextBlockLiteralExpr literal) {
            return literal.getValue();
        }
        if (expression instanceof EnclosedExpr enclosed) {
            return literalText(enclosed.getInner());
        }
        if (expression instanceof BinaryExpr binary && binary.getOperator() == BinaryExpr.Operator.PLUS) {
            String left = literalText(binary.getLeft());
            String right = literalText(binary.getRight());
            if (left != null && right != null) {
                return left + right;
            }
            // Keep a placeholder for the non-literal half so a URL such as base + "/orders" is still recognizable.
            if (left != null && binary.getRight() instanceof NameExpr name) {
                return left + "{" + name.getNameAsString() + "}";
            }
            if (right != null && binary.getLeft() instanceof NameExpr name) {
                return "{" + name.getNameAsString() + "}" + right;
            }
            return left != null ? left : right;
        }
        return null;
    }

    private static int lineOf(Node node) {
        return node.getBegin().map(position -> position.line).orElse(0);
    }

    private static String problems(ParseResult<?> result) {
        List<String> messages = new ArrayList<>();
        for (Problem problem : result.getProblems()) {
            messages.add(problem.getMessage());
        }
        return String.join("; ", messages);
    }

    private record Receiver(String typeName, boolean currentType) {
    }
}
