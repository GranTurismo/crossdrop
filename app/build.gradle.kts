import java.io.FileInputStream
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "com.crossdrop"
    compileSdk = 36

    val keystoreProps = Properties()
    val keystorePropsFile = rootProject.file("key.properties")
    if (keystorePropsFile.exists()) keystoreProps.load(FileInputStream(keystorePropsFile))

    signingConfigs {
        create("release") {
            keyAlias = keystoreProps.getProperty("keyAlias")
            keyPassword = keystoreProps.getProperty("keyPassword")
            storeFile = keystoreProps.getProperty("storeFile")?.let { rootProject.file(it) }
            storePassword = keystoreProps.getProperty("storePassword")
        }
    }

    defaultConfig {
        applicationId = "com.crossdrop"
        minSdk = 29
        targetSdk = 36
        versionCode = 22
        versionName = "0.14.2"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    // Translations: l10n/<lang>.json is shared by every platform. The shipped ones are staged as assets
    // (en.json and context.json are only the source list for translators).
    sourceSets.getByName("main").assets.srcDir(layout.buildDirectory.dir("generated/l10nAssets"))

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlin.compilerOptions.jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)

    // The dependency report AGP encrypts for Google: kept in the bundle (Play reads it for its SDK warnings), left out of
    // APKs, which go to F-Droid, IzzyOnDroid and GitHub releases (their scanners flag an opaque blob in the signing block).
    dependenciesInfo {
        includeInApk = false
        includeInBundle = true
    }

    lint {
        // mipmap-anydpi-v26 must keep its qualifier: AAPT2 does not resolve a bare mipmap-anydpi here.
        disable += listOf("ObsoleteSdkInt", "UnusedAttribute")
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (keystorePropsFile.exists()) signingConfig = signingConfigs.getByName("release")
        }
    }
}

// Two builds of the same app, without product flavours (task names and output paths stay the same):
// - Play (default): app/play.gradle.kts adds Google Play's in-app rating prompt (src/play/java).
// - FOSS (F-Droid, the APK on GitHub releases): no proprietary code at all, src/foss/java instead. Chosen with
//   -Pcrossdrop.foss, or by itself when app/play.gradle.kts is missing (F-Droid's recipe deletes it).
val playScript = file("play.gradle.kts")
val foss = providers.gradleProperty("crossdrop.foss").orNull.let { it != null && it != "false" } || !playScript.exists()
if (foss) {
    android.sourceSets.getByName("main").java.srcDir("src/foss/java")
} else {
    apply(from = playScript)
}

val stageL10n by tasks.registering(Sync::class) {
    from(rootProject.file("l10n")) { include("*.json"); exclude("en.json", "context.json") }
    into(layout.buildDirectory.dir("generated/l10nAssets/l10n"))
}
tasks.named("preBuild") { dependsOn(stageL10n) }

dependencies {
    implementation(project(":core"))

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.lifecycle.service)
    implementation(libs.documentfile)
    // In-app camera (live camera sessions): preview, photo and video capture.
    implementation(libs.camera.core)
    implementation(libs.camera.camera2)
    implementation(libs.camera.lifecycle)
    implementation(libs.camera.video)
    implementation(libs.camera.view)
    // "Scan a code": decodes the other phone's private-link code.
    implementation(libs.zxing.core)
    // The Play build's rating prompt is added by app/play.gradle.kts (see above).
    constraints {
        // camera-view (and the Play build's review library) ask for fragment 1.1.0, which Play flags as an outdated SDK.
        implementation(libs.fragment)
    }
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)

    debugImplementation(libs.compose.ui.tooling)
}
