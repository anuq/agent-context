package dev.agentcontext.cache;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.ArrayList;
import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public record CachedModule(String name, String path, List<String> dependencies) {
    public CachedModule {
        path = path == null || path.isBlank() ? "." : path;
        dependencies = dependencies == null ? List.of() : List.copyOf(new ArrayList<>(dependencies));
    }
}
