# Instrument profiles (guitar, tenor sax, piano): ranges, analysis settings, transposition.
add_library(md_profiles
  include/muffledduck/profiles/InstrumentProfile.hpp
  src/InstrumentProfile.cpp)
add_library(muffledduck::profiles ALIAS md_profiles)
target_include_directories(md_profiles PUBLIC include)
target_link_libraries(md_profiles PUBLIC muffledduck::dsp)
md_set_warnings(md_profiles)
