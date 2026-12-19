# File I/O lives apart from core so the Android engine does not pull it in.
add_library(md_io
  include/muffledduck/io/WavFile.hpp
  src/WavFile.cpp)
add_library(muffledduck::io ALIAS md_io)
target_include_directories(md_io PUBLIC include)
target_link_libraries(md_io PUBLIC muffledduck::core)
md_set_warnings(md_io)
