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
PM ───┤ design doc ◄──► ADR        designer and architect, 3 rounds at most; both split the feature into parts
      │
   ★ PO approves (and settles disagreements)
      │
      │  for each part, one after the other:
PM ───┤ small tasks, in parallel when they share no file
      │     developer → tests → reviewer → dev log → PM merges into feature/<id>-<part>
      │
   ★ PO tries the part on the phone, accepts it and merges its pull request into main → release
```

## Parts

A part is something the PO can use and judge on the phone without the parts after it. For example, 008 (Repeat, Volume,
Tempo, Match) would have been four parts.

- **One pull request into `main` per part**, never one for a whole feature of several parts.
- **Under 2,000 lines of app code** added, without tests and docs. If the plan of a part, or its branch, goes above,
  split it. If it cannot be split, the PM tells the PO why before going on. Count with:

  ```bash
  git diff --numstat origin/main...HEAD -- '*.kt' '*.java' '*.cpp' '*.hpp' ':!tests' ':!*/src/test/*' \
    ':!*/src/androidTest/*' ':!*/src/testFixtures/*' ':!third_party' | awk '{n += $1} END {print n + 0}'
  ```
- The code of the next part starts from `main`, once the PO has accepted and merged the one before.

## Small changes

A small change needs no design doc and no ADR: the PO's request is the approval. It is small when all of this is true:

- under about 300 lines of app code;
- no new library or dependency, no new thread, no change of the project file format or of a decision in an ADR;
- no new screen, and nothing about its behavior that the PO still has to choose.

It gets one branch from `main`, its tests, a review, and one pull request into `main`, whose description says what changed
and why: no task file and no dev log. If it grows past these limits, stop and make it a feature.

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
| Developers | [devlog/](../devlog/README.md) | What was done per task, and lessons, in about 15 lines |

## Names

| Thing | Pattern | Example |
|---|---|---|
| Feature id | `<NNN>-<slug>` | `001-example` |
| Branch of a part | `feature/<id>-<part>` | `feature/001-example-list` |
| Task file | `docs/tasks/<id>/<nn>-<slug>.md` | `docs/tasks/001-example/02-api.md` |
| Task id and branch | `<NNN>-<nn>`, `task/<id>-<nn>` | `001-02`, `task/001-example-02` |
| ADR | `docs/adr/<NNNN>-<slug>.md` | `docs/adr/0001-ci-scope.md` |
