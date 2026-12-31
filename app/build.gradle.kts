import com.android.build.api.artifact.SingleArtifact
import java.util.Properties
import javax.xml.parsers.DocumentBuilderFactory
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    // AGP 9 has built-in Kotlin: org.jetbrains.kotlin.android must NOT be applied.
    id("com.android.application")
}

val localBench440 = providers.gradleProperty("ramblrLocalBench440").map(String::toBooleanStrict).getOrElse(false)
val localBenchApplicationId = "com.jtalk.app.w3440"
if (localBench440) layout.buildDirectory.set(layout.projectDirectory.dir("build/local-bench-440"))

// Optional self-hosted OmniRoute-style cleanup gateway (see OmniRoute.kt / ADR-0001). Never
// committed: read from local.properties (gitignored, machine-local) so a public clone builds
// fine with this feature simply dormant. Set OMNIROUTE_BASE_URL=https://your-gateway/v1 in your
// own local.properties to enable it for your own builds only.
val localProperties = Properties().apply {
    val file = rootProject.file("local.properties")
    if (!localBench440 && file.exists()) file.inputStream().use { load(it) }
}
val omniRouteBaseUrl: String = (localProperties.getProperty("OMNIROUTE_BASE_URL") ?: "").trim()

// Local release signing is enabled only when keystore.properties supplies a storeFile.
// Both release flavors build unsigned when the file is absent.
val keystoreProperties = Properties().apply {
    val file = rootProject.file("keystore.properties")
    if (!localBench440 && file.exists()) file.inputStream().use { load(it) }
}
val hasReleaseSigning = keystoreProperties.getProperty("storeFile") != null

android {
    namespace = "com.trevornk.ramblr"
    compileSdk = 36
    ndkVersion = "27.2.12479018"

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = rootProject.file(keystoreProperties.getProperty("storeFile"))
                storePassword = keystoreProperties.getProperty("storePassword")
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreProperties.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        debug {
            if (localBench440) applicationIdSuffix = ".w3440"
            // The default debug build keeps the release applicationId for the established
            // sideload workflow. Debuggable is AGP's default for this build type already,
            // which is the actual point of this variant: it makes
            // `adb shell run-as com.trevornk.ramblr` work, so benchmark_log.jsonl and
            // quality_log.jsonl (both under filesDir, private-app storage) can be pulled
            // directly over wireless adb instead of round-tripping through Data & Logs's
            // share-to-Gmail flow.
        }
        release {
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
            // Optimize only distribution artifacts. The targeted JNI/reflection contract lives in
            // app/proguard-rules.pro; keep the optimized baseline so R8 can actually optimize.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            // F-Droid reproducible-build requirement (MR !42401): AGP embeds a
            // META-INF/version-control-info.textproto file recording the exact git commit hash
            // (and whether the tree is clean) into the APK whenever it can detect a git repo --
            // a separate feature from the dependenciesInfo{} block above (that one is Play
            // Store's dependency-transparency block; this is AGP's distinct VCS-info feature).
            // This broke v1.0.20's reproducibility: an isolated `git worktree` checkout (used to
            // build a byte-exact release APK for an already-tagged commit without disturbing the
            // main working tree) has a `.git` *file* pointing back to the main repo rather than a
            // `.git` *directory`, so AGP's git detection there failed outright (embedding
            // "generate_error_reason: NO_VALID_GIT_FOUND"), while F-Droid's own from-source clone
            // correctly detected git and embedded a real revision block -- two different bytes
            // for genuinely identical app code and source commit. Disabling this entirely (the
            // documented fix per F-Droid's own guidance, since this app's release process doesn't
            // guarantee every local/CI build environment has an identical git metadata layout at
            // build time) removes that non-deterministic input, the same fix class as pinning
            // GGML_COMMIT for the native library.
            vcsInfo.include = false
        }
    }

    if (localBench440) {
        sourceSets.maybeCreate("githubDebug").manifest.srcFile("src/localBench440/AndroidManifest.xml")
    }

    defaultConfig {
        applicationId = "com.jtalk.app"
        minSdk = 30
        targetSdk = 36
        versionCode = 71
        versionName = "1.3.0"

        buildConfigField("String", "OMNIROUTE_BASE_URL", "\"$omniRouteBaseUrl\"")
        buildConfigField("boolean", "LOCAL_BENCH_440", localBench440.toString())

        // Instrumentation infra exists solely for the on-device ASR decode benchmark
        // (AsrDecodeBenchmark, #198) -- there were no androidTest sources at all before it.
        // The stock AndroidJUnitRunner is enough: the benchmark is a plain instrumented test
        // reading -e args, no custom runner behavior needed.
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        ndk { abiFilters += "arm64-v8a" }
    }

    // Distribution split (self-update mechanism, Google Play policy compliance): Google Play's
    // Developer Program Policy explicitly bans an app updating itself by any method other than
    // Play's own mechanism, and Trevor wants to keep pursuing both Play and F-Droid listings, so
    // the self-update notify/auto-update code must not just be *disabled* in those builds -- it
    // must be physically absent from the compiled classes. buildConfigField alone can't do that
    // (a boolean flag still ships the reachable code); the actual isolation is the flavor-specific
    // source set (app/src/github/kotlin/...), which the "github" flavor's compile task includes
    // and the "storefront" flavor's compile task never even sees. This buildConfigField is kept
    // anyway as a cheap, greppable belt-and-suspenders signal for anyone reading BuildConfig, not
    // as the actual isolation mechanism -- see AGENTS note in SelfUpdateChecker.kt.
    flavorDimensions += "distribution"
    productFlavors {
        create("github") {
            dimension = "distribution"
            buildConfigField("boolean", "SELF_UPDATE_ENABLED", "true")
        }
        create("storefront") {
            dimension = "distribution"
            buildConfigField("boolean", "SELF_UPDATE_ENABLED", "false")
        }
    }

    // externalNativeBuild's cmake block belongs directly under defaultConfig (arguments passed to
    // every native build regardless of flavor/build type) -- kept here, right after defaultConfig
    // and the flavor block above, rather than re-nested inside defaultConfig itself, since AGP
    // resolves this the same either way and this reads more clearly next to the flavor split it's
    // adjacent to.
    defaultConfig {
        externalNativeBuild {
            cmake {
                abiFilters += "arm64-v8a"
                arguments += "-DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON"
            }
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures { buildConfig = true }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            all {
                // CI only surfaced the top frame of a failure (#289: "NullPointerException at
                // ShadowImpl.java:12"), which is useless for diagnosing a Robolectric setup flake.
                // Print the full trace, causes included, for every failed test.
                it.testLogging {
                    events("failed")
                    exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
                    showCauses = true
                    showStackTraces = true
                }
                // Forward the opt-in regeneration flag through to the test JVM. Without this,
                // `-Dramblr.writeModelCatalog=true` only reaches the Gradle daemon and
                // ModelCatalogFileSyncTest's regeneration branch silently never fires, leaving
                // you to hand-edit the very file the test exists to keep in sync.
                it.systemProperty(
                    "ramblr.writeModelCatalog",
                    providers.systemProperty("ramblr.writeModelCatalog").getOrElse("false"),
                )
            }
        }
    }

    // F-Droid reproducible-build requirement (MR !42401): AGP's dependency metadata block
    // embeds the exact git revision the APK was built from (and the Play Store SDK/library
    // dependency list) into a signed block inside the APK. F-Droid's own from-source rebuild
    // is a *different* checkout of the *same* tagged commit, so if the git working tree wasn't
    // bit-for-bit identical at build time (e.g. a version-bump commit landed on the branch tip
    // after this APK was actually built, as happened releasing v1.0.20 -- see the "revision"
    // mismatch in the failed fdroid build job), AGP embeds a different revision string than
    // what F-Droid's rebuild embeds, and the reproducibility byte-comparison fails even though
    // the actual app code is identical. Disabling this block removes that non-deterministic
    // input entirely -- mirrors how GGML_COMMIT was pinned to "unknown" for the native library
    // for the exact same class of problem (a build-environment-dependent string leaking into
    // the compiled artifact). This block also 100% doesn't matter for GitHub/F-Droid
    // distribution -- it exists for Play Store's dependency transparency feature, which this
    // app doesn't use (see #99, Play Store distribution is still just a pre-effort evaluation).
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }
}

// Built-in Kotlin (AGP 9): replaces the old android { kotlinOptions { jvmTarget = "17" } }.
kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

// Names the built APK "J-Talk-<versionName>-<flavor>-<buildType>.apk" (e.g.
// J-Talk-1.0.10-github-debug.apk) instead of Gradle's generic default
// "app-github-debug.apk"/"app-storefront-release.apk", so a file downloaded from GitHub
// Releases or shared directly is recognizable by filename alone. The flavor name was added
// alongside the "distribution" flavor split (self-update mechanism) -- before that split
// there was only ever one flavor-less variant, so this used to just be
// "J-Talk-<versionName>-<buildType>.apk"; anything reading that old filename pattern (CI
// artifact globs, the release workflow, scripts/cut-release.sh, SelfUpdateResolver) needs
// updating in lockstep with this rename.
//
// AGP 9 removed the legacy android.applicationVariants API this used to hang off; the
// replacement is the androidComponents Variant API (VariantOutput.outputFileName).
androidComponents {
    beforeVariants { variant ->
        if (localBench440 && variant.name != "githubDebug") variant.enable = false
    }
    onVariants { variant ->
        if (localBench440) {
            val verification = tasks.register<VerifyLocalBenchManifest>("verifyLocalBench440Manifest") {
                expectedApplicationId.set(localBenchApplicationId)
            }
            variant.artifacts.use(verification)
                .wiredWithFiles(VerifyLocalBenchManifest::inputManifest, VerifyLocalBenchManifest::outputManifest)
                .toTransform(SingleArtifact.MERGED_MANIFEST)
        }
        variant.outputs.forEach { output ->
            val versionName = output.versionName.get()
            val benchSuffix = if (localBench440) "-w3440-local" else ""
            output.outputFileName.set(
                "J-Talk-$versionName-${variant.flavorName}-${variant.buildType}$benchSuffix.apk",
            )
        }
    }
}

// Packaging consumes the verified manifest. A failed invariant stops the opt-in build.
abstract class VerifyLocalBenchManifest : DefaultTask() {
    @get:Input abstract val expectedApplicationId: Property<String>
    @get:InputFile abstract val inputManifest: RegularFileProperty
    @get:OutputFile abstract val outputManifest: RegularFileProperty

    @TaskAction fun verify() {
        val input = inputManifest.get().asFile
        val manifest = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
        }.newDocumentBuilder().parse(input).documentElement
        val androidNs = "http://schemas.android.com/apk/res/android"
        check(manifest.getAttribute("package") == expectedApplicationId.get() &&
            !manifest.hasAttributeNS(androidNs, "sharedUserId")) { "Wrong local bench app identity" }
        val forbidden = setOf("INTERNET", "REQUEST_INSTALL_PACKAGES", "UPDATE_PACKAGES_WITHOUT_USER_ACTION", "WRITE_SECURE_SETTINGS")
            .map { "android.permission.$it" }
        val nodes = manifest.childNodes
        for (index in 0 until nodes.length) {
            val node = nodes.item(index) as? org.w3c.dom.Element ?: continue
            if (!node.tagName.startsWith("uses-permission")) continue
            val permission = node.getAttributeNS(androidNs, "name")
            check(permission !in forbidden) { "Local bench requests $permission" }
        }
        val output = outputManifest.get().asFile
        output.parentFile.mkdirs()
        input.copyTo(output, overwrite = true)
    }
}

dependencies {
    // Pin OkHttp 5.4.0: 5.5+ needs compileSdk 37; bump together with compileSdk later.
    implementation("com.squareup.okhttp3:okhttp:5.4.0")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("org.apache.commons:commons-compress:1.28.0")
    implementation("androidx.security:security-crypto:1.1.0-alpha07")
    implementation("androidx.work:work-runtime-ktx:2.11.2")


    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    testImplementation("com.squareup.okhttp3:mockwebserver3:5.4.0")
    // DictationRuntime state-transition tests (#143 Phase 1): the runtime holds a real Context
    // (prefs, cacheDir, main-looper Handler, Toast), so its host-side tests run under
    // Robolectric -- the first tests in this repo that need it. testOptions already sets
    // isIncludeAndroidResources = true.
    testImplementation("org.robolectric:robolectric:4.16")

    // On-device ASR decode benchmark only (AsrDecodeBenchmark, #198) -- the androidTest source
    // set has exactly that one class. junit:junit is already the unit-test framework above;
    // androidx.test's ext-junit + runner are the standard instrumentation pair for
    // AndroidJUnitRunner. No androidx.test:rules -- nothing in the benchmark needs a rule.
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
}


val buildTinyAsrRust = tasks.register<Exec>("buildTinyAsrRust") {
    val tiny = rootProject.file("tinyasr")
    workingDir(tiny)
    inputs.files(tiny.resolve("Cargo.toml"), tiny.resolve("src"))
    outputs.file(tiny.resolve("target/aarch64-linux-android/release/libtinyasr.a"))
    commandLine("cargo", "build", "--release", "--target", "aarch64-linux-android",
        "--features", "c-api", "--target-dir", "target")
}

tasks.matching {
    it.name.startsWith("configureCMake") || it.name.startsWith("buildCMake")
}.configureEach {
    dependsOn(buildTinyAsrRust)
}

// Manual dev tool for provider prompt comparison (#2) and offline dictation quality replay (#425).
// The provider mode costs real API credits. Neither mode is a dependency of test/check/build.
// Usage: OPENAI_API_KEY=sk-... ./gradlew runEvalHarness --args="SIMPLE_PROMPT,DEV_PROMPT"
// See README.md for provider mode and transcription_eval/README-quality.md for offline replay.
//
// Task names became flavor-qualified once the "distribution" flavor dimension (self-update
// mechanism) was added -- plain "testDebugUnitTest"/"compileDebugUnitTestKotlin" no longer
// resolve. PostProcessor (what this tool actually exercises) lives in the common source set,
// unaffected by which flavor's test task runs it, so "Github" here is an arbitrary but stable
// pick, not a meaningful dependency on the github flavor's self-update code.
tasks.register<JavaExec>("runEvalHarness") {
    group = "verification"
    description = "Replays saved dictation quality observations with --offline-quality, " +
        "or compares prompts using paid provider APIs."
    dependsOn("compileGithubDebugUnitTestKotlin", "processGithubDebugUnitTestJavaRes")
    mainClass.set("com.trevornk.ramblr.tools.EvalHarnessKt")
    classpath = tasks.named<Test>("testGithubDebugUnitTest").get().classpath
}

// Manual dev tool (#129) -- deliberately NOT wired into test/check/build/CI, exactly like
// runEvalHarness above. Benchmarks the real production transcription path
// (GeminiTranscriberClient.transcribe) against the audio fixture corpus in
// app/src/test/resources/transcription_eval/, scoring WER/CER offline and writing a report to
// the gitignored eval-reports/ directory.
//
// This one uploads AUDIO to Google and spends real credits -- see the "Transcription benchmark"
// section of README.md before running it. GeminiTranscriptionBenchmark.kt declares only main()
// (no @Test methods), so Gradle compiles it as a test source but JUnit never discovers it.
//
// Usage: GEMINI_API_KEY=... ./gradlew runGeminiTranscriptionBenchmark
tasks.register<JavaExec>("runGeminiTranscriptionBenchmark") {
    group = "verification"
    description = "Manual dev tool: compares Gemini generateContent and dedicated Transcribe " +
        "paths against the local audio corpus and writes a WER/CER report. Uploads audio and costs real " +
        "API credits; not part of build/test/check."
    dependsOn("compileGithubDebugUnitTestKotlin")
    mainClass.set("com.trevornk.ramblr.tools.GeminiTranscriptionBenchmarkKt")
    classpath = tasks.named<Test>("testGithubDebugUnitTest").get().classpath
}
