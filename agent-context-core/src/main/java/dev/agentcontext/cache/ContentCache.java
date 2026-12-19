package dev.agentcontext.cache;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import dev.agentcontext.AgentContextInfo;
import dev.agentcontext.parse.ParsedFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Parsed-file cache keyed by SHA-256. Resolution always runs again so cross-file
 * links stay current; unchanged files are not reparsed.
 * {@link AgentContextInfo#CACHE_VERSION} is stored with the file. A mismatch drops every
 * entry, because a parser or schema change can make an old {@code ParsedFile} unsafe to reuse.
 */
public final class ContentCache {
    // Sorted keys keep .cache.json stable when the same files are parsed again.
    private static final ObjectMapper MAPPER = JsonMapper.builder()
            .enable(SerializationFeature.INDENT_OUTPUT)
            .enable(MapperFeature.SORT_PROPERTIES_ALPHABETICALLY)
            .enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS)
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .build();

    private final Path file;
    private final Map<String, Entry> files = new TreeMap<>();
    private final Map<String, CachedModule> modules = new TreeMap<>();

    private ContentCache(Path file) {
        this.file = file;
    }

    public static ContentCache load(Path file, List<String> warnings) {
        ContentCache cache = new ContentCache(file);
        if (!Files.isRegularFile(file)) {
            return cache;
        }
        try {
            CacheFile stored = MAPPER.readValue(file.toFile(), CacheFile.class);
            // Ignore a cache written by an older parser shape. The next save rewrites it at the current version.
            if (stored != null && AgentContextInfo.CACHE_VERSION.equals(stored.schemaVersion)) {
                if (stored.files != null) {
                    cache.files.putAll(stored.files);
                }
                if (stored.modules != null) {
                    for (CachedModule module : stored.modules) {
                        if (module != null && module.name() != null) {
                            cache.modules.put(module.name(), module);
                        }
                    }
                }
            }
        } catch (IOException exception) {
            // A truncated or hand-edited cache is not fatal. The build reparses and writes a new one.
            warnings.add("Ignoring unreadable cache " + file + ": " + exception.getMessage());
        }
        return cache;
    }

    public ParsedFile reuse(String relativePath, String sha256) {
        Entry entry = files.get(relativePath);
        // Both the path and the content hash must match. A moved file is parsed again under its new path.
        if (entry == null || entry.parsed == null || !sha256.equals(entry.sha256)) {
            return null;
        }
        return entry.parsed;
    }

    public void put(String sha256, ParsedFile parsed) {
        Entry entry = new Entry();
        entry.sha256 = sha256;
        entry.parsed = parsed;
        files.put(parsed.relativePath(), entry);
    }

    public void remove(String relativePath) {
        files.remove(relativePath);
    }

    public void putModule(CachedModule module) {
        modules.put(module.name(), module);
    }

    public void retainModuleFiles(String moduleName, Set<String> seenPaths) {
        files.entrySet().removeIf(entry -> {
            ParsedFile parsed = entry.getValue().parsed;
            return parsed != null && moduleName.equals(parsed.moduleName()) && !seenPaths.contains(entry.getKey());
        });
    }

    public void retainModules(Set<String> moduleNames) {
        modules.keySet().retainAll(moduleNames);
        files.entrySet().removeIf(entry -> {
            ParsedFile parsed = entry.getValue().parsed;
            return parsed == null || !moduleNames.contains(parsed.moduleName());
        });
    }

    public List<CachedModule> modules() {
        return List.copyOf(modules.values());
    }

    public List<ParsedFile> parsedFiles() {
        List<ParsedFile> parsed = new ArrayList<>();
        for (Entry entry : files.values()) {
            if (entry.parsed != null) {
                parsed.add(entry.parsed);
            }
        }
        return parsed;
    }

    public void save() throws IOException {
        if (file.getParent() != null) {
            Files.createDirectories(file.getParent());
        }
        CacheFile stored = new CacheFile();
        stored.schemaVersion = AgentContextInfo.CACHE_VERSION;
        stored.files = new TreeMap<>(files);
        stored.modules = new ArrayList<>(modules.values());
        MAPPER.writeValue(file.toFile(), stored);
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static final class CacheFile {
        public String schemaVersion;
        public List<CachedModule> modules = new ArrayList<>();
        public Map<String, Entry> files = new LinkedHashMap<>();
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static final class Entry {
        public String sha256;
        public ParsedFile parsed;
    }
}
