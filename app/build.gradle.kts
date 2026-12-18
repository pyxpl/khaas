
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("com.google.devtools.ksp")
}
android {
    namespace = "com.khaas.player"
    compileSdk = 34
    defaultConfig {
        applicationId = "com.khaas.player"
        minSdk = 33
        targetSdk = 34
        versionCode = 10; versionName = "1.0.3"
        // Only the languages the app offers (locales_config.xml). Drops every other language's strings from AndroidX / Material libraries.
        // Phones are arm64. Dropping the 32-bit / x86 copies of the AI runtime makes the APK much smaller and install faster.
        ndk { abiFilters += "arm64-v8a" }
        externalNativeBuild {
            // 16 KB memory pages: the NDK r27 switch for flexible page sizes (the Khaas libraries also set the linker flag themselves).
            cmake { arguments += listOf("-DANDROID_STL=c++_shared", "-DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON") }
        }
        resourceConfigurations += listOf("en", "hi", "es", "ja", "ko", "ar", "zh", "fr", "de")
    }
    // Release signing comes from outside the repository: environment variables (CI) or Gradle properties
    // (for example ~/.gradle/gradle.properties). No keystore and no password is ever committed.
    fun secret(name: String): String? =
        (System.getenv(name) ?: providers.gradleProperty(name).orNull)?.takeIf { it.isNotBlank() }
    val signingNames = listOf("KHAAS_KEYSTORE_PATH", "KHAAS_KEYSTORE_PASSWORD", "KHAAS_KEY_ALIAS", "KHAAS_KEY_PASSWORD")
    val signingMissing = signingNames.filter { secret(it) == null }
    signingConfigs {
        create("khaas") {
            if (signingMissing.isEmpty()) {
                storeFile = file(secret("KHAAS_KEYSTORE_PATH")!!)
                storePassword = secret("KHAAS_KEYSTORE_PASSWORD")
                keyAlias = secret("KHAAS_KEY_ALIAS")
                keyPassword = secret("KHAAS_KEY_PASSWORD")
            }
        }
    }
    // Only a release build needs the key, so tests and debug builds keep working without it.
    gradle.taskGraph.whenReady {
        val releasing = allTasks.any { it.project == project && it.name in setOf("packageRelease", "packageReleaseBundle", "signReleaseBundle") }
        if (releasing && signingMissing.isNotEmpty())
            throw GradleException("Release signing is not set up. Missing: ${signingMissing.joinToString()}. See CHANGES.md, \"Manual steps\".")
        val store = secret("KHAAS_KEYSTORE_PATH")
        if (releasing && store != null && !file(store).isFile)
            throw GradleException("KHAAS_KEYSTORE_PATH does not point to a file: $store")
    }
    buildTypes {
        // Only with -Pkhaas.benchmark: a release-like, shell-profileable build signed with the local debug key.
        if (providers.gradleProperty("khaas.benchmark").isPresent) create("benchmark") {
            initWith(getByName("debug"))
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += "release"
        }
        // Debug uses Android's local debug key.
        // R8 (code shrinking + optimisation) and resource shrinking stay enabled for both build types.
        debug {
            isDebuggable = false; isMinifyEnabled = true; isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
        release {
            signingConfig = signingConfigs.getByName("khaas")
            isMinifyEnabled = true; isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    ndkVersion = "27.0.12077973"
    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions {
        jvmTarget = "17"
        // Compose "strong skipping": far fewer needless recompositions (smoother scrolling and animation).
        freeCompilerArgs += listOf("-P", "plugin:androidx.compose.compiler.plugins.kotlin:experimentalStrongSkipping=true")
    }
    // compose on; the generated BuildConfig / AIDL / RenderScript / shaders classes are not used
    buildFeatures { compose = true; buildConfig = false; aidl = false; renderScript = false; shaders = false }
    composeOptions { kotlinCompilerExtensionVersion = "1.5.14" }
    packaging {
        resources {
            excludes += listOf("/META-INF/{AL2.0,LGPL2.1}", "/META-INF/proguard/**", "/META-INF/versions/**",
                "/META-INF/LICENSE*", "/META-INF/NOTICE*", "/META-INF/DEPENDENCIES", "DebugProbesKt.bin", "kotlin-tooling-metadata.json")
        }
    }
}
// Name the failing test and show why in the build log.
tasks.withType<Test>().configureEach {
    // The computer-side tests load the Rust core built from app/src/main/cpp/core (see main.yml; optional locally).
    systemProperty("java.library.path", rootProject.layout.buildDirectory.dir("khaas-core-host").get().asFile.absolutePath)
    testLogging { events("failed"); exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
}
dependencies {
    val media3 = "1.3.1"
    implementation("androidx.media3:media3-exoplayer:$media3")
    implementation("androidx.media3:media3-session:$media3")
    implementation("androidx.activity:activity-compose:1.9.0")
    implementation(platform("androidx.compose:compose-bom:2024.09.00"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.2")
    implementation("androidx.lifecycle:lifecycle-runtime:2.8.2")
    implementation("androidx.lifecycle:lifecycle-viewmodel:2.8.2")
    implementation("androidx.savedstate:savedstate:1.2.1")
    implementation("androidx.datastore:datastore-preferences:1.1.1")
    implementation("androidx.room:room-runtime:2.6.1")
    implementation("androidx.room:room-ktx:2.6.1")
    implementation("androidx.room:room-paging:2.6.1")
    ksp("androidx.room:room-compiler:2.6.1")
    testImplementation("junit:junit:4.13.2")
    implementation("androidx.paging:paging-compose:3.3.0")
    implementation("androidx.profileinstaller:profileinstaller:1.3.1")
    implementation("androidx.documentfile:documentfile:1.0.1")
    implementation("androidx.work:work-runtime-ktx:2.9.0")
    // Retained for LyricsfileParser.kt in existing overlay checkouts.
    implementation("org.yaml:snakeyaml:2.2")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.20.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
}
