// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

val propsFile = rootProject.file("../Directory.Build.props")
val appVersion = (findProperty("appVersion") as String?)
    ?: Regex("<Version>([^<]+)</Version>").find(propsFile.readText())
        ?.groupValues?.get(1)?.trim()
    ?: error("Could not read <Version> from $propsFile")

fun versionCodeOf(version: String): Int {
    val match = Regex("^(\\d+)\\.(\\d+)\\.(\\d+)").find(version.trim())
        ?: error("Version '$version' must start with major.minor.patch")
    val (major, minor, patch) = match.destructured
    return major.toInt() * 1_000_000 + minor.toInt() * 1_000 + patch.toInt()
}

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "net.opcontrol.parental"
    compileSdk = 37
    compileSdkMinor = 2

    defaultConfig {
        applicationId = "net.opcontrol.parental"
        minSdk = 26
        targetSdk = 37
        versionCode = versionCodeOf(appVersion)
        versionName = appVersion
    }

    val releaseKeystorePath = System.getenv("OC_KEYSTORE_PATH")
    val hasReleaseSigning = !releaseKeystorePath.isNullOrBlank()

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = file(releaseKeystorePath)
                storePassword = System.getenv("OC_KEYSTORE_PASSWORD")
                    ?: error("OC_KEYSTORE_PASSWORD is not set. Run android/build.sh.")
                keyAlias = System.getenv("OC_KEY_ALIAS") ?: "opcontrolparental"
                keyPassword = System.getenv("OC_KEY_PASSWORD")
                    ?: error("OC_KEY_PASSWORD is not set. Run android/build.sh.")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            isShrinkResources = false
            if (hasReleaseSigning) signingConfig = signingConfigs.getByName("release")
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
        resources {
            excludes += setOf(
                "META-INF/INDEX.LIST",
                "META-INF/DEPENDENCIES",
                "META-INF/LICENSE*",
                "META-INF/NOTICE*",
                "META-INF/AL2.0",
                "META-INF/LGPL2.1",
                "META-INF/*.kotlin_module"
            )
        }
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2026.12.00")
    implementation(composeBom)
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    implementation("com.microsoft.signalr:signalr:10.0.16")
    implementation("com.google.code.gson:gson:2.13.2")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")

    testImplementation("junit:junit:4.13.2")
    debugImplementation("androidx.compose.ui:ui-tooling")
}
