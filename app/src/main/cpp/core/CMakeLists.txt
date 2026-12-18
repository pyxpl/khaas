# libkhaas_core.so = the Rust core (rust/khaas-core, built with cargo) + a small JNI layer.
# Used two ways: add_subdirectory() from the app's CMakeLists.txt, and on its own for the host-side tests
#   cmake -S app/src/main/cpp/core -B build/core && cmake --build build/core
cmake_minimum_required(VERSION 3.22.1)
if (CMAKE_SOURCE_DIR STREQUAL CMAKE_CURRENT_SOURCE_DIR)
    project(khaas_core LANGUAGES C)
endif()

get_filename_component(KHAAS_RUST_DIR "${CMAKE_CURRENT_LIST_DIR}/../../../../../rust/khaas-core" ABSOLUTE)

find_program(KHAAS_CARGO cargo
    HINTS "$ENV{CARGO_HOME}/bin" "$ENV{HOME}/.cargo/bin" "$ENV{USERPROFILE}/.cargo/bin")
if (NOT KHAAS_CARGO)
    message(FATAL_ERROR "cargo was not found. Install Rust from https://rustup.rs (the pinned version in rust/khaas-core/rust-toolchain.toml is fetched automatically).")
endif()

set(KHAAS_CARGO_TARGET_DIR "${CMAKE_CURRENT_BINARY_DIR}/cargo")
set(KHAAS_CARGO_ARGS build --release --locked)
if (ANDROID)
    if (NOT CMAKE_ANDROID_ARCH_ABI STREQUAL "arm64-v8a")
        message(FATAL_ERROR "Khaas is built for arm64-v8a only (got ${CMAKE_ANDROID_ARCH_ABI}).")
    endif()
    set(KHAAS_RUST_TRIPLE aarch64-linux-android)
    list(APPEND KHAAS_CARGO_ARGS --target ${KHAAS_RUST_TRIPLE})
    set(KHAAS_RUST_LIB "${KHAAS_CARGO_TARGET_DIR}/${KHAAS_RUST_TRIPLE}/release/libkhaas_core.a")
else()
    set(KHAAS_RUST_LIB "${KHAAS_CARGO_TARGET_DIR}/release/libkhaas_core.a")
endif()

file(GLOB KHAAS_RUST_SOURCES CONFIGURE_DEPENDS "${KHAAS_RUST_DIR}/src/*.rs")
add_custom_command(
    OUTPUT "${KHAAS_RUST_LIB}"
    COMMAND ${CMAKE_COMMAND} -E env "CARGO_TARGET_DIR=${KHAAS_CARGO_TARGET_DIR}" "${KHAAS_CARGO}" ${KHAAS_CARGO_ARGS}
    WORKING_DIRECTORY "${KHAAS_RUST_DIR}"      # so rust-toolchain.toml (the pinned compiler) is used
    DEPENDS ${KHAAS_RUST_SOURCES} "${KHAAS_RUST_DIR}/Cargo.toml" "${KHAAS_RUST_DIR}/Cargo.lock"
    COMMENT "cargo build khaas-core"
    VERBATIM)
add_custom_target(khaas_rust DEPENDS "${KHAAS_RUST_LIB}")
add_library(khaas_rust_static STATIC IMPORTED GLOBAL)
set_target_properties(khaas_rust_static PROPERTIES IMPORTED_LOCATION "${KHAAS_RUST_LIB}")
add_dependencies(khaas_rust_static khaas_rust)

add_library(khaas_core SHARED khaas_core_jni.c)
if (NOT ANDROID)
    # JDK headers for the computer-side tests (set JAVA_HOME to a JDK)
    if (NOT DEFINED ENV{JAVA_HOME})
        message(FATAL_ERROR "Set JAVA_HOME to a JDK to build the host test library.")
    endif()
    set(KHAAS_JNI_PLATFORM "")
    foreach (d linux darwin win32)
        if (IS_DIRECTORY "$ENV{JAVA_HOME}/include/${d}")
            list(APPEND KHAAS_JNI_PLATFORM "$ENV{JAVA_HOME}/include/${d}")
        endif()
    endforeach()
    target_include_directories(khaas_core PRIVATE "$ENV{JAVA_HOME}/include" ${KHAAS_JNI_PLATFORM})
endif()
target_link_libraries(khaas_core PRIVATE khaas_rust_static)
if (ANDROID)
    target_link_libraries(khaas_core PRIVATE dl log unwind c m)
    target_compile_options(khaas_core PRIVATE -O2 -fvisibility=hidden)
    # 16 KB memory pages, and hide the Rust symbols so only the JNI entry points are exported
    target_link_options(khaas_core PRIVATE -Wl,-z,max-page-size=16384 -Wl,--gc-sections -Wl,--exclude-libs,ALL)
else()
    target_link_libraries(khaas_core PRIVATE pthread dl m)
    target_link_options(khaas_core PRIVATE -Wl,--gc-sections -Wl,--exclude-libs,ALL)
endif()
