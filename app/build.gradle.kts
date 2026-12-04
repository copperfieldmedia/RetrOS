import org.gradle.api.file.DirectoryProperty
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.Sync

plugins { id("com.android.application"); id("org.jetbrains.kotlin.plugin.compose") }

abstract class GenerateNativeNotices : Sync() {
    @get:OutputDirectory
    abstract val outputDirectory: DirectoryProperty

    init { into(outputDirectory) }
}

// Official Dolphin has an independent CMake project and a newer CMake requirement.
// Keep it separate from the libretro targets, which have overlapping target names.
val dolphinGenerated = layout.buildDirectory.dir("generated/dolphin")
val buildDolphin = tasks.register<Exec>("buildEmbeddedDolphin") {
    val python = providers.environmentVariable("RETROS_PYTHON").orNull
    val interpreter = if (python != null) listOf(python) else if (System.getProperty("os.name").startsWith("Windows")) listOf("py", "-3") else listOf("python3")
    val sdk = androidComponents.sdkComponents.sdkDirectory.get().asFile.absolutePath
    inputs.dir("../native/cores/dolphin/adapter")
    inputs.file("../native/cores/dolphin/source-files.sha256")
    inputs.file("../scripts/build-dolphin.py")
    inputs.files(fileTree("../native/cores/dolphin/upstream") { exclude(".FetchContent/**", "**/.git/**") })
    outputs.dir(dolphinGenerated)
    commandLine(interpreter + listOf(rootProject.file("scripts/build-dolphin.py").absolutePath,
        "--sdk", sdk, "--output", dolphinGenerated.get().asFile.absolutePath))
}

val armsxGenerated = layout.buildDirectory.dir("generated/armsx2")
val buildArmsx = tasks.register<Exec>("buildEmbeddedArmsx2") {
    val python = providers.environmentVariable("RETROS_PYTHON").orNull
    val interpreter = if (python != null) listOf(python) else if (System.getProperty("os.name").startsWith("Windows")) listOf("py", "-3") else listOf("python3")
    inputs.dir("../native/cores/armsx2/adapter")
    inputs.dir("../native/cores/armsx2/upstream")
    inputs.file("../native/cores/armsx2/source-files.sha256")
    inputs.file("../scripts/build-armsx2.py")
    outputs.dir(armsxGenerated)
    commandLine(interpreter + listOf(rootProject.file("scripts/build-armsx2.py").absolutePath,
        "--sdk", androidComponents.sdkComponents.sdkDirectory.get().asFile.absolutePath, "--output", armsxGenerated.get().asFile.absolutePath))
}
val expandedGenerated=layout.buildDirectory.dir("generated/expanded-cores")
val azaharGenerated=layout.buildDirectory.dir("generated/azahar-core")
val cemuGenerated=layout.buildDirectory.dir("generated/cemu-core")
val buildCemu=tasks.register<Exec>("buildEmbeddedCemu") {
    val python=providers.environmentVariable("RETROS_PYTHON").orNull
    val interpreter=if(python!=null)listOf(python) else if(System.getProperty("os.name").startsWith("Windows"))listOf("py","-3") else listOf("python3")
    inputs.file("../scripts/build-cemu.py")
    inputs.files("../native/cores/cemu/source-files.sha256","../native/cores/cemu/provenance.json")
    inputs.dir("../native/cores/cemu/upstream")
    inputs.dir("../native/cores/cemu/turnip")
    outputs.dir(cemuGenerated)
    commandLine(interpreter+listOf(rootProject.file("scripts/build-cemu.py").absolutePath,"--sdk",androidComponents.sdkComponents.sdkDirectory.get().asFile.absolutePath,"--output",cemuGenerated.get().asFile.absolutePath))
}
val buildAzahar=tasks.register<Exec>("buildEmbeddedAzahar") {
    val python=providers.environmentVariable("RETROS_PYTHON").orNull
    val interpreter=if(python!=null)listOf(python) else if(System.getProperty("os.name").startsWith("Windows"))listOf("py","-3") else listOf("python3")
    inputs.file("../scripts/build-azahar.py")
    inputs.file("../native/cores/azahar/source-files.sha256")
    inputs.files(fileTree("../native/cores/azahar/upstream") { exclude("**/.git","**/.git/**") })
    outputs.dir(azaharGenerated)
    commandLine(interpreter+listOf(rootProject.file("scripts/build-azahar.py").absolutePath,"--sdk",androidComponents.sdkComponents.sdkDirectory.get().asFile.absolutePath,"--output",azaharGenerated.get().asFile.absolutePath))
}
val edenGenerated=layout.buildDirectory.dir("generated/eden-core")
val buildEdenCore=tasks.register<Exec>("buildEmbeddedSwitch") {
    val python=providers.environmentVariable("RETROS_PYTHON").orNull
    val interpreter=if(python!=null)listOf(python) else if(System.getProperty("os.name").startsWith("Windows"))listOf("py","-3") else listOf("python3")
    inputs.file("../scripts/build-eden-core.py")
    inputs.files("../scripts/build-eden-ffmpeg.cmd","../scripts/build-eden-ffmpeg.sh")
    inputs.dir("../native/cores/eden/dependency-sources")
    inputs.file("../native/cores/eden/source-files.sha256")
    inputs.file("../native/cores/eden/provenance.json")
    inputs.dir("../native/cores/eden/adapter")
    inputs.files(fileTree("../native/cores/eden/upstream") {exclude("**/.git/**","**/build/**","**/*.a","**/*.o","**/*.so","**/*.exe")})
    outputs.dir(edenGenerated)
    commandLine(interpreter+listOf(rootProject.file("scripts/build-eden-core.py").absolutePath,"--sdk",androidComponents.sdkComponents.sdkDirectory.get().asFile.absolutePath,"--output",edenGenerated.get().asFile.absolutePath))
}
val arcadeGenerated=layout.buildDirectory.dir("generated/arcade-core")
val buildArcadeCore=tasks.register<Exec>("buildEmbeddedArcade") {
    val python=providers.environmentVariable("RETROS_PYTHON").orNull
    val interpreter=if(python!=null)listOf(python) else if(System.getProperty("os.name").startsWith("Windows"))listOf("py","-3") else listOf("python3")
    inputs.file("../scripts/build-arcade-core.py");inputs.file("src/main/assets/arcade-catalog.json")
    inputs.file("../native/cores/mame/source-files.sha256")
    inputs.files(fileTree("../native/cores/mame/upstream") {exclude("**/.git/**","build/**","generated/**","**/*.dll","**/*.exe","**/*.so","**/*.o","**/*.a")})
    outputs.dir(arcadeGenerated)
    commandLine(interpreter+listOf(rootProject.file("scripts/build-arcade-core.py").absolutePath,"--sdk",androidComponents.sdkComponents.sdkDirectory.get().asFile.absolutePath,"--output",arcadeGenerated.get().asFile.absolutePath))
}
val buildExpandedCores=tasks.register<Exec>("buildExpandedNativeCores") {
    val python=providers.environmentVariable("RETROS_PYTHON").orNull
    val interpreter=if(python!=null)listOf(python) else if(System.getProperty("os.name").startsWith("Windows"))listOf("py","-3") else listOf("python3")
    val sdk=androidComponents.sdkComponents.sdkDirectory.get().asFile.absolutePath
    inputs.file("../scripts/build-expanded-cores.py")
    for(core in listOf("ppsspp","flycast","melonds-ds","play")) {
        inputs.file("../native/cores/$core/source-files.sha256")
        inputs.file("../native/cores/$core/provenance.json")
        inputs.files(fileTree("../native/cores/$core/upstream") {exclude("**/.git/**")})
    }
    outputs.dir(expandedGenerated)
    commandLine(interpreter+listOf(rootProject.file("scripts/build-expanded-cores.py").absolutePath,"--sdk",sdk,"--output",expandedGenerated.get().asFile.absolutePath))
}

val releaseStore = providers.environmentVariable("RETROS_RELEASE_STORE").orNull
val releasePassword = providers.environmentVariable("RETROS_RELEASE_PASSWORD").orNull
val releaseAlias = providers.environmentVariable("RETROS_RELEASE_ALIAS").orNull
val releaseSigningValues = listOf(releaseStore, releasePassword, releaseAlias)
val hasReleaseSigning = releaseSigningValues.all { !it.isNullOrBlank() }
check(hasReleaseSigning || releaseSigningValues.all { it == null }) {
    "Release signing needs RETROS_RELEASE_STORE, RETROS_RELEASE_PASSWORD and RETROS_RELEASE_ALIAS together."
}

android {
    namespace = "org.retros.console"
    compileSdk = 36
    testBuildType = providers.gradleProperty("retrosInstrumentationBuild").orElse("debug").get()
    ndkVersion = "28.2.13676358"
    if (hasReleaseSigning) {
        val localRelease = signingConfigs.create("localRelease") {
            storeFile = file(releaseStore!!)
            storeType = "PKCS12"
            storePassword = releasePassword
            keyAlias = releaseAlias
            keyPassword = releasePassword
        }
        buildTypes.getByName("release").signingConfig = localRelease
    }
    defaultConfig {
        applicationId = "org.retros.console"
        if (testBuildType == "release") testApplicationId = "org.retros.console.releasecheck"
        minSdk = 26
        targetSdk = 36
        versionCode = 3
        versionName = "0.3.0-dev"
        ndk { abiFilters += listOf("arm64-v8a", "x86_64", "armeabi-v7a", "x86") }
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        javaCompileOptions { annotationProcessorOptions { arguments["room.schemaLocation"] = "$projectDir/schemas" } }
    }
    sourceSets.getByName("main").resources.srcDir("../shared")
    externalNativeBuild { cmake { path = file("../native/CMakeLists.txt"); version = "3.22.1" } }
    buildFeatures { compose = true; buildConfig = true }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    testOptions { unitTests.isIncludeAndroidResources = true }
    packaging { resources.excludes += "/META-INF/{AL2.0,LGPL2.1}" }
}

tasks.named("preBuild").configure { dependsOn(buildDolphin,buildExpandedCores,buildArcadeCore,buildEdenCore,buildArmsx,buildAzahar,buildCemu) }

androidComponents {
    onVariants(selector().all()) { variant ->
        val variantName = variant.name.replaceFirstChar { it.uppercaseChar() }
        val nativeNotices = tasks.register<GenerateNativeNotices>("generate${variantName}NativeNotices") {
            duplicatesStrategy = DuplicatesStrategy.FAIL
            for (core in listOf("sameboy", "sameboy_previous", "mgba", "mesen", "bsnes", "blastem", "mupen64plus-next", "swanstation", "dolphin", "ppsspp", "flycast", "melonds-ds", "stella2023", "prosystem", "beetle-ngp", "geolith", "play", "armsx2", "mame", "cps2", "eden", "azahar", "gearsystem", "cemu")) {
                from("../native/cores/$core/licenses") {
                    into("notices/$core")
                    // AAPT omits dot-directories. Keep cached-dependency notices visible in the APK.
                    eachFile { relativePath = org.gradle.api.file.RelativePath(true,
                        *relativePath.segments.map { if (it == ".cache") "dependency-cache" else if (it.startsWith(".")) "dot-"+it.drop(1) else it }.toTypedArray()) }
                    includeEmptyDirs = false
                }
            }
            from("../licenses/toolchain") {
                include("android-ndk-r28c-NOTICE.txt", "android-ndk-r28c-toolchain-NOTICE.txt")
                into("notices/toolchain")
            }
            from("../native/firmware/spc700/LICENSE") { into("notices/spc700") }
            from("../native/three-ds/cia3ds") { include("LICENSE-*.txt", "provenance.json"); into("notices/cia3ds") }
        }
        // The variant API carries the producer dependency to every asset consumer,
        // including lint models. AGP assigns a distinct generated directory per variant.
        variant.sources.assets?.addGeneratedSourceDirectory(nativeNotices, GenerateNativeNotices::outputDirectory)
        val dolphinAssets=tasks.register<GenerateNativeNotices>("generate${variantName}DolphinAssets") {
            dependsOn(buildDolphin)
            from(dolphinGenerated.map {it.dir("assets")})
        }
        val dolphinLibraries=tasks.register<GenerateNativeNotices>("generate${variantName}DolphinLibraries") {
            dependsOn(buildDolphin)
            from(dolphinGenerated.map {it.dir("jniLibs")})
        }
        variant.sources.assets?.addGeneratedSourceDirectory(dolphinAssets,GenerateNativeNotices::outputDirectory)
        variant.sources.jniLibs?.addGeneratedSourceDirectory(dolphinLibraries,GenerateNativeNotices::outputDirectory)
        val armsxAssets=tasks.register<GenerateNativeNotices>("generate${variantName}ArmsxAssets") {
            dependsOn(buildArmsx);from(armsxGenerated.map {it.dir("assets")})
        }
        val armsxLibraries=tasks.register<GenerateNativeNotices>("generate${variantName}ArmsxLibraries") {
            dependsOn(buildArmsx);from(armsxGenerated.map {it.dir("jniLibs")})
        }
        variant.sources.assets?.addGeneratedSourceDirectory(armsxAssets,GenerateNativeNotices::outputDirectory)
        variant.sources.jniLibs?.addGeneratedSourceDirectory(armsxLibraries,GenerateNativeNotices::outputDirectory)
        val expandedAssets=tasks.register<GenerateNativeNotices>("generate${variantName}ExpandedCoreAssets") {
            dependsOn(buildExpandedCores);from(expandedGenerated.map {it.dir("assets")})
        }
        val expandedLibraries=tasks.register<GenerateNativeNotices>("generate${variantName}ExpandedCoreLibraries") {
            dependsOn(buildExpandedCores);from(expandedGenerated.map {it.dir("jniLibs")})
        }
        variant.sources.assets?.addGeneratedSourceDirectory(expandedAssets,GenerateNativeNotices::outputDirectory)
        variant.sources.jniLibs?.addGeneratedSourceDirectory(expandedLibraries,GenerateNativeNotices::outputDirectory)
        val azaharLibraries=tasks.register<GenerateNativeNotices>("generate${variantName}AzaharLibraries") {
            dependsOn(buildAzahar);from(azaharGenerated.map {it.dir("jniLibs")})
        }
        variant.sources.jniLibs?.addGeneratedSourceDirectory(azaharLibraries,GenerateNativeNotices::outputDirectory)
        val cemuLibraries=tasks.register<GenerateNativeNotices>("generate${variantName}CemuLibraries") {
            dependsOn(buildCemu);from(cemuGenerated.map {it.dir("jniLibs")})
        }
        variant.sources.jniLibs?.addGeneratedSourceDirectory(cemuLibraries,GenerateNativeNotices::outputDirectory)
        val arcadeLibraries=tasks.register<GenerateNativeNotices>("generate${variantName}ArcadeLibraries") {
            dependsOn(buildArcadeCore);from(arcadeGenerated.map {it.dir("jniLibs")})
        }
        variant.sources.jniLibs?.addGeneratedSourceDirectory(arcadeLibraries,GenerateNativeNotices::outputDirectory)
        val edenLibraries=tasks.register<GenerateNativeNotices>("generate${variantName}SwitchLibraries") {
            dependsOn(buildEdenCore);from(edenGenerated.map {it.dir("jniLibs")})
        }
        variant.sources.jniLibs?.addGeneratedSourceDirectory(edenLibraries,GenerateNativeNotices::outputDirectory)
    }
}

// AGP's connected-test runner can uninstall the target APK and its private data
// during cleanup. Populated development devices must use the preserving script.
tasks.configureEach {
    if (name.startsWith("connected") && name.endsWith("AndroidTest")) {
        doFirst {
            check(providers.gradleProperty("retros.disposableTestDevice").orNull == "true") {
                "Connected tests are restricted to disposable devices: their cleanup can uninstall RetrOS and erase private data. Use scripts/test-external-display.ps1 on the development phone. For a disposable device only, opt in with -Pretros.disposableTestDevice=true."
            }
        }
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2025.08.01")
    implementation(composeBom)
    androidTestImplementation(composeBom)
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended:1.7.8")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.2")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.2")
    implementation("androidx.datastore:datastore-preferences:1.1.7")
    implementation("androidx.documentfile:documentfile:1.1.0")
    implementation("androidx.room:room-runtime:2.7.2")
    annotationProcessor("androidx.room:room-compiler:2.7.2")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("io.insert-koin:koin-android:4.1.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    // Bounded, streamed 7z disc preparation; no executable archive helpers.
    implementation("org.apache.commons:commons-compress:1.28.0")
    implementation("org.tukaani:xz:1.12")
    implementation("io.coil-kt:coil-compose:2.7.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("androidx.test:core:1.6.1")
    testImplementation(composeBom)
    testImplementation("androidx.compose.ui:ui-test-junit4")
    // The host Activity belongs to unit-test manifests in both build variants.
    // Keep it out of the distributable release manifest.
    testImplementation("androidx.compose.ui:ui-test-manifest")
    testImplementation("org.robolectric:robolectric:4.15.1")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-tooling")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
