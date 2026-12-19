# Architecture

Status: first version, to be refined together as real plugins arrive.

## Layers

```
        ┌──────────────────────────┐   ┌───────────────────────────────┐
Hosts   │ apps/cli (offline, WAV)  │   │ android/ (Oboe, real time)    │   later: desktop real-time host,
        └────────────┬─────────────┘   └───────────────┬───────────────┘          CLAP / VST3 wrappers
                     │                                 │
Plugins │ plugins/gain  (future: plugins/<name>)  ── each implements core::IAudioProcessor
                     │
I/O     │ io/  (WAV read/write; desktop only)
                     │
Core    │ core/  IAudioProcessor · ProcessorChain · AudioBuffer(View) · ProcessSpec · LinearSmoother · Decibels · SineGenerator
```

Dependencies only point **down**. Core depends on nothing but the C++ standard library.
Plugins depend only on core. Hosts know about plugins and platform APIs; plugins never know about hosts.

## Key abstractions

### `core::IAudioProcessor`

```cpp
virtual void prepare(const ProcessSpec& spec) = 0;     // allocate here
virtual void process(AudioBufferView buffer) noexcept = 0; // real-time, in place
virtual void reset() noexcept = 0;                     // clear state, no allocation
virtual std::string_view name() const noexcept = 0;
```

Every plugin, generator and chain is an `IAudioProcessor`, so hosts handle them all the same way.

### `core::ProcessorChain`

Runs processors in series and is itself an `IAudioProcessor` (Composite pattern), so chains can be nested.

### `core::AudioBufferView` / `core::AudioBuffer`

- `AudioBufferView`: non-owning, **planar** (one array per channel) float audio. What `process()` receives.
- `AudioBuffer`: owning storage for tests, the CLI and host scratch buffers.

Hosts adapt their native format (e.g. Oboe's interleaved stream) to planar views.

### Parameters

For now each plugin exposes typed setters (`Gain::setGainDb`) backed by `std::atomic`, safe to call
from the UI thread. A generic parameter system (IDs, ranges, automation, presets) will be designed when
there are several plugins. That is an open topic.

## Real-time rules (audio thread)

Inside `process()` and anything it calls:

- no memory allocation or deallocation
- no locks, no waiting, no system calls, no I/O, no logging
- no exceptions (functions are `noexcept`)
- parameter changes arrive through atomics and are smoothed to avoid clicks

## Open design questions

- Which plugins come first, and do any need sidechain / multiple buses?
- Parameter model and preset format.
- Desktop real-time host and plugin format(s).
- Microphone input on Android (needs the `RECORD_AUDIO` permission).
