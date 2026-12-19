# agent-context-maven-plugin

Maven plugin with two goals. `generate` writes `.context/` after classes exist. `check` fails CI when those files are stale.

This repository does not bind the plugin into its own reactor: Maven resolves plugins before the reactor installs them. The plugin module installs the parent POM and `agent-context-core`, then runs the Invoker ITs under `src/it/`.

## Lifecycle

`generate` defaults to `process-test-classes`, so `target/classes` and `target/test-classes` are already compiled. `check` defaults to `verify`. One Maven execution has one phase, so CI binds both goals.

`GenerateMojo` builds a `ModuleSpec` from the current `MavenProject` (compile and, by default, test sources and classes) and calls `AgentContextPipeline` with `mergeWithCache=true`. Each reactor module therefore updates the shared `.context/.cache.json` instead of replacing it. Aggregator POMs that declare `<modules>` are skipped. A `packaging=pom` leaf is indexed when `ResourceScanner` finds SQL or YAML.

`CheckMojo` uses the same module spec, sets `updateIdePointers=false`, and calls `ContextChecker`. The checker copies `.context/.cache.json` into the temporary rebuild directory so sibling modules stay in the fresh graph, then diffs `graph.json`, `repo-map.md`, and `modules/`. A mismatch fails the build.

```mermaid
flowchart TD
  compile["Maven compile and test-compile"]
  process["process-test-classes"]
  generate["GenerateMojo"]
  skipGen{"skip or empty pom?"}
  pipeline["AgentContextPipeline<br/>mergeWithCache=true"]
  context[".context/graph.json<br/>repo-map.md<br/>modules/*.md"]
  ide["IdePointers<br/>AGENTS.md, CLAUDE.md, Copilot, Cursor rule"]
  verify["verify"]
  check["CheckMojo"]
  skipCheck{"skip or empty pom?"}
  checker["ContextChecker"]
  rebuild["temp rebuild<br/>seed .cache.json<br/>mergeWithCache=true"]
  diff{"committed files match?"}
  pass["CI pass"]
  fail["CI fail"]

  compile --> process
  process --> generate
  generate --> skipGen
  skipGen -->|yes| verify
  skipGen -->|no| pipeline
  pipeline --> context
  pipeline --> ide
  context --> verify
  verify --> check
  check --> skipCheck
  skipCheck -->|yes| pass
  skipCheck -->|no| checker
  checker --> rebuild
  rebuild --> diff
  diff -->|yes| pass
  diff -->|no| fail
```

| Parameter | Property | Default |
| --- | --- | --- |
| `outputDir` | `agent-context.outputDir` | `${session.executionRootDirectory}/.context` |
| `repoMapTokenBudget` | `agent-context.repoMapTokenBudget` | `2048` |
| `updateIdePointers` | `agent-context.updateIdePointers` | `true` (`check` does not rewrite instruction files) |
| `skip` | `agent-context.skip` | `false` |
| `tokenizer` | `agent-context.tokenizer` | `o200k_base` |
| `includeTests` | `agent-context.includeTests` | `true` |

## Class roles

| Class | Role |
| --- | --- |
| `GenerateMojo` | Goal `generate`. Skips when `agent-context.skip` is true or the project is a non-indexable POM. Otherwise runs `AgentContextPipeline` for the current module and logs node, edge, and cache counts. |
| `CheckMojo` | Goal `check`. Same skip rules. Runs `ContextChecker` and throws `MojoExecutionException` when the report is not fresh. Reuses `GenerateMojo.skipPom`. |

## Invoker ITs

| Project | Goals | Expected result |
| --- | --- | --- |
| `src/it/simple` | `clean`, `process-test-classes`, `agent-context:check` | Fresh `.context/` after generate. `verify.bsh` checks schema `1.0.0`, `IMPLEMENTS`, `test.Greeter`, and that custom `AGENTS.md` / Copilot text survived the managed block. It also checks that `CLAUDE.md` and `.cursor/rules/agent-context.mdc` were written. Sources live in package `test`. |
| `src/it/stale` | `clean`, `verify` | `generate` writes `.context/`. Antrun appends a marker to `graph.json` during `verify`. `check` then fails. The build result is `failure`. `verify.bsh` reads `build.log` for `graph.json` and `stale`. |
| `src/it/tests` | `clean`, `verify` | Main and test sources, default `includeTests=true`. `generate` runs at `process-test-classes` and `check` runs at `verify`. The build succeeds on a fresh tree. `verify.bsh` checks that the graph contains the test type. |
| `src/it/reactor` | `clean`, `verify` | Parent plus two child modules. Each child runs `generate` and `check`. The build succeeds when the merged `.context/` is fresh. `verify.bsh` checks that both modules are in `graph.json`. |

`mvn clean verify` on `agent-context-maven-plugin` runs these ITs after the plugin unit tests.
