cmake_minimum_required(VERSION 3.22.1)
project(khaas_whisper LANGUAGES C CXX)

include(FetchContent)
set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)

# Build a small CPU-only arm64 runtime. Upstream is pinned to an exact commit (see KHAAS_WHISPER_COMMIT below); no floating branch or tag.
set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_SERVER OFF CACHE BOOL "" FORCE)
set(WHISPER_CURL OFF CACHE BOOL "" FORCE)
set(WHISPER_SDL2 OFF CACHE BOOL "" FORCE)
set(WHISPER_COREML OFF CACHE BOOL "" FORCE)
set(WHISPER_OPENVINO OFF CACHE BOOL "" FORCE)
set(GGML_NATIVE OFF CACHE BOOL "" FORCE)
set(GGML_OPENMP OFF CACHE BOOL "" FORCE)
set(GGML_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(GGML_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(GGML_CUDA OFF CACHE BOOL "" FORCE)
set(GGML_METAL OFF CACHE BOOL "" FORCE)
set(GGML_VULKAN OFF CACHE BOOL "" FORCE)
set(GGML_OPENCL OFF CACHE BOOL "" FORCE)
set(GGML_BLAS OFF CACHE BOOL "" FORCE)
set(GGML_RPC OFF CACHE BOOL "" FORCE)
set(GGML_KLEIDIAI OFF CACHE BOOL "" FORCE)
set(GGML_BACKEND_DL OFF CACHE BOOL "" FORCE)

# Pinned by COMMIT, not by tag: a tag can be moved or deleted upstream, a commit hash cannot. This is v1.7.6.
# (GIT_SHALLOW is off on purpose: CMake cannot shallow-fetch an arbitrary commit hash.)
set(KHAAS_WHISPER_COMMIT "a8d002cfd879315632a579e73f0148d06959de36")
FetchContent_Declare(
    whisper_cpp
    GIT_REPOSITORY https://github.com/ggml-org/whisper.cpp.git
    GIT_TAG ${KHAAS_WHISPER_COMMIT}
    GIT_SHALLOW FALSE
)
FetchContent_MakeAvailable(whisper_cpp)

add_library(khaas_whisper SHARED
    khaas_whisper_core.cpp
    khaas_whisper_jni.cpp
)
target_include_directories(khaas_whisper PRIVATE
    ${whisper_cpp_SOURCE_DIR}/include
    ${whisper_cpp_SOURCE_DIR}/ggml/include
)
target_link_libraries(khaas_whisper PRIVATE whisper)

if (ANDROID)
    target_link_libraries(khaas_whisper PRIVATE log)
    target_compile_options(khaas_whisper PRIVATE -O3 -fvisibility=hidden -ffunction-sections -fdata-sections)
    target_link_options(khaas_whisper PRIVATE -Wl,--gc-sections -Wl,-z,max-page-size=16384)
endif()

# Rust core (EQ and FLAC inner loops) and its JNI layer.
add_subdirectory(core)

# Desktop benchmark of the very same native core (not built for Android): cmake -S . -B build && cmake --build build --target khaas_host_bench
if (NOT ANDROID)
    add_executable(khaas_host_bench host/khaas_host_bench.cpp khaas_whisper_core.cpp)
    target_include_directories(khaas_host_bench PRIVATE ${whisper_cpp_SOURCE_DIR}/include ${whisper_cpp_SOURCE_DIR}/ggml/include)
    target_link_libraries(khaas_host_bench PRIVATE whisper)
endif()
