# Benchmarks (not yet compiled or run)

    gradle -Pkhaas.benchmark :macrobenchmark:connectedBenchmarkAndroidTest

Use a real phone (first: Realme 8 5G), unplugged, screen on, same library each time. Record a baseline with the
original code before comparing. The Player screen and a playing reel need hand-driven measurement: record them with
Perfetto (System Tracing on the phone) while you use them. JankStats is not wired into the app.
