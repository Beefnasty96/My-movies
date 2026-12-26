plugins {
    id("com.android.application")
    kotlin("android")
    kotlin("plugin.compose")
}

android {
    namespace = "com.marquee.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.marquee.app"
        minSdk = 26
        // 35 and up limits background downloads to six hours a day.
        targetSdk = 34
        // GitHub numbers its builds, so each one installs over the last.
        val build = (findProperty("buildNumber") as String?)?.toInt() ?: 0
        versionCode = 1 + build
        versionName = "0.1.$build"
        // The S24 Ultra and the AYN Thor are both 64-bit ARM. -Pabi=x86_64 builds one for an emulator.
        ndk { abiFilters += (findProperty("abi") as String? ?: "arm64-v8a") }
    }

    // Updates only install over an older copy signed with the same key. The key is kept out of git.
    val key = rootProject.file("signing/marquee.p12")
    signingConfigs {
        if (key.exists()) {
            create("personal") {
                storeFile = key
                storePassword = "marquee-local"
                keyAlias = "marquee"
                keyPassword = "marquee-local"
            }
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("personal") ?: signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true }
    // yt-dlp runs as a separate program, so its files must be unpacked at install.
    packaging { jniLibs.useLegacyPackaging = true }
    testOptions { unitTests.isIncludeAndroidResources = true }
    lint { disable += "ExpiredTargetSdkVersion" }
}

kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

dependencies {
    implementation(project(":core"))
    implementation(platform("androidx.compose:compose-bom:2026.01.00"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended:1.7.8")
    implementation("androidx.activity:activity-compose:1.12.4")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.10.0")
    implementation("androidx.work:work-runtime-ktx:2.11.1")
    implementation("androidx.documentfile:documentfile:1.1.0")
    implementation("androidx.media3:media3-exoplayer:1.9.0")
    implementation("androidx.media3:media3-datasource-okhttp:1.9.0")
    implementation("androidx.media3:media3-ui:1.9.0")
    implementation("androidx.media3:media3-session:1.9.0")
    // Plays sound formats phones often can't, such as DTS and AC-3.
    implementation("org.jellyfin.media3:media3-ffmpeg-decoder:1.9.0+1")
    implementation("io.coil-kt.coil3:coil-compose:3.3.0")
    implementation("io.coil-kt.coil3:coil-network-okhttp:3.3.0")
    implementation("io.github.junkfood02.youtubedl-android:library:0.18.1")
    implementation("io.github.junkfood02.youtubedl-android:ffmpeg:0.18.1")

    testImplementation("junit:junit:4.13.2")
    testImplementation(platform("androidx.compose:compose-bom:2026.01.00"))
    testImplementation("androidx.compose.ui:ui-test-junit4")
    testImplementation("androidx.test:core:1.7.0")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
    testImplementation("org.robolectric:robolectric:4.16")
    testImplementation("androidx.work:work-testing:2.11.1")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
}
