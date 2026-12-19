# agent-context-core

Library that discovers Maven modules, parses Java, bytecode, SQL, and YAML, assembles a deterministic symbol graph, and writes `.context/`. The Maven plugin and CLI both call this module.

## Pipeline

`AgentContextPipeline.run` takes a file lock on `.context/.lock`, then:

1. Uses `request.modules()` when the caller supplied them (Maven plugin: the current module). Otherwise `RepoDiscoverer` walks `pom.xml` module lists.
2. For each module, hashes every input with SHA-256. `ContentCache` reuses a previous `ParsedFile` when the hash matches. Unchanged files are not reparsed. Resolution always runs again.
3. Cache misses go to `SourceParser` (`.java`), `BytecodeParser` (`.class`), `SqlParser` (SQL / PL/SQL / utPLSQL), or `ConfigParser` (YAML). `ResourceScanner` finds SQL and YAML without walking `target/`.
4. `GraphAssembler` merges source and bytecode, resolves names and calls, then `FrameworkLinker` and `ResourceLinker` add Spring, Feign, Kafka, JPA, SQL, and config edges. `ServiceLoader` then invokes any `GraphAugmentor` implementations.
5. The pipeline writes `graph.json`, `repo-map.md`, and `modules/*.md`. `IdePointers` updates `AGENTS.md`, `CLAUDE.md`, `.github/copilot-instructions.md`, and `.cursor/rules/agent-context.mdc` when the request asks for it.

`PageRanker`, `Slicer`, `ContextChecker`, and `Benchmarker` read the assembled `ContextGraph`. They are not part of the write path inside `AgentContextPipeline`.

```mermaid
flowchart TD
  request["BuildRequest"]
  discover["RepoDiscoverer"]
  modules["ModuleSpec list"]
  hash["ContentHash SHA-256"]
  cache["ContentCache"]
  source["SourceParser"]
  bytecode["BytecodeParser"]
  sql["SqlParser"]
  config["ConfigParser"]
  scanner["ResourceScanner"]
  parsed["ParsedFile list"]
  assembler["GraphAssembler"]
  framework["FrameworkLinker"]
  resources["ResourceLinker"]
  spi["GraphAugmentor SPI"]
  contextGraph["ContextGraph"]
  repoMap["RepoMapRenderer"]
  modulesMd["ModuleSummaryRenderer"]
  json["GraphJsonWriter"]
  ide["IdePointers"]
  rank["PageRanker"]
  slicer["Slicer"]
  checker["ContextChecker"]
  bench["Benchmarker"]
  context[".context/"]

  request --> discover
  request --> modules
  discover --> modules
  modules --> scanner
  modules --> hash
  hash --> cache
  cache -->|hit| parsed
  cache -->|miss| source
  cache -->|miss| bytecode
  cache -->|miss| sql
  cache -->|miss| config
  scanner --> sql
  scanner --> config
  source --> parsed
  bytecode --> parsed
  sql --> parsed
  config --> parsed
  parsed --> assembler
  assembler --> framework
  assembler --> resources
  assembler --> spi
  framework --> contextGraph
  resources --> contextGraph
  spi --> contextGraph
  contextGraph --> repoMap
  contextGraph --> modulesMd
  contextGraph --> json
  contextGraph --> rank
  rank --> slicer
  rank --> repoMap
  contextGraph --> checker
  contextGraph --> bench
  slicer --> bench
  repoMap --> context
  modulesMd --> context
  json --> context
  contextGraph --> ide
  ide --> context
```

CLI `build` leaves `modules` unset, so discovery runs. The Maven plugin passes one `ModuleSpec` and sets `mergeWithCache=true` so each reactor module updates the shared cache. `ContextChecker` rebuilds into a temporary directory with `updateIdePointers=false`. A CLI check keeps `mergeWithCache=false` and rediscovers every module. A Maven check copies `.cache.json` into the temp directory and keeps `mergeWithCache=true` so sibling modules remain in the comparison. The checker then diffs `graph.json`, `repo-map.md`, and `modules/`.

## Class reference

### `dev.agentcontext`

| Class | Role |
| --- | --- |
| `AgentContextInfo` | Generator version `0.1.0`, schema `1.0.0`, cache version `1.2.0`, default budget 2048, default encoding `o200k_base`. |

### `dev.agentcontext.build`

| Class | Role |
| --- | --- |
| `AgentContextPipeline` | Orchestrates discovery or supplied modules, cache, parse, assemble, render, and IDE pointer updates. Holds `.context/.lock` for the run. |
| `RepoDiscoverer` | Walks aggregator `pom.xml` `<modules>`. Indexes a leaf when it has Java sources, compiled classes, SQL, or YAML. Skips empty modules. |
| `ModuleSpec` | Module name, directory, source roots, class roots, and Maven dependencies. |
| `BuildRequest` | Repository root, output dir, token budget, encoding, test inclusion, IDE pointers, module list, and `mergeWithCache`. |
| `BuildResult` | Assembled graph, cache stats, output dir, warnings, repo map, module summaries, and repo-map token count. |
| `CacheStats` | Cache hit count, miss count, and missed paths. |
| `ContextChecker` | Rebuilds into a temp directory and reports missing or stale `graph.json`, `repo-map.md`, and `modules/*.md`. |

### `dev.agentcontext.cache`

| Class | Role |
| --- | --- |
| `ContentHash` | SHA-256 of file bytes. |
| `ContentCache` | Loads and saves `.context/.cache.json`. Reuses a `ParsedFile` when path and hash match. Drops files that disappeared from a scanned module. |
| `CachedModule` | Cached module name, relative path, and dependencies. |

### `dev.agentcontext.parse`

| Class | Role |
| --- | --- |
| `SourceParser` | JavaParser extract of types, members, imports, annotations, and unresolved call sites. Language level is bleeding edge. |
| `BytecodeParser` | ASM read of class files, including Java 25 (major 69) and Java 26 (major 70). Records JVM descriptors, invoke instructions, and generated members such as Lombok accessors. |
| `SqlParser` | Oracle `CREATE` extractor for packages, procedures, functions, tables, and views, plus utPLSQL `--%suite`, `--%suitepath`, and `--%test`. Stores signatures, not procedure bodies. |
| `ConfigParser` | Flattens YAML into keys and profiles. Property values are never retained. |
| `SensitiveKeys` | Marks keys matching password, secret, token, API key, credential, private key, auth, or passphrase as redacted. |
| `ResourceScanner` | Finds `.sql`, `.pks`, `.pkb`, `.pls`, `.prc`, `.fnc`, `.yml`, and `.yaml`. YAML is indexed from `src/main/resources`, `src/test/resources`, and `config` modules. Skips `target/`, `.git/`, and `.context/`. |
| `ParsedFile` | Shared parse result: path, module, file kind (`SOURCE`, `BYTECODE`, `SQL`, `CONFIG`), types, imports, and resource facts. |

### `dev.agentcontext.resolve`

| Class | Role |
| --- | --- |
| `GraphAssembler` | Merges source and bytecode into types and members, resolves names, calls, overrides, imports, and module dependencies, then calls the linkers and `GraphAugmentor` SPI. Deduplicates and returns `ContextGraph`. |
| `TypeNames` | Binds a source type name to a binary FQN using enclosing types, imports, the same package, and on-demand imports. |
| `Names` | Package, simple-name, and outer-type helpers. |
| `Descriptors` | Builds JVM method descriptors from resolved parameter and return types. |

### `dev.agentcontext.framework`

| Class | Role |
| --- | --- |
| `FrameworkLinker` | Adds `ENDPOINT`, `CLIENT`, `TOPIC`, and `TABLE` nodes and `EXPOSES`, `INVOKES`, `CONSUMES`, `PRODUCES`, `PERSISTS`, and `WIRES` edges from Spring, Feign, Kafka, and JPA annotations and call sites. |
| `ResourceLinker` | Adds SQL, utPLSQL, and YAML nodes, then links Java `@Procedure`, `SimpleJdbcCall`, `CallableStatement`, native `@Query`, `@Value`, `@ConfigurationProperties`, and Feign URL placeholders. |
| `AnnotationValues` | Packs annotation attributes beside the type name as `name(key=value)` so linking does not need a second parse. |

### `dev.agentcontext.spi`

| Class | Role |
| --- | --- |
| `GraphAugmentor` | `ServiceLoader` extension that can add nodes and edges after resolution. No built-in implementation ships; Spring, Kafka, and Feign edges are produced by `FrameworkLinker`. |
| `GraphSink` | Mutable node and edge sink passed to each `GraphAugmentor`. |

### `dev.agentcontext.model`

| Class | Role |
| --- | --- |
| `ContextGraph` | Schema version, generator version, tokenizer, modules, nodes, and edges. Lookup by node id. |
| `SymbolNode` | One graph node: id, kind, names, module, file, line, signature, visibility, origin, descriptor, annotations. |
| `SymbolEdge` | Directed edge with `EdgeKind` and source line. |
| `ModuleInfo` | Module name, path, and dependencies stored on the graph. |
| `NodeKind` | Module, package, file, type, member, framework, SQL, and config kinds. |
| `EdgeKind` | Containment, type relations, calls, imports, annotations, and framework or resource links. |
| `Origin` | `SOURCE`, `BYTECODE`, `SOURCE_AND_BYTECODE`, or `EXTERNAL`. |
| `Visibility` | `PUBLIC`, `PROTECTED`, `PACKAGE`, or `PRIVATE`. |

### `dev.agentcontext.rank`

| Class | Role |
| --- | --- |
| `Ranker` | Scores symbol ids. Higher is more important. |
| `PageRanker` | Deterministic PageRank, damping 0.85, 25 iterations. Empty seeds rank the repository globally. Non-empty seeds personalize the walk for a slice. |
| `RankQuery` | Seed node ids for personalized ranking. |

### `dev.agentcontext.slice`

| Class | Role |
| --- | --- |
| `Slicer` | Finds the target, runs personalized PageRank, and packs task-shaped sections until the token budget is full. |
| `SliceTask` | `tests`, `trace`, `docs`, or `change`. |
| `Slice` | Packed markdown, target id, tokens served, naive baseline, and savings. |
| `SliceMetrics` | Appends one JSON object per slice to `.context/.metrics.jsonl` and renders the `stats` table. |

### `dev.agentcontext.render`

| Class | Role |
| --- | --- |
| `RepoMapRenderer` | Ranks symbols with PageRank, keeps the largest prefix that fits the token budget, then prints a structural outline. |
| `ModuleSummaryRenderer` | One markdown file per module: public API, framework section, dependencies, and implementations. |
| `GraphJsonWriter` | Writes sorted `graph.json`. |
| `TextFiles` | UTF-8 writes with normalized newlines so rebuilds stay stable. |

### `dev.agentcontext.ide`

| Class | Role |
| --- | --- |
| `IdePointers` | Inserts or replaces the managed block between `<!-- agent-context:start -->` and `<!-- agent-context:end -->` in `AGENTS.md`, `CLAUDE.md`, `.github/copilot-instructions.md`, and `.cursor/rules/agent-context.mdc`. The Cursor rule keeps `alwaysApply: true` frontmatter. Text outside the markers is preserved. |

### `dev.agentcontext.token`

| Class | Role |
| --- | --- |
| `TokenCounter` | Counts context tokens with jtokkit (`o200k_base` or `cl100k_base`). |

### `dev.agentcontext.bench`

| Class | Role |
| --- | --- |
| `Benchmarker` | Compares naive `src/main/java` tokens with PageRank slices for unit test generation, request tracing, and module documentation. |
| `BenchmarkReport` | Encoding, markdown table, and per-task results written to `.context/token-savings.md`. |
