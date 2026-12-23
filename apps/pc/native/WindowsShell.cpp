// The system's functions on Windows (docs/adr/0007, "PC adapters").

#include "PcShell.hpp"

#include "JniPlatform.hpp"

#include <windows.h>

#include <knownfolders.h>
#include <objbase.h>
#include <shlobj.h>

#include <mutex>
#include <string>
#include <thread>

namespace muffledduck::pc {
namespace {

void warn(const char* line) {
    bridge::jni::log().write(bridge::LogLevel::Warning, line);
}

/// On the calling thread, which has COM.
bool selectInExplorer(const wchar_t* file) {
    PIDLIST_ABSOLUTE item = ILCreateFromPathW(file);
    if (item == nullptr) {
        warn("file not shown in its folder: not found");
        return false;
    }
    const HRESULT result = SHOpenFolderAndSelectItems(item, 0, nullptr, 0);  // no items: selects `item` itself
    ILFree(item);
    if (FAILED(result)) {
        warn("file not shown in its folder: Explorer refused");
    }
    return SUCCEEDED(result);
}

/// Both requests or none: a request is counted, and one that stayed set would never be cleared.
bool setAwake(HANDLE request) {
    if (PowerSetRequest(request, PowerRequestSystemRequired) == 0) {
        return false;
    }
    if (PowerSetRequest(request, PowerRequestDisplayRequired) == 0) {
        PowerClearRequest(request, PowerRequestSystemRequired);
        return false;
    }
    return true;
}

/// A request that lasts until it is cleared, whatever thread does either. INVALID_HANDLE_VALUE if it failed.
HANDLE createPowerRequest() {
    wchar_t reason[] = L"MuffledDuck records or plays";
    REASON_CONTEXT context{};
    context.Version = POWER_REQUEST_CONTEXT_VERSION;
    context.Flags = POWER_REQUEST_CONTEXT_SIMPLE_STRING;
    context.Reason.SimpleReasonString = reason;  // copied by PowerCreateRequest
    return PowerCreateRequest(&context);
}

}  // namespace

std::optional<std::u8string> musicFolder() {
    PWSTR folder = nullptr;
    const HRESULT result = SHGetKnownFolderPath(FOLDERID_Music, KF_FLAG_DEFAULT, nullptr, &folder);
    std::optional<std::u8string> utf8;
    if (SUCCEEDED(result)) {
        try {
            utf8 = std::filesystem::path(folder).u8string();  // UTF-16 to UTF-8
        } catch (...) {
            CoTaskMemFree(folder);
            throw;
        }
    } else {
        warn("Music folder not found");
    }
    CoTaskMemFree(folder);  // also after a failure, as SHGetKnownFolderPath asks
    return utf8;
}

bool showInFolder(const std::filesystem::path& file) {
    std::filesystem::path native = file;
    native.make_preferred();  // the shell wants backslashes
    bool shown = false;
    // A thread of its own: COM is set up as the shell wants it, whatever the caller's thread has.
    std::thread([&native, &shown] {
        if (FAILED(CoInitializeEx(nullptr, COINIT_APARTMENTTHREADED | COINIT_DISABLE_OLE1DDE))) {
            warn("file not shown in its folder: no COM");
            return;
        }
        shown = selectInExplorer(native.c_str());
        CoUninitialize();
    }).join();
    return shown;
}

void keepAwake(bool on) {
    static std::mutex mutex;
    static const HANDLE request = createPowerRequest();
    static bool awake = false;  // requests are counted: one set for one clear

    std::lock_guard lock(mutex);
    if (on == awake) {
        return;
    }
    if (request == INVALID_HANDLE_VALUE) {
        warn("computer not kept awake: no power request");
        return;
    }
    const bool done = on ? setAwake(request)
                         : PowerClearRequest(request, PowerRequestSystemRequired) != 0 &&
                               PowerClearRequest(request, PowerRequestDisplayRequired) != 0;
    if (!done) {
        warn("computer not kept awake: request refused");
        return;
    }
    awake = on;
}

std::int64_t sleptMs() noexcept {
    // The tick count goes on during sleep, the unbiased interrupt time (in 100 ns) does not.
    ULONGLONG unbiased = 0;
    QueryUnbiasedInterruptTime(&unbiased);
    return static_cast<std::int64_t>(GetTickCount64()) - static_cast<std::int64_t>(unbiased / 10'000);
}

}  // namespace muffledduck::pc
