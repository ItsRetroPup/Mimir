import java.io.FileInputStream
import java.util.Properties

plugins {
    id("com.android.application")
    id("com.chaquo.python")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val keystoreProperties = Properties()
val keystorePropertiesFile = rootProject.file("keystore.properties")
if (keystorePropertiesFile.exists()) {
    keystoreProperties.load(FileInputStream(keystorePropertiesFile))
}

android {
    namespace = "pup.app.mimir"
    compileSdk = 35

    defaultConfig {
        applicationId = "pup.app.mimir"
        minSdk = 29
        targetSdk = 35
        versionCode = 17
        versionName = property("mimirVersion").toString()
        manifestPlaceholders["appLabel"] = "Mimir"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        ndk {
            // The bundled converter executables and Python dependencies are ARM64-only.
            abiFilters += "arm64-v8a"
        }
    }
    
    signingConfigs {
        // Only set up release signing when keystore.properties exists, so debug builds,
        // fresh clones and CI can still build without the release keys.
        if (keystorePropertiesFile.exists()) {
            create("release") {
                storeFile = rootProject.file(keystoreProperties["storeFile"] as String)
                storePassword = keystoreProperties["storePassword"] as String
                keyAlias = keystoreProperties["keyAlias"] as String
                keyPassword = keystoreProperties["keyPassword"] as String
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-library-test"
            manifestPlaceholders["appLabel"] = "Mimir Test"
        }
        release {
            // Without keystore.properties the release build is left unsigned.
            signingConfig = signingConfigs.findByName("release")
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }

    bundle {
        language {
            // Ship every translation, so a language picked inside Mimir is always installed.
            enableSplit = false
        }
    }

    packaging {
        jniLibs {
            // CHDMan is launched as a process from nativeLibraryDir, so its executable must be extracted.
            useLegacyPackaging = true
        }
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
            merges += setOf("META-INF/LICENSE.txt", "META-INF/NOTICE.txt")
        }
    }
}

kotlin {
    compilerOptions {
        // Same target the old kotlinOptions block set; that block is an error from Kotlin 2.2.
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

chaquopy {
    defaultConfig {
        // Python 3.13 provides current Android wheels and supports 16 KiB page-size devices.
        version = "3.13"
        pip {
            install("nsz==5.0.0")
            install("zstandard==0.23.0")
            install("pycryptodome==3.21.0")
        }
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")

    // Shared domain code from the Mimir-Desktop repo (see settings.gradle.kts).
    implementation(project(":core"))

    implementation("androidx.core:core-ktx:1.13.1")
    // Per-app language: stores the choice and applies it on Android 10-12 as well as 13+.
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.activity:activity-compose:1.9.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.3")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.3")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.8.3")
    implementation("androidx.documentfile:documentfile:1.0.1")
    implementation("com.google.android.material:material:1.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")

    implementation(composeBom)
    androidTestImplementation(composeBom)
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("junit:junit:4.13.2")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    debugImplementation("androidx.compose.ui:ui-tooling")
    debugImplementation("androidx.compose.ui:ui-test-manifest")

    implementation("org.apache.commons:commons-compress:1.27.1")
    implementation("org.tukaani:xz:1.10")

    testImplementation("junit:junit:4.13.2")
}
