# Desktop developer tool: live tuner and spectrum (Dear ImGui + ImPlot on GLFW/OpenGL 3).
# Third-party code is fetched with git at pinned tags and built without our warning flags.
include(FetchContent)
set(CMAKE_FOLDER external)

find_package(OpenGL REQUIRED)
find_package(glfw3 3.3 CONFIG QUIET)
if(NOT glfw3_FOUND)
  set(GLFW_BUILD_DOCS OFF CACHE BOOL "" FORCE)
  set(GLFW_BUILD_TESTS OFF CACHE BOOL "" FORCE)
  set(GLFW_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
  set(GLFW_INSTALL OFF CACHE BOOL "" FORCE)
  set(GLFW_BUILD_WAYLAND OFF CACHE BOOL "" FORCE)
  FetchContent_Declare(glfw GIT_REPOSITORY https://github.com/glfw/glfw.git GIT_TAG 3.4 GIT_SHALLOW TRUE)
  FetchContent_MakeAvailable(glfw)
endif()

FetchContent_Declare(imgui GIT_REPOSITORY https://github.com/ocornut/imgui.git GIT_TAG v1.93.1 GIT_SHALLOW TRUE)
FetchContent_Declare(implot GIT_REPOSITORY https://github.com/epezent/implot.git GIT_TAG v1.1 GIT_SHALLOW TRUE)
FetchContent_MakeAvailable(imgui implot)

add_library(md_imgui STATIC
  ${imgui_SOURCE_DIR}/imgui.cpp
  ${imgui_SOURCE_DIR}/imgui_draw.cpp
  ${imgui_SOURCE_DIR}/imgui_tables.cpp
  ${imgui_SOURCE_DIR}/imgui_widgets.cpp
  ${imgui_SOURCE_DIR}/imgui_demo.cpp
  ${imgui_SOURCE_DIR}/backends/imgui_impl_glfw.cpp
  ${imgui_SOURCE_DIR}/backends/imgui_impl_opengl3.cpp
  ${implot_SOURCE_DIR}/implot.cpp
  ${implot_SOURCE_DIR}/implot_items.cpp
  ${implot_SOURCE_DIR}/implot_demo.cpp)
target_include_directories(md_imgui SYSTEM PUBLIC ${imgui_SOURCE_DIR} ${imgui_SOURCE_DIR}/backends ${implot_SOURCE_DIR})
target_link_libraries(md_imgui PUBLIC glfw OpenGL::GL)
target_compile_features(md_imgui PUBLIC cxx_std_20)

set(CMAKE_FOLDER apps)
add_executable(muffledduck-desktop
  main.cpp
  DesktopApp.cpp
  DesktopApp.hpp
  PitchHistory.hpp)
target_link_libraries(muffledduck-desktop PRIVATE
  md_imgui
  muffledduck::engine
  muffledduck::audio_wav
  muffledduck::audio_miniaudio)
md_set_warnings(muffledduck-desktop)
if(WIN32)
  # A window app: no console window behind it (main() is still the entry point).
  set_target_properties(muffledduck-desktop PROPERTIES WIN32_EXECUTABLE TRUE)
  if(MSVC)
    target_link_options(muffledduck-desktop PRIVATE /ENTRY:mainCRTStartup)
  endif()
endif()
set_target_properties(muffledduck-desktop PROPERTIES
  VS_DEBUGGER_WORKING_DIRECTORY "${CMAKE_BINARY_DIR}")
