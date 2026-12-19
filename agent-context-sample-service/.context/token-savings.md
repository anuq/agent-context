# Context token savings

Tokenizer: `o200k_base` (jtokkit). Figures are **context tokens served** to a coding agent, not billed IDE session tokens.

| Task | Naive context tokens served | Graph context tokens served | Savings |
| --- | ---: | ---: | ---: |
| Unit test generation for OrderServiceImpl | 11198 | 2047 | 81.7% |
| Trace request flow for OrderController | 11198 | 2047 | 81.7% |
| Document module agent-context-sample-service | 11198 | 2042 | 81.8% |

Naive context is the full `src/main/java` of the module.
Graph context is a Personalized PageRank slice packed to the token budget.
