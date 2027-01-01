import com.android.build.api.variant.ApplicationAndroidComponentsExtension
import org.gradle.process.ExecOperations
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.io.File
import java.util.Calendar
import javax.inject.Inject

interface InjectedExecOps {
    @get:Inject
    val execOperations: ExecOperations
}

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ktlint)
}

android {
    namespace = "io.github.rhythmcache.dioxamine"
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }

    signingConfigs {
        create("release") {
            val keystorePath = System.getenv("KEYSTORE_PATH")
            if (keystorePath != null) {
                storeFile = rootProject.file(keystorePath)
                storePassword = System.getenv("RELEASE_STORE_PASSWORD")
                keyAlias = System.getenv("RELEASE_KEY_ALIAS")
                keyPassword = System.getenv("RELEASE_KEY_PASSWORD")
            }
        }
    }

    defaultConfig {
        applicationId = "io.github.rhythmcache.dioxamine"
        minSdk = 24
        targetSdk = 36
        versionCode = 10006
        versionName = "0.0.6"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        vectorDrawables {
            useSupportLibrary = true
        }

        val currentYear = Calendar.getInstance().get(Calendar.YEAR).toString()

        buildConfigField("String", "APP_NAME", "\"Dioxamine\"")
        buildConfigField("String", "AUTHOR", "\"rhythmcache\"")
        buildConfigField("String", "COPYRIGHT_YEAR", "\"$currentYear\"")
        buildConfigField("String", "GITHUB_URL", "\"https://github.com/rhythmcache/\"")
        buildConfigField("String", "TELEGRAM_URL", "\"https://t.me/tr1ple_fault\"")
        buildConfigField("String", "SOURCE_CODE_URL", "\"https://github.com/rhythmcache/Dioxamine\"")
        buildConfigField("String", "DOCUMENTATION_URL", "\"https://rhythmcache.github.io/Dioxamine/book/\"")
        buildConfigField("String", "DONATE_URL", "\"https://buymeacoffee.com/triple_fault\"")
        buildConfigField("String", "GITHUB_RELEASES_API_URL", "\"https://api.github.com/repos/rhythmcache/Dioxamine/releases/latest\"")
        buildConfigField("String", "TERMINAL_PLUGIN_URL", "\"https://github.com/rhythmcache/Terminal\"")
        buildConfigField("String", "PLUGIN_DOCS_URL", "\"https://rhythmcache.github.io/Dioxamine/book/plugins/overview.html\"")
        buildConfigField("String", "PLUGIN_SUBMISSION_URL", "\"https://github.com/Dioxamine-plugins-repo/plugin-submission\"")
        buildConfigField("String", "TRANSLATION_URL", "\"https://github.com/rhythmcache/Dioxamine#translations\"")
        buildConfigField(
            "String",
            "OFFICIAL_PLUGIN_REPO_URL",
            "\"https://raw.githubusercontent.com/Dioxamine-plugins-repo/index/main/index.json\"",
        )
    }

    packaging {
        resources {
            excludes += "META-INF/LICENSE.md"
            excludes += "META-INF/LICENSE.txt"
            excludes += "META-INF/NOTICE.md"
            excludes += "META-INF/NOTICE.txt"
            excludes += "META-INF/DEPENDENCIES"
            excludes += "META-INF/*.kotlin_module"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = signingConfigs.getByName("release")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }

        debug {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlin {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.webkit)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.lifecycle.viewmodel.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.androidx.core.splashscreen)
    implementation(project(":adb-kt"))
    implementation(project(":fastboot-kt"))
    implementation(project(":terminal-view"))
    implementation(project(":app-logger"))
    implementation(libs.qrose)

    testImplementation(libs.junit)
    debugImplementation(libs.androidx.compose.ui.tooling)
}

// -----------------------------------------------------------------------------
// Native / external asset generation
//
//   - scrcpy-server.jar <- built from the "scrcpy" git submodule
//   - pkg-dump.jar      <- PkgDump.java compiled against compileSdk android.jar
//                         plus hidden-API stubs, then dexed with d8
//   - dxls-<abi>        <- dxls.c cross-compiled for 4 ABIs via the NDK
//
// All three are wired to run before preBuild.
// -----------------------------------------------------------------------------

val androidComponents =
    extensions.getByType<ApplicationAndroidComponentsExtension>()

val scrcpyDir = rootProject.file("scrcpy")
val assetsDir = layout.projectDirectory.dir("src/main/assets")

// -----------------------------------------------------------------------------
// Helpers
// -----------------------------------------------------------------------------

fun isWindows(): Boolean = System.getProperty("os.name").lowercase().contains("win")

/**
 * Find android.jar for the requested compileSdk.
 *
 * compileSdk = 37 can use:
 *
 *   platforms/android-37/
 *   platforms/android-37.0/
 *   platforms/android-37.1/
 *   platforms/android-37.2/
 *
 * The directory must actually contain android.jar.
 *
 * Exact android-37 is preferred when available.
 */
fun findAndroidJar(
    sdkDir: File,
    compileSdk: Int?,
): File {
    val sdk = compileSdk ?: error("compileSdk is not set")
    val platformsDir = sdkDir.resolve("platforms")

    val candidates =
        platformsDir
            .listFiles()
            ?.asSequence()
            ?.filter { file ->
                file.isDirectory &&
                    file.name.matches(
                        Regex("""android-$sdk(\..*)?"""),
                    ) &&
                    file.resolve("android.jar").isFile
            }
            ?.sortedWith(
                compareBy<File> {
                    if (it.name == "android-$sdk") 0 else 1
                }.thenBy { it.name },
            )
            ?.toList()
            .orEmpty()

    return candidates
        .firstOrNull()
        ?.resolve("android.jar")
        ?: error(
            "Android platform $sdk with android.jar not found in $platformsDir",
        )
}

// -----------------------------------------------------------------------------
// Build scrcpy-server.jar from the submodule.
// -----------------------------------------------------------------------------

val buildScrcpyServer =
    tasks.register<GradleBuild>("buildScrcpyServer") {
        onlyIf { scrcpyDir.exists() && scrcpyDir.resolve("server").exists() }

        dir = scrcpyDir
        tasks = listOf("server:assembleRelease")

        doLast {
            val built =
                scrcpyDir.resolve(
                    "server/build/outputs/apk/release/server-release-unsigned.apk",
                )

            if (!built.exists()) {
                error("Expected built APK not found at $built")
            }

            val dest =
                assetsDir.file("scrcpy-server.jar").asFile

            dest.parentFile.mkdirs()
            built.copyTo(dest, overwrite = true)

            logger.lifecycle("scrcpy-server.jar -> $dest")
        }
    }

// -----------------------------------------------------------------------------
// -----------------------------------------------------------------------------
// Compile DioxAgent.java -> dex -> diox-agent.jar
//
// Compiled against:
//   - compileSdk android.jar
//   - hand-written hidden API stubs
//
// javac is invoked through the same JDK that Gradle itself is running on.
// -----------------------------------------------------------------------------

val dioxAgentStubClassesDir =
    layout.buildDirectory.dir("dioxagent-stub-classes")

val dioxAgentClassesDir =
    layout.buildDirectory.dir("dioxagent-classes")

val dioxAgentDexDir =
    layout.buildDirectory.dir("dioxagent-dex")

// -----------------------------------------------------------------------------
// Compile hidden API stubs.
//
// IMPORTANT:
// This intentionally uses Gradle's own JVM rather than JavaToolchainService.
// That means it does NOT try to locate/provision another JDK.
// -----------------------------------------------------------------------------

val compileDioxAgentStub =
    tasks.register<JavaExec>("compileDioxAgentStub") {

        // Use javac from the same JDK running Gradle.
        mainClass.set("com.sun.tools.javac.Main")
        classpath =
            files(
                org.gradle.internal.jvm.Jvm.current().toolsJar ?: files(),
            )

        doFirst {
            val classesDir =
                dioxAgentStubClassesDir
                    .get()
                    .asFile
                    .apply { mkdirs() }

            val sdkDir =
                androidComponents
                    .sdkComponents
                    .sdkDirectory
                    .get()
                    .asFile

            val androidJar =
                findAndroidJar(
                    sdkDir,
                    android.compileSdk,
                )

            val stubRoot =
                rootProject.file("src_ext/stub")

            val stubSources =
                stubRoot
                    .walkTopDown()
                    .filter {
                        it.isFile && it.extension == "java"
                    }
                    .map {
                        it.absolutePath
                    }
                    .toList()

            if (stubSources.isEmpty()) {
                error("No stub sources found under $stubRoot")
            }

            args =
                listOf(
                    "--release",
                    "17",
                    "-cp",
                    androidJar.absolutePath,
                    "-d",
                    classesDir.absolutePath,
                ) + stubSources
        }
    }

// -----------------------------------------------------------------------------
// Package hidden API stubs into a jar.
// -----------------------------------------------------------------------------

val jarDioxAgentStub =
    tasks.register<Exec>("jarDioxAgentStub") {
        dependsOn(compileDioxAgentStub)

        val stubJarFile =
            layout.buildDirectory.file("dioxagent-stub.jar")

        doFirst {
            val classesDir =
                dioxAgentStubClassesDir
                    .get()
                    .asFile

            val javaHome =
                File(System.getProperty("java.home"))

            val jarExe =
                javaHome
                    .resolve("bin")
                    .resolve(
                        if (isWindows()) "jar.exe" else "jar",
                    )

            if (!jarExe.exists()) {
                error("jar executable not found at $jarExe")
            }

            val out =
                stubJarFile
                    .get()
                    .asFile

            out.parentFile.mkdirs()

            commandLine(
                jarExe.absolutePath,
                "cf",
                out.absolutePath,
                "-C",
                classesDir.absolutePath,
                ".",
            )
        }
    }

// -----------------------------------------------------------------------------
// Compile DioxAgent.java.
//
// Uses the same android.jar lookup as compileDioxAgentStub.
// -----------------------------------------------------------------------------

val compileDioxAgentJava =
    tasks.register<JavaExec>("compileDioxAgentJava") {
        dependsOn(jarDioxAgentStub)

        // Same JDK as Gradle.
        mainClass.set("com.sun.tools.javac.Main")
        classpath =
            files(
                org.gradle.internal.jvm.Jvm.current().toolsJar ?: files(),
            )

        doFirst {
            val classesDir =
                dioxAgentClassesDir
                    .get()
                    .asFile
                    .apply { mkdirs() }

            val sdkDir =
                androidComponents
                    .sdkComponents
                    .sdkDirectory
                    .get()
                    .asFile

            val androidJar =
                findAndroidJar(
                    sdkDir,
                    android.compileSdk,
                )

            val stubJar =
                layout.buildDirectory
                    .file("dioxagent-stub.jar")
                    .get()
                    .asFile

            val src =
                rootProject.file("src_ext/DioxAgent.java")

            args =
                listOf(
                    "--release",
                    "17",
                    "-cp",
                    "${androidJar.absolutePath}${File.pathSeparator}${stubJar.absolutePath}",
                    "-d",
                    classesDir.absolutePath,
                    src.absolutePath,
                )
        }
    }

// -----------------------------------------------------------------------------
// Dex DioxAgent.class using d8.
// -----------------------------------------------------------------------------

val dexDioxAgent =
    tasks.register<Exec>("dexDioxAgent") {
        dependsOn(compileDioxAgentJava)

        doFirst {
            val classesDir =
                dioxAgentClassesDir
                    .get()
                    .asFile

            val dexOutDir =
                dioxAgentDexDir
                    .get()
                    .asFile
                    .apply { mkdirs() }

            val sdkDir =
                androidComponents
                    .sdkComponents
                    .sdkDirectory
                    .get()
                    .asFile

            val d8Name =
                if (isWindows()) "d8.bat" else "d8"

            val d8 =
                sdkDir
                    .resolve("build-tools")
                    .listFiles()
                    ?.filter { it.isDirectory }
                    ?.sortedDescending()
                    ?.map { it.resolve(d8Name) }
                    ?.firstOrNull { it.exists() }
                    ?: error(
                        "d8 not found under $sdkDir/build-tools",
                    )

            val classFiles =
                classesDir
                    .walkTopDown()
                    .filter {
                        it.isFile && it.extension == "class"
                    }
                    .map {
                        it.absolutePath
                    }
                    .toList()

            val androidJar =
                findAndroidJar(
                    sdkDir,
                    android.compileSdk,
                )

            commandLine(
                listOf(
                    d8.absolutePath,
                    "--output",
                    dexOutDir.absolutePath,
                    "--min-api",
                    "21",
                    "--lib",
                    androidJar.absolutePath,
                ) + classFiles,
            )
        }

        doLast {
            val dexOut =
                dioxAgentDexDir
                    .get()
                    .file("classes.dex")
                    .asFile

            val dest =
                assetsDir
                    .file("diox-agent.jar")
                    .asFile

            dest.parentFile.mkdirs()
            dexOut.copyTo(dest, overwrite = true)

            // Remove legacy pkg-dump.jar if present
            assetsDir.file("pkg-dump.jar").asFile.delete()

            logger.lifecycle("diox-agent.jar -> $dest")
        }
    }

val buildDioxAgentJar =
    tasks.register("buildDioxAgentJar") {
        dependsOn(dexDioxAgent)
    }

// -----------------------------------------------------------------------------
// Compile dxls.c for all 4 ABIs using the NDK toolchain.
// -----------------------------------------------------------------------------

val buildDxlsNative =
    tasks.register("buildDxlsNative") {
        onlyIf {
            val sdkDir = androidComponents.sdkComponents.sdkDirectory.get().asFile
            val ndkParent = sdkDir.resolve("ndk")
            ndkParent.listFiles()?.any { it.resolve("toolchains/llvm/prebuilt").exists() } == true
        }

        val execOps =
            project.objects
                .newInstance<InjectedExecOps>()
                .execOperations

        doLast {
            val ndkPath = android.ndkPath

            val sdkDir =
                androidComponents
                    .sdkComponents
                    .sdkDirectory
                    .get()
                    .asFile

            val osName =
                System.getProperty("os.name")
                    .lowercase()

            val osPrefix =
                when {
                    osName.contains("win") ->
                        "windows"

                    osName.contains("mac") ||
                        osName.contains("darwin") ->
                        "darwin"

                    else ->
                        "linux"
                }

            fun ndkFromSdk(): File? {
                val ndkParent =
                    sdkDir.resolve("ndk")

                return ndkParent
                    .listFiles()
                    ?.filter { it.isDirectory }
                    ?.sortedDescending()
                    ?.firstOrNull()
                    ?: sdkDir
                        .resolve("ndk-bundle")
                        .takeIf { it.exists() }
            }

            fun ndkFromEnv(): File? {
                val envVars =
                    listOf(
                        "ANDROID_NDK_HOME",
                        "ANDROID_NDK_ROOT",
                        "ANDROID_NDK",
                    )

                for (name in envVars) {
                    val value =
                        System.getenv(name)

                    if (!value.isNullOrBlank()) {
                        val dir = File(value)

                        if (dir.exists()) {
                            logger.lifecycle(
                                "Using NDK path from env var $name: $dir",
                            )

                            return dir
                        } else {
                            logger.warn(
                                "Env var $name is set to '$value' but that path does not exist",
                            )
                        }
                    }
                }

                return null
            }

            val ndkDir =
                ndkPath?.let { File(it) }
                    ?: ndkFromSdk()
                    ?: ndkFromEnv()
                    ?: error(
                        "Could not locate the Android NDK. Checked android.ndkPath, " +
                            "$sdkDir/ndk (and ndk-bundle), and env vars " +
                            "ANDROID_NDK_HOME/ANDROID_NDK_ROOT/ANDROID_NDK.",
                    )

            val prebuiltDir =
                ndkDir.resolve(
                    "toolchains/llvm/prebuilt",
                )

            val hostDirs =
                prebuiltDir
                    .listFiles()
                    ?.filter { it.isDirectory }
                    .orEmpty()

            val toolchainHost =
                hostDirs.firstOrNull {
                    it.name
                        .lowercase()
                        .startsWith(osPrefix)
                }
                    ?: hostDirs.firstOrNull()
                    ?: error(
                        "No LLVM toolchain directory found under $prebuiltDir " +
                            "for OS prefix '$osPrefix'. Verify NDK path: $ndkDir",
                    )

            val toolchainBin =
                toolchainHost.resolve("bin")

            val src =
                rootProject.file("src_ext/dxls.c")

            val outDir =
                assetsDir
                    .dir("dxls")
                    .asFile
                    .apply { mkdirs() }

            val targets =
                mapOf(
                    "arm64-v8a" to
                        "aarch64-linux-android21-clang",
                    "armeabi-v7a" to
                        "armv7a-linux-androideabi21-clang",
                    "x86" to
                        "i686-linux-android21-clang",
                    "x86_64" to
                        "x86_64-linux-android21-clang",
                )

            targets.forEach { (arch, clang) ->
                val compiler =
                    listOf(
                        toolchainBin.resolve("$clang.cmd"),
                        toolchainBin.resolve("$clang.exe"),
                        toolchainBin.resolve(clang),
                        toolchainHost.resolve("$clang.cmd"),
                        toolchainHost.resolve("$clang.exe"),
                        toolchainHost.resolve(clang),
                    ).firstOrNull { it.exists() }
                        ?: error(
                            "Compiler '$clang' not found under " +
                                "$toolchainHost or $toolchainBin",
                        )

                execOps.exec {
                    commandLine(
                        compiler.absolutePath,
                        "-O2",
                        "-fPIE",
                        "-pie",
                        "-o",
                        outDir
                            .resolve("dxls-$arch")
                            .absolutePath,
                        src.absolutePath,
                    )
                }

                logger.lifecycle("$arch dxls built")
            }
        }
    }

// -----------------------------------------------------------------------------
// Hook everything into preBuild.
// -----------------------------------------------------------------------------

tasks.named("preBuild") {
    dependsOn(
        buildScrcpyServer,
        buildDioxAgentJar,
        buildDxlsNative,
    )
}
