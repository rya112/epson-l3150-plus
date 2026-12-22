plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

val keystorePath: String? = System.getenv("L3150PLUS_KEYSTORE")

android {
    namespace = "io.github.rya112.l3150plus"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "io.github.rya112.l3150plus"
        minSdk = 28
        targetSdk = 36
        versionCode = 7
        versionName = "0.3.2"
    }

    signingConfigs {
        if (keystorePath != null) {
            create("release") {
                storeFile = file(keystorePath)
                storePassword = System.getenv("L3150PLUS_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("L3150PLUS_KEY_ALIAS")
                keyPassword = System.getenv("L3150PLUS_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            signingConfig = signingConfigs.findByName("release")
        }
    }

    buildFeatures {
        compose = true
    }

    testOptions {
        // The engine tests run without a device; android.util.Log does nothing there.
        unitTests.isReturnDefaultValues = true
    }

    lint {
        abortOnError = true
        textReport = true
    }
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    implementation(project(":core"))
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.compose.icons)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.viewmodel)
    implementation(libs.lifecycle.runtime)
    implementation(libs.core.ktx)
    implementation(libs.coroutines.android)
    testImplementation(libs.kotlin.test)
}
