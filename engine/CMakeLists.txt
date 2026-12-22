# Engine: lock-free ring buffer, analysis loop and result publishing. Platform independent:
# the same code runs in the CLI, the desktop GUI and the Android app.
add_library(md_engine
  include/muffledduck/engine/AnalysisEngine.hpp
  include/muffledduck/engine/OfflineAnalysis.hpp
  include/muffledduck/engine/Readings.hpp
  include/muffledduck/engine/SpscRingBuffer.hpp
  include/muffledduck/engine/TakeRecorder.hpp
  include/muffledduck/engine/TripleBuffer.hpp
  include/muffledduck/engine/TunerService.hpp
  src/AnalysisEngine.cpp
  src/OfflineAnalysis.cpp
  src/TakeRecorder.cpp
  src/TunerService.cpp)
add_library(muffledduck::engine ALIAS md_engine)
target_include_directories(md_engine PUBLIC include)
target_link_libraries(md_engine PUBLIC muffledduck::audio muffledduck::dsp muffledduck::profiles
  PRIVATE muffledduck::io)
md_set_warnings(md_engine)
