add_executable(muffledduck-cli main.cpp)
target_link_libraries(muffledduck-cli PRIVATE muffledduck::core muffledduck::plugin_gain muffledduck::io)
md_set_warnings(muffledduck-cli)
