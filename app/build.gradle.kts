import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}
// Supply an existing owner-controlled key. Never generate or silently use a debug key.
val signingProperties = Properties().apply {
    val source = rootProject.file("keystore.properties")
    if (source.isFile) source.inputStream().use { load(it) }
}
fun signingValue(property: String, environment: String): String? =
    providers.environmentVariable(environment).orNull?.takeIf { it.isNotBlank() }
        ?: signingProperties.getProperty(property)?.takeIf { it.isNotBlank() }
val releaseStore = signingValue("storeFile", "LESSON_KEYSTORE_PATH")
val releaseStorePassword = signingValue("storePassword", "LESSON_KEYSTORE_PASSWORD")
val releaseAlias = signingValue("keyAlias", "LESSON_KEY_ALIAS")
val releaseKeyPassword = signingValue("keyPassword", "LESSON_KEY_PASSWORD")
val releaseSigningReady = listOf(releaseStore, releaseStorePassword, releaseAlias, releaseKeyPassword).all { it != null }

val wearCompanion = providers.gradleProperty("lessonWearCompanion").orNull == "true"

val lessonRustOcr = providers.gradleProperty("lessonRustOcr").map(String::toBoolean).orElse(false)
val nativeOcrLibraries = layout.buildDirectory.dir("lessonRustOcr/jniLibs")
if (lessonRustOcr.get()) {
    val nativeOcrBuild = tasks.register<Exec>("buildLessonRustOcr") {
        val buildScript = rootProject.file("scripts/build-ocr-native.sh")
        inputs.file(buildScript)
        inputs.dir(rootProject.file("native/lesson-ocr"))
        inputs.property(
            "ndkHome",
            providers.environmentVariable("ANDROID_NDK_HOME")
                .orElse(providers.environmentVariable("ANDROID_NDK_ROOT")).orElse(""),
        )
        inputs.property("rustToolchain", providers.environmentVariable("RUSTUP_TOOLCHAIN").orElse("default"))
        outputs.dir(nativeOcrLibraries)
        workingDir(rootProject.projectDir)
        commandLine("bash", buildScript, nativeOcrLibraries.get().asFile)
    }
    tasks.named("preBuild") { dependsOn(nativeOcrBuild) }
}

android {
    namespace = "app.lesson"
    compileSdk = 36
    buildToolsVersion = "35.0.0"
    splits {
        abi {
            isEnable = true
            reset()
            include("armeabi-v7a", "arm64-v8a", "x86", "x86_64")
            isUniversalApk = true
        }
    }
    defaultConfig {
        applicationId = if (wearCompanion) "app.lesson.wearxms" else "app.lesson"
        manifestPlaceholders["lessonLabel"] = if (wearCompanion) "Lesson Wear XMS" else "Lesson"
        manifestPlaceholders["wearLegacyEnabled"] = wearCompanion.toString()
        manifestPlaceholders["wearPresenceEnabled"] = (!wearCompanion).toString()
        minSdk = 26
        targetSdk = 36
        versionCode = 111
        versionName = if (wearCompanion) "8.110-wear-xms" else "8.110"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    buildFeatures { compose = true; buildConfig = true }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    signingConfigs {
        if (releaseSigningReady) create("ownerRelease") {
            storeFile = rootProject.file(releaseStore!!)
            storePassword = releaseStorePassword
            keyAlias = releaseAlias
            keyPassword = releaseKeyPassword
        }
    }
    buildTypes {
        release {
            // Without an explicit key, Gradle can produce an unsigned verification artifact only.
            if (releaseSigningReady) signingConfig = signingConfigs.getByName("ownerRelease")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    packaging { resources.excludes += "/META-INF/{AL2.0,LGPL2.1}" }
    if (lessonRustOcr.get()) sourceSets.getByName("main").jniLibs.srcDir(nativeOcrLibraries)
    sourceSets.getByName("androidTest").assets.srcDir("$projectDir/schemas")
    testOptions { unitTests.isIncludeAndroidResources = true }
}
ksp { arg("room.schemaLocation", "$projectDir/schemas") }
dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.room:room-runtime:2.7.1")
    implementation("androidx.room:room-ktx:2.7.1")
    ksp("androidx.room:room-compiler:2.7.1")
    implementation("androidx.datastore:datastore-preferences:1.1.1")
    implementation("androidx.work:work-runtime-ktx:2.9.1")
    implementation("androidx.exifinterface:exifinterface:1.3.7")
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.21.1")
    implementation("org.opencv:opencv:4.10.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("org.commonmark:commonmark:0.24.0")
    implementation("org.commonmark:commonmark-ext-gfm-tables:0.24.0")
    implementation("org.commonmark:commonmark-ext-gfm-strikethrough:0.24.0")
    implementation("org.commonmark:commonmark-ext-autolink:0.24.0")
    implementation("com.google.mediapipe:tasks-genai:0.10.27")
    implementation(files("libs/xms-wearable-lib_1.4_release.aar"))
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.14.1")
    testImplementation("androidx.room:room-testing:2.7.1")
    androidTestImplementation(composeBom)
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:rules:1.6.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.room:room-testing:2.7.1")
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}

// scripts/build.sh release makes this explicit gate mandatory before packaging.
tasks.register("verifyReleaseSigning") {
    group = "verification"
    description = "Requires an existing owner-controlled signing configuration for distributable builds."
    doLast {
        check(releaseSigningReady) { "Provide all LESSON_KEYSTORE_* / LESSON_KEY_* variables or keystore.properties. No public signing key has been created." }
        check(rootProject.file(releaseStore!!).let { it.isFile && it.canRead() }) { "Configured release keystore is not a readable file." }
    }
}
