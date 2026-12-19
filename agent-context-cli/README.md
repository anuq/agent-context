# agent-context-cli

Shaded executable. `AgentContextCli` is a picocli root command that dispatches to `build`, `bench`, `slice`, `stats`, and `check`. With no subcommand it prints usage.

```bash
mvn -pl agent-context-cli -am package
java -jar agent-context-cli/target/agent-context-cli-0.1.0.jar build <repo-dir>
java -jar agent-context-cli/target/agent-context-cli-0.1.0.jar slice <repo-dir> --target OrderController --task trace --budget 2048
java -jar agent-context-cli/target/agent-context-cli-0.1.0.jar check <repo-dir>
java -jar agent-context-cli/target/agent-context-cli-0.1.0.jar bench <repo-dir>
java -jar agent-context-cli/target/agent-context-cli-0.1.0.jar stats <repo-dir>
```

## Command flow

`build` and `bench` share `BuildCommand` options: `--budget`, `--output`, `--encoding`, `--no-ide-pointers`, and `--no-tests`. Neither command sets `BuildRequest.modules`, so `AgentContextPipeline` discovers modules with `RepoDiscoverer`.

`slice` rebuilds the graph with IDE pointers off, packs a Personalized PageRank slice, prints it, and appends `.context/.metrics.jsonl`. `stats` only reads that metrics file. `check` rebuilds into a temp directory and exits non-zero when committed `.context` files differ.

```mermaid
flowchart TD
  main["AgentContextCli.main"]
  dispatch{"subcommand"}
  build["BuildCommand"]
  slice["SliceCommand"]
  check["CheckCommand"]
  bench["BenchCommand"]
  stats["StatsCommand"]
  pipeline["AgentContextPipeline"]
  discover["RepoDiscoverer"]
  slicer["Slicer"]
  rank["PageRanker"]
  metrics["SliceMetrics"]
  checker["ContextChecker"]
  benchmarker["Benchmarker"]
  files["TextFiles"]
  context[".context/"]

  main --> dispatch
  dispatch -->|build| build
  dispatch -->|slice| slice
  dispatch -->|check| check
  dispatch -->|bench| bench
  dispatch -->|stats| stats
  build --> pipeline
  slice --> pipeline
  bench --> pipeline
  pipeline --> discover
  pipeline --> context
  slice --> slicer
  slicer --> rank
  slice --> metrics
  metrics --> context
  check --> checker
  checker --> pipeline
  bench --> benchmarker
  benchmarker --> slicer
  bench --> files
  files --> context
  stats --> metrics
```

| Command | Core classes |
| --- | --- |
| `build` | `BuildRequest`, `AgentContextPipeline` (which runs `RepoDiscoverer`, parsers, `GraphAssembler`, renderers, and `IdePointers`) |
| `slice` | `AgentContextPipeline`, `SliceTask`, `Slicer`, `PageRanker`, `TokenCounter`, `SliceMetrics`, `Benchmarker.savings` |
| `check` | `BuildRequest`, `ContextChecker` (temp `AgentContextPipeline` rebuild and file diff) |
| `bench` | `AgentContextPipeline`, `Benchmarker`, `Slicer`, `TokenCounter`, `TextFiles` writes `token-savings.md` |
| `stats` | `SliceMetrics.render` on `.context/.metrics.jsonl` |

## Class roles

| Class | Role |
| --- | --- |
| `AgentContextCli` | Picocli root. Registers the five subcommands. `main` exits with the command status. |
| `BuildCommand` | `build`. Runs the pipeline and prints module, node, edge, cache, and repo-map token counts. Also supplies the shared request builder used by `bench`. |
| `SliceCommand` | `slice`. Requires `--target` and `--task` (`tests`, `trace`, `docs`, or `change`). Rebuilds, packs, prints, and records metrics. |
| `CheckCommand` | `check`. Prints the freshness report. Returns 1 when files are missing or stale. |
| `BenchCommand` | `bench`. Mixes in `BuildCommand`, runs the pipeline, prints the savings table, and writes `.context/token-savings.md`. |
| `StatsCommand` | `stats`. Prints cumulative and per-task savings from local slice metrics. |
