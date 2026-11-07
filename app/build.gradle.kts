plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
}

android {
    namespace = "com.rahulgorai.navbike"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.rahulgorai.navbike"
        minSdk = 30
        targetSdk = 37
        versionCode = 3
        versionName = "2.1"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            // The build to actually ride with: R8-shrunk, optimised and not debuggable.
            // A debuggable app is barely AOT-compiled, which is what made the debug build feel
            // sluggish to tap and type in even though scrolling stayed smooth.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            // Personal sideloaded app: sign with the debug key so it installs over the debug
            // build and keeps its settings. Swap for a real keystore before sharing it.
            signingConfig = signingConfigs.getByName("debug")
        }
        debug {
            // Installs next to the release app as its own "Nav Bike Debug", so testing never
            // means uninstalling (and losing the settings of) the one you ride with.
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
    }
    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.material.icons.extended)
    implementation(libs.androidx.navigation.compose)
    debugImplementation(libs.androidx.ui.tooling)
    testImplementation(libs.junit)
}
