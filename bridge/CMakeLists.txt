# What the native side of both apps does, without Android or a device in it:
# the phone's JNI library links it, and so will the PC's. jni/ is compiled into each JNI library.
add_library(md_bridge
  include/muffledduck/bridge/ClipRenderer.hpp
  include/muffledduck/bridge/FileSteps.hpp
  include/muffledduck/bridge/ILog.hpp
  include/muffledduck/bridge/IToneOutput.hpp
  include/muffledduck/bridge/MixWriter.hpp
  include/muffledduck/bridge/PitchFinder.hpp
  include/muffledduck/bridge/RisesFinder.hpp
  include/muffledduck/bridge/SoundImport.hpp
  include/muffledduck/bridge/SplicePlanner.hpp
  include/muffledduck/bridge/ToneRenderer.hpp
  include/muffledduck/bridge/TrackSound.hpp
  include/muffledduck/bridge/TunerHost.hpp
  src/ClipRenderer.cpp
  src/FileSteps.cpp
  src/MixWriter.cpp
  src/PitchFinder.cpp
  src/RisesFinder.cpp
  src/SoundImport.cpp
  src/SplicePlanner.cpp
  src/ToneRenderer.cpp
  src/TrackSound.cpp
  src/TunerHost.cpp)
add_library(muffledduck::bridge ALIAS md_bridge)
target_include_directories(md_bridge PUBLIC include)
target_link_libraries(md_bridge PUBLIC
  muffledduck::audio
  muffledduck::beat
  muffledduck::core
  muffledduck::edit
  muffledduck::engine
  muffledduck::io
  muffledduck::io_sound
  muffledduck::mix
  muffledduck::plugin_gain
  muffledduck::tempo
  muffledduck::tune)
md_set_warnings(md_bridge)
