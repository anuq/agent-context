<!-- agent-context:start -->
## Agent Context

REQUIRED FIRST STEP. Read `.context/` before workspace search, grep, glob, or opening source files.

1. Read `.context/repo-map.md` to locate relevant modules, types, and entry points.
2. Read `.context/modules/<module>.md` for the relevant module(s): public APIs, Spring/Feign/Kafka/JPA endpoints, dependencies, and interface implementations.
3. For call-graph tracing, impact analysis, or cross-module references, inspect `.context/graph.json`, or run `agent-context slice <repo> --target <Type> --task tests|trace|docs|change --budget <tokens>` when the CLI is available.
4. Open full source files only after identifying the exact files and symbols to read or edit. Do not scan the whole repository when `.context/` already answers the question.

- `.context/repo-map.md` — ranked outline of types and method signatures, trimmed to a token budget.
- `.context/modules/<module>.md` — public API, framework endpoints, dependencies, and implementations for one module.
- `.context/graph.json` — versioned symbol graph (schema 1.0.0) with resolved calls, type uses, and Spring, Feign, Kafka, and JPA edges.
- `.context/token-savings.md` — context-token comparison after `agent-context bench`. Counts are context tokens served, not billed IDE session tokens.
- `.context/.metrics.jsonl` — local slice telemetry summarized by `agent-context stats`. This file is gitignored.

Freshness: `agent-context check <repo>`, or the Maven `agent-context:check` goal.
Regenerate after a compile with `mvn process-test-classes`, or without Maven: `java -jar agent-context-cli.jar build .`
<!-- agent-context:end -->
