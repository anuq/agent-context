package dev.agentcontext.parse;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLMapper;
import dev.agentcontext.model.NodeKind;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Flattens YAML application properties into config keys. Property values are
 * never retained, including values whose keys do not look sensitive.
 * A key that looks like a credential is marked {@code redacted} in its signature;
 * every other key is stored without its value as well.
 */
public final class ConfigParser {
    private static final ObjectMapper YAML = YAMLMapper.builder().build();

    public Optional<ParsedFile> parse(Path path, String relativePath, String moduleName, List<String> warnings) {
        try {
            List<JsonNode> documents = new ArrayList<>();
            try (var parser = YAML.createParser(path.toFile())) {
                Iterator<JsonNode> values = YAML.readValues(parser, JsonNode.class);
                while (values.hasNext()) {
                    JsonNode node = values.next();
                    if (node != null && !node.isNull()) {
                        documents.add(node);
                    }
                }
            }
            return Optional.of(extract(documents, path, relativePath, moduleName));
        } catch (IOException | RuntimeException exception) {
            warnings.add(relativePath + ": " + exception.getMessage());
            return Optional.empty();
        }
    }

    private static ParsedFile extract(List<JsonNode> documents, Path path, String relativePath, String moduleName) {
        String fileProfile = profileOf(path.getFileName().toString());
        // Profiles belong to the document that declared the key. A later document must not relabel earlier keys.
        Map<String, LinkedHashSet<String>> profilesByKey = new LinkedHashMap<>();
        for (JsonNode document : documents) {
            String documentProfile = fileProfile;
            // A multi-document file can activate a profile inside the document, overriding the file-name profile.
            JsonNode activated = document.path("spring").path("config").path("activate").path("on-profile");
            if (activated.isTextual() && !activated.asText().isBlank()) {
                documentProfile = activated.asText().trim();
            }
            Set<String> keys = new LinkedHashSet<>();
            // flatten records key paths only. Scalar values are read and then dropped.
            flatten(document, "", keys);
            for (String key : keys) {
                LinkedHashSet<String> profiles = profilesByKey.computeIfAbsent(key, ignored -> new LinkedHashSet<>());
                if (documentProfile != null && !documentProfile.isBlank()) {
                    profiles.add(documentProfile);
                }
            }
        }
        List<ParsedFile.Resource> resources = new ArrayList<>();
        for (Map.Entry<String, LinkedHashSet<String>> entry : profilesByKey.entrySet()) {
            String key = entry.getKey();
            List<String> labels = new ArrayList<>(entry.getValue());
            labels.sort(String::compareTo);
            String signature = "config " + key + (labels.isEmpty() ? "" : " profile=" + String.join(",", labels));
            // The value is already absent. The marker tells a reader the key was recognized as sensitive.
            if (SensitiveKeys.matches(key)) {
                signature = signature + " redacted";
            }
            resources.add(new ParsedFile.Resource(
                    key,
                    key,
                    NodeKind.CONFIG,
                    signature,
                    0,
                    labels,
                    List.of(),
                    List.of(),
                    ""
            ));
        }
        return new ParsedFile(relativePath, moduleName, ParsedFile.FileKind.CONFIG, "", List.of(), List.of(), resources);
    }

    private static void flatten(JsonNode node, String prefix, Set<String> keys) {
        if (node == null || node.isNull()) {
            if (!prefix.isBlank()) {
                keys.add(prefix);
            }
            return;
        }
        if (node.isObject()) {
            Iterator<Map.Entry<String, JsonNode>> fields = node.fields();
            boolean any = false;
            while (fields.hasNext()) {
                any = true;
                Map.Entry<String, JsonNode> field = fields.next();
                String next = prefix.isBlank() ? field.getKey() : prefix + "." + field.getKey();
                flatten(field.getValue(), next, keys);
            }
            if (!any && !prefix.isBlank()) {
                keys.add(prefix);
            }
            return;
        }
        if (node.isArray()) {
            // The list itself is one key. Object elements are flattened under that same prefix, without indexes,
            // so list order changes do not invent new config nodes.
            if (!prefix.isBlank()) {
                keys.add(prefix);
            }
            for (JsonNode child : node) {
                if (child != null && child.isObject()) {
                    flatten(child, prefix, keys);
                }
            }
            return;
        }
        if (!prefix.isBlank()) {
            keys.add(prefix);
        }
    }

    public static String profileOf(String fileName) {
        String lower = fileName.toLowerCase(Locale.ROOT);
        String stem = lower.endsWith(".yaml") ? lower.substring(0, lower.length() - 5)
                : lower.endsWith(".yml") ? lower.substring(0, lower.length() - 4) : lower;
        if (stem.equals("application") || stem.equals("bootstrap")) {
            return "default";
        }
        if (stem.startsWith("application-") && stem.length() > "application-".length()) {
            return stem.substring("application-".length());
        }
        if (stem.startsWith("bootstrap-") && stem.length() > "bootstrap-".length()) {
            return stem.substring("bootstrap-".length());
        }
        return stem;
    }
}
