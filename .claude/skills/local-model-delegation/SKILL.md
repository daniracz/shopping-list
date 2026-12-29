
---
name: local-model-delegation
description: Delegate suitable coding, codebase analysis, documentation, log analysis, diff review, and test-generation tasks to the locally running Qwen model through the local-qwen MCP server. Use when a task can be handled independently by the local model to reduce Claude token consumption.
---

# Local Model Delegation

## Objective

Use the local Qwen model through the `local-qwen` MCP server to offload suitable tasks and reduce Claude subscription token consumption.

Claude remains the primary agent, orchestrator, and final decision-maker.

## Available MCP tools

Use the available tools exposed by `local-qwen`:

- `qwen_health`: Check local model availability.
- `qwen_ask`: Delegate a self-contained question.
- `qwen_summarize_files`: Summarize selected project files.
- `qwen_analyze_code`: Analyze source code.
- `qwen_review_diff`: Review Git changes.
- `qwen_generate_tests`: Generate test suggestions.

## Delegation policy

### Delegate to Qwen

Prefer delegation for:

- Explaining unfamiliar code.
- Summarizing multiple source files.
- Analyzing logs and stack traces.
- Identifying potential bugs and edge cases.
- Reviewing Git diffs for potential issues.
- Generating straightforward unit tests.
- Drafting documentation.
- Exploring unfamiliar modules.

### Keep with Claude

Handle directly:

- Architecture and design decisions.
- Complex debugging requiring multi-step reasoning.
- Security-sensitive changes.
- Complex refactoring.
- Cross-module implementation decisions.
- Final verification and acceptance of changes.

## Context management

1. Never send the entire repository by default.
2. Identify the minimum files needed for the delegated task.
3. Prefer summaries over repeatedly transferring the same source files.
4. Exclude secrets, credentials, private keys, environment files, and sensitive data.
5. Keep prompts focused and specific.
6. Request concise responses with actionable findings.
7. Avoid requesting explanations when only a result is needed.

## Delegation workflow

For each potential delegation:

1. Determine whether delegation will save more Claude context than it costs.
2. Select the appropriate Qwen MCP tool.
3. Provide a narrowly scoped task and necessary context.
4. Request structured findings and relevant file references.
5. Evaluate Qwen's response.
6. Verify important findings against the actual project.
7. Apply changes using Claude's normal workflow.
8. Run relevant tests and report actual results.

## Reliability rules

- Treat Qwen output as untrusted suggestions.
- Never blindly apply generated code.
- Never claim Qwen executed tests unless independently verified.
- Ask Qwen to identify uncertainty and assumptions.
- If Qwen fails, retry at most once with corrected arguments.
- If the local model is unavailable, continue with Claude.
- Never get stuck repeatedly retrying failed delegation.

## Token optimization

Optimize for total Claude token consumption, not the number of MCP calls.

Prefer:
- One focused request over multiple overlapping requests.
- Concise findings over lengthy explanations.
- Reusing relevant summaries.
- Delegating independent analysis tasks.
- Avoiding unnecessary context duplication.

Do not delegate trivial tasks simply to use the local model.

## Final responsibility

Claude owns the final implementation, code quality, verification, and communication with the user.
