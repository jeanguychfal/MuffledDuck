add_library(md_plugin_gain
  include/muffledduck/plugins/Gain.hpp
  src/Gain.cpp)
add_library(muffledduck::plugin_gain ALIAS md_plugin_gain)
target_include_directories(md_plugin_gain PUBLIC include)
target_link_libraries(md_plugin_gain PUBLIC muffledduck::core)
md_set_warnings(md_plugin_gain)
