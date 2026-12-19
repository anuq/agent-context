package dev.agentcontext;

import dev.agentcontext.model.EdgeKind;
import dev.agentcontext.model.NodeKind;
import dev.agentcontext.model.Origin;
import dev.agentcontext.model.SymbolEdge;
import dev.agentcontext.model.SymbolNode;
import dev.agentcontext.resolve.Descriptors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SymbolGraphTest {
    @TempDir
    Path temp;

    @Test
    void resolvesSourceSymbolsCallsAndImplements() throws Exception {
        RepoFixture repo = RepoFixture.create(temp.resolve("repo"), "demo");
        repo.write("demo/Payments.java", """
                package demo;
                public interface Payments {
                    String charge(String customer, int cents);
                    void charge(String customer);
                }
                """);
        repo.write("demo/PaymentsImpl.java", """
                package demo;
                public class PaymentsImpl implements Payments {
                    @Override
                    public String charge(String customer, int cents) {
                        return customer + ":" + cents;
                    }
                    @Override
                    public void charge(String customer) {
                    }
                }
                """);
        repo.write("demo/Checkout.java", """
                package demo;
                import org.springframework.web.bind.annotation.RestController;
                @RestController
                public class Checkout {
                    private final Payments payments;
                    public Checkout(Payments payments) {
                        this.payments = payments;
                    }
                    public String run() {
                        payments.charge("ada", 42);
                        return "ok";
                    }
                    public void ping() {
                        payments.charge("ada");
                    }
                }
                """);
        var result = repo.build(temp.resolve("out"), 2048, false);
        var graph = result.graph();
        SymbolNode checkout = graph.findById("demo.Checkout").orElseThrow();
        assertEquals(NodeKind.CLASS, checkout.kind());
        assertTrue(checkout.annotations().contains("org.springframework.web.bind.annotation.RestController"));
        assertTrue(graph.nodes().stream().anyMatch(node -> node.kind() == NodeKind.RECORD || node.name().equals("Payments")));
        assertTrue(hasEdge(graph.edges(), EdgeKind.IMPLEMENTS, "demo.PaymentsImpl", "demo.Payments"));
        SymbolNode charge = graph.nodes().stream()
                .filter(node -> node.id().startsWith("demo.Payments#charge") && node.descriptor() != null
                        && node.descriptor().contains("I)"))
                .findFirst()
                .orElseThrow();
        SymbolNode run = graph.nodes().stream()
                .filter(node -> node.id().startsWith("demo.Checkout#run"))
                .findFirst()
                .orElseThrow();
        assertTrue(graph.edgesOf(EdgeKind.CALLS).stream()
                .anyMatch(edge -> edge.from().equals(run.id()) && edge.to().equals(charge.id())));
        SymbolNode voidCharge = graph.nodes().stream()
                .filter(node -> node.id().startsWith("demo.Payments#charge") && "(Ljava/lang/String;)V".equals(node.descriptor()))
                .findFirst()
                .orElseThrow();
        SymbolNode ping = graph.nodes().stream().filter(node -> node.id().startsWith("demo.Checkout#ping")).findFirst().orElseThrow();
        assertTrue(graph.edgesOf(EdgeKind.CALLS).stream()
                .anyMatch(edge -> edge.from().equals(ping.id()) && edge.to().equals(voidCharge.id())));
        assertTrue(graph.edgesOf(EdgeKind.OVERRIDES).stream()
                .anyMatch(edge -> edge.to().equals(charge.id()) && edge.from().startsWith("demo.PaymentsImpl#charge")));
        assertTrue(graph.nodes().stream().anyMatch(node -> node.kind() == NodeKind.FILE && !node.imports().isEmpty()));
        assertTrue(result.repoMapTokens() <= 2048);
        assertTrue(result.repoMap().contains("Context tokens served"));
    }

    @Test
    void bytecodeDescriptorsAndGeneratedMembers() throws Exception {
        RepoFixture repo = RepoFixture.create(temp.resolve("repo"), "demo");
        repo.write("demo/Person.java", """
                package demo;
                public class Person {
                    private String name;
                    public String hello(String other) {
                        return name + other;
                    }
                }
                """);
        repo.compile();
        Path classFile = repo.classRoot.resolve("demo/Person.class");
        byte[] rewritten = withGetter(Files.readAllBytes(classFile));
        Files.write(classFile, rewritten);
        var graph = repo.build(temp.resolve("out"), 1024, false).graph();
        SymbolNode getter = graph.nodes().stream()
                .filter(node -> node.id().startsWith("demo.Person#getName"))
                .findFirst()
                .orElseThrow();
        assertEquals(Origin.BYTECODE, getter.origin());
        assertEquals("()Ljava/lang/String;", getter.descriptor());
        SymbolNode hello = graph.nodes().stream()
                .filter(node -> "hello".equals(node.name()) && node.id().startsWith("demo.Person#"))
                .findFirst()
                .orElseThrow();
        assertEquals(Origin.SOURCE_AND_BYTECODE, hello.origin());
        assertEquals("(Ljava/lang/String;)Ljava/lang/String;", hello.descriptor());
        assertTrue(graph.edgesOf(EdgeKind.IMPLEMENTS).isEmpty() || graph.findById("demo.Person").isPresent());
    }

    @Test
    void brokenSourceDoesNotFailTheBuild() throws Exception {
        RepoFixture repo = RepoFixture.create(temp.resolve("repo"), "demo");
        repo.write("demo/Ok.java", """
                package demo;
                public class Ok {
                    public int value() { return 1; }
                }
                """);
        repo.write("demo/Broken.java", "package demo; class {{{");
        var result = repo.build(temp.resolve("out"), 512, false);
        assertTrue(result.graph().findById("demo.Ok").isPresent());
        assertFalse(result.warnings().isEmpty());
    }

    @Test
    void descriptorsRoundTrip() {
        assertEquals("(Ljava/lang/String;I)Ljava/lang/String;",
                Descriptors.method("java.lang.String", java.util.List.of("java.lang.String", "int")));
        assertEquals(2, Descriptors.arity("(Ljava/lang/String;I)Ljava/lang/String;"));
        assertEquals("java.lang.String", Descriptors.decodeType("Ljava/lang/String;"));
        assertEquals("int[]", Descriptors.decodeType("[I"));
    }

    private static boolean hasEdge(java.util.List<SymbolEdge> edges, EdgeKind kind, String from, String to) {
        return edges.stream().anyMatch(edge -> edge.kind() == kind && edge.from().equals(from) && edge.to().equals(to));
    }

    private static byte[] withGetter(byte[] original) {
        var reader = new org.objectweb.asm.ClassReader(original);
        var writer = new ClassWriter(reader, 0);
        reader.accept(new org.objectweb.asm.ClassVisitor(Opcodes.ASM9, writer) {
            @Override
            public void visitEnd() {
                MethodVisitor method = visitMethod(Opcodes.ACC_PUBLIC, "getName", "()Ljava/lang/String;", null, null);
                method.visitCode();
                method.visitVarInsn(Opcodes.ALOAD, 0);
                method.visitFieldInsn(Opcodes.GETFIELD, "demo/Person", "name", "Ljava/lang/String;");
                method.visitInsn(Opcodes.ARETURN);
                method.visitMaxs(1, 1);
                method.visitEnd();
                super.visitEnd();
            }
        }, 0);
        return writer.toByteArray();
    }
}
