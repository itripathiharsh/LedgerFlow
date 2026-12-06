import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

val localProps = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.exists()) {
        file.inputStream().use { load(it) }
    }
}

fun propOrDefault(key: String, fallback: String): String =
    (localProps.getProperty(key) ?: System.getenv(key) ?: fallback).trim()

android {
    namespace = "com.ledgerflow.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.ledgerflow.app"
        minSdk = 26
        targetSdk = 36
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        versionCode = 24
        versionName = "2.3.0"

        val supabaseUrl = propOrDefault("SUPABASE_URL", "https://rzlenoldloktswymuooz.supabase.co")
        val supabaseKey = propOrDefault("SUPABASE_PUBLISHABLE_KEY", "")
        val renderUrl = propOrDefault("RENDER_API_URL", "")
        val updateManifestUrl = propOrDefault(
            "UPDATE_MANIFEST_URL",
            "https://github.com/itripathiharsh/LedgerFlow/releases/latest/download/update-manifest.json",
        )
        val fallbackManifestUrl = propOrDefault(
            "FALLBACK_UPDATE_MANIFEST_URL",
            "https://raw.githubusercontent.com/itripathiharsh/LedgerFlow/main/update-manifest.json",
        )
        val expectedSigningCertSha256 = propOrDefault("EXPECTED_SIGNING_CERT_SHA256", "")
        val admobAppId = propOrDefault("ADMOB_APP_ID", "ca-app-pub-3940256099942544~3347511713")
        val admobBannerId = propOrDefault("ADMOB_BANNER_UNIT_ID", "")

        buildConfigField("String", "SUPABASE_URL", "\"$supabaseUrl\"")
        buildConfigField("String", "SUPABASE_PUBLISHABLE_KEY", "\"$supabaseKey\"")
        buildConfigField("String", "RENDER_API_URL", "\"$renderUrl\"")
        buildConfigField("String", "UPDATE_MANIFEST_URL", "\"$updateManifestUrl\"")
        buildConfigField("String", "FALLBACK_UPDATE_MANIFEST_URL", "\"$fallbackManifestUrl\"")
        buildConfigField("String", "EXPECTED_SIGNING_CERT_SHA256", "\"$expectedSigningCertSha256\"")
        buildConfigField("String", "ADMOB_BANNER_UNIT_ID", "\"$admobBannerId\"")
        buildConfigField("boolean", "DEV_BUILD", "false")
        manifestPlaceholders["admobAppId"] = admobAppId
    }

    buildTypes {
        release {
            val releaseCert = propOrDefault(
                "EXPECTED_SIGNING_CERT_SHA256",
                "40413065bb787030d0bdc97f3afda5c9e3017b2adb5ec07fc502e376defb02a0",
            )
            buildConfigField("String", "EXPECTED_SIGNING_CERT_SHA256", "\"$releaseCert\"")
            // Ads are never part of a release: no unit id is compiled in (also enforced in AdMobGate).
            buildConfigField("String", "ADMOB_BANNER_UNIT_ID", "\"\"")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        debug {
            // Test build installs beside the real app with its own data and never self-updates.
            applicationIdSuffix = ".dev"
            versionNameSuffix = "-dev"
            buildConfigField("boolean", "DEV_BUILD", "true")
            // Google's sample banner: the test app shows test ads (no revenue) so the ad slot can be checked.
            buildConfigField("String", "ADMOB_BANNER_UNIT_ID", "\"ca-app-pub-3940256099942544/6300978111\"")
            // Never sync test data into the real backend: sync stays off until DEV_* keys
            // for a separate Supabase project are put in local.properties.
            buildConfigField("String", "SUPABASE_URL", "\"${propOrDefault("DEV_SUPABASE_URL", "")}\"")
            buildConfigField("String", "SUPABASE_PUBLISHABLE_KEY", "\"${propOrDefault("DEV_SUPABASE_PUBLISHABLE_KEY", "")}\"")
            buildConfigField("String", "RENDER_API_URL", "\"${propOrDefault("DEV_RENDER_API_URL", "")}\"")
            isMinifyEnabled = false
        }
    }

    flavorDimensions += "distribution"
    productFlavors {
        create("direct") {
            dimension = "distribution"
            isDefault = true
            buildConfigField("boolean", "SELF_UPDATE", "true")
        }
        create("playStore") {
            dimension = "distribution"
            // Google Play delivers updates itself and restricts apps that install packages.
            buildConfigField("boolean", "SELF_UPDATE", "false")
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

    testOptions {
        unitTests.isIncludeAndroidResources = true
        // The suite now runs 400+ Robolectric tests in one JVM; the 512 MB default heap runs out and kills the executor.
        unitTests.all { it.maxHeapSize = "2g" }
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
            // Data tables of the PDF library's crypto dependency that opening a statement never reads (about 4 MB).
            excludes += "/org/bouncycastle/pqc/**"
            excludes += "/org/bouncycastle/x509/CertPathReviewerMessages*"
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
    arg("room.incremental", "true")
    arg("room.generateKotlin", "true")
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.fragment.ktx)
    implementation(libs.androidx.navigation.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.androidx.biometric)
    implementation(libs.okhttp)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.play.services.ads)
    implementation(libs.user.messaging.platform)
    // QR codes for UPI payment requests.
    implementation(libs.zxing.core)
    // Reads the text of bank statement PDFs on the phone (Apache-2.0).
    implementation(libs.pdfbox.android)

    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.androidx.room.testing)
    testImplementation(libs.kotlinx.coroutines.test)

    debugImplementation(libs.androidx.compose.ui.tooling)
}
