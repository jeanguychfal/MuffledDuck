# How the team works

| Role | Runs as | Decides | Writes |
|---|---|---|---|
| **Product Owner** (PO) | You | What gets built, disagreements, merges into `main` | |
| **Production Manager** (PM) | Your session, with `/feature` ([skill](../../.claude/skills/feature/SKILL.md)) | Task split and order | `docs/PRODUCT.md`, `docs/tasks/`, dev log index |
| **Technical Architect** | [Agent](../../.claude/agents/technical-architect.md), Opus | APIs, libraries, techniques | `docs/adr/` |
| **Main Designer** | [Agent](../../.claude/agents/main-designer.md), same model as your session | Behavior and UX | `docs/design/` |
| **Developer** | [Agent](../../.claude/agents/developer.md), Sonnet, one per task, own worktree | Nothing beyond the ADR and design | Code, tests, its dev log |
| **Reviewer** | [Agent](../../.claude/agents/reviewer.md), Sonnet, read-only, launched by the developer | Approved or changes required | Nothing (the verdict goes in the dev log) |

## From request to release

```
PO: /feature <request>
      │
PM ───┤ design doc ◄──► ADR        designer and architect, 3 rounds at most
      │
   ★ PO approves (and settles disagreements)
      │
PM ───┤ small tasks, in parallel when they share no file
      │     developer → tests → reviewer → dev log → PM merges into feature/<id>
      │
   ★ PO approves and merges the one pull request into main → APK on the phone
```

## Commands

| Command | Effect |
|---|---|
| `/feature <request>` | Start a feature |
| `/feature status` | Progress, blocks and usage. Starts nothing |
| `/feature resume` | Continue after a pause or in a new session |

## Usage limits

The PM reads the plan usage from its cloud session's events before launching any agent.

- **5-hour limit at 80%:** no new task. Running ones finish, and the PM schedules itself to restart just
  after the reset. The app can be closed meanwhile. `/feature resume` does the same by hand.
- **Weekly limit at 80%:** no new task until the PO decides.

A running agent is not stopped, so usage can still go past 80% while it finishes.

## Knowledge base

Each role keeps one index, one line per entry, and reads it before working.

| Role | Index | Contains |
|---|---|---|
| PM | [PRODUCT.md](../PRODUCT.md) and [tasks/](../tasks/README.md) | Features, PO decisions, task board |
| Architect | [adr/](../adr/README.md) | Technical decisions |
| Designer | [design/](../design/README.md) | Design docs and UX decisions |
| Developers | [devlog/](../devlog/README.md) | What was done per task, and lessons |

## Names

| Thing | Pattern | Example |
|---|---|---|
| Feature id and branch | `<NNN>-<slug>`, `feature/<id>` | `feature/001-example` |
| Task file | `docs/tasks/<id>/<nn>-<slug>.md` | `docs/tasks/001-example/02-api.md` |
| Task id and branch | `<NNN>-<nn>`, `task/<id>-<nn>` | `001-02`, `task/001-example-02` |
| ADR | `docs/adr/<NNNN>-<slug>.md` | `docs/adr/0001-ci-scope.md` |
