import java.net.URI
import java.security.MessageDigest
import java.util.zip.ZipFile

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

/** Processor types to build for. Naming only one, as in `-Pgrabbit.abis=x86_64`, is much faster. */
val targetAbis = providers.gradleProperty("grabbit.abis").getOrElse("arm64-v8a,armeabi-v7a,x86_64").split(',')

android {
    namespace = "com.grabbit.downloader"
    compileSdk = 37
    ndkVersion = "28.2.13676358"

    defaultConfig {
        applicationId = "com.grabbit.downloader"
        minSdk = 26
        targetSdk = 35
        versionCode = 7
        versionName = "1.5.0"

        // Where the app looks for its own updates. Can point at a local server to try them out.
        val feed = providers.gradleProperty("grabbit.updateFeed")
            .getOrElse("https://api.github.com/repos/3POPSTA/grabbit/releases/latest")
        buildConfigField("String", "UPDATE_FEED", "\"$feed\"")

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // One small APK per processor type, plus one that installs on every phone
    splits {
        abi {
            isEnable = true
            reset()
            include(*targetAbis.toTypedArray())
            isUniversalApk = targetAbis.size > 1
        }
    }

    androidResources {
        localeFilters += "en"
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            // Signed with the key of the computer that builds it, so anyone can build an installable APK
            signingConfig = signingConfigs.getByName("debug")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        jniLibs {
            // Python and FFmpeg are programs, and Android only runs programs that were unpacked on install
            useLegacyPackaging = true
            // Already stripped, and the runtime archive is not a real library
            keepDebugSymbols += "**/*.so"
            // Libraries bring files for every processor; the app must not install where the engine is missing
            excludes += (setOf("arm64-v8a", "armeabi-v7a", "x86", "x86_64") - targetAbis.toSet()).map { "lib/$it/**" }
        }
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
            // The same licence once per library, and descriptions for Kotlin reflection. The About page names the licences
            excludes += setOf("/META-INF/androidx/**/LICENSE.txt", "/META-INF/*.version", "/kotlin/**", "/DebugProbesKt.bin")
        }
    }
}

kotlin {
    compilerOptions {
        optIn.addAll(
            "androidx.compose.animation.ExperimentalSharedTransitionApi",
            "androidx.compose.material3.ExperimentalMaterial3Api",
            "androidx.compose.material3.ExperimentalMaterial3ExpressiveApi",
            "androidx.compose.ui.text.ExperimentalTextApi",
        )
    }
}

/** Cargo as rustup installs it, or whatever is on the PATH. */
fun cargo(): String {
    val name = if (System.getProperty("os.name").startsWith("Windows")) "cargo.exe" else "cargo"
    val installed = File(System.getProperty("user.home"), ".cargo/bin/$name")
    return if (installed.exists()) installed.path else name
}

/** Compiles the engine in `rust` for each processor type. */
abstract class BuildEngine : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val sources: ConfigurableFileCollection

    @get:Input
    abstract val abis: ListProperty<String>

    @get:Input
    abstract val minSdk: Property<Int>

    @get:Internal
    abstract val ndk: DirectoryProperty

    @get:Internal
    abstract val crate: DirectoryProperty

    @get:Internal
    abstract val cargo: Property<String>

    @get:OutputDirectory
    abstract val output: DirectoryProperty

    @get:Inject
    abstract val exec: ExecOperations

    @TaskAction
    fun build() {
        val tools = ndk.get().asFile.resolve("toolchains/llvm/prebuilt").listFiles()!!.first().resolve("bin")
        val suffix = if (System.getProperty("os.name").startsWith("Windows")) ".exe" else ""
        output.get().asFile.deleteRecursively()
        for (abi in abis.get()) {
            val (target, clang) = when (abi) {
                "arm64-v8a" -> "aarch64-linux-android" to "aarch64-linux-android"
                "armeabi-v7a" -> "armv7-linux-androideabi" to "armv7a-linux-androideabi"
                "x86_64" -> "x86_64-linux-android" to "x86_64-linux-android"
                else -> error("Unknown processor type $abi")
            }
            val key = target.replace('-', '_')
            val compiler = tools.resolve("clang$suffix").invariantSeparatorsPath
            val flag = "--target=$clang${minSdk.get()}"
            exec.exec {
                workingDir = crate.get().asFile
                environment("CC_$key", compiler)
                environment("AR_$key", tools.resolve("llvm-ar$suffix").invariantSeparatorsPath)
                environment("CFLAGS_$key", flag)
                environment("CARGO_TARGET_${key.uppercase()}_LINKER", compiler)
                environment(
                    "CARGO_TARGET_${key.uppercase()}_RUSTFLAGS",
                    "-Clink-arg=$flag -Clink-arg=-Wl,-z,max-page-size=16384",
                )
                commandLine(cargo.get(), "build", "--locked", "--release", "--lib", "--target", target)
            }
            crate.get().asFile.resolve("target/$target/release/libgrabbit_core.so")
                .copyTo(output.get().asFile.resolve("$abi/libgrabbit_core.so"))
        }
    }
}

/** Repacks Python, FFmpeg and yt-dlp into one archive that is far smaller than the ready-made ones. */
abstract class PackRuntime : DefaultTask() {
    /** The youtubedl-android packages. Only the programs inside them are used, none of their code. */
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val packages: ConfigurableFileCollection

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val sources: ConfigurableFileCollection

    @get:Input
    abstract val abis: ListProperty<String>

    @get:Input
    abstract val ytDlpVersion: Property<String>

    @get:Input
    abstract val ytDlpSha256: Property<String>

    @get:Internal
    abstract val ndk: DirectoryProperty

    @get:Internal
    abstract val crate: DirectoryProperty

    @get:Internal
    abstract val cargo: Property<String>

    @get:OutputDirectory
    abstract val output: DirectoryProperty

    @get:Inject
    abstract val exec: ExecOperations

    @TaskAction
    fun pack() {
        val clang = ndk.get().asFile.resolve("toolchains/llvm/prebuilt").listFiles()!!.first()
            .resolve(if (System.getProperty("os.name").startsWith("Windows")) "bin/clang.exe" else "bin/clang")
        val ytDlp = temporaryDir.resolve("yt-dlp-${ytDlpVersion.get()}")
        if (!ytDlp.exists()) {
            val url = "https://github.com/yt-dlp/yt-dlp/releases/download/${ytDlpVersion.get()}/yt-dlp"
            val bytes = URI(url).toURL().openStream().use { it.readBytes() }
            val sha256 = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
            check(sha256 == ytDlpSha256.get()) { "yt-dlp does not match its checksum: $sha256" }
            ytDlp.writeBytes(bytes)
        }
        val zips = packages.files.map(::ZipFile)
        output.get().asFile.deleteRecursively()
        for (abi in abis.get()) {
            val target = output.get().asFile.resolve(abi).apply { mkdirs() }
            fun extract(name: String, to: File): File {
                val zip = zips.first { it.getEntry("jni/$abi/$name") != null }
                zip.getInputStream(zip.getEntry("jni/$abi/$name")).use { from -> to.outputStream().use(from::copyTo) }
                return to
            }
            // The programs themselves; everything they load comes from the archive
            listOf("libpython.so", "libffmpeg.so", "libffprobe.so", "libqjs.so").forEach { extract(it, target.resolve(it)) }
            val python = extract("libpython.zip.so", temporaryDir.resolve("python-$abi.zip"))
            val ffmpeg = extract("libffmpeg.zip.so", temporaryDir.resolve("ffmpeg-$abi.zip"))
            exec.exec {
                workingDir = crate.get().asFile
                commandLine(
                    cargo.get(), "run", "--locked", "--release", "--quiet", "-p", "grabbit_pack", "--features", "tool", "--",
                    abi, python.path, ffmpeg.path, ytDlp.path, target.path, clang.path, target.resolve("libruntime.so").path,
                )
            }
            python.delete()
            ffmpeg.delete()
        }
        zips.forEach { it.close() }
    }
}

val runtimePackages: Configuration by configurations.creating { isTransitive = false }
val rustDir = rootProject.layout.projectDirectory.dir("rust")

val buildEngine by tasks.registering(BuildEngine::class) {
    sources.from(rustDir.asFileTree.matching { include("src/**", "pack/src/lib.rs", "**/Cargo.toml", "Cargo.lock"); exclude("target/**") })
    abis = targetAbis
    minSdk = 26
    crate = rustDir
    cargo = cargo()
}

val packRuntime by tasks.registering(PackRuntime::class) {
    packages.from(runtimePackages)
    sources.from(rustDir.dir("pack/src"), rustDir.file("pack/Cargo.toml"))
    abis = targetAbis
    ytDlpVersion = "2026.12.12"
    ytDlpSha256 = "64dc23fcd1838b1c085d20b4e60c63add7d8847f93348f58f28dc91ddf9a07cf"
    crate = rustDir
    cargo = cargo()
    // Both run Cargo in the same folder
    mustRunAfter(buildEngine)
}

androidComponents {
    buildEngine.configure { ndk = sdkComponents.ndkDirectory }
    packRuntime.configure { ndk = sdkComponents.ndkDirectory }
    onVariants { variant ->
        variant.sources.jniLibs?.addGeneratedSourceDirectory(buildEngine, BuildEngine::output)
        variant.sources.jniLibs?.addGeneratedSourceDirectory(packRuntime, PackRuntime::output)
    }
}

dependencies {
    runtimePackages(libs.youtubedl.library)
    runtimePackages(libs.youtubedl.ffmpeg)

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.foundation)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.graphics.shapes)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.ui)
    implementation(libs.androidx.media3.common)
    implementation(libs.androidx.media3.session)

    debugImplementation(libs.androidx.ui.tooling)

    testImplementation(libs.junit)
    testImplementation(libs.kotlin.test.junit)
}
