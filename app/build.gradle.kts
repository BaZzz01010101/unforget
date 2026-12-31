plugins {
    id("com.android.application") version "8.13.2"
    id("org.jetbrains.kotlin.android") version "2.2.21"
}

android {
    buildFeatures { buildConfig = true }
    namespace = "io.github.bazzz01010101.unforget"
    compileSdk = 36
    bundle.language.enableSplit = false
    buildToolsVersion = "36.0.0"

    defaultConfig {
        applicationId = "io.github.bazzz01010101.unforget"
        minSdk = 30
        targetSdk = 36
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        versionCode = 51
        versionName = "0.2.5"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

// APKs are named Unforget-<version>-<build type>.apk, e.g. Unforget-0.1.7-debug.apk.
base {
    archivesName.set("Unforget-${android.defaultConfig.versionName}")
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    implementation("androidx.core:core:1.15.0")
    implementation("androidx.viewpager:viewpager:1.1.0")
    implementation("com.google.android.gms:play-services-auth:21.4.0")
    testImplementation("org.json:json:20240303")
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
}
