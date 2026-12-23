# File I/O lives apart from core: only the code that reads or writes files links it.
add_library(md_io
  include/muffledduck/io/WavAppender.hpp
  include/muffledduck/io/WavFile.hpp
  include/muffledduck/io/WavReader.hpp
  src/WavAppender.cpp
  src/WavFile.cpp
  src/WavFormat.hpp
  src/WavReader.cpp)
add_library(muffledduck::io ALIAS md_io)
target_include_directories(md_io PUBLIC include)
target_link_libraries(md_io PUBLIC muffledduck::core)
md_set_warnings(md_io)
