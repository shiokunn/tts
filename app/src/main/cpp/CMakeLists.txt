cmake_minimum_required(VERSION 3.22)

project(irodori_speech_jni LANGUAGES C CXX)

# speech.cpp vendors its ggml fork as a submodule. This build deliberately selects the
# CPU backend only; Vulkan, CUDA and Metal stay off so the APK has one predictable path.
set(GGML_NATIVE OFF CACHE BOOL "" FORCE)
set(GGML_OPENMP OFF CACHE BOOL "" FORCE)
set(GGML_VULKAN OFF CACHE BOOL "" FORCE)
set(GGML_CUDA OFF CACHE BOOL "" FORCE)
set(GGML_METAL OFF CACHE BOOL "" FORCE)
set(GGML_SYCL OFF CACHE BOOL "" FORCE)
set(GGML_OPENCL OFF CACHE BOOL "" FORCE)
set(GGML_RPC OFF CACHE BOOL "" FORCE)
set(GGML_BLAS OFF CACHE BOOL "" FORCE)
set(GGML_LLAMAFILE OFF CACHE BOOL "" FORCE)
set(GGML_CPU_ALL_VARIANTS OFF CACHE BOOL "" FORCE)
set(GGML_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(GGML_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(GGML_CCACHE OFF CACHE BOOL "" FORCE)
set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
set(SPEECH_INSTALLED_GGML OFF CACHE BOOL "" FORCE)

# A single ARMv8-A binary keeps the APK installable on every 64-bit Android CPU.
# Keep this baseline: compiling dotprod/i8mm kernels unconditionally would SIGILL on
# older ARM64 devices. Runtime feature dispatch is a later optimization.
if (ANDROID_ABI STREQUAL "arm64-v8a")
    set(GGML_CPU_ARM_ARCH "armv8-a" CACHE STRING "" FORCE)
endif()

# speech.cpp is pinned as a submodule (including its ggml submodule).
add_subdirectory(speech.cpp EXCLUDE_FROM_ALL)

add_library(irodori_speech SHARED
    jni/speech_jni.cpp
)

target_include_directories(irodori_speech PRIVATE
    ${CMAKE_CURRENT_SOURCE_DIR}/speech.cpp/include
)

target_link_libraries(irodori_speech PRIVATE
    speech-static
    log
)

target_compile_features(irodori_speech PRIVATE cxx_std_17)
target_compile_options(irodori_speech PRIVATE
    -fvisibility=hidden
)

# Android 15/16 devices can use 16 KB pages. Linking with a 16 KB maximum page size
# keeps this library loadable there while remaining compatible with 4 KB devices.
if (ANDROID)
    target_link_options(irodori_speech PRIVATE
        "-Wl,-z,max-page-size=16384"
    )
endif()
