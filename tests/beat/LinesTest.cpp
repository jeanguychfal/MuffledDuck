#include "muffledduck/beat/Lines.hpp"

#include <gtest/gtest.h>

#include <algorithm>
#include <cmath>
#include <cstddef>
#include <cstdint>
#include <random>
#include <stdexcept>
#include <vector>

namespace muffledduck::beat {
namespace {

constexpr double kNear = 0.02 + 1e-6;

/// The beats of a player whose speed wanders by `waver` (rms, twice that at most), each `jitter` off at most.
[[nodiscard]] std::vector<double> play(std::mt19937& random, std::size_t count, double period, double waver,
                                       double jitter = 0.0, double first = 0.5) {
    const double held = std::exp(-1.0 / 8.0);
    std::normal_distribution<double> step(0.0, std::max(waver, 1e-12) * std::sqrt(1.0 - held * held));
    std::uniform_real_distribution<double> off(-jitter, std::max(jitter, 1e-12));
    std::vector<double> times;
    double time = first;
    double speed = 0.0;
    for (std::size_t i = 0; i < count; ++i) {
        times.push_back(time + off(random));
        speed = held * speed + step(random);
        time += period * (1.0 + std::clamp(speed, -2.0 * waver, 2.0 * waver));
    }
    return times;
}

[[nodiscard]] Beats beatsAt(const std::vector<double>& times, double period) {
    Grid grid;
    grid.first = times.front();
    grid.period = period;
    grid.strength = 1.0f;
    for (std::size_t i = 0; i < times.size(); ++i) {
        grid.beats.push_back({times[i], static_cast<double>(i)});
    }
    return Beats{{grid}};
}

/// Where the sound goes, in seconds at 100% of the bent sound.
[[nodiscard]] double bent(const LineMatch& match, double time) {
    const std::vector<Bend>& bends = match.bends;
    if (bends.empty()) {
        return time;
    }
    double by = bends.back().by;
    if (time <= bends.front().time) {
        by = bends.front().by;
    } else {
        for (std::size_t i = 1; i < bends.size(); ++i) {
            if (time <= bends[i].time) {
                by = bends[i - 1].by +
                     (time - bends[i - 1].time) / (bends[i].time - bends[i - 1].time) * (bends[i].by - bends[i - 1].by);
                break;
            }
        }
    }
    return time + by - bends.front().by;
}

[[nodiscard]] double heard(const LineMatch& match, double time) {
    return match.start + bent(match, time) * 10000.0 / match.tempo;
}

[[nodiscard]] double offLines(const std::vector<double>& lines, double time) {
    double off = 1e9;
    for (const double line : lines) {
        off = std::min(off, std::fabs(time - line));
    }
    return off;
}

/// Each beat of `track` that was not left out is heard within `within` of a line of the leader, heard from `at` on.
void expectOnLines(const LineMatch& match, const std::vector<double>& leader, const std::vector<double>& track,
                   double at = 0.0, double within = kNear) {
    std::vector<double> lines;
    for (const double line : leader) {
        lines.push_back(line + at);
    }
    // Past its ends the leader goes on evenly.
    const double period = (leader.back() - leader.front()) / static_cast<double>(leader.size() - 1);
    for (const double time : track) {
        const double where = heard(match, time);
        const bool named = std::find(match.leftOut.begin(), match.leftOut.end(), time) != match.leftOut.end();
        if (!named && where > lines.front() - within && where < lines.back() + within) {
            EXPECT_LT(offLines(lines, where), within) << "beat at " << time << ", period " << period;
        }
    }
}

/// apartFrom of the bent sound, as the app hears it afterwards.
[[nodiscard]] std::optional<Apart> apartAfter(const Placed& leader, const LineMatch& match,
                                              const std::vector<double>& track, double period) {
    std::vector<double> times;
    for (const double time : track) {
        times.push_back(bent(match, time));
    }
    const Beats beats = beatsAt(times, period);
    return apartFrom(leader, {beats, match.tempo, match.start});
}

struct Stretches {
    double median = 0;
    double most = 0;
};

/// AC1 and AC2: 20 players who waver by 3%, on a leader who wavers by `leaderWaver`.
[[nodiscard]] Stretches wavering(double leaderWaver, double jitter) {
    std::vector<double> most;
    for (unsigned seed = 0; seed < 20; ++seed) {
        std::mt19937 random(seed);
        const std::vector<double> leader = play(random, 150, 0.5, leaderWaver);
        const std::vector<double> track = play(random, 150, 0.51, 0.03, jitter, 0.7);
        const Beats theirs = beatsAt(leader, 0.5);
        const Beats ours = beatsAt(track, 0.51);

        const std::optional<LineMatch> match = matchLines({theirs, 10000, 2.0}, {ours, 10000, 2.0}, {}, true);

        EXPECT_TRUE(match.has_value()) << seed;
        if (!match.has_value()) {
            continue;
        }
        EXPECT_TRUE(match->leftOut.empty()) << seed;
        expectOnLines(*match, leader, track, 2.0);
        const std::optional<Apart> apart = apartAfter({theirs, 10000, 2.0}, *match, track, 0.5);
        EXPECT_TRUE(apart.has_value() && apart->far.empty()) << seed;
        most.push_back(match->most);
    }
    std::sort(most.begin(), most.end());
    return {most[most.size() / 2], most.back()};
}

TEST(LinesTest, AWaveringTrackGoesOntoASteadyLeader) {
    const Stretches stretches = wavering(0.0, 0.015);
    EXPECT_LT(stretches.median, 0.08);
    EXPECT_LT(stretches.most, 0.10);
}

TEST(LinesTest, TwoWaveringPlayersPlayTogether) {
    const Stretches stretches = wavering(0.03, 0.015);
    EXPECT_LT(stretches.median, 0.11);
    EXPECT_LT(stretches.most, 0.15);
}

TEST(LinesTest, ASteadyTrackGetsOneSpeedAsMatchGivesIt) {
    for (unsigned seed = 0; seed < 20; ++seed) {
        std::mt19937 random(seed);
        const Beats theirs = beatsAt(play(random, 120, 0.5, 0.0), 0.5);
        const Beats ours = beatsAt(play(random, 110, 0.52, 0.0, 0.008), 0.52);

        const std::optional<LineMatch> bends = matchLines({theirs, 10000, 1.0}, {ours, 10000, 1.1}, {}, true);
        const std::optional<Matched> one = beat::match({theirs, 10000, 1.0}, {ours, 10000, 1.1});

        ASSERT_TRUE(bends.has_value() && one.has_value()) << seed;
        EXPECT_TRUE(bends->bends.empty()) << seed;
        EXPECT_EQ(bends->tempo, one->tempo) << seed;
        EXPECT_NEAR(bends->start, one->start, 1e-9) << seed;
        EXPECT_EQ(bends->most, 0.0);
    }
}

TEST(LinesTest, MarksOnEveryBeatBendTheSoundOnlyALittle) {
    for (const auto& [bpm, most] : {std::pair{120.0, 0.05}, std::pair{200.0, 0.10}}) {
        for (unsigned seed = 0; seed < 20; ++seed) {
            std::mt19937 random(seed);
            const double period = 60.0 / bpm;
            const Beats theirs = beatsAt(play(random, 150, period, 0.0), period);
            const std::vector<double> marks = play(random, 150, period * 1.02, 0.0, 0.03);
            const Beats ours = beatsAt(marks, period * 1.02);

            const std::optional<LineMatch> match = matchLines({theirs, 10000, 1.0}, {ours, 10000, 1.0}, marks, true);

            ASSERT_TRUE(match.has_value()) << seed;
            EXPECT_TRUE(match->leftOut.empty()) << seed;
            EXPECT_LT(match->most, most) << bpm << " " << seed;
        }
    }
}

TEST(LinesTest, OneWrongFoundBeatIsLeftOutAndAMarkIsNot) {
    for (const double bpm : {90.0, 150.0}) {
        for (unsigned seed = 0; seed < 20; ++seed) {
            std::mt19937 random(seed);
            const double period = 60.0 / bpm;
            const Beats theirs = beatsAt(play(random, 100, period, 0.0), period);
            std::vector<double> track = play(random, 100, period, 0.0, 0.005);
            const std::size_t wrong = 1 + seed * 5;
            track[wrong] += seed % 2 == 0 ? 0.1 : -0.1;
            const Beats ours = beatsAt(track, period);

            const std::optional<LineMatch> found = matchLines({theirs, 10000, 1.0}, {ours, 10000, 1.0}, {}, true);
            const std::vector<double> mark{track[wrong]};
            const std::optional<LineMatch> marked = matchLines({theirs, 10000, 1.0}, {ours, 10000, 1.0}, mark, true);

            ASSERT_TRUE(found.has_value() && marked.has_value()) << seed;
            EXPECT_EQ(found->leftOut, mark) << bpm << " " << seed;
            expectOnLines(*found, play(random, 100, period, 0.0), track, 1.0);
            EXPECT_TRUE(marked->leftOut.empty())
                << "a mark 0.1 s off takes no good beat with it " << bpm << " " << seed;
            EXPECT_GT(marked->most, 0.05);
        }
    }
}

TEST(LinesTest, AWrongBeatOfTheLeaderPullsNobody) {
    std::mt19937 random(3);
    std::vector<double> leader = play(random, 80, 0.5, 0.0);
    leader[40] += 0.1;
    const std::vector<double> track = play(random, 80, 0.5, 0.0, 0.005);
    const Beats theirs = beatsAt(leader, 0.5);
    const Beats ours = beatsAt(track, 0.5);

    const std::optional<LineMatch> match = matchLines({theirs, 10000, 0.0}, {ours, 10000, 0.0}, {}, true);

    ASSERT_TRUE(match.has_value());
    EXPECT_TRUE(match->bends.empty());
    EXPECT_TRUE(apartFrom({theirs, 10000, 0.0}, {ours, match->tempo, match->start})->far.empty());
}

TEST(LinesTest, AMarkOutOfTheLimitsIsLeftOut) {
    std::mt19937 random(1);
    const Beats theirs = beatsAt(play(random, 60, 0.5, 0.0), 0.5);
    std::vector<double> track = play(random, 60, 0.5, 0.0);
    track[30] += 0.3;
    const Beats ours = beatsAt(track, 0.5);

    const std::optional<LineMatch> match = matchLines({theirs, 10000, 0.0}, {ours, 10000, 0.0}, track, true);

    ASSERT_TRUE(match.has_value());
    EXPECT_EQ(match->leftOut, std::vector<double>{track[30]});
    expectOnLines(*match, play(random, 60, 0.5, 0.0), track);
}

/// The beats of a player whose speed goes from one to `1 + change` times it, over the beats from `from` to `to`.
[[nodiscard]] std::vector<double> changing(std::size_t count, double period, double change, std::size_t from,
                                           std::size_t to) {
    std::vector<double> times;
    double time = 0.5;
    for (std::size_t i = 0; i < count; ++i) {
        times.push_back(time);
        const double share =
            std::clamp((static_cast<double>(i) - static_cast<double>(from)) / static_cast<double>(to - from), 0.0, 1.0);
        time += period * (1.0 + change * share);
    }
    return times;
}

TEST(LinesTest, ACopyOnItsLeaderIsTogetherAndKeptWhateverItsTempoDoes) {
    for (unsigned seed = 0; seed < 200; ++seed) {
        std::mt19937 random(seed);
        std::uniform_real_distribution<double> any(0.0, 1.0);
        const std::size_t count = 8 + random() % 120;
        const double period = 0.3 + 0.6 * any(random);
        const double change = 0.6 * any(random) - 0.3;
        // Gradual, or sudden; anywhere, the last beat too.
        const std::size_t from = 1 + random() % (count - 2);
        const std::size_t to = seed % 2 == 0 ? from + 1 : from + 1 + random() % count;
        const std::vector<double> times = changing(count, period, change, from, to);
        const Beats beats = beatsAt(times, period);
        const Placed placed{beats, 10000, 1.0};

        const std::optional<Apart> apart = apartFrom(placed, placed);
        const std::optional<LineMatch> match = matchLines(placed, placed, {}, true);

        ASSERT_TRUE(apart.has_value()) << seed;
        EXPECT_TRUE(apart->far.empty()) << seed << " " << apart->most;
        if (match.has_value()) {
            EXPECT_TRUE(match->leftOut.empty()) << seed;
            for (const double time : times) {
                EXPECT_NEAR(heard(*match, time), 1.0 + time, 0.02) << seed;
            }
        }
    }
}

/// Which beats of a player of 100 are wrong, and by how much; `gap`: 8 beats of the sound are missing from there on.
struct Wrong {
    std::vector<std::pair<std::size_t, double>> off;
    std::size_t gap = 0;  ///< 0: none.
};

/// The true beats, and those found: 5 ms off, the wrong ones further.
struct Heard {
    std::vector<double> good;
    std::vector<double> found;
    std::vector<double> wrong;  ///< The found ones that are wrong.
};

[[nodiscard]] Heard heardWith(std::mt19937& random, const Wrong& wrong, double period) {
    Heard heard;
    heard.good = play(random, 100, period, 0.0);
    heard.found = play(random, 100, period, 0.0, 0.005);
    for (const auto& [at, by] : wrong.off) {
        heard.found[at] += by;
        heard.wrong.push_back(heard.found[at]);
    }
    return heard;
}

/// The found beats without the 8 of a gap, their counts still those of the player.
[[nodiscard]] Beats beatsOf(const std::vector<double>& times, double period, std::size_t gap) {
    Beats beats = beatsAt(times, period);
    if (gap > 0) {
        std::vector<Beat>& all = beats.grids.front().beats;
        all.erase(all.begin() + static_cast<std::ptrdiff_t>(gap), all.begin() + static_cast<std::ptrdiff_t>(gap + 8));
    }
    return beats;
}

/// A wrong track on a good leader, then a good track on a wrong leader: nothing is bent, and the good beats meet.
void expectLeftOut(const Wrong& wrong, double bpm, unsigned seed) {
    std::mt19937 random(seed);
    const double period = 60.0 / bpm;
    const Heard played = heardWith(random, wrong, period);
    const Heard other = heardWith(random, {}, period);
    const Beats theirs = beatsOf(other.found, period, wrong.gap);
    const Beats ours = beatsOf(played.found, period, wrong.gap);

    for (const bool inLeader : {false, true}) {
        const Placed leader{inLeader ? ours : theirs, 10000, 1.0};
        const Placed track{inLeader ? theirs : ours, 10000, 1.0};

        const std::optional<LineMatch> match = matchLines(leader, track, {}, true);

        ASSERT_TRUE(match.has_value()) << bpm << " " << seed << " leader " << inLeader;
        EXPECT_TRUE(match->bends.empty()) << bpm << " " << seed << " leader " << inLeader << " " << match->most;
        EXPECT_EQ(match->leftOut, inLeader ? std::vector<double>{} : played.wrong) << bpm << " " << seed;
        for (std::size_t i = 0; i < 100; ++i) {
            const bool good = std::find_if(wrong.off.begin(), wrong.off.end(),
                                           [i](const auto& each) { return each.first == i; }) == wrong.off.end();
            const std::vector<double>& beats = inLeader ? other.found : played.found;
            if (inLeader || good) {
                EXPECT_NEAR(heard(*match, beats[i]), 1.0 + played.good[i], 0.03) << bpm << " " << seed << " " << i;
            }
        }
    }
}

TEST(LinesTest, TwoWrongBeatsCloseTogetherDoNotExplainEachOther) {
    for (const Wrong& wrong : {Wrong{{{50, 0.1}, {51, 0.1}}}, Wrong{{{50, 0.12}, {52, -0.12}}},
                               Wrong{{{0, 0.15}, {1, 0.15}}}, Wrong{{{98, 0.15}, {99, 0.15}}}}) {
        for (const double bpm : {100.0, 120.0, 160.0}) {
            for (unsigned seed = 0; seed < 6; ++seed) {
                expectLeftOut(wrong, bpm, seed);
            }
        }
    }
}

TEST(LinesTest, AWrongBeatBesideAGapIsLeftOut) {
    for (const Wrong& wrong : {Wrong{{{49, 0.15}}, 50}, Wrong{{{58, 0.15}}, 50}}) {
        for (const double bpm : {100.0, 120.0, 160.0}) {
            for (unsigned seed = 0; seed < 6; ++seed) {
                expectLeftOut(wrong, bpm, seed);
            }
        }
    }
}

TEST(LinesTest, ThreeToFiveBeatsMovedTogetherAreLeftOut) {
    for (std::size_t many = 3; many <= 5; ++many) {
        Wrong wrong;
        for (std::size_t i = 0; i < many; ++i) {
            wrong.off.emplace_back(50 + i, 0.15);
        }
        for (const double bpm : {100.0, 120.0, 160.0}) {
            for (unsigned seed = 0; seed < 6; ++seed) {
                expectLeftOut(wrong, bpm, seed);
            }
        }
    }
}

TEST(LinesTest, EightBeatsMovedTogetherAtAnEndAreLeftOut) {
    for (const std::size_t first : {std::size_t{0}, std::size_t{92}}) {
        Wrong wrong;
        for (std::size_t i = 0; i < 8; ++i) {
            wrong.off.emplace_back(first + i, 0.15);
        }
        for (unsigned seed = 0; seed < 6; ++seed) {
            expectLeftOut(wrong, 120.0, seed);
        }
    }
}

TEST(LinesTest, OneWrongBeatAtAnyPlaceTheEndsTooIsLeftOut) {
    for (const double bpm : {60.0, 90.0, 120.0, 180.0}) {
        // Every place near the ends, every ninth between them.
        for (std::size_t at = 0; at < 100; at += at < 10 || at >= 90 ? 1 : 9) {
            expectLeftOut({{{at, at % 2 == 0 ? 0.1 : -0.1}}}, bpm, static_cast<unsigned>(at));
        }
    }
}

TEST(LinesTest, OfManyRandomWrongBeatsNoGoodOneIsBent) {
    for (const bool inLeader : {false, true}) {
        std::size_t unnamed = 0;
        for (unsigned seed = 0; seed < 40; ++seed) {
            std::mt19937 random(seed);
            std::uniform_real_distribution<double> any(0.0, 1.0);
            const std::vector<double> good = play(random, 100, 0.5, 0.02);
            std::vector<double> played = good;
            std::vector<double> other = good;
            std::vector<double> wrong;
            for (std::size_t i = 0; i < 100; ++i) {
                played[i] += 0.01 * any(random) - 0.005;
                other[i] += 0.01 * any(random) - 0.005;
                if (any(random) < 0.04) {
                    played[i] += (any(random) < 0.5 ? 1.0 : -1.0) * (0.1 + 0.1 * any(random));
                    wrong.push_back(played[i]);
                }
            }
            const Beats theirs = beatsAt(inLeader ? played : other, 0.5);
            const Beats ours = beatsAt(inLeader ? other : played, 0.5);

            const std::optional<LineMatch> match = matchLines({theirs, 10000, 1.0}, {ours, 10000, 1.0}, {}, true);

            ASSERT_TRUE(match.has_value()) << seed;
            for (std::size_t i = 0; i < 100; ++i) {
                const double time = inLeader ? other[i] : played[i];
                if (std::find(wrong.begin(), wrong.end(), time) == wrong.end()) {
                    EXPECT_NEAR(heard(*match, time), 1.0 + good[i], 0.05) << seed << " " << i << " " << inLeader;
                } else if (std::find(match->leftOut.begin(), match->leftOut.end(), time) == match->leftOut.end()) {
                    ++unnamed;
                }
            }
        }
        EXPECT_LE(unnamed, 1u) << inLeader;
    }
}

TEST(LinesTest, ASteadyPlayerWhoIsFarOffHasNoWrongBeat) {
    for (unsigned seed = 0; seed < 20; ++seed) {
        std::mt19937 random(seed);
        const Beats theirs = beatsAt(play(random, 100, 0.5, 0.0), 0.5);
        const Beats ours = beatsAt(play(random, 100, 0.5, 0.0, 0.025), 0.5);
        for (const auto& [leader, track] : {std::pair{&theirs, &ours}, std::pair{&ours, &theirs}}) {
            const std::optional<LineMatch> match = matchLines({*leader, 10000, 1.0}, {*track, 10000, 1.0}, {}, true);
            ASSERT_TRUE(match.has_value()) << seed;
            EXPECT_TRUE(match->leftOut.empty()) << seed;
        }
    }
}

TEST(LinesTest, NoGoodBeatIsLeftFarFromItsLine) {
    for (unsigned seed = 0; seed < 200; ++seed) {
        std::mt19937 random(seed);
        const std::size_t count = 20 + random() % 120;
        const double period = 0.35 + 0.005 * static_cast<double>(random() % 60);
        const std::vector<double> leader =
            seed % 3 == 0 ? changing(count, period, 0.2, count / 2, count) : play(random, count, period, 0.02);
        const std::vector<double> track = play(random, count, period * 1.02, 0.02, 0.012);
        const Beats theirs = beatsAt(leader, period);
        const Beats ours = beatsAt(track, period * 1.02);

        const std::optional<LineMatch> match = matchLines({theirs, 10000, 1.0}, {ours, 10000, 1.0}, {}, true);

        ASSERT_TRUE(match.has_value()) << seed;
        expectOnLines(*match, leader, track, 1.0, 0.05);
    }
}

TEST(LinesTest, TheMarksOfTheLeaderStay) {
    std::mt19937 random(9);
    std::vector<double> leader = play(random, 40, 0.5, 0.0);
    leader[20] += 0.1;
    const Beats theirs = beatsAt(leader, 0.5);
    const Beats ours = beatsAt(play(random, 40, 0.5, 0.0), 0.5);
    const Placed first{theirs, 10000, 0.0};
    const Placed track{ours, 10000, 0.0};
    const std::vector<double> marks{leader[20]};

    EXPECT_TRUE(apartFrom(first, track)->far.empty()) << "a found beat: the lines go past it";
    EXPECT_EQ(apartFrom(first, track, marks)->far.size(), 1u);
    const std::optional<LineMatch> match = matchLines(first, track, {}, true, marks);
    ASSERT_TRUE(match.has_value());
    EXPECT_GT(match->most, 0.1);
}

TEST(LinesTest, TooManyWrongBeatsAreNoResult) {
    for (unsigned seed = 0; seed < 20; ++seed) {
        std::mt19937 random(seed);
        const Beats theirs = beatsAt(play(random, 100, 0.5, 0.0), 0.5);
        const Beats ours = beatsAt(play(random, 100, 0.5, 0.0, 0.2), 0.5);
        EXPECT_FALSE(matchLines({theirs, 10000, 0.0}, {ours, 10000, 0.0}, {}, true).has_value()) << seed;
    }
}

TEST(LinesTest, ATrackCountedTwiceAsFastOrHalfKeepsItsSwing) {
    std::mt19937 random(2);
    const std::vector<double> leader = play(random, 80, 0.6, 0.02);
    const Beats theirs = beatsAt(leader, 0.6);
    // Every second beat a swing later than halfway.
    std::vector<double> twice;
    for (std::size_t i = 0; i + 1 < leader.size(); ++i) {
        twice.push_back(leader[i]);
        twice.push_back(leader[i] + 0.6 * (leader[i + 1] - leader[i]));
    }
    std::vector<double> half;
    for (std::size_t i = 0; i < leader.size(); i += 2) {
        half.push_back(leader[i]);
    }
    for (const auto& [track, period] : {std::pair{twice, 0.3}, std::pair{half, 1.2}}) {
        const Beats ours = beatsAt(track, period);

        const std::optional<LineMatch> match = matchLines({theirs, 10000, 1.0}, {ours, 10000, 1.0}, {}, true);

        ASSERT_TRUE(match.has_value()) << period;
        EXPECT_TRUE(match->leftOut.empty()) << period;
        EXPECT_EQ(match->count, period < 0.6 ? 0.5 : 2.0);
        std::vector<double> lines;
        for (const double time : leader) {
            lines.push_back(1.0 + time);
        }
        for (std::size_t i = 0; i < track.size(); i += period < 0.6 ? 2 : 1) {
            EXPECT_LT(offLines(lines, heard(*match, track[i])), kNear) << i;
        }
        if (period < 0.6) {
            // An offbeat keeps about its share of the gap: 60% as played.
            for (std::size_t i = 1; i + 1 < track.size(); i += 2) {
                const double from = heard(*match, track[i - 1]);
                EXPECT_NEAR((heard(*match, track[i]) - from) / (heard(*match, track[i + 1]) - from), 0.6, 0.05) << i;
            }
        }
    }
}

TEST(LinesTest, AStartBeforeZeroShortensTheStartOrGoesABeatLater) {
    std::mt19937 random(4);
    const std::vector<double> leader = play(random, 60, 0.5, 0.0, 0.0, 0.2);
    const Beats theirs = beatsAt(leader, 0.5);
    // Its first beat is 0.6 s in, and belongs 0.2 s after 0:00, or a beat later where that is too short.
    for (const double first : {0.25, 0.6, 0.0}) {
        const std::vector<double> track = play(random, 50, 0.5, 0.0, 0.0, first);
        const Beats ours = beatsAt(track, 0.5);
        const double now = 0.2 - first < 0.0 ? 0.0 : 0.2 - first;

        const std::optional<LineMatch> match = matchLines({theirs, 10000, 0.0}, {ours, 10000, now}, {}, true);

        ASSERT_TRUE(match.has_value()) << first;
        EXPECT_GE(match->start, 0.0);
        expectOnLines(*match, leader, track);
        if (first == 0.25) {
            EXPECT_EQ(match->start, 0.0);
            EXPECT_EQ(match->bends.size(), 2u);
            EXPECT_NEAR(match->most, 0.25, 1e-6);
        } else {
            EXPECT_TRUE(match->bends.empty()) << first;
        }
    }
}

TEST(LinesTest, WithoutBendingThereIsOneSpeed) {
    std::mt19937 random(5);
    const Beats theirs = beatsAt(play(random, 100, 0.5, 0.0), 0.5);
    const std::vector<double> track = play(random, 100, 0.5, 0.03);
    const Beats ours = beatsAt(track, 0.5);

    const std::optional<LineMatch> match = matchLines({theirs, 10000, 1.0}, {ours, 10000, 1.0}, {}, false);

    ASSERT_TRUE(match.has_value());
    EXPECT_TRUE(match->bends.empty());
    EXPECT_GE(match->start, 0.0);
}

TEST(LinesTest, OneBeatIsNotSureAndTwoAreTwoBeats) {
    const Beats theirs = beatsAt({0.5, 1.0, 1.5, 2.0}, 0.5);
    const Beats one = beatsAt({0.4}, 0.5);
    const Beats two = beatsAt({0.4, 0.9}, 0.5);
    EXPECT_FALSE(matchLines({theirs, 10000, 0.0}, {one, 10000, 0.0}, {}, true).has_value());
    const std::optional<LineMatch> match = matchLines({theirs, 10000, 0.0}, {two, 10000, 0.0}, {}, true);
    ASSERT_TRUE(match.has_value());
    expectOnLines(*match, {0.5, 1.0, 1.5, 2.0}, {0.4, 0.9});
    EXPECT_FALSE(apartFrom({theirs, 10000, 0.0}, {Beats{}, 10000, 0.0}).has_value());
}

TEST(LinesTest, ApartTellsWhatIsFarFromItsLine) {
    std::mt19937 random(6);
    std::vector<double> track = play(random, 100, 0.5, 0.0);
    const Beats theirs = beatsAt(track, 0.5);
    const Placed leader{theirs, 10000, 1.0};
    const auto apart = [&leader, &track](std::uint32_t tempo, double start) {
        const Beats ours = beatsAt(track, 0.5);
        return apartFrom(leader, {ours, tempo, start}).value();
    };
    EXPECT_TRUE(apart(10000, 1.0).far.empty());
    EXPECT_EQ(apart(10000, 1.0).known, 100u);
    EXPECT_TRUE(apart(10000, 1.5).far.empty()) << "a beat late: the lines meet";
    EXPECT_EQ(apart(10000, 1.1).far.size(), 100u);
    EXPECT_GT(apart(10200, 1.0).far.size(), 80u);
    EXPECT_FALSE(apart(10200, 1.0).few);
    // A beat lost in the middle: all after it are a beat off by their count, and still on lines.
    EXPECT_EQ(apart(10000, 1.25).far.size(), 100u);

    for (std::size_t i = 20; i < 24; ++i) {
        track[i] += 0.05;
    }
    EXPECT_EQ(apart(10000, 1.0).far.size(), 4u);
    EXPECT_TRUE(apart(10000, 1.0).few);
    track[24] += 0.05;
    EXPECT_FALSE(apart(10000, 1.0).few) << "5 in a row";
}

TEST(LinesTest, ALongTrackIsDoneInTime) {
    std::mt19937 random(7);
    const std::vector<double> leader = play(random, 6200, 0.3, 0.03);
    const std::vector<double> track = play(random, 6200, 0.3, 0.03, 0.015);
    const Beats theirs = beatsAt(leader, 0.3);
    const Beats ours = beatsAt(track, 0.3);

    const std::optional<LineMatch> match = matchLines({theirs, 10000, 1.0}, {ours, 10000, 1.0}, track, true);

    ASSERT_TRUE(match.has_value());
    EXPECT_LE(match->bends.size(), 1000u);
    EXPECT_GT(match->bends.size(), 500u);
    expectOnLines(*match, leader, track, 1.0, 0.035 + 1e-6);
}

TEST(LinesTest, RefusesWhatNoTrackHas) {
    const Beats beats = beatsAt({0.5, 1.0}, 0.5);
    const Placed placed{beats, 10000, 0.0};
    const Placed still{beats, 0, 0.0};
    const std::vector<double> marks{1.0, 0.5};
    EXPECT_THROW(static_cast<void>(matchLines(still, placed, {}, true)), std::invalid_argument);
    EXPECT_THROW(static_cast<void>(matchLines(placed, placed, marks, true)), std::invalid_argument);
    EXPECT_THROW(static_cast<void>(apartFrom(placed, still)), std::invalid_argument);
}

}  // namespace
}  // namespace muffledduck::beat
