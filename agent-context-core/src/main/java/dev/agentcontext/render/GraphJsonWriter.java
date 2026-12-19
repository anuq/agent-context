package dev.agentcontext.render;

import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.core.util.DefaultIndenter;
import com.fasterxml.jackson.core.util.DefaultPrettyPrinter;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.agentcontext.AgentContextInfo;
import dev.agentcontext.model.ContextGraph;
import dev.agentcontext.model.ModuleInfo;
import dev.agentcontext.model.SymbolEdge;
import dev.agentcontext.model.SymbolNode;

import java.io.IOException;
import java.io.StringWriter;
import java.nio.file.Path;
import java.util.List;

/**
 * Writes {@code graph.json} with a fixed field order and LF indentation.
 * The graph is already sorted, so an unchanged repository produces a byte-stable file and a clean git diff.
 */
public final class GraphJsonWriter {
    private GraphJsonWriter() {
    }

    public static void write(Path path, ContextGraph graph) throws IOException {
        TextFiles.write(path, toJson(graph));
    }

    public static String toJson(ContextGraph graph) throws IOException {
        StringWriter writer = new StringWriter();
        ObjectMapper mapper = new ObjectMapper();
        DefaultPrettyPrinter printer = new DefaultPrettyPrinter();
        DefaultIndenter indenter = new DefaultIndenter("  ", "\n");
        printer.indentObjectsWith(indenter);
        printer.indentArraysWith(indenter);
        try (JsonGenerator generator = mapper.createGenerator(writer)) {
            generator.setPrettyPrinter(printer);
            generator.writeStartObject();
            generator.writeStringField("schemaVersion", graph.schemaVersion());
            generator.writeStringField("generator", AgentContextInfo.GENERATOR);
            generator.writeStringField("generatorVersion", graph.generatorVersion());
            generator.writeStringField("tokenizer", graph.tokenizer());
            generator.writeNumberField("nodeCount", graph.nodes().size());
            generator.writeNumberField("edgeCount", graph.edges().size());
            // Capability flags are a fixed list, not discovered at runtime, so the JSON does not reshuffle between builds.
            generator.writeArrayFieldStart("features");
            for (String feature : List.of(
                    "bytecode",
                    "deterministic-output",
                    "framework-edges",
                    "incremental-cache",
                    "pagerank",
                    "symbol-resolution"
            )) {
                generator.writeString(feature);
            }
            generator.writeEndArray();
            generator.writeArrayFieldStart("modules");
            for (ModuleInfo module : graph.modules()) {
                generator.writeStartObject();
                generator.writeStringField("name", module.name());
                generator.writeStringField("path", module.path());
                generator.writeArrayFieldStart("dependencies");
                for (String dependency : module.dependencies()) {
                    generator.writeString(dependency);
                }
                generator.writeEndArray();
                generator.writeEndObject();
            }
            generator.writeEndArray();
            generator.writeArrayFieldStart("nodes");
            for (SymbolNode node : graph.nodes()) {
                writeNode(generator, node);
            }
            generator.writeEndArray();
            generator.writeArrayFieldStart("edges");
            for (SymbolEdge edge : graph.edges()) {
                generator.writeStartObject();
                generator.writeStringField("from", edge.from());
                generator.writeStringField("to", edge.to());
                generator.writeStringField("kind", edge.kind().name());
                generator.writeNumberField("line", edge.line());
                generator.writeEndObject();
            }
            generator.writeEndArray();
            generator.writeEndObject();
        }
        return writer.toString();
    }

    private static void writeNode(JsonGenerator generator, SymbolNode node) throws IOException {
        generator.writeStartObject();
        generator.writeStringField("id", node.id());
        generator.writeStringField("kind", node.kind().name());
        generator.writeStringField("name", node.name());
        generator.writeStringField("qualifiedName", node.qualifiedName());
        generator.writeStringField("module", node.module());
        generator.writeStringField("packageName", node.packageName());
        if (node.file() != null) {
            generator.writeStringField("file", node.file());
        }
        generator.writeNumberField("line", node.line());
        generator.writeStringField("signature", node.signature());
        generator.writeStringField("visibility", node.visibility().name());
        generator.writeStringField("origin", node.origin().name());
        if (node.descriptor() != null) {
            generator.writeStringField("descriptor", node.descriptor());
        }
        generator.writeBooleanField("external", node.external());
        generator.writeBooleanField("static", node.isStatic());
        generator.writeBooleanField("final", node.isFinal());
        generator.writeBooleanField("abstract", node.isAbstract());
        generator.writeArrayFieldStart("annotations");
        for (String annotation : node.annotations()) {
            generator.writeString(annotation);
        }
        generator.writeEndArray();
        if (!node.imports().isEmpty()) {
            generator.writeArrayFieldStart("imports");
            for (String imported : node.imports()) {
                generator.writeString(imported);
            }
            generator.writeEndArray();
        }
        generator.writeEndObject();
    }
}
