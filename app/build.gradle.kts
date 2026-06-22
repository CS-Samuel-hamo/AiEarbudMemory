import org.gradle.api.tasks.testing.Test

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.kapt")
}

val releaseStoreFile = providers.gradleProperty("AEM_RELEASE_STORE_FILE")
    .orElse(providers.environmentVariable("AEM_RELEASE_STORE_FILE"))
    .orNull
val releaseStorePassword = providers.gradleProperty("AEM_RELEASE_STORE_PASSWORD")
    .orElse(providers.environmentVariable("AEM_RELEASE_STORE_PASSWORD"))
    .orNull
val releaseKeyAlias = providers.gradleProperty("AEM_RELEASE_KEY_ALIAS")
    .orElse(providers.environmentVariable("AEM_RELEASE_KEY_ALIAS"))
    .orNull
val releaseKeyPassword = providers.gradleProperty("AEM_RELEASE_KEY_PASSWORD")
    .orElse(providers.environmentVariable("AEM_RELEASE_KEY_PASSWORD"))
    .orNull
val licensePublicKeyBase64 = providers.gradleProperty("AEM_LICENSE_PUBLIC_KEY_BASE64")
    .orElse(providers.environmentVariable("AEM_LICENSE_PUBLIC_KEY_BASE64"))
    .orNull
val releaseSigningConfigured = listOf(
    releaseStoreFile,
    releaseStorePassword,
    releaseKeyAlias,
    releaseKeyPassword
).all { !it.isNullOrBlank() }

android {
    namespace = "com.aiearbudmemory"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.aiearbudmemory"
        minSdk = 26
        targetSdk = 36
        versionCode = 2
        versionName = "0.1.0-beta.1"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        buildConfigField("Boolean", "MOCK_MODE_DEFAULT", "true")
        ndk {
            abiFilters += listOf("arm64-v8a")
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    signingConfigs {
        create("release") {
            if (releaseSigningConfigured) {
                storeFile = file(requireNotNull(releaseStoreFile))
                storePassword = requireNotNull(releaseStorePassword)
                keyAlias = requireNotNull(releaseKeyAlias)
                keyPassword = requireNotNull(releaseKeyPassword)
            }
        }
    }

    buildTypes {
        debug {
            buildConfigField("String", "BUILD_CHANNEL", "\"debug\"")
            buildConfigField("Boolean", "RELEASE_SIGNING_CONFIGURED", "false")
            buildConfigField("String", "LICENSE_PUBLIC_KEY_BASE64", "\"${licensePublicKeyBase64.orEmpty()}\"")
        }
        release {
            isMinifyEnabled = false
            buildConfigField("String", "BUILD_CHANNEL", "\"release\"")
            buildConfigField("Boolean", "RELEASE_SIGNING_CONFIGURED", releaseSigningConfigured.toString())
            buildConfigField("String", "LICENSE_PUBLIC_KEY_BASE64", "\"${licensePublicKeyBase64.orEmpty()}\"")
            if (releaseSigningConfigured) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    composeOptions {
        kotlinCompilerExtensionVersion = "1.5.14"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
        }
    }

    androidResources {
        noCompress += listOf("onnx", "onnx_data", "fst", "txt", "json")
    }

    sourceSets {
        getByName("test").assets.srcDir("$projectDir/schemas")
        getByName("androidTest").assets.srcDir("$projectDir/schemas")
    }

    packaging {
        jniLibs {
            pickFirsts += listOf("**/libonnxruntime.so")
        }
    }
}

kapt {
    arguments {
        arg("room.schemaLocation", "$projectDir/schemas")
        arg("room.incremental", "true")
    }
}

tasks.withType<Test>().configureEach {
    maxParallelForks = 1
    maxHeapSize = "512m"
    jvmArgs("-XX:+UseSerialGC", "-Xshare:off")
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.06.00")
    implementation(composeBom)
    androidTestImplementation(composeBom)
    androidTestImplementation("androidx.test.ext:junit:1.1.5")

    implementation("androidx.activity:activity-compose:1.9.0")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.runtime:runtime")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.datastore:datastore-preferences:1.1.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.3")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.3")
    implementation("androidx.room:room-ktx:2.6.1")
    implementation("androidx.room:room-runtime:2.6.1")
    implementation(files("libs/sherpa-onnx-1.13.3.aar"))
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.24.3")
    implementation("com.tom-roush:pdfbox-android:2.0.27.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")

    kapt("androidx.room:room-compiler:2.6.1")

    debugImplementation("androidx.compose.ui:ui-tooling")

    testImplementation("androidx.room:room-testing:2.6.1")
    testImplementation("androidx.test:core:1.5.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.8.1")
    testImplementation("org.robolectric:robolectric:4.12.2")
}

