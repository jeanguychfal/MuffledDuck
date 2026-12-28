# Tempo: a sound slower or faster at the same pitch, by splices (ADR 0018). No file, no thread, no UI.
add_library(md_tempo
  include/muffledduck/tempo/TempoSource.hpp
  src/AttackFinder.cpp
  src/AttackFinder.hpp
  src/PaddedSound.hpp
  src/ReducedSound.cpp
  src/ReducedSound.hpp
  src/SpliceFinder.cpp
  src/SpliceFinder.hpp
  src/TempoSource.cpp
  src/Warp.cpp
  src/Warp.hpp)
add_library(muffledduck::tempo ALIAS md_tempo)
target_include_directories(md_tempo PUBLIC include)
target_link_libraries(md_tempo PUBLIC muffledduck::core)
md_set_warnings(md_tempo)
