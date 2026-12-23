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
    val (majorText, minorText, patchText) = match.destructured
    val major = majorText.toInt()
    val minor = minorText.toInt()
    val patch = patchText.toInt()
    require(major in 0..20) { "Major version must stay between 0 and 20" }
    require(minor in 0 until 10_000) { "Minor version must stay below 10000" }
    require(patch in 0 until 10_000) { "Patch version must stay below 10000" }
    return major * 100_000_000 + minor * 10_000 + patch
}

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "net.opcontrol.parental"
    compileSdk = 37
    compileSdkMinor = 2

    val adBlockScope = ((findProperty("adBlockScope") as String?)
        ?: System.getenv("OC_AD_BLOCK_SCOPE")
        ?: "all").trim().lowercase().ifEmpty { "all" }
        .replace(Regex("[^a-z0-9_-]"), "")

    defaultConfig {
        applicationId = "net.opcontrol.parental"
        minSdk = 26
        targetSdk = 37
        versionCode = versionCodeOf(appVersion)
        versionName = appVersion
        buildConfigField("String", "AD_BLOCK_SCOPE", "\"$adBlockScope\"")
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
