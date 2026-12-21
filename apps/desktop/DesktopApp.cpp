#include "DesktopApp.hpp"

#include "muffledduck/audio/MiniaudioCaptureSource.hpp"
#include "muffledduck/audio/SyntheticSource.hpp"
#include "muffledduck/audio/WavFileSource.hpp"
#include "muffledduck/dsp/NoteMath.hpp"

#include <imgui.h>
#include <implot.h>

#include <algorithm>
#include <cmath>
#include <cstdio>
#include <limits>
#include <memory>

namespace muffledduck::desktop {
namespace {

constexpr std::array<const char*, 4> kTimbres{"sine", "guitar", "sax", "piano"};
constexpr float kBigNoteSize = 96.0f;
constexpr float kMediumSize = 26.0f;

const ImVec4 kGreen(0.30f, 0.85f, 0.45f, 1.0f);
const ImVec4 kAmber(0.98f, 0.75f, 0.25f, 1.0f);
const ImVec4 kRed(0.95f, 0.35f, 0.30f, 1.0f);
const ImVec4 kDim(0.6f, 0.6f, 0.65f, 1.0f);

ImVec4 centsColor(float cents) {
    const float distance = std::fabs(cents);
    if (distance <= 5.0f) {
        return kGreen;
    }
    return distance <= 15.0f ? kAmber : kRed;
}

dsp::SignalSpec timbreSpec(int timbre, double frequencyHz, double detuneCents) {
    dsp::SignalSpec spec;
    switch (timbre) {
        case 1:
            spec = dsp::SignalSpec::guitarLike(frequencyHz);
            spec.decaySeconds = 0.0;  // a held test tone: no decay
            break;
        case 2:
            spec = dsp::SignalSpec::saxLike(frequencyHz);
            break;
        case 3:
            spec = dsp::SignalSpec::pianoLike(frequencyHz);
            spec.decaySeconds = 0.0;
            break;
        default:
            spec = dsp::SignalSpec::sine(frequencyHz);
            break;
    }
    spec.detuneCents = detuneCents;
    return spec;
}

int timbreIndex(const std::string& name) {
    for (std::size_t i = 0; i < kTimbres.size(); ++i) {
        if (name == kTimbres[i]) {
            return static_cast<int>(i);
        }
    }
    return 0;
}

void centeredText(const char* text, float fontSize, const ImVec4& color) {
    ImGui::PushFont(nullptr, fontSize);
    const float width = ImGui::CalcTextSize(text).x;
    ImGui::SetCursorPosX(std::max(0.0f, (ImGui::GetContentRegionAvail().x - width) * 0.5f + ImGui::GetCursorPosX()));
    ImGui::TextColored(color, "%s", text);
    ImGui::PopFont();
}

/// "C4" style ticks on a log frequency axis.
int formatHz(double value, char* buffer, int size, void* /*data*/) {
    if (value >= 1000.0) {
        return std::snprintf(buffer, static_cast<std::size_t>(size), "%gk", value / 1000.0);
    }
    return std::snprintf(buffer, static_cast<std::size_t>(size), "%g", value);
}

}  // namespace

DesktopApp::DesktopApp(const StartOptions& options)
    : m_instrument(options.instrument),
      m_a4Hz(static_cast<float>(options.a4Hz)),
      m_input(options.input),
      m_toneHz(static_cast<float>(options.toneHz)),
      m_timbre(timbreIndex(options.timbre)),
      m_requestedTab(options.tab),
      m_spectrogram(engine::SpectrumSnapshot::kBands * kSpectrogramColumns, -120.0f) {
    std::snprintf(m_wavPath.data(), m_wavPath.size(), "%s", options.wavPath.c_str());
    for (const audio::MiniaudioCaptureSource::DeviceInfo& device : audio::MiniaudioCaptureSource::listCaptureDevices()) {
        m_deviceNames.push_back(device.name + (device.isDefault ? " (default)" : ""));
    }
    m_service.engine().setInstrument(m_instrument);
    m_service.engine().setA4Hz(m_a4Hz);
    restartInput();
}

DesktopApp::~DesktopApp() {
    m_service.stop();
}

void DesktopApp::restartInput() {
    std::unique_ptr<audio::IAudioSource> source;
    m_inputError.clear();
    try {
        switch (m_input) {
            case InputKind::Microphone: {
                std::optional<std::size_t> index;
                if (m_deviceIndex >= 0) {
                    index = static_cast<std::size_t>(m_deviceIndex);
                }
                source = std::make_unique<audio::MiniaudioCaptureSource>(index);
                break;
            }
            case InputKind::TestTone:
                source = std::make_unique<audio::SyntheticSource>(timbreSpec(m_timbre, m_toneHz, m_toneDetuneCents));
                break;
            case InputKind::WavFile:
                source = std::make_unique<audio::WavFileSource>(std::string(m_wavPath.data()), true);
                break;
        }
    } catch (const std::exception& error) {
        m_inputError = error.what();
    }
    m_inputRunning = source != nullptr && m_service.start(std::move(source));
    if (!m_inputRunning && m_inputError.empty()) {
        m_inputError = m_service.lastError();
    }
    m_centsHistory.clear();
}

bool DesktopApp::showWritten() const {
    return m_preferWritten && profiles::profileFor(m_instrument).transpositionSemitones != 0;
}

void DesktopApp::pollEngine(double timeSeconds) {
    engine::AnalysisEngine& engine = m_service.engine();
    if (engine.pollTuner()) {
        m_reading = engine.tuner();
        m_centsHistory.add(timeSeconds, m_reading.hasPitch ? static_cast<double>(m_reading.cents)
                                                           : std::numeric_limits<double>::quiet_NaN());
    }
    if (engine.pollSpectrum()) {
        // Scroll the spectrogram one column left and write the newest bands in the last column.
        const engine::SpectrumSnapshot& snapshot = engine.spectrum();
        const int bands = static_cast<int>(engine::SpectrumSnapshot::kBands);
        for (int row = 0; row < bands; ++row) {
            float* line = m_spectrogram.data() + static_cast<std::ptrdiff_t>(row) * kSpectrogramColumns;
            std::copy(line + 1, line + kSpectrogramColumns, line);
            // Row 0 is drawn at the top: the highest band.
            line[kSpectrogramColumns - 1] = snapshot.bandsDb[static_cast<std::size_t>(bands - 1 - row)];
        }
    }
}

void DesktopApp::draw(double timeSeconds) {
    m_timeSeconds = timeSeconds;
    pollEngine(timeSeconds);

    const ImGuiViewport* viewport = ImGui::GetMainViewport();
    ImGui::SetNextWindowPos(viewport->WorkPos);
    ImGui::SetNextWindowSize(viewport->WorkSize);
    ImGui::Begin("MuffledDuck", nullptr,
                 ImGuiWindowFlags_NoDecoration | ImGuiWindowFlags_NoMove | ImGuiWindowFlags_NoSavedSettings |
                     ImGuiWindowFlags_NoBringToFrontOnFocus);

    if (ImGui::BeginTabBar("tools")) {
        const auto tabFlags = [this](Tab tab) {
            return m_requestedTab == tab ? ImGuiTabItemFlags_SetSelected : ImGuiTabItemFlags_None;
        };
        if (ImGui::BeginTabItem("Tuner", nullptr, tabFlags(Tab::Tuner))) {
            m_activeTab = Tab::Tuner;
            drawTunerTab();
            ImGui::EndTabItem();
        }
        if (ImGui::BeginTabItem("Spectrum", nullptr, tabFlags(Tab::Spectrum))) {
            m_activeTab = Tab::Spectrum;
            drawSpectrumTab();
            ImGui::EndTabItem();
        }
        if (ImGui::BeginTabItem("Settings", nullptr, tabFlags(Tab::Settings))) {
            m_activeTab = Tab::Settings;
            drawSettingsTab();
            ImGui::EndTabItem();
        }
        ImGui::EndTabBar();
    }
    m_requestedTab.reset();
    // Compute only what is visible: the FFT runs only while the Spectrum tab is open.
    m_service.engine().setSpectrumEnabled(m_activeTab == Tab::Spectrum);
    ImGui::End();
}

void DesktopApp::drawStatusLine() {
    const engine::AnalysisEngine& engine = m_service.engine();
    if (!m_inputRunning) {
        ImGui::TextColored(kRed, "Input not running: %s  (change it in Settings)", m_inputError.c_str());
        return;
    }
    const char* inputName = m_input == InputKind::Microphone ? "microphone"
                            : m_input == InputKind::TestTone ? "test tone"
                                                             : "WAV file";
    ImGui::TextColored(kDim, "%s  |  %s  |  A4 = %.1f Hz  |  %.0f Hz, window %zu  |  level %.0f dB", inputName,
                       std::string(profiles::profileFor(m_instrument).displayName).c_str(), static_cast<double>(m_a4Hz),
                       engine.sampleRate(), engine.analysisWindowSize(), static_cast<double>(m_reading.levelDb));
}

void DesktopApp::drawNeedle(float cents, float width, float height) {
    // A horizontal scale from -50 to +50 cents, the needle at the reading.
    ImDrawList* draw = ImGui::GetWindowDrawList();
    const ImVec2 origin = ImGui::GetCursorScreenPos();
    const float left = origin.x + 20.0f;
    const float right = origin.x + width - 20.0f;
    const float baseline = origin.y + height * 0.75f;
    const auto xFor = [&](float value) { return left + (std::clamp(value, -50.0f, 50.0f) + 50.0f) / 100.0f * (right - left); };

    draw->AddRectFilled(ImVec2(xFor(-5.0f), origin.y + 4.0f), ImVec2(xFor(5.0f), baseline),
                        ImGui::GetColorU32(ImVec4(kGreen.x, kGreen.y, kGreen.z, 0.18f)), 4.0f);
    for (int tick = -50; tick <= 50; tick += 10) {
        const float x = xFor(static_cast<float>(tick));
        const float tickHeight = tick == 0 ? height * 0.55f : height * 0.25f;
        draw->AddLine(ImVec2(x, baseline), ImVec2(x, baseline - tickHeight), ImGui::GetColorU32(kDim), tick == 0 ? 3.0f : 1.5f);
        char label[8];
        std::snprintf(label, sizeof(label), "%+d", tick);
        draw->AddText(ImVec2(x - ImGui::CalcTextSize(label).x * 0.5f, baseline + 4.0f), ImGui::GetColorU32(kDim),
                      tick == 0 ? "0" : label);
    }
    draw->AddLine(ImVec2(left, baseline), ImVec2(right, baseline), ImGui::GetColorU32(kDim), 1.5f);
    if (m_reading.hasPitch) {
        const float x = xFor(cents);
        draw->AddLine(ImVec2(x, baseline), ImVec2(x, origin.y + 2.0f), ImGui::GetColorU32(centsColor(cents)), 5.0f);
        draw->AddCircleFilled(ImVec2(x, baseline), 7.0f, ImGui::GetColorU32(centsColor(cents)));
    }
    ImGui::Dummy(ImVec2(width, height + ImGui::GetTextLineHeight() + 6.0f));
}

void DesktopApp::drawHistory(float width, float height) {
    if (!ImPlot::BeginPlot("##history", ImVec2(width, height), ImPlotFlags_CanvasOnly)) {
        return;
    }
    ImPlot::SetupAxes("time", "cents", ImPlotAxisFlags_NoTickLabels, 0);
    ImPlot::SetupAxisLimits(ImAxis_X1, m_timeSeconds - 10.0, m_timeSeconds, ImPlotCond_Always);
    ImPlot::SetupAxisLimits(ImAxis_Y1, -50.0, 50.0, ImPlotCond_Always);
    const double zero = 0.0;
    ImPlot::PlotInfLines("##zero", &zero, 1, ImPlotSpec(ImPlotProp_LineColor, ImGui::GetColorU32(kGreen),
                                                         ImPlotProp_Flags, ImPlotInfLinesFlags_Horizontal));
    ImPlot::PlotLine("cents", m_centsHistory.times(), m_centsHistory.values(), m_centsHistory.size(),
                     ImPlotSpec(ImPlotProp_LineWeight, 2.0f));
    ImPlot::EndPlot();
}

void DesktopApp::drawTunerTab() {
    drawStatusLine();
    const engine::TunerReading& r = m_reading;
    const profiles::InstrumentProfile& profile = profiles::profileFor(m_instrument);
    const ImVec2 available = ImGui::GetContentRegionAvail();
    // Wide window: reading on the left, pitch history on the right. Narrow: stacked.
    const bool wide = available.x > 900.0f;
    const float readingWidth = wide ? available.x * 0.5f : available.x;

    ImGui::BeginChild("reading", ImVec2(readingWidth, wide ? available.y : available.y * 0.62f));
    ImGui::Dummy(ImVec2(0.0f, 10.0f));
    if (r.hasPitch) {
        const int shown = showWritten() ? r.writtenMidi : r.midi;
        const std::string name = dsp::noteName(shown);
        centeredText(name.c_str(), kBigNoteSize, centsColor(r.cents));
        char line[96];
        std::snprintf(line, sizeof(line), "%+.1f cents   %.2f Hz", static_cast<double>(r.cents),
                      static_cast<double>(r.frequencyHz));
        centeredText(line, kMediumSize, ImVec4(1, 1, 1, 1));
        if (profile.transpositionSemitones != 0) {
            const std::string other = showWritten() ? "concert " + dsp::noteName(r.midi)
                                                    : "written " + dsp::noteName(r.writtenMidi);
            centeredText((std::string(showWritten() ? "written pitch" : "concert pitch") + "  (" + other + ")").c_str(),
                         18.0f, kDim);
        }
        if (r.guitarString != 0) {
            std::snprintf(line, sizeof(line), "string %d (%s)  %+.0f cents", r.guitarString,
                          dsp::noteName(profiles::kGuitarStandardTuning[static_cast<std::size_t>(6 - r.guitarString)]).c_str(),
                          static_cast<double>(r.guitarStringCents));
            centeredText(line, 20.0f, centsColor(r.guitarStringCents));
        }
    } else {
        centeredText("--", kBigNoteSize, kDim);
        centeredText("play a note", kMediumSize, kDim);
    }
    ImGui::Dummy(ImVec2(0.0f, 10.0f));
    drawNeedle(r.cents, ImGui::GetContentRegionAvail().x, 70.0f);
    ImGui::EndChild();

    if (wide) {
        ImGui::SameLine();
    }
    ImGui::BeginChild("history", ImVec2(0.0f, 0.0f));
    ImGui::TextColored(kDim, "Pitch over the last 10 s (cents from the note)");
    drawHistory(-1.0f, -1.0f);
    ImGui::EndChild();
}

void DesktopApp::drawSpectrumTab() {
    drawStatusLine();
    ImGui::Checkbox("Spectrogram", &m_showSpectrogram);
    const engine::SpectrumSnapshot& snapshot = m_service.engine().spectrum();
    if (m_reading.hasPitch) {
        ImGui::SameLine();
        ImGui::Text("   fundamental %.1f Hz (%s), harmonics marked", static_cast<double>(m_reading.frequencyHz),
                    dsp::noteName(m_reading.midi).c_str());
    }
    const float plotHeight = m_showSpectrogram ? ImGui::GetContentRegionAvail().y * 0.6f : -1.0f;

    if (ImPlot::BeginPlot("##spectrum", ImVec2(-1.0f, plotHeight), ImPlotFlags_NoLegend | ImPlotFlags_NoMenus)) {
        ImPlot::SetupAxes("frequency (Hz)", "level (dBFS)");
        ImPlot::SetupAxisScale(ImAxis_X1, ImPlotScale_Log10);
        ImPlot::SetupAxisFormat(ImAxis_X1, formatHz);
        ImPlot::SetupAxisLimits(ImAxis_X1, 30.0, 12000.0, ImPlotCond_Once);
        ImPlot::SetupAxisLimits(ImAxis_Y1, -100.0, 0.0, ImPlotCond_Once);
        if (snapshot.numBins > 1) {
            // Skip the DC bin: it has no place on a log axis.
            ImPlot::PlotShaded("spectrum", snapshot.binsDb.data() + 1, static_cast<int>(snapshot.numBins - 1),
                               -120.0, static_cast<double>(snapshot.binHz), static_cast<double>(snapshot.binHz),
                               ImPlotSpec(ImPlotProp_FillAlpha, 0.25f));
            ImPlot::PlotLine("spectrum", snapshot.binsDb.data() + 1, static_cast<int>(snapshot.numBins - 1),
                             static_cast<double>(snapshot.binHz), static_cast<double>(snapshot.binHz));
        }
        if (snapshot.fundamentalHz > 0.0f) {
            std::array<double, engine::SpectrumSnapshot::kMaxHarmonics> harmonics{};
            for (std::size_t k = 0; k < harmonics.size(); ++k) {
                harmonics[k] = static_cast<double>(snapshot.fundamentalHz) * static_cast<double>(k + 1);
            }
            ImPlot::PlotInfLines("harmonics", harmonics.data(), static_cast<int>(harmonics.size()),
                                 ImPlotSpec(ImPlotProp_LineColor, ImGui::GetColorU32(ImVec4(kAmber.x, kAmber.y, kAmber.z, 0.6f))));
            for (std::size_t k = 0; k < harmonics.size(); ++k) {
                char label[24];
                std::snprintf(label, sizeof(label), "%zu", k + 1);
                ImPlot::PlotText(label, harmonics[k], static_cast<double>(snapshot.harmonicLevelsDb[k]) + 4.0);
            }
        }
        ImPlot::EndPlot();
    }

    if (m_showSpectrogram) {
        if (ImPlot::BeginPlot("##spectrogram", ImVec2(-1.0f, -1.0f), ImPlotFlags_CanvasOnly)) {
            ImPlot::SetupAxes(nullptr, "log frequency", ImPlotAxisFlags_NoDecorations, ImPlotAxisFlags_NoTickLabels);
            ImPlot::PushColormap(ImPlotColormap_Viridis);
            ImPlot::PlotHeatmap("##bands", m_spectrogram.data(), static_cast<int>(engine::SpectrumSnapshot::kBands),
                                kSpectrogramColumns, -100.0, -10.0, nullptr, ImPlotPoint(0, 0), ImPlotPoint(1, 1));
            ImPlot::PopColormap();
            ImPlot::EndPlot();
        }
    }
}

void DesktopApp::drawSettingsTab() {
    engine::AnalysisEngine& engine = m_service.engine();
    ImGui::PushFont(nullptr, 18.0f);
    ImGui::PushItemWidth(std::min(480.0f, ImGui::GetContentRegionAvail().x * 0.6f));
    ImGui::SeparatorText("Instrument");
    for (const profiles::InstrumentId id : profiles::kAllInstruments) {
        const std::string label(profiles::profileFor(id).displayName);
        if (ImGui::RadioButton(label.c_str(), m_instrument == id)) {
            m_instrument = id;
            engine.setInstrument(id);
            m_centsHistory.clear();
        }
        ImGui::SameLine();
    }
    ImGui::NewLine();
    if (profiles::profileFor(m_instrument).transpositionSemitones != 0) {
        ImGui::Checkbox("Show written pitch (as on the sheet music)", &m_preferWritten);
    }

    ImGui::SeparatorText("Reference");
    if (ImGui::SliderFloat("A4 (Hz)", &m_a4Hz, static_cast<float>(profiles::kMinA4Hz),
                           static_cast<float>(profiles::kMaxA4Hz), "%.1f")) {
        engine.setA4Hz(m_a4Hz);
    }
    ImGui::SameLine();
    if (ImGui::Button("440")) {
        m_a4Hz = 440.0f;
        engine.setA4Hz(m_a4Hz);
    }

    ImGui::SeparatorText("Tuner response");
    int smoothing = engine.smoothingFrames();
    if (ImGui::SliderInt("Smoothing (readings)", &smoothing, engine::AnalysisEngine::kMinSmoothingFrames,
                         engine::AnalysisEngine::kMaxSmoothingFrames)) {
        engine.setSmoothingFrames(smoothing);
    }
    ImGui::SameLine();
    if (ImGui::Button("Default")) {
        engine.setSmoothingFrames(engine::AnalysisEngine::kDefaultSmoothingFrames);
    }
    ImGui::TextColored(kDim, "%d ms at the current reading rate. More = steadier, follows slow changes later.",
                       engine.smoothingFrames() * 1000 / engine.readingsPerSecond());
    int rate = engine.readingsPerSecond();
    if (ImGui::SliderInt("Readings per second", &rate, engine::AnalysisEngine::kMinReadingsPerSecond,
                         engine::AnalysisEngine::kMaxReadingsPerSecond)) {
        engine.setReadingsPerSecond(rate);
    }
    ImGui::SameLine();
    if (ImGui::Button("50")) {
        engine.setReadingsPerSecond(engine::AnalysisEngine::kDefaultReadingsPerSecond);
    }
    ImGui::TextColored(kDim, "More = a reading sooner after the sound and a smoother line, for more CPU.");

    ImGui::SeparatorText("Input");
    int input = static_cast<int>(m_input);
    bool changed = ImGui::RadioButton("Microphone", &input, static_cast<int>(InputKind::Microphone));
    ImGui::SameLine();
    changed |= ImGui::RadioButton("Test tone", &input, static_cast<int>(InputKind::TestTone));
    ImGui::SameLine();
    changed |= ImGui::RadioButton("WAV file", &input, static_cast<int>(InputKind::WavFile));
    m_input = static_cast<InputKind>(input);

    if (m_input == InputKind::Microphone) {
        const char* preview = m_deviceIndex < 0 ? "System default"
                                                : m_deviceNames[static_cast<std::size_t>(m_deviceIndex)].c_str();
        if (ImGui::BeginCombo("Device", preview)) {
            if (ImGui::Selectable("System default", m_deviceIndex < 0)) {
                m_deviceIndex = -1;
                changed = true;
            }
            for (std::size_t i = 0; i < m_deviceNames.size(); ++i) {
                if (ImGui::Selectable(m_deviceNames[i].c_str(), m_deviceIndex == static_cast<int>(i))) {
                    m_deviceIndex = static_cast<int>(i);
                    changed = true;
                }
            }
            ImGui::EndCombo();
        }
    } else if (m_input == InputKind::TestTone) {
        bool toneChanged = ImGui::SliderFloat("Frequency (Hz)", &m_toneHz, 25.0f, 4200.0f, "%.2f", ImGuiSliderFlags_Logarithmic);
        toneChanged |= ImGui::SliderFloat("Detune (cents)", &m_toneDetuneCents, -50.0f, 50.0f, "%.0f");
        toneChanged |= ImGui::Combo("Timbre", &m_timbre, kTimbres.data(), static_cast<int>(kTimbres.size()));
        if (toneChanged) {
            if (auto* synthetic = dynamic_cast<audio::SyntheticSource*>(m_service.source())) {
                synthetic->setSpec(timbreSpec(m_timbre, m_toneHz, m_toneDetuneCents));
            }
        }
    } else {
        ImGui::InputText("Path", m_wavPath.data(), m_wavPath.size());
        ImGui::SameLine();
        changed |= ImGui::Button("Load");
    }
    if (changed || ImGui::Button("Restart input")) {
        restartInput();
    }

    ImGui::SeparatorText("Status");
    if (m_inputRunning) {
        ImGui::Text("Running: %.0f Hz, analysis window %zu samples, spectrum FFT %zu", engine.sampleRate(),
                    engine.analysisWindowSize(), engine.spectrumFftSize());
        ImGui::Text("Received %llu samples, dropped %llu", static_cast<unsigned long long>(engine.receivedSamples()),
                    static_cast<unsigned long long>(engine.droppedSamples()));
    } else {
        ImGui::TextColored(kRed, "Input not running: %s", m_inputError.c_str());
    }
    ImGui::PopItemWidth();
    ImGui::PopFont();
}

}  // namespace muffledduck::desktop
