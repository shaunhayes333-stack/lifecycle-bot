plugins {
    id("com.google.protobuf") version "0.9.4"
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.serialization")
}

// V5.0 - Clean start with auto-incrementing version
// versionCode increments with each CI build for seamless updates
val baseVersionCode = 500
// Release verification and local builds must retain the same upgrade identity
// as the publishing workflow. Without -PbuildNumber the old default was 500,
// which Android refuses to install over an existing production build.
val checkedInBuildNumber = rootProject.file("AATE_VERSION").takeIf { it.exists() }
    ?.readText()?.trim()?.let { Regex("^5\\.0\\.(\\d+)$").matchEntire(it)?.groupValues?.get(1)?.toInt() }
val ciBuildNumber = (project.findProperty("buildNumber") as String?)?.toIntOrNull()
    ?: checkedInBuildNumber ?: 0
val finalVersionCode = baseVersionCode + ciBuildNumber

// V5.0.4025: explicit patch version authority. CI run numbers drifted from
// operator patch numbers, so APK artifacts/reports showed 5.0.4023 while the
// code was already 4024. Prefer -PaateVersionName, then checked-in AATE_VERSION,
// then timestamp fallback for ad-hoc local builds.
val explicitVersionName = (project.findProperty("aateVersionName") as String?)
    ?: rootProject.file("AATE_VERSION").takeIf { it.exists() }?.readText()?.trim()?.takeIf { it.isNotBlank() }
val timestampSuffix = if (ciBuildNumber == 0) {
    (System.currentTimeMillis() / 60000).toString().takeLast(6)
} else {
    ciBuildNumber.toString()
}
val finalVersionName = explicitVersionName ?: "5.0.$timestampSuffix"

// Debug: Print version info during build
println("========================================")
println("Building AATE v$finalVersionName")
println("versionCode = $finalVersionCode")
println("ciBuildNumber = $ciBuildNumber")
println("timestampSuffix = $timestampSuffix")
println("buildNumber property = ${project.findProperty("buildNumber")}")
println("========================================")

android {
    namespace = "com.lifecyclebot"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.lifecyclebot.aate"
        minSdk = 26
        targetSdk = 34
        versionCode = finalVersionCode
        versionName = finalVersionName
        
        // App name
        resValue("string", "app_name_override", "AATE")
        
        // API Keys - User must provide their own keys in app settings
        // DO NOT hardcode API keys here!
        buildConfigField("String", "JUPITER_API_KEY", "\"\"")
        buildConfigField("String", "TWELVE_DATA_API_KEY", "\"\"")
        buildConfigField("String", "GROQ_KEY_P1", "\"\"")
        buildConfigField("String", "GROQ_KEY_P2", "\"\"")
        // V5.0.8094 — the exact source commit this APK was built from (CI sets GITHUB_SHA), shown in every report so a
        // log can always be matched to its code: one version string covered many different 8094 builds.
        buildConfigField("String", "GIT_SHA", "\"${(System.getenv("GITHUB_SHA") ?: "local").take(9)}\"")
    }
    
    // CONSISTENT signing key - stored in repo for seamless updates
    signingConfigs {
        getByName("debug") {
            // Uses default debug keystore at ~/.android/debug.keystore
        }
        create("release") {
            // V5.0.8418 — GitHub secrets first: build.yml decodes RELEASE_KEYSTORE_B64 to RELEASE_KEYSTORE_FILE and
            // passes RELEASE_KEYSTORE_PASSWORD / RELEASE_KEY_ALIAS / RELEASE_KEY_PASSWORD. Without them the repo
            // keystore below is used exactly as before. Either way the release verifier pins the signer certificate,
            // so a secrets keystore holding a different key fails the build instead of breaking in-place upgrades.
            val secretStore8418 = System.getenv("RELEASE_KEYSTORE_FILE")?.takeIf { it.isNotBlank() }?.let { file(it) }?.takeIf { it.isFile }
            if (secretStore8418 != null) {
                storeFile = secretStore8418
                storePassword = System.getenv("RELEASE_KEYSTORE_PASSWORD")?.takeIf { it.isNotBlank() }
                    ?: throw GradleException("RELEASE_KEYSTORE_B64 is set but RELEASE_KEYSTORE_PASSWORD is empty")
                keyAlias = System.getenv("RELEASE_KEY_ALIAS")?.takeIf { it.isNotBlank() } ?: "aate_release"
                keyPassword = System.getenv("RELEASE_KEY_PASSWORD")?.takeIf { it.isNotBlank() }
                    ?: System.getenv("RELEASE_KEYSTORE_PASSWORD")!!
            } else {
                storeFile = file("../keystore/release.keystore")
                // takeIf(isNotBlank) is load-bearing, not defensive: build.yml maps
                // these to repository secrets, and GitHub Actions sets the env var to
                // an EMPTY STRING (not unset) when the secret does not exist. A plain
                // `?:` only fires on null, so an empty password reached AGP and failed
                // as BadPaddingException/UnrecoverableKeyException at packageRelease
                // rather than as a missing-credential error.
                storePassword = System.getenv("KEYSTORE_PASSWORD")?.takeIf { it.isNotBlank() } ?: "aate2024bot"
                keyAlias = "aate_release"
                keyPassword = System.getenv("KEY_PASSWORD")?.takeIf { it.isNotBlank() } ?: "aate2024bot"
            }
        }
    }

    buildTypes {
        release {
            isDebuggable = false  // IMPORTANT: Prevents Play Protect security warnings
            isMinifyEnabled = true
            isShrinkResources = true  // Remove unused resources
            // V5.0.9764 — phones are ARM; x86_64 stays for the release start-up test. 32-bit x86 was carried for nobody.
            ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64") }
            signingConfig = signingConfigs.getByName("release")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        debug {
            isDebuggable = true
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    
    // V5.7.8: Packaging options to handle native lib conflicts
    packaging {
        jniLibs {
            useLegacyPackaging = true  // Prevents IncrementalSplitterRunnable failures
        }
        resources {
            excludes += listOf(
                "META-INF/DEPENDENCIES",
                "META-INF/LICENSE",
                "META-INF/LICENSE.txt",
                "META-INF/license.txt",
                "META-INF/NOTICE",
                "META-INF/NOTICE.txt",
                "META-INF/DISCLAIMER"
            )
        }
    }
    
    // Custom APK naming: AATE_v5.0.XX.apk
    applicationVariants.all {
        val variant = this
        variant.outputs.all {
            val output = this as com.android.build.gradle.internal.api.BaseVariantOutputImpl
            output.outputFileName = "AATE_v${finalVersionName}.apk"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    testOptions {
        unitTests {
            isReturnDefaultValues = true
            all {
                // Local HTTP fixtures can resolve localhost. Provider names must never resolve in JVM tests.
                it.systemProperty("jdk.net.hosts.file", file("src/test/resources/offline-hosts").absolutePath)
                it.systemProperty("java.net.useSystemProxies", "false")
                // V5.0.8623 — the Cortex voter graph is retired on the device; its own unit tests keep exercising it (Cortex7885).
                it.systemProperty("aate.cortexVoterGraph8623", "on")
                if (project.hasProperty("laneProfile")) {
                    it.systemProperty("aate.laneProfile", "1")
                    it.jvmArgs("-XX:StartFlightRecording=filename=${rootProject.projectDir}/lane_profile.jfr,settings=profile,dumponexit=true")
                }
            }
        }
    }

    buildFeatures {
        // V5.6.7: Disabled viewBinding - layout has 237 IDs which exceeds
        // Java's method parameter limit (255) causing ActivityMainBinding
        // constructor to fail compilation. App uses findViewById() directly.
        viewBinding = false
        buildConfig = true
    }
}

protobuf {
    protoc { artifact = "com.google.protobuf:protoc:3.25.5" }
    generateProtoTasks { all().configureEach { builtins { maybeCreate("java") } } }
}

dependencies {
    implementation("io.grpc:grpc-okhttp:1.68.1")
    implementation("com.google.protobuf:protobuf-java:3.25.5")
    // UI
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.profileinstaller:profileinstaller:1.3.1")   // V5.0.9765 — hands src/main/baseline-prof.txt to Android
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.constraintlayout:constraintlayout:2.1.4")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.8.3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.3")
    implementation("androidx.security:security-crypto:1.1.0-alpha06")
    
    // Biometric Authentication
    implementation("androidx.biometric:biometric:1.1.0")

    // Coroutines
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")

    // Networking
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.squareup.okhttp3:okhttp-dnsoverhttps:4.12.0")
    implementation("com.squareup.okhttp3:okhttp-sse:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.6.3")

    // Chart
    implementation("com.github.PhilJay:MPAndroidChart:v3.1.0")

    // Base58 for Solana keypair
    implementation("io.github.novacrypto:Base58:2022.01.17")

    // V5.0.6546 — deterministic multi-chain wallet derivation.
    // Used only for address/key derivation; chain-specific execution remains
    // gated on confirmed signer + venue adapters.
    implementation("org.web3j:crypto:4.12.3")
    implementation("org.bitcoinj:bitcoinj-core:0.16.3") {
        // web3j supplies the single Android-compatible Bouncy Castle line.
        // Keep one provider version to avoid duplicate classes in APK packaging.
        exclude(group = "org.bouncycastle", module = "bcprov-jdk15to18")
        // protobuf-java is declared above; avoid duplicate full/lite classes.
        exclude(group = "com.google.protobuf", module = "protobuf-javalite")
    }

    // TweetNaCl for ed25519 signing (no JNI, pure Java)
    implementation("com.github.InstantWebP2P:tweetnacl-java:v1.1.2")

    // WorkManager for background polling
    implementation("androidx.work:work-runtime-ktx:2.9.0")

    // SwipeRefreshLayout (used in some UI fragments)
    implementation("androidx.swiperefreshlayout:swiperefreshlayout:1.1.0")

    // Prevent R8 stripping coroutine debug info
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.8.1")
    
    // Coil for image loading (token logos)
    implementation("io.coil-kt:coil:2.6.0")
    
    // V5.0.9764 — TensorFlow Lite and the Turso LibSQL native SDK are gone: no code ever called either (OnDeviceMLEngine has no
    // model runner, TursoClient speaks HTTP), and both shipped native code for every processor.

    // V5.9.83: Sherpa ONNX on-device TTS (offline voice for Sentient Chat)
    //   - Ships Kotlin API under `com.k2fsa.sherpa.onnx.*` + native .so libs
    //   - Required for `SherpaTtsBridge` local TTS fallback path
    //   - JitPack builds from k2-fsa/sherpa-onnx at the given tag
    implementation("com.github.k2-fsa:sherpa-onnx:v1.12.39")

    // V5.9.495z29 — operator spec item 10: acceptance test harness.
    // JUnit + coroutines-test for pure-logic unit tests of TokenLifecycleTracker,
    // SellSlippageProfile, ExecutableQuoteGate verdicts, LiveExecutionGate
    // semaphore behaviour. Tests run via `./gradlew testReleaseUnitTest` in CI.
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.8.1")
    testImplementation("org.mockito:mockito-core:5.12.0")
    testImplementation("org.xerial:sqlite-jdbc:3.46.1.0") // JVM-only real transaction/restart tests; never bundled in the APK
    // Android's local-test android.jar stubs JSONObject mutators to return null;
    // use the real org.json implementation for persistence round-trip tests.
    testImplementation("org.json:json:20250517")
}
