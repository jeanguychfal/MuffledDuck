// muffledduck-desktop: live tuner and spectrum on the PC (developer tool).
//
//   muffledduck-desktop                                  microphone
//   muffledduck-desktop --synth 110 --timbre guitar      test tone, no microphone needed
//   muffledduck-desktop --wav recording.wav              a file, looped at real-time speed
//   options: --instrument guitar|tenor-sax|piano  --a4 HZ  --tab tuner|spectrum|settings
//   testing: --screenshot FILE.ppm [--after SECONDS] [--size WxH]  (saves the window, then exits)

#include "DesktopApp.hpp"

#include <GLFW/glfw3.h>
#include <imgui.h>
#include <imgui_impl_glfw.h>
#include <imgui_impl_opengl3.h>
#include <implot.h>

#include <cstdio>
#include <cstdlib>
#include <filesystem>
#include <fstream>
#include <iostream>
#include <optional>
#include <string>
#include <vector>

namespace {

using muffledduck::desktop::InputKind;
using muffledduck::desktop::StartOptions;
using muffledduck::desktop::Tab;

struct Options {
    StartOptions start;
    std::optional<std::string> screenshot;
    double screenshotAfter = 2.0;
    int width = 1280;
    int height = 760;
};

std::optional<Options> parse(int argc, char** argv) {
    Options options;
    // Every option takes a value: read them in pairs.
    for (int i = 1; i < argc; i += 2) {
        const std::string arg = argv[i];
        const bool hasValue = i + 1 < argc;
        const std::string value = hasValue ? argv[i + 1] : "";
        if (arg == "--synth" && hasValue) {
            options.start.input = InputKind::TestTone;
            options.start.toneHz = std::stod(value);
        } else if (arg == "--timbre" && hasValue) {
            options.start.timbre = value;
        } else if (arg == "--wav" && hasValue) {
            options.start.input = InputKind::WavFile;
            options.start.wavPath = value;
        } else if (arg == "--instrument" && hasValue) {
            const std::optional<muffledduck::profiles::InstrumentId> id = muffledduck::profiles::instrumentFromKey(value);
            if (!id) {
                return std::nullopt;
            }
            options.start.instrument = *id;
        } else if (arg == "--a4" && hasValue) {
            options.start.a4Hz = muffledduck::profiles::clampA4(std::stod(value));
        } else if (arg == "--tab" && hasValue) {
            options.start.tab = value == "spectrum" ? Tab::Spectrum : value == "settings" ? Tab::Settings : Tab::Tuner;
        } else if (arg == "--screenshot" && hasValue) {
            options.screenshot = value;
        } else if (arg == "--after" && hasValue) {
            options.screenshotAfter = std::stod(value);
        } else if (arg == "--size" && hasValue) {
            const std::size_t separator = value.find('x');
            if (separator == std::string::npos) {
                return std::nullopt;
            }
            options.width = std::stoi(value.substr(0, separator));
            options.height = std::stoi(value.substr(separator + 1));
        } else {
            return std::nullopt;
        }
    }
    return options;
}

/// A clean font if the system has one (the built-in ImGui font is fine for small text only).
void loadFont() {
    ImGuiIO& io = ImGui::GetIO();
    const std::vector<std::filesystem::path> candidates{
        "C:/Windows/Fonts/segoeui.ttf",
        "/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf",
        "/usr/share/fonts/TTF/DejaVuSans.ttf",
        "/System/Library/Fonts/Supplemental/Arial.ttf",
    };
    for (const std::filesystem::path& path : candidates) {
        std::error_code error;
        if (std::filesystem::exists(path, error) &&
            io.Fonts->AddFontFromFileTTF(path.string().c_str(), 16.0f) != nullptr) {
            return;
        }
    }
    io.Fonts->AddFontDefault();
}

bool saveScreenshot(const std::string& path, int width, int height) {
    std::vector<unsigned char> pixels(static_cast<std::size_t>(width) * static_cast<std::size_t>(height) * 3);
    glPixelStorei(GL_PACK_ALIGNMENT, 1);
    glReadPixels(0, 0, width, height, GL_RGB, GL_UNSIGNED_BYTE, pixels.data());
    std::ofstream file(path, std::ios::binary);
    file << "P6\n" << width << " " << height << "\n255\n";
    // OpenGL rows start at the bottom; PPM rows start at the top.
    const std::size_t rowBytes = static_cast<std::size_t>(width) * 3;
    for (int row = height - 1; row >= 0; --row) {
        file.write(reinterpret_cast<const char*>(pixels.data() + static_cast<std::size_t>(row) * rowBytes),
                   static_cast<std::streamsize>(rowBytes));
    }
    return static_cast<bool>(file);
}

}  // namespace

int main(int argc, char** argv) {
    const std::optional<Options> options = parse(argc, argv);
    if (!options) {
        std::cerr << "usage: muffledduck-desktop [--synth HZ [--timbre sine|guitar|sax|piano] | --wav FILE]\n"
                     "                           [--instrument guitar|tenor-sax|piano] [--a4 HZ]\n"
                     "                           [--tab tuner|spectrum|settings]\n"
                     "                           [--screenshot FILE.ppm [--after S] [--size WxH]]\n";
        return EXIT_FAILURE;
    }

    if (glfwInit() == GLFW_FALSE) {
        std::cerr << "error: could not initialise GLFW (no display?)\n";
        return EXIT_FAILURE;
    }
    glfwWindowHint(GLFW_CONTEXT_VERSION_MAJOR, 3);
    glfwWindowHint(GLFW_CONTEXT_VERSION_MINOR, 3);
    glfwWindowHint(GLFW_OPENGL_PROFILE, GLFW_OPENGL_CORE_PROFILE);
    glfwWindowHint(GLFW_OPENGL_FORWARD_COMPAT, GLFW_TRUE);
    GLFWwindow* window = glfwCreateWindow(options->width, options->height, "MuffledDuck - tuner & spectrum", nullptr, nullptr);
    if (window == nullptr) {
        std::cerr << "error: could not open a window with OpenGL 3.3\n";
        glfwTerminate();
        return EXIT_FAILURE;
    }
    glfwMakeContextCurrent(window);
    glfwSwapInterval(1);

    IMGUI_CHECKVERSION();
    ImGui::CreateContext();
    ImPlot::CreateContext();
    ImGui::GetIO().IniFilename = nullptr;
    ImGui::StyleColorsDark();
    ImGui::GetStyle().FrameRounding = 4.0f;
    loadFont();
    ImGui_ImplGlfw_InitForOpenGL(window, true);
    ImGui_ImplOpenGL3_Init("#version 330");

    int status = EXIT_SUCCESS;
    {
        muffledduck::desktop::DesktopApp app(options->start);
        while (glfwWindowShouldClose(window) == GLFW_FALSE) {
            glfwPollEvents();
            ImGui_ImplOpenGL3_NewFrame();
            ImGui_ImplGlfw_NewFrame();
            ImGui::NewFrame();
            app.draw(glfwGetTime());
            ImGui::Render();

            int width = 0;
            int height = 0;
            glfwGetFramebufferSize(window, &width, &height);
            glViewport(0, 0, width, height);
            glClearColor(0.08f, 0.08f, 0.10f, 1.0f);
            glClear(GL_COLOR_BUFFER_BIT);
            ImGui_ImplOpenGL3_RenderDrawData(ImGui::GetDrawData());

            if (options->screenshot && glfwGetTime() >= options->screenshotAfter) {
                if (!saveScreenshot(*options->screenshot, width, height)) {
                    std::cerr << "error: could not write " << *options->screenshot << "\n";
                    status = EXIT_FAILURE;
                }
                break;
            }
            glfwSwapBuffers(window);
        }
    }

    ImGui_ImplOpenGL3_Shutdown();
    ImGui_ImplGlfw_Shutdown();
    ImPlot::DestroyContext();
    ImGui::DestroyContext();
    glfwDestroyWindow(window);
    glfwTerminate();
    return status;
}
