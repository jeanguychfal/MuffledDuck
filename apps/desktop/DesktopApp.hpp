#pragma once

#include "PitchHistory.hpp"

#include "muffledduck/engine/TunerService.hpp"
#include "muffledduck/profiles/InstrumentProfile.hpp"

#include <array>
#include <optional>
#include <string>
#include <vector>

namespace muffledduck::desktop {

enum class Tab { Tuner, Spectrum, Settings };
enum class InputKind { Microphone, TestTone, WavFile };

struct StartOptions {
    InputKind input = InputKind::Microphone;
    double toneHz = 110.0;
    std::string timbre = "guitar";
    std::string wavPath;
    std::optional<Tab> tab;
    profiles::InstrumentId instrument = profiles::InstrumentId::Guitar;
    double a4Hz = 440.0;
};

/// The whole desktop UI: three tabs over one TunerService (the same engine as the CLI and Android).
/// Only the Spectrum tab turns the FFT on.
class DesktopApp {
public:
    explicit DesktopApp(const StartOptions& options);
    ~DesktopApp();

    /// Draws one frame of the UI into the current ImGui context (full window).
    void draw(double timeSeconds);

private:
    void restartInput();
    void pollEngine(double timeSeconds);
    void drawTunerTab();
    void drawSpectrumTab();
    void drawSettingsTab();
    void drawStatusLine();
    void drawNeedle(float cents, float width, float height);
    void drawHistory(float width, float height);
    [[nodiscard]] bool showWritten() const;

    engine::TunerService m_service;
    bool m_inputRunning = false;
    std::string m_inputError;

    // Settings
    profiles::InstrumentId m_instrument;
    float m_a4Hz;
    bool m_preferWritten = true;
    InputKind m_input;
    int m_deviceIndex = -1;  // -1 = system default
    std::vector<std::string> m_deviceNames;
    float m_toneHz;
    float m_toneDetuneCents = 0.0f;
    int m_timbre = 1;  // index in kTimbres
    std::array<char, 512> m_wavPath{};

    // Views
    std::optional<Tab> m_requestedTab;
    Tab m_activeTab = Tab::Tuner;
    bool m_showSpectrogram = true;
    double m_timeSeconds = 0.0;
    engine::TunerReading m_reading;
    PitchHistory m_centsHistory{2400};  // 12 s at the highest reading rate (200 per second)
    std::vector<float> m_spectrogram;   // kBands rows (high to low) x kColumns, row-major
    static constexpr int kSpectrogramColumns = 300;
};

}  // namespace muffledduck::desktop
