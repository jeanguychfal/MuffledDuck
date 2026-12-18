# Engineering practices

## SOLID, applied to this codebase

| Principle | How it shows up here |
|---|---|
| **S**ingle responsibility | `Gain` only scales audio. `AudioEngine` (Android) only connects Oboe to a chain. `WavFile` only does file I/O. The JNI bridge only forwards calls. |
| **O**pen/closed | A new plugin is a new class implementing `IAudioProcessor` in its own `plugins/<name>` library. Hosts and the chain don't change. |
| **L**iskov substitution | Any `IAudioProcessor` can stand wherever another one can: a chain inside a chain, a test double inside a chain. All honor the same lifecycle and real-time contract. |
| **I**nterface segregation | `IAudioProcessor` holds only what every processor needs. Optional abilities (parameters, presets, state) will be separate interfaces rather than a fat base class. |
| **D**ependency inversion | Hosts and chains depend on the `IAudioProcessor` abstraction, not on concrete plugins. On Android the UI depends on the Kotlin `AudioEngine` interface, not on the JNI class. |

## Testing

- Every core class and plugin has unit tests in `tests/`, mirroring the source layout.
- DSP is tested **numerically**: level (RMS/peak), frequency (zero crossings, later FFT), continuity
  across blocks, smoothing (no jumps), edge values (silence, clamping).
- Bug fix ⇒ first a failing test that reproduces it.
- Shared test helpers live in `tests/support/`.

## Code conventions

- C++20, warnings as errors in CI (`-Wall -Wextra -Wpedantic -Wconversion ...`, `/W4` on MSVC).
- Formatting: `.clang-format` (Google style, 4-space indent, 120 columns).
- Namespaces: `muffledduck::core`, `muffledduck::plugins`, `muffledduck::io`, `muffledduck::android`.
- Headers in `include/muffledduck/<module>/`, sources in `src/`.
- `[[nodiscard]]` on queries, `noexcept` on everything real-time, no raw `new`/`delete` outside the JNI handle.

## Workflow

1. Branch from `main` (`claude/<topic>` or `feature/<topic>`).
2. Small commits with clear messages.
3. Push. CI must be green.
4. Pull request into `main`. Merging publishes a new APK.
