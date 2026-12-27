# The edits of a recording, as layers over the original sound (ADR 0008). No file, no thread, no UI.
add_library(md_edit
  include/muffledduck/edit/Edit.hpp
  include/muffledduck/edit/EditedSound.hpp
  include/muffledduck/edit/EditSession.hpp
  include/muffledduck/edit/LoudnessMeter.hpp
  include/muffledduck/edit/Peaks.hpp
  src/CutLayer.cpp
  src/CutLayer.hpp
  src/EditedSound.cpp
  src/EditSession.cpp
  src/FadeLayer.cpp
  src/FadeLayer.hpp
  src/GainLayer.cpp
  src/GainLayer.hpp
  src/LoudnessMeter.cpp
  src/Peaks.cpp
  src/RepeatLayer.cpp
  src/RepeatLayer.hpp
  src/TrimLayer.cpp
  src/TrimLayer.hpp)
add_library(muffledduck::edit ALIAS md_edit)
target_include_directories(md_edit PUBLIC include)
target_link_libraries(md_edit PUBLIC muffledduck::core)
md_set_warnings(md_edit)
