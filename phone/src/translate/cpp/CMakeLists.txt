# The offline translator: slimt (GPL-2.0-or-later) runs Mozilla's Firefox Translations models.
cmake_minimum_required(VERSION 3.22.1)
project(simbridge_translate CXX C)
set(CMAKE_CXX_STANDARD 20)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)
# ruy and sentencepiece still ask for CMake versions that new CMake no longer accepts.
set(CMAKE_POLICY_VERSION_MINIMUM 3.5)

set(SLIMT ${CMAKE_CURRENT_SOURCE_DIR}/../../../third_party/slimt)
foreach(o WITH_TESTS BUILD_SHARED BUILD_PYTHON BUILD_JNI SPM_ENABLE_SHARED SPM_ENABLE_TCMALLOC)
  set(${o} OFF CACHE BOOL "" FORCE)
endforeach()
foreach(o BUILD_STATIC USE_BUILTIN_SENTENCEPIECE)
  set(${o} ON CACHE BOOL "" FORCE)
endforeach()
if(ANDROID_ABI STREQUAL "arm64-v8a")
  set(USE_NEON ON CACHE BOOL "" FORCE)
endif()

# No fused multiply-add: over a long sentence its different rounding can flip a word (see slimt-sys).
# The path maps keep the library the same whatever folder it is built in (docs/verify.md).
get_filename_component(PHONE_DIR ${CMAKE_CURRENT_SOURCE_DIR}/../../.. ABSOLUTE)
set(F "-ffp-contract=off -ffunction-sections -fdata-sections -fvisibility=hidden -fstack-protector-strong -D_FORTIFY_SOURCE=2 -ffile-prefix-map=${PHONE_DIR}=. -ffile-prefix-map=${CMAKE_BINARY_DIR}=b -Wno-builtin-macro-redefined")
set(CMAKE_C_FLAGS "${CMAKE_C_FLAGS} ${F}")
set(CMAKE_CXX_FLAGS "${CMAKE_CXX_FLAGS} ${F} -fvisibility-inlines-hidden")
# Always optimised, in debug apps too: without it a sentence takes seconds.
foreach(l C CXX)
  foreach(t DEBUG RELEASE RELWITHDEBINFO MINSIZEREL)
    set(CMAKE_${l}_FLAGS_${t} "-O3 -g0 -DNDEBUG")
  endforeach()
endforeach()

include_directories(${SLIMT} ${CMAKE_BINARY_DIR}/slimt)
add_subdirectory(${SLIMT} slimt EXCLUDE_FROM_ALL)

add_library(simbridge_translate SHARED translate_jni.cpp)
target_link_libraries(simbridge_translate PRIVATE slimt-static)
target_link_options(simbridge_translate PRIVATE -Wl,--gc-sections -Wl,--strip-all -Wl,--exclude-libs,ALL -Wl,-z,max-page-size=16384 -Wl,--build-id=none)

# The compiler writes its version there, and that differs between the Windows and the Linux NDK.
add_custom_command(TARGET simbridge_translate POST_BUILD
  COMMAND ${CMAKE_OBJCOPY} --remove-section=.comment $<TARGET_FILE:simbridge_translate>)

# For trying a model from the shell: translate_cli <model> <lex> <src vocab> <trg vocab> [the same four for the second step]
if(TRANSLATE_CLI)
  add_executable(translate_cli translate_cli.cpp)
  target_link_libraries(translate_cli PRIVATE slimt-static)
endif()