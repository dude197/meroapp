import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.net.URI

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.serialization")
    id("org.jetbrains.kotlin.plugin.compose")
}

val releaseApi = providers.environmentVariable("MERO_API_URL").orNull.orEmpty().trimEnd('/')
val signingPath = providers.environmentVariable("MERO_KEYSTORE").orNull
val signingAlias = providers.environmentVariable("MERO_KEY_ALIAS").orNull
val storePass = providers.environmentVariable("MERO_STORE_PASSWORD").orNull
val keyPass = providers.environmentVariable("MERO_KEY_PASSWORD").orNull
val signingReady = listOf(signingPath, signingAlias, storePass, keyPass).all { !it.isNullOrBlank() }
val previewUnsigned = providers.gradleProperty("meroUnsigned").orNull == "true"

android {
    namespace = "app.mero"
    compileSdk = 36

    defaultConfig {
        applicationId = "app.mero"
        minSdk = 26
        targetSdk = 36
        versionCode = 2
        versionName = "1.0.1"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        manifestPlaceholders["allowHttp"] = "false"
    }

    signingConfigs {
        if (signingReady && !previewUnsigned) create("storeRelease") {
            storeFile = file(requireNotNull(signingPath))
            storePassword = storePass
            keyAlias = signingAlias
            keyPassword = keyPass
        }
    }

    buildTypes {
        debug {
            manifestPlaceholders["allowHttp"] = "true"
            val debugApi = project.findProperty("API_BASE_URL") ?: "http://10.0.2.2:8080/api/v1"
            buildConfigField("String", "API_BASE_URL", "\"$debugApi\"")
        }
        release {
            buildConfigField("String", "API_BASE_URL", "\"$releaseApi\"")
            if (signingReady && !previewUnsigned) signingConfig = signingConfigs.getByName("storeRelease")
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlin {
        compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
    }

    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
}

val checkReleaseSettings by tasks.registering {
    val api = releaseApi
    val signed = signingReady || previewUnsigned
    doLast {
        val url = URI(api)
        require(url.scheme == "https" && url.host != null && url.host !in setOf("localhost", "10.0.2.2", "127.0.0.1") &&
            url.path == "/api/v1" && url.userInfo == null && url.query == null && url.fragment == null) {
            "Set MERO_API_URL to the deployed HTTPS endpoint ending in /api/v1"
        }
        require(signed) { "Configure MERO_KEYSTORE, MERO_KEY_ALIAS, MERO_STORE_PASSWORD and MERO_KEY_PASSWORD" }
    }
}
tasks.matching { it.name == "preReleaseBuild" }.configureEach { dependsOn(checkReleaseSettings) }

dependencies {
    val ktorVersion = "3.2.3"
    implementation(platform("androidx.compose:compose-bom:2024.10.01"))
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.security:security-crypto:1.1.0-alpha06")
    implementation("androidx.core:core-splashscreen:1.0.1")
    implementation("com.google.android.gms:play-services-location:21.3.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("io.coil-kt:coil:2.7.0")
    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("io.ktor:ktor-client-core:$ktorVersion")
    implementation("io.ktor:ktor-client-okhttp:$ktorVersion")
    implementation("io.ktor:ktor-client-content-negotiation:$ktorVersion")
    implementation("io.ktor:ktor-serialization-kotlinx-json:$ktorVersion")
    implementation("org.osmdroid:osmdroid-android:6.1.20")
    // The default 13.8.0 artifact requires Vulkan, which some devices and emulators lack.
    implementation("org.maplibre.gl:android-sdk-opengl:13.8.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")
}
