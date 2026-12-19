package dev.agentcontext.parse;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import dev.agentcontext.model.NodeKind;
import dev.agentcontext.model.Visibility;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public record ParsedFile(
        String relativePath,
        String moduleName,
        FileKind kind,
        String packageName,
        List<String> imports,
        List<Type> types,
        List<Resource> resources
) {
    public ParsedFile {
        packageName = packageName == null ? "" : packageName;
        imports = copy(imports);
        types = copy(types);
        resources = copy(resources);
    }

    public ParsedFile(
            String relativePath,
            String moduleName,
            FileKind kind,
            String packageName,
            List<String> imports,
            List<Type> types
    ) {
        this(relativePath, moduleName, kind, packageName, imports, types, List.of());
    }

    public enum FileKind {
        SOURCE,
        BYTECODE,
        SQL,
        CONFIG
    }

    /**
     * A SQL object or config key. Config resources never carry property values.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Resource(
            String name,
            String qualifiedName,
            NodeKind kind,
            String signature,
            int line,
            List<String> labels,
            List<String> calls,
            List<String> tables,
            String testsTarget
    ) {
        public Resource {
            labels = copy(labels);
            calls = copy(calls);
            tables = copy(tables);
            testsTarget = testsTarget == null ? "" : testsTarget;
            signature = signature == null ? name : signature;
            qualifiedName = qualifiedName == null ? name : qualifiedName;
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Type(
            String fqn,
            String simpleName,
            NodeKind kind,
            Visibility visibility,
            boolean isStatic,
            boolean isFinal,
            boolean isAbstract,
            int line,
            List<String> annotations,
            String superName,
            List<String> interfaceNames,
            List<String> typeParameters,
            List<Field> fields,
            List<Method> methods
    ) {
        public Type {
            annotations = copy(annotations);
            interfaceNames = copy(interfaceNames);
            typeParameters = copy(typeParameters);
            fields = copy(fields);
            methods = copy(methods);
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Field(
            String name,
            String typeName,
            String descriptor,
            Visibility visibility,
            boolean isStatic,
            boolean isFinal,
            int line,
            List<String> annotations,
            boolean enumConstant
    ) {
        public Field {
            annotations = copy(annotations);
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Method(
            String name,
            String returnType,
            String descriptor,
            Visibility visibility,
            boolean isStatic,
            boolean isFinal,
            boolean isAbstract,
            boolean isDefault,
            boolean constructor,
            int line,
            List<String> annotations,
            List<String> typeParameters,
            List<Param> parameters,
            List<Call> calls
    ) {
        public Method {
            annotations = copy(annotations);
            typeParameters = copy(typeParameters);
            parameters = copy(parameters);
            calls = copy(calls);
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Param(String name, String typeName) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Call(
            String callee,
            int arity,
            String receiverTypeName,
            boolean receiverIsCurrentType,
            int line,
            String bytecodeOwner,
            String bytecodeDescriptor,
            List<String> argumentTypes,
            List<String> argumentLiterals
    ) {
        public Call {
            argumentTypes = copy(argumentTypes);
            argumentLiterals = copy(argumentLiterals);
        }
    }

    private static <T> List<T> copy(List<T> values) {
        if (values == null || values.isEmpty()) {
            return List.of();
        }
        return Collections.unmodifiableList(new ArrayList<>(values));
    }
}
