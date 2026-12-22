# Architecture Decision Records

Index of the Technical Architect. An accepted ADR is not rewritten: a new one replaces it, and the old one
becomes `Superseded by NNNN`. Start from [TEMPLATE.md](TEMPLATE.md).

| ADR | Decision | Libraries | Status |
|---|---|---|---|
| [0001](0001-ci-scope.md) | Branches test only what changed; pull requests into `main` test everything | CI, tests | Accepted |
| [0002](0002-shared-ui-compose.md) | One Compose UI for Android and the PC | apps, android | Accepted |
| [0003](0003-python-scope.md) | C++ for the product, Python for PC tools and experiments | all | Accepted |

Decisions made before this index (YIN, our own FFT, Oboe, miniaudio, lock-free buffers) are explained in
[plan v1](../brainstorm/plan-v1-realtime.md) and [ARCHITECTURE.md](../ARCHITECTURE.md).
