package dev.agentcontext.parse;

import dev.agentcontext.framework.AnnotationValues;
import dev.agentcontext.model.NodeKind;
import dev.agentcontext.model.Visibility;
import dev.agentcontext.resolve.Descriptors;
import dev.agentcontext.resolve.Names;
import org.objectweb.asm.AnnotationVisitor;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.FieldVisitor;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Reads a class file and records exact JVM descriptors plus invoke instructions.
 * Lombok and other generated members show up here even when they are absent from source.
 * ASM walks the class through visitor callbacks: the class header, then fields, methods,
 * annotations, line numbers, and invoke instructions. Source is still parsed separately
 * for parameter names, generics, and line numbers that bytecode often omits.
 */
public final class BytecodeParser {
    public Optional<ParsedFile> parse(Path path, String relativePath, String moduleName, List<String> warnings) {
        byte[] bytes;
        try {
            bytes = Files.readAllBytes(path);
        } catch (IOException exception) {
            warnings.add(relativePath + ": " + exception.getMessage());
            return Optional.empty();
        }
        try {
            ClassReader reader = new ClassReader(bytes);
            ClassInfo info = new ClassInfo();
            // Flags 0 asks ASM to visit code, debug info, and frames. Skipping code would hide call sites.
            reader.accept(new Visitor(info), 0);
            if (info.skip) {
                // Still return a file record so the cache remembers this path and does not reparse it every build.
                return Optional.of(empty(relativePath, moduleName));
            }
            return Optional.of(toFile(info, relativePath, moduleName));
        } catch (RuntimeException exception) {
            warnings.add(relativePath + ": " + exception.getMessage());
            return Optional.empty();
        }
    }

    private static ParsedFile empty(String relativePath, String moduleName) {
        return new ParsedFile(relativePath, moduleName, ParsedFile.FileKind.BYTECODE, "", List.of(), List.of());
    }

    private static ParsedFile toFile(ClassInfo info, String relativePath, String moduleName) {
        String fqn = info.name.replace('/', '.');
        String packageName = Names.packageOf(fqn);
        String simple = Names.simple(fqn);
        List<ParsedFile.Field> fields = new ArrayList<>();
        for (FieldInfo field : info.fields) {
            fields.add(new ParsedFile.Field(
                    field.name,
                    Descriptors.decodeType(field.descriptor),
                    field.descriptor,
                    visibility(field.access),
                    (field.access & Opcodes.ACC_STATIC) != 0,
                    (field.access & Opcodes.ACC_FINAL) != 0,
                    0, // Class files do not store a source line for fields.
                    field.annotations,
                    false
            ));
        }
        List<ParsedFile.Method> methods = new ArrayList<>();
        for (MethodInfo method : info.methods) {
            List<String> argumentTypes = argumentTypes(method.descriptor);
            List<ParsedFile.Param> parameters = new ArrayList<>();
            for (int i = 0; i < argumentTypes.size(); i++) {
                String name = i < method.parameterNames.size() && method.parameterNames.get(i) != null
                        ? method.parameterNames.get(i)
                        : "arg" + i;
                parameters.add(new ParsedFile.Param(name, argumentTypes.get(i)));
            }
            String returnType = returnType(method.descriptor);
            methods.add(new ParsedFile.Method(
                    method.name,
                    returnType,
                    method.descriptor,
                    visibility(method.access),
                    (method.access & Opcodes.ACC_STATIC) != 0,
                    (method.access & Opcodes.ACC_FINAL) != 0,
                    (method.access & Opcodes.ACC_ABSTRACT) != 0,
                    false,
                    "<init>".equals(method.name),
                    method.line,
                    method.annotations,
                    List.of(),
                    parameters,
                    method.calls
            ));
        }
        List<String> interfaces = new ArrayList<>();
        for (String iface : info.interfaces) {
            interfaces.add(iface.replace('/', '.'));
        }
        String superName = info.superName == null ? null : info.superName.replace('/', '.');
        ParsedFile.Type type = new ParsedFile.Type(
                fqn,
                simple,
                kindOf(info),
                visibility(info.access),
                (info.access & Opcodes.ACC_STATIC) != 0,
                (info.access & Opcodes.ACC_FINAL) != 0,
                (info.access & Opcodes.ACC_ABSTRACT) != 0 || (info.access & Opcodes.ACC_INTERFACE) != 0,
                0,
                info.annotations,
                superName,
                interfaces,
                List.of(),
                fields,
                methods
        );
        return new ParsedFile(relativePath, moduleName, ParsedFile.FileKind.BYTECODE, packageName, List.of(), List.of(type));
    }

    private static NodeKind kindOf(ClassInfo info) {
        if ((info.access & Opcodes.ACC_ANNOTATION) != 0) {
            return NodeKind.ANNOTATION_TYPE;
        }
        if ((info.access & Opcodes.ACC_ENUM) != 0) {
            return NodeKind.ENUM;
        }
        if ((info.access & Opcodes.ACC_INTERFACE) != 0) {
            return NodeKind.INTERFACE;
        }
        if ("java/lang/Record".equals(info.superName)) {
            return NodeKind.RECORD;
        }
        return NodeKind.CLASS;
    }

    private static Visibility visibility(int access) {
        if ((access & Opcodes.ACC_PUBLIC) != 0) {
            return Visibility.PUBLIC;
        }
        if ((access & Opcodes.ACC_PROTECTED) != 0) {
            return Visibility.PROTECTED;
        }
        if ((access & Opcodes.ACC_PRIVATE) != 0) {
            return Visibility.PRIVATE;
        }
        return Visibility.PACKAGE;
    }

    private static List<String> argumentTypes(String descriptor) {
        List<String> types = new ArrayList<>();
        int cursor = 1;
        while (cursor < descriptor.length() && descriptor.charAt(cursor) != ')') {
            String decoded = Descriptors.decodeType(descriptor.substring(cursor));
            if (decoded == null) {
                break;
            }
            types.add(decoded);
            cursor = advance(descriptor, cursor);
            if (cursor < 0) {
                break;
            }
        }
        return types;
    }

    private static String returnType(String descriptor) {
        int end = descriptor.indexOf(')');
        if (end < 0 || end + 1 >= descriptor.length()) {
            return "void";
        }
        String decoded = Descriptors.decodeType(descriptor.substring(end + 1));
        return decoded == null ? "void" : decoded;
    }

    private static int advance(String descriptor, int cursor) {
        while (cursor < descriptor.length() && descriptor.charAt(cursor) == '[') {
            cursor++;
        }
        if (cursor >= descriptor.length()) {
            return -1;
        }
        if (descriptor.charAt(cursor) == 'L') {
            int semi = descriptor.indexOf(';', cursor);
            return semi < 0 ? -1 : semi + 1;
        }
        return cursor + 1;
    }

    private static AnnotationVisitor captureAnnotation(List<String> sink, String descriptor) {
        Map<String, List<String>> pairs = new LinkedHashMap<>();
        return new AnnotationVisitor(Opcodes.ASM9) {
            @Override
            public void visit(String name, Object value) {
                add(name, stringify(value));
            }

            @Override
            public void visitEnum(String name, String descriptor, String value) {
                add(name, value);
            }

            @Override
            public AnnotationVisitor visitArray(String name) {
                return new AnnotationVisitor(Opcodes.ASM9) {
                    @Override
                    public void visit(String ignored, Object value) {
                        add(name, stringify(value));
                    }

                    @Override
                    public void visitEnum(String ignored, String enumDescriptor, String value) {
                        add(name, value);
                    }
                };
            }

            @Override
            public void visitEnd() {
                Map<String, String> flat = new LinkedHashMap<>();
                List<String> keys = new ArrayList<>(pairs.keySet());
                keys.sort(String::compareTo);
                for (String key : keys) {
                    flat.put(key, String.join("|", pairs.get(key)));
                }
                // Array elements are joined with '|' so one attribute can hold several mapping paths or topics.
                sink.add(AnnotationValues.pack(Descriptors.annotationName(descriptor), flat));
            }

            private void add(String name, String value) {
                if (name == null || value == null) {
                    return;
                }
                pairs.computeIfAbsent(name, ignored -> new ArrayList<>()).add(value);
            }
        };
    }

    private static String stringify(Object value) {
        if (value == null) {
            return "";
        }
        if (value instanceof org.objectweb.asm.Type type) {
            String name = type.getClassName();
            return name == null ? type.getDescriptor() : name;
        }
        return String.valueOf(value);
    }

    private static boolean interestingOwner(String owner) {
        if (owner == null || owner.isBlank() || owner.charAt(0) == '[') {
            return false;
        }
        // JDK calls would dominate the graph and are not part of the repository's own symbols.
        return !(owner.startsWith("java/")
                || owner.startsWith("javax/")
                || owner.startsWith("jdk/")
                || owner.startsWith("sun/")
                || owner.startsWith("com/sun/"));
    }

    private static final class Visitor extends ClassVisitor {
        private final ClassInfo info;

        private Visitor(ClassInfo info) {
            super(Opcodes.ASM9);
            this.info = info;
        }

        @Override
        public void visit(int version, int access, String name, String signature, String superName, String[] interfaces) {
            info.access = access;
            info.name = name;
            info.superName = superName;
            info.interfaces = interfaces == null ? List.of() : List.of(interfaces);
            boolean synthetic = (access & Opcodes.ACC_SYNTHETIC) != 0;
            // Anonymous and local classes are named Outer$1, Outer$2, and so on. They are compiler artifacts.
            boolean anonymous = name.matches(".*\\$\\d.*");
            info.skip = synthetic || anonymous;
        }

        @Override
        public AnnotationVisitor visitAnnotation(String descriptor, boolean visible) {
            return captureAnnotation(info.annotations, descriptor);
        }

        @Override
        public FieldVisitor visitField(int access, String name, String descriptor, String signature, Object value) {
            if (info.skip || (access & Opcodes.ACC_SYNTHETIC) != 0) {
                return null;
            }
            FieldInfo field = new FieldInfo();
            field.access = access;
            field.name = name;
            field.descriptor = descriptor;
            info.fields.add(field);
            return new FieldVisitor(Opcodes.ASM9) {
                @Override
                public AnnotationVisitor visitAnnotation(String annotationDescriptor, boolean visible) {
                    return captureAnnotation(field.annotations, annotationDescriptor);
                }
            };
        }

        @Override
        public MethodVisitor visitMethod(int access, String name, String descriptor, String signature, String[] exceptions) {
            // Bridge methods exist only for generic erasure. <clinit> is the static initializer, not an API member.
            // Constructors stay: <init> is how object creation is recorded.
            if (info.skip || (access & (Opcodes.ACC_SYNTHETIC | Opcodes.ACC_BRIDGE)) != 0 || "<clinit>".equals(name)) {
                return null;
            }
            MethodInfo method = new MethodInfo();
            method.access = access;
            method.name = name;
            method.descriptor = descriptor;
            info.methods.add(method);
            return new MethodVisitor(Opcodes.ASM9) {
                // Slot 0 is 'this' on instance methods. Parameter names are recovered from the local-variable table
                // only when the compiler did not emit a MethodParameters attribute.
                private int slotsSeen = ((access & Opcodes.ACC_STATIC) != 0) ? 0 : 1;

                @Override
                public void visitLineNumber(int line, Label start) {
                    // The first line-number entry is the method's declaration line when debug info is present.
                    if (method.line == 0) {
                        method.line = line;
                    }
                }

                @Override
                public void visitParameter(String parameterName, int parameterAccess) {
                    method.parameterNames.add(parameterName == null ? "arg" + method.parameterNames.size() : parameterName);
                }

                @Override
                public void visitLocalVariable(String variableName, String variableDescriptor, String variableSignature,
                                                Label start, Label end, int index) {
                    if ("this".equals(variableName)) {
                        return;
                    }
                    if (index == slotsSeen && method.parameterNames.size() < Descriptors.arity(descriptor)) {
                        method.parameterNames.add(variableName);
                        // long and double take two local slots, so the next parameter is not at index+1.
                        slotsSeen += ("J".equals(variableDescriptor) || "D".equals(variableDescriptor)) ? 2 : 1;
                    }
                }

                @Override
                public AnnotationVisitor visitAnnotation(String annotationDescriptor, boolean visible) {
                    return captureAnnotation(method.annotations, annotationDescriptor);
                }

                @Override
                public void visitMethodInsn(int opcode, String owner, String methodName, String methodDescriptor, boolean isInterface) {
                    if (!interestingOwner(owner) || "<clinit>".equals(methodName)) {
                        return;
                    }
                    method.calls.add(new ParsedFile.Call(
                            methodName,
                            Math.max(Descriptors.arity(methodDescriptor), 0),
                            null,
                            false,
                            method.line,
                            owner.replace('/', '.'),
                            methodDescriptor,
                            List.of(),
                            List.of()
                    ));
                }
            };
        }
    }

    private static final class ClassInfo {
        private int access;
        private String name;
        private String superName;
        private List<String> interfaces = List.of();
        private boolean skip;
        private final List<String> annotations = new ArrayList<>();
        private final List<FieldInfo> fields = new ArrayList<>();
        private final List<MethodInfo> methods = new ArrayList<>();
    }

    private static final class FieldInfo {
        private int access;
        private String name;
        private String descriptor;
        private final List<String> annotations = new ArrayList<>();
    }

    private static final class MethodInfo {
        private int access;
        private String name;
        private String descriptor;
        private int line;
        private final List<String> annotations = new ArrayList<>();
        private final List<String> parameterNames = new ArrayList<>();
        private final List<ParsedFile.Call> calls = new ArrayList<>();
    }
}
