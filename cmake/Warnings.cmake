# md_set_warnings(<target>): strict, portable warning set for our own code.
function(md_set_warnings target)
  if(MSVC)
    # C4324 "structure was padded due to alignment specifier": the padding is the point
    # (alignas(64) keeps the ring buffer's producer and consumer indices on separate cache lines).
    target_compile_options(${target} PRIVATE /W4 /permissive- /wd4324)
    if(MD_WARNINGS_AS_ERRORS)
      target_compile_options(${target} PRIVATE /WX)
    endif()
  else()
    target_compile_options(${target} PRIVATE
      -Wall -Wextra -Wpedantic -Wshadow -Wconversion -Wsign-conversion
      -Wnon-virtual-dtor -Wold-style-cast -Woverloaded-virtual)
    if(MD_WARNINGS_AS_ERRORS)
      target_compile_options(${target} PRIVATE -Werror)
    endif()
  endif()
endfunction()
