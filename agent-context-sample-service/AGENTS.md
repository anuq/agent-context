<!-- agent-context:start -->
## Agent Context

This repository publishes a symbol-level code graph under `.context/`.
Prefer that graph over pasting entire source files into a chat.

- `.context/repo-map.md` — ranked outline of the types and method signatures that matter most, trimmed to a token budget.
- `.context/modules/<module>.md` — public API, framework endpoints, dependencies, and interface implementations for one module.
- `.context/graph.json` — versioned symbol graph (schema 1.0.0) with resolved calls, type uses, interface implementations, and Spring, Feign, Kafka, and JPA edges.
- `.context/token-savings.md` — context-token comparison after `agent-context bench`. Counts are context tokens served, not billed IDE session tokens.
- `.context/.metrics.jsonl` — local slice telemetry summarized by `agent-context stats`. This file is gitignored.

Task slices: `agent-context slice <repo> --target <Type> --task tests|trace|docs|change --budget <tokens>`.
Freshness: `agent-context check <repo>`, or the Maven `agent-context:check` goal.

Regenerate after a compile with `mvn process-classes`, or without Maven: `java -jar agent-context-cli.jar build .`

VS Code Copilot Chat and JetBrains Copilot Chat read `.github/copilot-instructions.md`.
VS Code Copilot Chat and Claude Code read `AGENTS.md`.
<!-- agent-context:end -->
