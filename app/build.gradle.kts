plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.example.galleryakio"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        // Separate id so it installs alongside the old com.appslab.gallery build.
        applicationId = "com.example.galleryakio"
        minSdk = 24
        targetSdk = 36
        versionCode = 1
        versionName = "1.0.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // 64-bit phones only: each extra ABI repeats every native library (VLC, FFmpeg, RAW...),
        // and they're stored uncompressed, so it costs that much storage once installed too.
        ndk { abiFilters += setOf("arm64-v8a") }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Replace with the original Play signing key before publishing an update.
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        // GPUImage needs it.
        isCoreLibraryDesugaringEnabled = true
    }
}

dependencies {
    implementation(project(":editor"))
    coreLibraryDesugaring(libs.desugar.jdk.libs)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.exifinterface)
    implementation(libs.androidx.profileinstaller)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons.extended)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.coil.compose)
    // Liquid glass navigation bar (blur, vibrancy and lens over the content behind it).
    implementation(libs.backdrop)
    implementation(libs.coil.gif)
    implementation(libs.coil.video)
    implementation(libs.coil.svg)
    // What Android can't read by itself: RAW (LibRaw), TIFF, JPEG 2000, PSD, JPEG XL, animated PNG.
    implementation(libs.toolbox.raw)
    implementation(libs.toolbox.tiff)
    implementation(libs.toolbox.jp2decoder)
    implementation(libs.toolbox.psd)
    implementation(libs.toolbox.apng)
    // The version the RAW decoder brings along, whose native library has to be the same one.
    implementation(libs.jxl.coder.libjxl)
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.ui)
    implementation(libs.media3.session)
    // FFmpeg decoders for what the phone can't play (DTS, TrueHD...). GPLv3, see NOTICE.
    implementation(libs.nextlib.media3ext)
    // VLC, for the files ExoPlayer can't open at all (WMV, RealMedia, Blu-ray M2TS...).
    implementation(libs.libvlc)
    // On-device search: labels, faces and text. Models come through Google Play services
    // (downloaded once, shared with other apps) instead of ~38 MB bundled in the APK.
    implementation(libs.mlkit.image.labeling)
    implementation(libs.mlkit.face.detection)
    implementation(libs.mlkit.text.recognition)
    implementation(libs.play.services.base)
    implementation(libs.kotlinx.coroutines.play.services)
    debugImplementation(libs.compose.ui.tooling)
    debugImplementation(libs.compose.ui.test.manifest)
    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
}
