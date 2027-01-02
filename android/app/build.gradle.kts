import java.util.Properties

plugins { id("com.android.application"); kotlin("android"); id("org.jetbrains.kotlin.plugin.compose") }
android {
    namespace = "org.aionlink.open"; compileSdk = 35
    defaultConfig {
        // Optional isolated lab package lets encoder tests run without replacing the owner's installed app.
        applicationId = if (project.hasProperty("aionlinkLab")) "org.aionlink.open.lab" else "org.aionlink.open"
        manifestPlaceholders["applicationLabel"] = if (project.hasProperty("aionlinkLab")) "AionLink Open X" else "AionLink Open"
        minSdk = 29; targetSdk = 35
        // Build tracking: bump both on every delivered build. versionName is 0.42.0.<code>-research
        // so the home screen (which shows up to the first "-") and the diagnostics export both
        // carry the build number; the workflow names the APK file from this versionName.
        versionCode = 247; versionName = "0.42.0.247-research"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    // Optional fixed signing key (android/keystore.properties, never committed) so every PC produces APKs that update
    // the same installed app. Without it Gradle uses this PC's debug key, which cannot update an app signed elsewhere.
    val keystoreProperties = rootProject.file("keystore.properties")
    if (keystoreProperties.exists()) {
        val properties = Properties()
        keystoreProperties.inputStream().use { stream -> properties.load(stream) }
        signingConfigs {
            create("shared") {
                storeFile = rootProject.file(properties.getProperty("storeFile"))
                storePassword = properties.getProperty("storePassword")
                keyAlias = properties.getProperty("keyAlias")
                keyPassword = properties.getProperty("keyPassword")
            }
        }
        buildTypes { getByName("debug") { signingConfig = signingConfigs.getByName("shared") } }
    }
    buildFeatures { compose = true; aidl = true }
    // Build 212: native shell starter (daemonize before JVM). AGP 8.9
    // auto-downloads the pinned NDK/CMake in CI after licenses are
    // accepted by the workflow; no workflow change needed for that.
    ndkVersion = "27.0.12077973"
    externalNativeBuild { cmake { path = file("src/main/cpp/CMakeLists.txt"); version = "3.22.1" } }
    defaultConfig { externalNativeBuild { cmake { abiFilters("arm64-v8a", "armeabi-v7a", "x86_64") } } }
    // Starter must be extracted to nativeLibraryDir to be exec'd via
    // adbd; compressed-in-APK libs (default) cannot be executed.
    packaging { jniLibs { useLegacyPackaging = true } }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21; targetCompatibility = JavaVersion.VERSION_21
        // NewPipeExtractor needs java.nio APIs below API 33: core library desugaring.
        isCoreLibraryDesugaringEnabled = true
    }
    // ProGuard rules for NewPipeExtractor (only matter if a build type ever minifies).
    buildTypes { getByName("debug") { proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro") } }
}
kotlin { jvmToolchain(21) }
dependencies {
    implementation(project(":core")); implementation(project(":protocol-api")); implementation(project(":protocol-iccoa"))
    implementation(project(":transport-bluetooth")); implementation(project(":vehicle-profiles"))
    implementation(project(":transport-usb"))
    implementation(project(":transport-wifi"))
    implementation(project(":projection"))
    implementation(platform("androidx.compose:compose-bom:2025.04.01"))
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.1")
    // Native YouTube screen (branch feature/native-youtube): NewPipeExtractor is only a
    // data pipe — search results and stream URLs, no account, no Google API key. GPLv3,
    // same as this repo. Playback is ExoPlayer (Media3).
    implementation("com.github.TeamNewPipe:NewPipeExtractor:v0.27.1")
    // Build 74: the WEB player fallback (YouTubeExtractor) imports nanojson
    // directly. The extractor only brings it in as a runtime transitive dep,
    // so it is invisible on :app:'s compile classpath without this line.
    // Pinned to the exact commit the extractor v0.27.1 pom declares.
    implementation("com.github.TeamNewPipe:nanojson:e9d656ddb49a412a5a0a5d5ef20ca7ef09549996")
    implementation("androidx.media3:media3-exoplayer:1.7.1")
    implementation("androidx.media3:media3-exoplayer-dash:1.7.1")
    implementation("androidx.media3:media3-ui:1.7.1")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    // Build 80: optional Shizuku sound route (no share-screen ask; all
    // sound or chosen apps rerouted to the car). The app works without
    // Shizuku installed — the toggle stays off with a hint.
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")
    // Embedded-shell spike (branch embedded-shell): pair/connect to own adbd.
    implementation("com.github.MuntashirAkon:libadb-android:3.1.1")
    implementation("com.github.MuntashirAkon:sun-security-android:1.1")
    implementation("org.conscrypt:conscrypt-android:2.5.3")
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs_nio:2.1.5")
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation(platform("androidx.compose:compose-bom:2025.04.01"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.7.0")
    androidTestImplementation("androidx.test.uiautomator:uiautomator:2.3.0")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
