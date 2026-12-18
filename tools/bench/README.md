# Kotlin versus Rust benchmarks (computer-side)

Throwaway programs used for the numbers in CHANGES.md. They are not part of the Gradle build.
They compile together with the app's pure-Kotlin sources (`NativeBench.kt` uses internal classes, so it must be
compiled in the same module) and need `libkhaas_core.so` from
`cmake -S app/src/main/cpp/core -B build/khaas-core-host -G Ninja -DCMAKE_BUILD_TYPE=Release && cmake --build build/khaas-core-host`,
run with `-Djava.library.path=build/khaas-core-host`.

These run on a JVM (HotSpot). They are **not** phone numbers. Run the same operations on the phone with Perfetto or Simpleperf.
