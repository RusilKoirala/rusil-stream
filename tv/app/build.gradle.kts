import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val local = Properties().apply {
    rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}

android {
    namespace = "dev.astream"
    compileSdk = 36
    defaultConfig {
        applicationId = "dev.astream"
        minSdk = 24
        targetSdk = 36
        versionCode = 2
        versionName = "1.1"
        buildConfigField("String", "TMDB_API_KEY", "\"${local.getProperty("TMDB_API_KEY", "").trim()}\"")
        providers.gradleProperty("suffix").orNull?.let { applicationIdSuffix = it }
        // Another server can be used while testing: -Psite=http://localhost:3000
        val site = providers.gradleProperty("site").getOrElse("https://www.rusilstream.app")
        buildConfigField("String", "SITE", "\"$site\"")
        manifestPlaceholders["cleartext"] = site.startsWith("http:").toString()
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Debug key: fine for installing on your own devices, not for a store.
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    // One APK per chip type: the torrent library is over 10 MB for each. Most TVs need armeabi-v7a, phones arm64-v8a.
    splits { abi { isEnable = true; reset(); include("arm64-v8a", "armeabi-v7a"); isUniversalApk = false } }
    buildFeatures { compose = true; buildConfig = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin { jvmToolchain(17) }

dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.12.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.media3:media3-exoplayer:1.8.0")
    implementation("androidx.media3:media3-ui:1.8.0")
    implementation("io.coil-kt.coil3:coil-compose:3.3.0")
    implementation("io.coil-kt.coil3:coil-network-okhttp:3.3.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.google.zxing:core:3.5.3")
    val torrent = "2.0.12.9"
    implementation("com.frostwire:jlibtorrent:$torrent")
    implementation("com.frostwire:jlibtorrent-android-arm64:$torrent")
    implementation("com.frostwire:jlibtorrent-android-arm:$torrent")
}
