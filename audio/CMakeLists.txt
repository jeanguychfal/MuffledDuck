# Audio inputs behind one interface (IAudioSource):
#   md_audio            interfaces + synthetic signal (portable, also used on Android)
#   md_audio_wav        WAV file played at real-time speed (desktop)
#   md_audio_miniaudio  desktop microphone and output through miniaudio
# The Android microphone (Oboe) adapter lives in android/, next to the Oboe dependency.
add_library(md_audio
  include/muffledduck/audio/IAudioRenderer.hpp
  include/muffledduck/audio/IAudioSink.hpp
  include/muffledduck/audio/IAudioSource.hpp
  include/muffledduck/audio/SplitSink.hpp
  include/muffledduck/audio/SyntheticSource.hpp
  include/muffledduck/audio/ThreadedSource.hpp
  src/SyntheticSource.cpp
  src/ThreadedSource.cpp)
add_library(muffledduck::audio ALIAS md_audio)
target_include_directories(md_audio PUBLIC include)
find_package(Threads REQUIRED)
target_link_libraries(md_audio PUBLIC muffledduck::dsp Threads::Threads)
md_set_warnings(md_audio)

if(MD_BUILD_APPS OR MD_BUILD_TESTS)
  add_library(md_audio_wav
    include/muffledduck/audio/WavFileSource.hpp
    src/WavFileSource.cpp)
  add_library(muffledduck::audio_wav ALIAS md_audio_wav)
  target_link_libraries(md_audio_wav PUBLIC muffledduck::audio muffledduck::io)
  md_set_warnings(md_audio_wav)
endif()

if(MD_BUILD_APPS OR MD_BUILD_PC_JNI OR MD_BUILD_TESTS)
  add_library(md_audio_miniaudio
    include/muffledduck/audio/MiniaudioCaptureSource.hpp
    include/muffledduck/audio/MiniaudioOutput.hpp
    src/MiniaudioCaptureSource.cpp
    src/MiniaudioOutput.cpp)
  add_library(muffledduck::audio_miniaudio ALIAS md_audio_miniaudio)
  target_link_libraries(md_audio_miniaudio PUBLIC muffledduck::audio PRIVATE md_miniaudio)
  md_set_warnings(md_audio_miniaudio)
endif()
