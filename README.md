# agent-context

Symbol-level code graph for enterprise Java microservices. It parses Java source with JavaParser and compiled bytecode with ASM, resolves calls and interface implementations, and adds Spring, Feign, Kafka, and JPA edges. Repositories may contain any combination of Java `service`, `database` (Oracle SQL, PL/SQL, and utPLSQL), and `config` (YAML application properties) modules, including repos with all of them, only `service`, or only `database`. Output is a deterministic context pack under `.context/`.

Counts below are **context tokens served** to a coding agent (jtokkit `o200k_base`), not billed IDE session tokens.

## Architecture & Flow

`agent-context-maven-plugin` and `agent-context-cli` are entry points. Both call `agent-context-core`, which builds the graph and writes `.context/`.

```mermaid
flowchart TD
  plugin["agent-context-maven-plugin<br/>GenerateMojo / CheckMojo"]
  cli["agent-context-cli<br/>build / slice / check / bench / stats"]
  core["agent-context-core"]
  pipeline["AgentContextPipeline"]
  assembler["GraphAssembler"]
  rank["PageRanker / Slicer"]
  renderers["RepoMapRenderer<br/>ModuleSummaryRenderer<br/>GraphJsonWriter"]
  ide["IdePointers"]
  outputs[".context/graph.json<br/>repo-map.md<br/>modules/*.md"]
  pointers["AGENTS.md<br/>CLAUDE.md<br/>.github/copilot-instructions.md<br/>.cursor/rules/agent-context.mdc"]

  plugin --> core
  cli --> core
  core --> pipeline
  pipeline --> assembler
  assembler --> renderers
  assembler --> rank
  pipeline --> ide
  renderers --> outputs
  ide --> pointers
```

Module guides:

- [agent-context-core](agent-context-core/README.md) — discovery, parse cache, graph assembly, ranking, renderers
- [agent-context-maven-plugin](agent-context-maven-plugin/README.md) — `generate` at `process-test-classes`, `check` at `verify`
- [agent-context-cli](agent-context-cli/README.md) — shaded `build`, `slice`, `check`, `bench`, and `stats`
- [agent-context-sample-service](agent-context-sample-service/README.md) — order service used by the benchmark

## Maven setup

The `generate` goal is bound to `process-test-classes` by default, so `target/classes`, `target/test-classes`, and the reactor module layout already exist. `check` is a separate goal: one Maven execution has one phase, so CI needs two executions.

```xml
<plugin>
  <groupId>dev.agentcontext</groupId>
  <artifactId>agent-context-maven-plugin</artifactId>
  <version>0.1.0</version>
  <executions>
    <execution>
      <id>generate</id>
      <goals>
        <goal>generate</goal>
      </goals>
    </execution>
    <execution>
      <id>check</id>
      <phase>verify</phase>
      <goals>
        <goal>check</goal>
      </goals>
    </execution>
  </executions>
</plugin>
```

`generate` still runs at `process-test-classes` because that is the goal's default phase. `check` rebuilds into a temporary directory and fails the build when `repo-map.md`, `modules/*.md`, or `graph.json` are missing or different.

| Parameter | Property | Default |
| --- | --- | --- |
| `outputDir` | `agent-context.outputDir` | `${session.executionRootDirectory}/.context` |
| `repoMapTokenBudget` | `agent-context.repoMapTokenBudget` | `2048` |
| `updateIdePointers` | `agent-context.updateIdePointers` | `true` (`check` does not rewrite instruction files) |
| `skip` | `agent-context.skip` | `false` |
| `tokenizer` | `agent-context.tokenizer` | `o200k_base` (`cl100k_base` also works) |
| `includeTests` | `agent-context.includeTests` | `true` |

Aggregator POMs that declare `<modules>` are skipped. A leaf module is indexed when it has Java sources, compiled classes, SQL files (`.sql`, `.pks`, `.pkb`, `.pls`, `.prc`, `.fnc`), or YAML files, including a `packaging=pom` `database` or `config` module. Empty non-Java modules such as `version` are left out. Each module merges into the shared cache, so unchanged files are not reparsed. The cache key is the SHA-256 of the file contents (`.context/.cache.json`, cache version `1.2.0`).

This repository does not bind the plugin into its own reactor: Maven resolves plugins before the reactor installs them. `agent-context-maven-plugin` installs the parent and core, then runs the Invoker ITs: `simple` (generate, then `agent-context:check` on a fresh tree), `stale` (check fails after `graph.json` is corrupted), `tests` (`clean verify` with `src/test/java` and default `includeTests`), and `reactor` (parent plus two modules, generate and check on a fresh tree). `agent-context-sample-service` exercises the same pipeline in-process after `target/classes` exists.

## CLI

```bash
mvn -pl agent-context-cli -am package
java -jar agent-context-cli/target/agent-context-cli-0.1.0.jar build <repo-dir>
java -jar agent-context-cli/target/agent-context-cli-0.1.0.jar bench <repo-dir>
java -jar agent-context-cli/target/agent-context-cli-0.1.0.jar slice <repo-dir> --target OrderController --task trace --budget 2048
java -jar agent-context-cli/target/agent-context-cli-0.1.0.jar stats <repo-dir>
java -jar agent-context-cli/target/agent-context-cli-0.1.0.jar check <repo-dir>
```

`build` and `bench` accept `--budget`, `--output`, `--encoding`, `--no-ide-pointers`, and `--no-tests`. `bench` prints the savings table and writes `.context/token-savings.md`. Its tasks are packed by `agent-context slice`.

`slice` requires `--target` and `--task` (`tests`, `trace`, `docs`, or `change`). It prints the slice and appends one JSON object to `.context/.metrics.jsonl`. `stats` prints cumulative and per-task savings from that file. `check` exits non-zero and lists stale or missing files.

| Task | What is packed, inside the token budget |
| --- | --- |
| `tests` | Full source of the target, signatures of direct dependencies and implementations, and an existing test when one is present |
| `trace` | Target, upstream and downstream call chain, and REST, Feign, and Kafka edges |
| `docs` | Module overview, public APIs, endpoints, topics, entities, and the dependency map |
| `change` | Target source, callers, interface contracts, and impacted tests |

Personalized PageRank (damping 0.85) ranks symbols from the target. Packing keeps higher-value sections first and stops at the `o200k_base` budget.

## What gets written

| Path | Contents | Git |
| --- | --- | --- |
| `.context/repo-map.md` | Ranked outline of types and method signatures, trimmed to the token budget | commit |
| `.context/modules/<module>.md` | Public API, framework section, dependencies, and implementations | commit |
| `.context/graph.json` | Schema `1.0.0` symbol graph, including framework edges | commit |
| `.context/token-savings.md` | Output of `agent-context bench` | commit |
| `.context/.cache.json` | Content-hash parse cache | gitignored |
| `.context/.lock` | Build lock | gitignored |
| `.context/.metrics.jsonl` | One slice record per developer run | gitignored |

Nodes, edges, and markdown are sorted, so a rebuild of unchanged sources does not churn the files.

`build` and the Maven `generate` goal also update four instruction files, and only inside the managed markers. Text outside the markers is left as it is. `slice` and `check` do not. The managed block tells agents to read `.context/` before searching or opening source files.

- `AGENTS.md` is read by Codex, Cursor, GitHub Copilot, Windsurf, Cline, and OpenCode.
- `.github/copilot-instructions.md` is read by GitHub Copilot in IntelliJ / JetBrains, VS Code, Visual Studio, and Eclipse.
- `CLAUDE.md` is read by Claude Code. Claude Code does not read `AGENTS.md` by default.
- `.cursor/rules/agent-context.mdc` is an always-applied Cursor rule.

```text
<!-- agent-context:start -->
...generated pointer...
<!-- agent-context:end -->
```

## What the graph contains

Modules, packages, classes, interfaces, records, enums, methods, fields, annotations, and imports. Symbol edges cover containment, extends, implements, overrides, resolved calls, type uses, imports, annotations, and module dependencies.

Framework nodes and edges:

| Kind | What it records |
| --- | --- |
| `ENDPOINT` + `EXPOSES` | `@RestController` / `@Controller` with `@RequestMapping`, `@GetMapping`, `@PostMapping`, `@PutMapping`, `@DeleteMapping`, `@PatchMapping`. The signature is the HTTP method and the full path. |
| `CLIENT` + `INVOKES` | `@FeignClient` name, URL, and path, plus `RestTemplate` and `WebClient` calls whose URL can be read from the source. |
| `TOPIC` + `CONSUMES` / `PRODUCES` | `@KafkaListener` / `@KafkaHandler` topics, and `KafkaTemplate.send` when the topic is a string literal. |
| `TABLE` + `PERSISTS` | `@Entity` / `@Table`, and a Spring Data repository interface linked to its entity type. |
| `WIRES` | `@Service`, `@Component`, `@Configuration`, and `@Bean` constructor, field, and parameter types. |
| `PROCEDURE` / `SQL_PACKAGE` / `SQL_TEST` | Oracle procedures, functions, packages, tables, and views, plus utPLSQL suites and tests from `--%suite`, `--%suitepath`, and `--%test`. |
| `CALLS` / `TESTS` / `PERSISTS` | Java `@Procedure`, `SimpleJdbcCall`, `CallableStatement` `{call ...}`, and native `@Query` calls linked to SQL procedures. utPLSQL suites link to the procedure or package they test. |
| `CONFIG` + `CONFIGURES` | Flattened YAML keys and profiles from `config` modules and `src/main/resources`. `@Value`, `@ConfigurationProperties`, and `@FeignClient(url = "${...}")` link to those keys. Property values are not stored. Keys matching password, secret, token, API key, credential, private key, auth, or passphrase are marked redacted. |

Source gives names and structure. Bytecode supplies JVM descriptors and members that exist only after compilation, including Lombok accessors. `CustomerSnapshot` in the sample has no handwritten getters; `getEmail` is recorded with origin `BYTECODE`.

Calls prefer the bytecode invoke owner, name, and descriptor when the method was merged with a class file. Source-only calls are bound through imports and overload scoring. Annotation attributes are kept beside the type name so framework linking does not need a second parse.

## Benchmark (`agent-context-sample-service`)

Measured with `java -jar agent-context-cli/target/agent-context-cli-0.1.0.jar bench agent-context-sample-service --budget 2048` after `mvn clean verify`. Tokenizer `o200k_base` (jtokkit). Repository map budget 2048; the map itself served **2047** context tokens. The graph for that module was **574 nodes** and **1437 edges**.

Naive context is the full `src/main/java` of the module. Graph context is the Personalized PageRank slice for that task, packed to the same 2048-token budget.

| Task | Naive context tokens served | Graph context tokens served | Savings |
| --- | ---: | ---: | ---: |
| Unit test generation for OrderServiceImpl | 11198 | 2047 | 81.7% |
| Trace request flow for OrderController | 11198 | 2047 | 81.7% |
| Document module agent-context-sample-service | 11198 | 2042 | 81.8% |

The same budget on four slice runs (`tests`, `trace`, `docs`, `change`) appended `.context/.metrics.jsonl`. `agent-context stats` reported:

| Task | Runs | Tokens served | Naive baseline | Saved | Savings |
| --- | ---: | ---: | ---: | ---: | ---: |
| change | 1 | 1799 | 11198 | 9399 | 83.9% |
| docs | 1 | 2042 | 11198 | 9156 | 81.8% |
| tests | 1 | 2047 | 11198 | 9151 | 81.7% |
| trace | 1 | 2047 | 11198 | 9151 | 81.7% |
| all | 4 | 7935 | 44792 | 36857 | 82.3% |

A trace slice for `OrderController` starts with the controller and its framework edges (`POST /orders`, `GET /orders/{orderId}`, `POST /orders/{orderId}/cancel`, and the `orders.paid` consume/produce link reached through the call chain) and then the ranked signatures, at 2047 context tokens.

Framework nodes detected on this module:

| Node | Signature |
| --- | --- |
| Endpoints | `POST /orders`, `GET /orders/{orderId}`, `POST /orders/{orderId}/cancel`, `POST /payments/authorizations`, `GET http://inventory/stock/{sku}`, `GET http://tax/rates/{region}` |
| Feign client | `FeignClient payment url=${payment.url} path=/payments` |
| Topics | `orders.paid`, `orders.commands`, `orders.failed` |
| Table | `orders` (`OrderEntity`, linked from `OrderJpaRepository`) |

Generated tree:

```text
agent-context-sample-service/.context/graph.json
agent-context-sample-service/.context/modules/agent-context-sample-service.md
agent-context-sample-service/.context/repo-map.md
agent-context-sample-service/.context/token-savings.md
```

Local files `.context/.cache.json`, `.context/.lock`, and `.context/.metrics.jsonl` are gitignored.

The sample is an order service: a `@RestController`, a Feign payment client, `RestTemplate` and `WebClient` lookups, a Kafka listener and `KafkaTemplate` producer, a JPA entity and Spring Data repository, service interfaces and implementations, and a Lombok `@Getter @Builder` customer snapshot. Unit tests call the services directly. `OrderGraphEndToEndTest` checks bytecode origin, `IMPLEMENTS` links, the framework edges above, cache hits on the second build, deterministic output, and that every bench task serves fewer tokens than the source files.

## Layout

| Module | Role |
| --- | --- |
| [`agent-context-core`](agent-context-core/README.md) | Parsers, resolver, framework linker, PageRank, task slicer, renderers, benchmark |
| [`agent-context-maven-plugin`](agent-context-maven-plugin/README.md) | `agent-context:generate` and `agent-context:check` |
| [`agent-context-cli`](agent-context-cli/README.md) | Shaded `build`, `bench`, `slice`, `stats`, and `check` |
| [`agent-context-sample-service`](agent-context-sample-service/README.md) | Order service used by the benchmark |

`mvn clean verify` runs the core unit tests, the plugin unit tests, the Invoker plugin ITs, the CLI unit test, the shaded-jar IT, and the sample tests.

`agent-context` itself is compiled for Java 17 (`maven.compiler.release` 17), so one plugin build runs on Java 17, 25, and 26. JavaParser reads current language syntax, and ASM reads Java 25 class files (major 69) and Java 26 class files (major 70). Build with `mvn clean verify`.
