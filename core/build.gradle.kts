// Pure-Kotlin core: protocol, identity, names, version logic (and later clock sync, routing, playlist and
// chat). No Android dependencies, so it is fast to unit-test on the JVM.
plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

/** Writes Brand.kt from the slackr.* values in gradle.properties, so the name and colors live in one place. */
abstract class GenerateBrand : DefaultTask() {
    @get:Input abstract val appName: Property<String>
    @get:Input abstract val githubRepo: Property<String>
    @get:Input abstract val colors: MapProperty<String, String>
    @get:OutputDirectory abstract val outputDir: DirectoryProperty

    @TaskAction
    fun run() {
        val name = appName.get()
        val slug = name.lowercase().filter { it in 'a'..'z' || it in '0'..'9' }
        require(slug.isNotEmpty()) { "slackr.appName needs at least one letter or digit" }
        fun argb(key: String): String {
            val hex = colors.get().getValue(key).removePrefix("#")
            require(hex.length == 6 && hex.all { it.isDigit() || it.lowercaseChar() in 'a'..'f' }) { "Bad color $key: $hex" }
            return "0xFF" + hex.uppercase()
        }
        val src = """
            |// Generated from gradle.properties by core/build.gradle.kts. Do not edit.
            |package io.github.amruthwo.slackr.core
            |
            |object Brand {
            |    const val APP_NAME = "$name"
            |    /** Lowercase letters and digits only: URL scheme, mDNS service, file names. */
            |    const val SLUG = "$slug"
            |    const val URL_SCHEME = "$slug"
            |    const val MDNS_SERVICE = "_$slug._tcp"
            |    const val SSID_PREFIX = "$name"
            |    const val GITHUB_REPO = "${githubRepo.get()}"
            |    const val BLUE: Long = ${argb("blue")}
            |    const val GREEN: Long = ${argb("green")}
            |    const val RED: Long = ${argb("red")}
            |    const val YELLOW: Long = ${argb("yellow")}
            |}
            |""".trimMargin()
        val dir = outputDir.get().asFile.resolve("io/github/amruthwo/slackr/core")
        dir.mkdirs()
        dir.resolve("Brand.kt").writeText(src)
    }
}

val generateBrand = tasks.register<GenerateBrand>("generateBrand") {
    appName.set(providers.gradleProperty("slackr.appName"))
    githubRepo.set(providers.gradleProperty("slackr.githubRepo"))
    for (c in listOf("blue", "green", "red", "yellow")) colors.put(c, providers.gradleProperty("slackr.color.$c"))
    outputDir.set(layout.buildDirectory.dir("generated/brand"))
}

kotlin.sourceSets.named("main") { kotlin.srcDir(generateBrand.flatMap { it.outputDir }) }

dependencies {
    api(libs.kotlinx.serialization.json)
    api(libs.kotlinx.coroutines.core)
    // Ed25519/X25519 and friends, pure Java, identical on the JVM (tests) and Android.
    api(libs.bouncycastle)
    testImplementation(libs.junit)
    testImplementation(kotlin("test"))
}

// A headless host with demo videos, for testing the web client in a browser: ./gradlew :core:demoHost
tasks.register<JavaExec>("demoHost") {
    group = "verification"
    description = "Runs a demo party host on ports 47641/47642 (see tools/webtest)."
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("io.github.amruthwo.slackr.core.demo.DemoHostKt")
    val root = rootProject.layout.projectDirectory
    args(
        root.dir("build/demo-media").asFile.path,
        root.dir("app/src/main/assets/web").asFile.path,
        root.dir("app/src/full/assets/web").asFile.path,
        root.dir("app/build/generated/webBrand/web").asFile.path,
    )
    workingDir = root.asFile
}

// The fifty-phone load test (BridgeTest.fiftyPeople) runs on its own: it starts 50 simulated phones and checks
// timings, which a small shared CI machine sometimes misses with nothing actually wrong. Kept out of :core:test so it
// can't fail a release; CI runs it in a step of its own. Locally: ./gradlew :core:loadTest
val loadTestName = "io.github.amruthwo.slackr.core.BridgeTest.fiftyPeople"
tasks.named<Test>("test") { filter { excludeTestsMatching(loadTestName) } }
tasks.register<Test>("loadTest") {
    group = "verification"
    description = "Runs the fifty-phone load test."
    testClassesDirs = sourceSets["test"].output.classesDirs
    classpath = sourceSets["test"].runtimeClasspath
    filter { includeTestsMatching(loadTestName) }
    environment("CI", System.getenv("CI") ?: "")
}
