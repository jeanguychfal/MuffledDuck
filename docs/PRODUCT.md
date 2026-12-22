# Product

MuffledDuck is an all-purpose audio app: phone (Android) first, usable on the PC too. It is made of tabs,
one per tool.

## Features

No feature has been started with the team process yet. Order and scope are the Product Owner's choice.

| Feature | Status | What exists |
|---|---|---|
| Pitch detection for several instruments | Available | Guitar and tenor sax, phone and PC |
| Record audio | Not started | Microphone input, but nothing saves it to a file |
| Autotune | Not started | Pitch detection. Pitch shifting is missing |
| Unmix a file into tracks | Not started | [Brainstorm](brainstorm/plan-v2-separation.md) |
| Mix several files together | Not started | WAV read and write, gain |
| Edit sound on its waveform | Not started | Nothing |

## Product Owner decisions

Newest first. The PM adds a line for each decision.

| Date | Decision | Details |
|---|---|---|
| 2026-12-22 | No new task at 80% of the 5-hour limit: restart after the reset. At 80% of the weekly limit, ask the PO | [team/](team/README.md#usage-limits) |
| 2026-12-22 | Small tasks, in parallel when possible, merged into a feature branch. One pull request into `main` per feature | [team/](team/README.md) |
| 2026-12-22 | Unmix quality, and whether to use machine learning, will be explored in that feature's own design | |
| 2026-12-22 | Python only for PC tools and experiments | [ADR 0003](adr/0003-python-scope.md) |
| 2026-12-22 | One UI in Compose for the phone and the PC | [ADR 0002](adr/0002-shared-ui-compose.md) |
