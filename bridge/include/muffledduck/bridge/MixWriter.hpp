#pragma once

#include "muffledduck/edit/EditedSound.hpp"
#include "muffledduck/io/WavAppender.hpp"
#include "muffledduck/mix/MixSource.hpp"
#include "muffledduck/tempo/TempoSource.hpp"
#include "muffledduck/tune/PitchMap.hpp"
#include "muffledduck/tune/TunedSource.hpp"

#include <cstddef>
#include <cstdint>
#include <exception>
#include <filesystem>
#include <limits>
#include <memory>
#include <vector>

namespace muffledduck::bridge {

/// The part of a mix that is written, in frames of the mix, without `end`. An end past the last sound means the last
/// sound's. MixWriter::Range: outside the class, so that the constructor can have it as a default.
struct MixRange {
    std::uint64_t first = 0;
    std::uint64_t end = std::numeric_limits<std::uint64_t>::max();
};

/// Works out a mix and writes it as a 24-bit mono WAV, turned down as a whole if it would pass the maximum (ADR 0011).
/// Not real-time: it blocks on the disk and allocates. One thread at a time.
class MixWriter {
public:
    enum class Step { More, Done };

    struct Sound {
        std::filesystem::path file;
        std::uint32_t sampleRate = 0;  ///< As when it was added: a file that differs is refused.
        std::uint64_t numFrames = 0;   ///< As sampleRate.
        std::uint64_t start = 0;       ///< In frames of the mix.
        float levelDb = 0.0f;
        std::vector<edit::Edit> edits{};  ///< Of the file, the first one first. Refused: mix::SoundReadError.
        std::shared_ptr<const tune::PitchMap> pitch{};  ///< Null: not tuned. Tuned under the edits.
        std::vector<tune::NoteMove> moves{};  ///< One for each note of `pitch`. Refused by TunedSource:
                                              ///< mix::SoundReadError.
        std::uint32_t tempo = tempo::kSameTempo;  ///< Of the edited sound (ADR 0018). Hundredths of a percent.
        tempo::SplicePlan splices{};  ///< What is planned already, of this sound at this tempo. Unused at 100% without
                                      ///< nodes.
        std::vector<tempo::Node> nodes{};  ///< Of a tempo that varies along the edited sound (ADR 0022). Empty:
                                           ///< `tempo` alone. Refused by TempoSource: std::invalid_argument.
    };

    using Range = MixRange;

    /// Touches no file. Throws std::invalid_argument: no sounds, a rate outside 8000 to 192000 Hz or above sampleRate,
    /// a tempo outside 70 to 150%.
    MixWriter(std::vector<Sound> sounds, std::uint32_t sampleRate, std::filesystem::path target, bool durable,
              Range range = {});

    /// The first opens the files; each works out 1 s of the mix. Before that, it plans the splices that the second
    /// needs, at most 5 s of one sound at each call, and works out nothing while some are missing. A plan or nodes that
    /// TempoSource refuses: std::invalid_argument, and no target. Done: complete, synced if durable, every file closed.
    /// Throws mix::SoundReadError (also: missing, not mono, changed), or WavError or std::system_error: the target. All
    /// files are then closed, and the caller deletes the target. After Done or a failure, every call gives the same
    /// answer and does nothing. An empty range is known once the files are open: std::invalid_argument, and no target.
    [[nodiscard]] Step step();

    /// The splices of the sound `sound` as far as they are planned. At any time, also after Done or a failure. Empty
    /// for a plan that was refused. Throws std::out_of_range.
    [[nodiscard]] const tempo::SplicePlan& splices(std::size_t sound) const;

    /// How far it is, 0 to 1000: the splices that were still to plan, which count nine times, and the frames to write,
    /// twice as a mix that does not fit is written again. Never goes back; 1000 once done.
    [[nodiscard]] int permille() const noexcept { return m_permille; }

    /// After Done: 0, or by how many dB the mix was turned down.
    [[nodiscard]] float turnedDownDb() const noexcept { return m_turnedDownDb; }

private:
    friend class SplicePlanner;

    /// A sound at another tempo, while it is read. `source` belongs to m_mix.
    struct Stretched {
        std::size_t sound = 0;
        tempo::TempoSource* source = nullptr;
        std::uint64_t start = 0;      ///< As in Sound.
        std::uint64_t mixFrames = 0;  ///< Its length in the mix.
        std::uint32_t sampleRate = 0;
        std::uint64_t known = 0;  ///< What was planned already when this writing began.
    };

    /// The file of `sound`, tuned and edited, at its own rate and tempo. Throws mix::SoundReadError with `index`.
    [[nodiscard]] static std::unique_ptr<core::ISampleSource> editedFile(const Sound& sound, std::size_t index);
    /// Whether `sound` is heard other than as recorded: a tempo other than 100%, or nodes.
    [[nodiscard]] static bool isStretched(const Sound& sound) noexcept {
        return !sound.nodes.empty() || sound.tempo != tempo::kSameTempo;
    }
    /// `source` at the tempo or the nodes of `sound`; takes a copy of its plan. Throws std::invalid_argument for wrong
    /// nodes or a wrong plan; the plan is then forgotten.
    [[nodiscard]] static std::unique_ptr<tempo::TempoSource> atTempo(std::unique_ptr<core::ISampleSource> source,
                                                                     Sound& sound);

    /// Direct: written as it is. Measure: it does not fit, only its loudest point is looked for. TurnedDown: written
    /// again, from the start.
    enum class Pass { Direct, Measure, TurnedDown };

    void open();
    /// Plans one piece, if the mix up to `end` needs one. True: something is still missing.
    [[nodiscard]] bool planBefore(std::uint64_t end);
    /// How many frames of its result `stretched` must have planned for the mix to be worked out up to `end`.
    [[nodiscard]] std::uint64_t needed(const Stretched& stretched, std::uint64_t end) const noexcept;
    void countProgress() noexcept;
    [[nodiscard]] Step workOneSecond();
    /// Keeps the loudest point of m_block. False: 24 bits cannot hold it.
    [[nodiscard]] bool measure() noexcept;
    void createTarget();
    void close() noexcept;

    std::vector<Sound> m_sounds;
    std::uint32_t m_sampleRate = 0;
    std::filesystem::path m_target;
    bool m_durable = false;
    Range m_range;  ///< Once open, its end is not past the last sound.

    std::unique_ptr<mix::MixSource> m_mix;   ///< Null before the first step and once closed.
    std::vector<Stretched> m_stretched;      ///< Empty when m_mix is null.
    int m_permille = 0;
    std::unique_ptr<io::WavAppender> m_out;  ///< Null also while measuring.
    std::vector<float> m_block;              ///< 1 s of the mix.
    std::uint64_t m_position = 0;            ///< In frames of the mix, from m_range.first on.
    Pass m_pass = Pass::Direct;
    float m_loudest = 0.0f;
    float m_gain = 1.0f;  ///< Of the whole mix, in Pass::TurnedDown.
    float m_turnedDownDb = 0.0f;
    bool m_done = false;
    std::exception_ptr m_failure;
};

}  // namespace muffledduck::bridge
