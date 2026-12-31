// muffledduck-cli: command-line tools around the MuffledDuck libraries.
//
//   muffledduck-cli pitch [--instrument I] [--a4 HZ] [--frames] FILE.wav...
//   muffledduck-cli tuner [--instrument I] [--a4 HZ] [--device N | --wav FILE | --synth HZ [--timbre T]]
//   muffledduck-cli tuner --list-devices
//   muffledduck-cli stretch IN.wav FOLDER [--tempo 95,97,103,105,110] [--from S] [--seconds S]
//   muffledduck-cli match LEADER.wav [TRACK.wav ...] FOLDER [--start S]
//   muffledduck-cli --tone 440 --seconds 2 [--timbre sine|guitar|sax|piano] OUT.wav
//   muffledduck-cli --gain-db -6 IN.wav OUT.wav

#include "Commands.hpp"

#include <cstdlib>
#include <exception>
#include <iostream>
#include <string>
#include <vector>

namespace {

void printUsage() {
    std::cerr << "usage:\n"
                 "  muffledduck-cli pitch [--instrument guitar|tenor-sax] [--a4 HZ] [--frames] FILE.wav...\n"
                 "      The note of each recording (--frames: one line per 20 ms frame).\n"
                 "  muffledduck-cli tuner [--instrument I] [--a4 HZ] [--seconds S] [--lines]\n"
                 "                        [--device N | --wav FILE | --synth HZ [--timbre sine|guitar|sax|piano]]\n"
                 "      Live tuner. Default input: the system microphone. Ctrl+C stops.\n"
                 "  muffledduck-cli tuner --list-devices\n"
                 "  muffledduck-cli stretch IN.wav FOLDER [--tempo 95,97,103,105,110] [--from S] [--seconds S]\n"
                 "      The same seconds of a take, as recorded and slower or faster, one WAV file each in FOLDER.\n"
                 "  muffledduck-cli match LEADER.wav [TRACK.wav ...] FOLDER [--start S]\n"
                 "      The beats of each take with a tick, and each TRACK bent onto the lines of LEADER: alone and with it.\n"
                 "      --start: where each TRACK begins, in seconds after the start of LEADER (may be negative).\n"
                 "  muffledduck-cli [--gain-db DB] --tone HZ [--seconds S] [--timbre T] OUTPUT.wav\n"
                 "  muffledduck-cli [--gain-db DB] INPUT.wav OUTPUT.wav\n";
}

}  // namespace

int main(int argc, char** argv) {
    using namespace muffledduck::cli;
    std::vector<std::string> args(argv + 1, argv + argc);
    if (args.empty() || args.front() == "--help" || args.front() == "-h") {
        printUsage();
        return args.empty() ? EXIT_FAILURE : EXIT_SUCCESS;
    }
    try {
        const std::string command = args.front();
        if (command == "pitch" || command == "tuner" || command == "stretch" || command == "match") {
            Arguments rest(std::vector<std::string>(args.begin() + 1, args.end()));
            if (command == "stretch") {
                return runStretch(rest);
            }
            if (command == "match") {
                return runMatch(rest);
            }
            return command == "pitch" ? runPitch(rest) : runTuner(rest);
        }
        Arguments all(args);
        return runProcess(all);
    } catch (const UsageError& error) {
        std::cerr << "error: " << error.what() << "\n\n";
        printUsage();
        return EXIT_FAILURE;
    } catch (const std::exception& error) {
        std::cerr << "error: " << error.what() << '\n';
        return EXIT_FAILURE;
    }
}
