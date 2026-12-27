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
# IRODORI_ARM_ARCH comes from the Gradle flavor (standard: unset -> baseline,
# performance: armv9-a+dotprod+i8mm+sve2). Applied to all three native engines.
if (NOT DEFINED IRODORI_ARM_ARCH OR IRODORI_ARM_ARCH STREQUAL "")
    set(IRODORI_ARM_ARCH "armv8-a")
endif()
# Per-engine override (CrispASR only): on-device measurements showed CrispASR's
# ggml fork runs slower RTF under the performance arch flags than under the
# baseline, so the performance flavor pins ZONOS to armv8-a while speech.cpp
# and llama.cpp keep IRODORI_ARM_ARCH. Defaults to the shared arch otherwise.
if (NOT DEFINED IRODORI_ZONOS_ARM_ARCH OR IRODORI_ZONOS_ARM_ARCH STREQUAL "")
    set(IRODORI_ZONOS_ARM_ARCH "${IRODORI_ARM_ARCH}")
endif()
if (ANDROID_ABI STREQUAL "arm64-v8a")
    set(GGML_CPU_ARM_ARCH "${IRODORI_ARM_ARCH}" CACHE STRING "" FORCE)
endif()

# speech.cpp is pinned as a submodule (including its ggml submodule).
# Local patches under patches/, applied at configure time with git apply:
#   speech-cpp-timing.patch      - expose internal Stats via speech_result_timing()
#   speech-cpp-experiments.patch - env-gated experiments (default OFF):
#                                  IRODORI_MF_SCHEDULE=frontloaded, IRODORI_CODEC_CEILING=<int>
#   ggml-profile.patch           - opt-in per-op CPU profiling counters in ggml-cpu
# Application is idempotent (reverse--check), hash-pinned, and submodule-SHA-pinned:
# a mismatch is a hard configure error. Bump patch+hash+pins together on upgrade.
# Deleting the patches and this block fully reverts to upstream behavior.
find_program(IRODORI_GIT_EXECUTABLE NAMES git)
if (NOT IRODORI_GIT_EXECUTABLE)
    message(FATAL_ERROR "git is required to apply the local patches in patches/ to the pinned submodules; install git or remove the patches deliberately")
endif()

# iroodori_apply_patch(<patch-file> <expected-sha256> <target-dir> <expected-head-or-"">)
function(iroodori_apply_patch patch_name patch_sha256 target_dir expected_head)
    set(patch_file ${CMAKE_CURRENT_SOURCE_DIR}/patches/${patch_name})
    file(SHA256 ${patch_file} patch_actual)
    if (NOT patch_actual STREQUAL patch_sha256)
        message(FATAL_ERROR "${patch_name} hash mismatch: expected ${patch_sha256}, got ${patch_actual}; regenerate the patch and update the pin deliberately")
    endif()
    if (NOT expected_head STREQUAL "")
        execute_process(
            COMMAND ${IRODORI_GIT_EXECUTABLE} -C ${target_dir} rev-parse HEAD
            RESULT_VARIABLE head_rc
            OUTPUT_VARIABLE head_sha
            OUTPUT_STRIP_TRAILING_WHITESPACE
            ERROR_QUIET)
        if (NOT head_rc EQUAL 0)
            message(FATAL_ERROR "cannot read HEAD of ${target_dir} (git rev-parse failed, rc=${head_rc}); the submodule checkout is broken or not a git tree")
        endif()
        if (NOT head_sha STREQUAL expected_head)
            message(FATAL_ERROR "${target_dir} is at ${head_sha}, expected ${expected_head} for ${patch_name}; update the patch and pins together")
        endif()
    endif()
    execute_process(
        COMMAND ${IRODORI_GIT_EXECUTABLE} -C ${target_dir} apply --reverse --check ${patch_file}
        RESULT_VARIABLE rev_check
        OUTPUT_QUIET ERROR_QUIET)
    if (rev_check EQUAL 0)
        return()
    endif()
    # Serialize the actual apply across concurrent configures (parallel flavor
    # builds share this source tree) when flock is available; the reverse-check
    # retry below covers environments without it.
    find_program(IRODORI_FLOCK_EXECUTABLE NAMES flock)
    if (IRODORI_FLOCK_EXECUTABLE)
        set(apply_cmd ${IRODORI_FLOCK_EXECUTABLE} ${CMAKE_CURRENT_SOURCE_DIR}/patches/.apply-${patch_name}.lock
            ${IRODORI_GIT_EXECUTABLE} -C ${target_dir} apply ${patch_file})
    else()
        set(apply_cmd ${IRODORI_GIT_EXECUTABLE} -C ${target_dir} apply ${patch_file})
    endif()
    execute_process(
        COMMAND ${apply_cmd}
        RESULT_VARIABLE apply_rc
        OUTPUT_VARIABLE apply_log
        ERROR_VARIABLE apply_log)
    if (NOT apply_rc EQUAL 0)
        # A concurrent configure (parallel flavor builds) may have applied it
        # first: re-check before declaring failure.
        execute_process(
            COMMAND ${IRODORI_GIT_EXECUTABLE} -C ${target_dir} apply --reverse --check ${patch_file}
            RESULT_VARIABLE rev_check2
            OUTPUT_QUIET ERROR_QUIET)
        if (NOT rev_check2 EQUAL 0)
            message(FATAL_ERROR "failed to apply ${patch_file}: ${apply_log}")
        endif()
        message(STATUS "${patch_name} was applied by a concurrent configure")
    else()
        message(STATUS "applied local patch ${patch_name}")
    endif()
endfunction()

iroodori_apply_patch(speech-cpp-timing.patch
    "424e1060306f1e2519821b957ce5026f540a7df113c9400ecd938f66f54de344"
    ${CMAKE_CURRENT_SOURCE_DIR}/speech.cpp
    "2ed21e9e53bf9fe734aecc1266b137e68783e7e4")
iroodori_apply_patch(speech-cpp-experiments.patch
    "c2ba3d356fd68ba8ba2a8c69241a0af604c2bc3baf4573ebd0dd50e35d41418f"
    ${CMAKE_CURRENT_SOURCE_DIR}/speech.cpp
    "2ed21e9e53bf9fe734aecc1266b137e68783e7e4")
iroodori_apply_patch(ggml-profile.patch
    "b4c389488cf53c090e44e858cbdc2922ddecb96d7b6129a7c9593743d17ab302"
    ${CMAKE_CURRENT_SOURCE_DIR}/speech.cpp/ggml
    "2e0321200c448d94b3528ff69e432125967a8430")
if(IRODORI_SUPER)
    # Keep the layout-6 backport isolated from other variants and their ABI builds.
    set(sp_root ${CMAKE_CURRENT_BINARY_DIR}/super-source)
    set(sp_patch ${CMAKE_CURRENT_SOURCE_DIR}/patches/super.patch)
    set_property(DIRECTORY APPEND PROPERTY CMAKE_CONFIGURE_DEPENDS ${sp_patch})
    file(SHA256 ${sp_patch} sp_hash)
    if(NOT sp_hash STREQUAL "d2772049232f0d719604b9120dadb621d3d870337f50b86c9853d17f300008a3")
        message(FATAL_ERROR "Unexpected Super patch hash")
    endif()
    file(REMOVE_RECURSE ${sp_root}/src)
    file(COPY speech.cpp/src speech.cpp/CMakeLists.txt speech.cpp/VERSION DESTINATION ${sp_root})
    foreach(dir IN ITEMS ggml include tools checks measure vendor wasm)
        file(CREATE_LINK ${CMAKE_CURRENT_SOURCE_DIR}/speech.cpp/${dir} ${sp_root}/${dir} SYMBOLIC)
    endforeach()
    find_program(SP_PATCH_TOOL patch REQUIRED)
    execute_process(COMMAND ${SP_PATCH_TOOL} -p1 --batch --fuzz=0 -i ${sp_patch}
        WORKING_DIRECTORY ${sp_root} COMMAND_ERROR_IS_FATAL ANY)
    add_subdirectory(${sp_root} speech.cpp EXCLUDE_FROM_ALL)
    add_compile_definitions(IRODORI_SUPER=1)
else()
    add_subdirectory(speech.cpp EXCLUDE_FROM_ALL)
endif()

add_library(irodori_speech SHARED
    jni/speech_jni.cpp
)

target_include_directories(irodori_speech PRIVATE
    ${CMAKE_CURRENT_SOURCE_DIR}/speech.cpp/include
    ${CMAKE_CURRENT_SOURCE_DIR}/speech.cpp/ggml/include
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

# --- ZONOS3-Mini via CrispASR's zonos3 backend -----------------------------------
# CrispASR vendors its own ggml fork, whose targets (ggml, ggml-cpu, ...) would
# collide with speech.cpp's ggml in a single CMake project, so it builds as an
# ExternalProject sub-build; only the zonos3_tts backend is compiled and linked.
include(ExternalProject)

set(CRISPASR_ZONOS_ARGS
    -DCMAKE_TOOLCHAIN_FILE=${CMAKE_TOOLCHAIN_FILE}
    -DANDROID_ABI=${ANDROID_ABI}
    -DANDROID_PLATFORM=${ANDROID_PLATFORM}
    -DANDROID_STL=c++_static
    -DCMAKE_BUILD_TYPE=Release
    -DCRISPASR_BUILD_TESTS=OFF
    -DCRISPASR_BUILD_EXAMPLES=OFF
    -DCRISPASR_BUILD_SERVER=OFF
    -DCRISPASR_NO_C2PA_NATIVE=ON
    -DCRISPASR_OPUS=OFF
    -DCRISPASR_AMR=OFF
    -DCRISPASR_CURL=OFF
    -DCRISPASR_SDL2=OFF
    -DBUILD_SHARED_LIBS=OFF
    -DGGML_NATIVE=OFF
    -DGGML_OPENMP=OFF
    -DGGML_VULKAN=OFF
    -DGGML_CUDA=OFF
    -DGGML_METAL=OFF
    -DGGML_RPC=OFF
    -DGGML_BLAS=OFF
)
if (ANDROID_ABI STREQUAL "arm64-v8a")
    list(APPEND CRISPASR_ZONOS_ARGS -DGGML_CPU_ARM_ARCH=${IRODORI_ZONOS_ARM_ARCH})
endif()

set(CRISPASR_ZONOS_BIN
    ${CMAKE_CURRENT_BINARY_DIR}/crispasr-zonos3-prefix/src/crispasr-zonos3-build)

ExternalProject_Add(crispasr-zonos3
    SOURCE_DIR ${CMAKE_CURRENT_SOURCE_DIR}/CrispASR
    CMAKE_GENERATOR Ninja
    CMAKE_ARGS ${CRISPASR_ZONOS_ARGS}
    BUILD_COMMAND ${CMAKE_COMMAND} --build <BINARY_DIR> --target zonos3_tts
    INSTALL_COMMAND ""
    BUILD_BYPRODUCTS
        <BINARY_DIR>/src/libzonos3_tts.a
        <BINARY_DIR>/ggml/src/libggml.a
        <BINARY_DIR>/ggml/src/libggml-cpu.a
        <BINARY_DIR>/ggml/src/libggml-base.a
)

add_library(irodori_zonos SHARED
    jni/zonos_jni.cpp
)

add_dependencies(irodori_zonos crispasr-zonos3)

target_include_directories(irodori_zonos PRIVATE
    ${CMAKE_CURRENT_SOURCE_DIR}/CrispASR/src
)

target_link_libraries(irodori_zonos PRIVATE
    ${CRISPASR_ZONOS_BIN}/src/libzonos3_tts.a
    ${CRISPASR_ZONOS_BIN}/ggml/src/libggml.a
    ${CRISPASR_ZONOS_BIN}/ggml/src/libggml-cpu.a
    ${CRISPASR_ZONOS_BIN}/ggml/src/libggml-base.a
    log
)

target_compile_features(irodori_zonos PRIVATE cxx_std_17)
target_compile_options(irodori_zonos PRIVATE
    -fvisibility=hidden
)

if (ANDROID)
    target_link_options(irodori_zonos PRIVATE
        "-Wl,-z,max-page-size=16384"
        "-Wl,--exclude-libs,ALL"
    )
endif()

# --- Theme-to-draft LLM via llama.cpp -----------------------------------------
# Same isolation strategy as CrispASR: llama.cpp vendors ggml, so it builds as an
# ExternalProject sub-build. Only the llama + llama-common libraries are compiled
# (CPU-only, ARMv8-A baseline) and linked into libirodori_llm.so.
set(LLAMA_CPP_ARGS
    -DCMAKE_TOOLCHAIN_FILE=${CMAKE_TOOLCHAIN_FILE}
    -DANDROID_ABI=${ANDROID_ABI}
    -DANDROID_PLATFORM=${ANDROID_PLATFORM}
    -DANDROID_STL=c++_static
    -DCMAKE_BUILD_TYPE=Release
    -DLLAMA_BUILD_TESTS=OFF
    -DLLAMA_BUILD_EXAMPLES=OFF
    -DLLAMA_BUILD_SERVER=OFF
    -DLLAMA_BUILD_TOOLS=OFF
    -DLLAMA_BUILD_APP=OFF
    -DLLAMA_BUILD_COMMON=ON
    -DLLAMA_BUILD_MTMD=OFF
    -DBUILD_SHARED_LIBS=OFF
    -DCMAKE_POSITION_INDEPENDENT_CODE=ON
    -DGGML_NATIVE=OFF
    -DGGML_OPENMP=OFF
    -DGGML_VULKAN=OFF
    -DGGML_CUDA=OFF
    -DGGML_METAL=OFF
    -DGGML_RPC=OFF
    -DGGML_BLAS=OFF
)
if (ANDROID_ABI STREQUAL "arm64-v8a")
    list(APPEND LLAMA_CPP_ARGS -DGGML_CPU_ARM_ARCH=${IRODORI_ARM_ARCH})
endif()

set(LLAMA_CPP_BIN
    ${CMAKE_CURRENT_BINARY_DIR}/llama-cpp-prefix/src/llama-cpp-build)

ExternalProject_Add(llama-cpp
    SOURCE_DIR ${CMAKE_CURRENT_SOURCE_DIR}/llama.cpp
    CMAKE_GENERATOR Ninja
    CMAKE_ARGS ${LLAMA_CPP_ARGS}
    BUILD_COMMAND ${CMAKE_COMMAND} --build <BINARY_DIR> --target llama-common
    INSTALL_COMMAND ""
    BUILD_BYPRODUCTS
        <BINARY_DIR>/common/libllama-common.a
        <BINARY_DIR>/common/libllama-common-base.a
        <BINARY_DIR>/src/libllama.a
        <BINARY_DIR>/ggml/src/libggml.a
        <BINARY_DIR>/ggml/src/libggml-cpu.a
        <BINARY_DIR>/ggml/src/libggml-base.a
        <BINARY_DIR>/vendor/cpp-httplib/libcpp-httplib.a
)

add_library(irodori_llm SHARED
    jni/llm_jni.cpp
)

add_dependencies(irodori_llm llama-cpp)

target_include_directories(irodori_llm PRIVATE
    ${CMAKE_CURRENT_SOURCE_DIR}/llama.cpp/include
    ${CMAKE_CURRENT_SOURCE_DIR}/llama.cpp/common
    ${CMAKE_CURRENT_SOURCE_DIR}/llama.cpp/ggml/include
)

target_link_libraries(irodori_llm PRIVATE
    ${LLAMA_CPP_BIN}/common/libllama-common.a
    ${LLAMA_CPP_BIN}/common/libllama-common-base.a
    ${LLAMA_CPP_BIN}/src/libllama.a
    ${LLAMA_CPP_BIN}/ggml/src/libggml.a
    ${LLAMA_CPP_BIN}/ggml/src/libggml-cpu.a
    ${LLAMA_CPP_BIN}/ggml/src/libggml-base.a
    ${LLAMA_CPP_BIN}/vendor/cpp-httplib/libcpp-httplib.a
    log
)

target_compile_features(irodori_llm PRIVATE cxx_std_17)
target_compile_options(irodori_llm PRIVATE
    -fvisibility=hidden
)

if (ANDROID)
    target_link_options(irodori_llm PRIVATE
        "-Wl,-z,max-page-size=16384"
        "-Wl,--exclude-libs,ALL"
    )
endif()
