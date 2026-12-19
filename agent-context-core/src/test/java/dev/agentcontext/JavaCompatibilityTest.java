package dev.agentcontext;

import dev.agentcontext.parse.BytecodeParser;
import dev.agentcontext.parse.ParsedFile;
import dev.agentcontext.parse.SourceParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JavaCompatibilityTest {
    @TempDir
    Path temp;

    @Test
    void bytecodeParserReadsJava25AndJava26ClassFiles() throws Exception {
        assertParsed(Opcodes.V25, "demo/Java25Type");
        assertParsed(Opcodes.V26, "demo/Java26Type");
        assertEquals(69, Opcodes.V25 & 0xFFFF);
        assertEquals(70, Opcodes.V26 & 0xFFFF);
    }

    @Test
    void sourceParserReadsJava21To25Syntax() throws Exception {
        Path file = temp.resolve("Modern.java");
        Files.writeString(file, """
                package demo;
                public class Modern {
                    record Point(int x, int y) {}

                    String describe(Object value) {
                        return switch (value) {
                            case Integer number when number > 0 -> "positive";
                            case Point(int x, int y) -> x + "," + y;
                            case String text -> text;
                            case null, default -> "other";
                        };
                    }

                    int sum(java.util.List<String> items) {
                        int total = 0;
                        for (var _ : items) {
                            total++;
                        }
                        return total;
                    }
                }
                """);
        List<String> warnings = new ArrayList<>();
        ParsedFile parsed = new SourceParser().parse(file, "Modern.java", "demo", warnings).orElseThrow();
        assertTrue(warnings.isEmpty(), warnings.toString());
        assertTrue(parsed.types().stream().anyMatch(type -> type.fqn().equals("demo.Modern")));
        assertTrue(parsed.types().stream().anyMatch(type -> type.fqn().equals("demo.Modern$Point")));
        ParsedFile.Type modern = parsed.types().stream().filter(type -> type.fqn().equals("demo.Modern")).findFirst().orElseThrow();
        assertTrue(modern.methods().stream().anyMatch(method -> method.name().equals("describe")));
        assertTrue(modern.methods().stream().anyMatch(method -> method.name().equals("sum")));
    }

    private void assertParsed(int version, String internalName) throws Exception {
        Path file = temp.resolve(internalName.substring(internalName.lastIndexOf('/') + 1) + ".class");
        Files.write(file, classFile(version, internalName));
        List<String> warnings = new ArrayList<>();
        ParsedFile parsed = new BytecodeParser().parse(file, file.getFileName().toString(), "demo", warnings).orElseThrow();
        assertTrue(warnings.isEmpty(), warnings.toString());
        assertEquals(1, parsed.types().size());
        assertEquals(internalName.replace('/', '.'), parsed.types().get(0).fqn());
        assertTrue(parsed.types().get(0).methods().stream().anyMatch(method -> method.name().equals("name")));
    }

    private static byte[] classFile(int version, String internalName) {
        ClassWriter writer = new ClassWriter(0);
        writer.visit(version, Opcodes.ACC_PUBLIC, internalName, null, "java/lang/Object", null);
        MethodVisitor constructor = writer.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        constructor.visitCode();
        constructor.visitVarInsn(Opcodes.ALOAD, 0);
        constructor.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        constructor.visitInsn(Opcodes.RETURN);
        constructor.visitMaxs(1, 1);
        constructor.visitEnd();
        MethodVisitor method = writer.visitMethod(Opcodes.ACC_PUBLIC, "name", "()Ljava/lang/String;", null, null);
        method.visitCode();
        method.visitLdcInsn(internalName);
        method.visitInsn(Opcodes.ARETURN);
        method.visitMaxs(1, 1);
        method.visitEnd();
        writer.visitEnd();
        return writer.toByteArray();
    }
}
