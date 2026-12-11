import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

val appName = providers.gradleProperty("slackr.appName").get()
val brandColors = listOf("blue", "green", "red", "yellow").associateWith { providers.gradleProperty("slackr.color.$it").get() }

// Release signing: keystore.properties (git-ignored, local) or environment variables (CI, from GitHub
// secrets). Without either, release builds use the shared debug key so local builds still install.
val keyProps = Properties().apply {
    rootProject.file("keystore.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}
fun secret(name: String, env: String): String? = keyProps.getProperty(name) ?: System.getenv(env)
val releaseStore = secret("storeFile", "SLACKR_KEYSTORE_PATH")

android {
    namespace = "io.github.amruthwo.slackr"
    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            it.systemProperty("robolectric.graphicsMode", "NATIVE")
            it.systemProperty("robolectric.pixelCopyRenderMode", "hardware")
            it.systemProperty("roborazzi.test.record", "true")
            // Where the screenshots go (screenshot tests only write files; they never fail on differences).
            it.systemProperty("slackr.screenshots", rootProject.layout.buildDirectory.dir("screenshots").get().asFile.path)
            it.maxHeapSize = "3g"
        }
    }
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = providers.gradleProperty("slackr.applicationId").get()
        minSdk = 29
        targetSdk = 37
        versionCode = providers.gradleProperty("slackr.versionCode").get().toInt()
        versionName = providers.gradleProperty("slackr.versionName").get()
        for ((name, hex) in brandColors) resValue("color", "brand_$name", hex)
        // Invitation links: <slug>://join?…, from the same brand values.
        manifestPlaceholders["urlScheme"] = appName.lowercase().filter { it in 'a'..'z' || it in '0'..'9' }
    }

    signingConfigs {
        // Shared debug key (committed on purpose; not secret) so local and CI debug builds
        // can be installed over each other.
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
        if (releaseStore != null) create("release") {
            storeFile = rootProject.file(releaseStore)
            storePassword = secret("storePassword", "SLACKR_KEYSTORE_PASSWORD")
            keyAlias = secret("keyAlias", "SLACKR_KEY_ALIAS")
            keyPassword = secret("keyPassword", "SLACKR_KEY_PASSWORD")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
    }

    // full = GitHub build (later: yt-dlp link downloads, which bundle big native libraries)
    // lite = everything except link downloads; F-Droid friendly; installs alongside full
    flavorDimensions += "dist"
    productFlavors {
        create("full") {
            dimension = "dist"
            resValue("string", "app_name", appName)
            buildConfigField("boolean", "LINK_DOWNLOADS", "true")
        }
        create("lite") {
            dimension = "dist"
            applicationIdSuffix = ".lite"
            versionNameSuffix = "-lite"
            resValue("string", "app_name", "$appName Lite")
            buildConfigField("boolean", "LINK_DOWNLOADS", "false")
        }
    }

    // One APK per CPU type for full (its native libraries are big); one APK for lite.
    splits {
        abi {
            isEnable = gradle.startParameter.taskNames.none { it.contains("lite", ignoreCase = true) }
            reset()
            include("arm64-v8a", "armeabi-v7a", "x86_64")
            isUniversalApk = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
        resValues = true
    }

    // No Google-only encrypted dependency metadata in the APK (F-Droid / IzzyOnDroid require this).
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    packaging {
        // yt-dlp's Python and FFmpeg (full build) are unpacked from the native-library folder at first use, so
        // native libraries must be extracted on install (as in AMBR), not left inside the APK.
        jniLibs.useLegacyPackaging = true
        resources.excludes += listOf(
            "/META-INF/{AL2.0,LGPL2.1}", "/META-INF/versions/9/OSGI-INF/MANIFEST.MF",
            // BouncyCastle data for algorithms we don't use (post-quantum, X.509 messages).
            "/org/bouncycastle/pqc/**", "/org/bouncycastle/x509/**",
        )
    }
}

/** Writes web/brand.css and web/manifest.webmanifest from gradle.properties, for the browser client. */
abstract class GenerateWebBrand : DefaultTask() {
    @get:Input abstract val appName: Property<String>
    @get:Input abstract val colors: MapProperty<String, String>
    @get:OutputDirectory abstract val outputDir: DirectoryProperty

    @TaskAction
    fun run() {
        val c = colors.get()
        val name = appName.get()
        val web = outputDir.get().asFile.resolve("web").apply { mkdirs() }
        web.resolve("brand.css").writeText(
            "/* Generated from gradle.properties by app/build.gradle.kts. Do not edit. */\n:root {\n" +
                c.entries.joinToString("") { "  --brand-${it.key}: ${it.value};\n" } + "}\n"
        )
        web.resolve("manifest.webmanifest").writeText(
            """
            |{
            |  "name": "$name",
            |  "short_name": "$name",
            |  "start_url": "./",
            |  "scope": "./",
            |  "display": "standalone",
            |  "background_color": "#ffffff",
            |  "theme_color": "${c.getValue("blue")}",
            |  "icons": [
            |    { "src": "icons/icon-192.png", "sizes": "192x192", "type": "image/png" },
            |    { "src": "icons/icon-512.png", "sizes": "512x512", "type": "image/png" },
            |    { "src": "icons/icon-maskable-512.png", "sizes": "512x512", "type": "image/png", "purpose": "maskable" }
            |  ]
            |}
            |""".trimMargin()
        )
    }
}

val generateWebBrand by tasks.registering(GenerateWebBrand::class) {
    appName.set(providers.gradleProperty("slackr.appName"))
    colors.set(brandColors)
    outputDir.set(layout.buildDirectory.dir("generated/webBrand"))
}

androidComponents {
    onVariants { variant ->
        variant.sources.assets?.addGeneratedSourceDirectory(generateWebBrand, GenerateWebBrand::outputDir)
    }
}

kotlin {
    compilerOptions {
        optIn.addAll(
            "androidx.compose.material3.ExperimentalMaterial3Api",
            "androidx.compose.material3.ExperimentalMaterial3ExpressiveApi",
            "androidx.media3.common.util.UnstableApi",
        )
    }
}

dependencies {
    implementation(project(":core"))
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons.core)
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.transformer)
    implementation(libs.media3.effect)
    implementation(libs.media3.session)
    implementation(libs.androidx.work)
    implementation(libs.androidx.webkit)
    // Link downloads (full build only): yt-dlp and FFmpeg, as in AMBR.
    "fullImplementation"(libs.youtubedl.library)
    "fullImplementation"(libs.youtubedl.ffmpeg)
    implementation(libs.camera.camera2)
    implementation(libs.camera.lifecycle)
    implementation(libs.camera.view)
    implementation(libs.zxing.core)
    debugImplementation(libs.compose.ui.tooling)
    // Screenshot tests on the JVM (Robolectric + Roborazzi): ./gradlew :app:testFullDebugUnitTest --tests '*Screenshots*'
    debugImplementation(libs.compose.ui.test.manifest)
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test.junit4)
}
