pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement { repositories { google(); mavenCentral() } }
rootProject.name = "Khaas"
include(":app")
// Benchmarks are opt-in so the normal build never depends on them: gradle -Pkhaas.benchmark ...
if (providers.gradleProperty("khaas.benchmark").isPresent) include(":macrobenchmark")
