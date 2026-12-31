import java.util.Properties

import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "app.fuellog"
    compileSdk = 36

    defaultConfig {
        applicationId = "fuellog.mileage"
        minSdk = 24
        targetSdk = 36
        versionCode = 7
        versionName = "1.4.1"
        // -PsideBySide installs as <applicationId>.test, next to the real app, for trying a build on demo data.
        if (project.hasProperty("sideBySide")) applicationIdSuffix = ".test"
        // Where the app looks for a newer version. Empty means GitHub; only debug builds may point elsewhere, for testing.
        buildConfigField("String", "UPDATE_FROM", "\"\"")
        manifestPlaceholders["cleartext"] = "false"
    }

    // Release signing comes from keystore.properties (never committed). Without it, release builds are unsigned.
    val keystoreFile = rootProject.file("keystore.properties")
    if (keystoreFile.exists()) {
        val props = Properties().apply { keystoreFile.inputStream().use { load(it) } }
        signingConfigs {
            create("release") {
                storeFile = rootProject.file(props.getProperty("storeFile"))
                storePassword = props.getProperty("storePassword")
                keyAlias = props.getProperty("keyAlias")
                keyPassword = props.getProperty("keyPassword")
            }
        }
        buildTypes.getByName("release").signingConfig = signingConfigs.getByName("release")
    } else if (project.hasProperty("signWithDebugKey")) {
        // For testing a release build on a device before the real key exists: ./gradlew assembleRelease -PsignWithDebugKey
        buildTypes.getByName("release").signingConfig = signingConfigs.getByName("debug")
    }

    // Lets Android 13+ list the app's languages in the system's per-app language settings.
    androidResources { generateLocaleConfig = true }

    // The in-app language switch needs every language inside the install, so don't let Play split them out.
    bundle { language { enableSplit = false } }

    buildTypes {
        debug {
            // Testing the update pop-up: -PupdateFrom=http://localhost:8000/latest.json looks there instead of GitHub,
            // and -PnameSuffix=.1 makes a build that calls itself newer (1.4.0.1).
            (project.findProperty("updateFrom") as String?)?.let {
                buildConfigField("String", "UPDATE_FROM", "\"$it\"")
                manifestPlaceholders["cleartext"] = "true"
            }
            (project.findProperty("nameSuffix") as String?)?.let { versionNameSuffix = it }
        }
        release {
            isMinifyEnabled = true
            vcsInfo.include = false
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    // Anyone, F-Droid included, can rebuild the released app exactly, so nothing extra goes into it.
    dependenciesInfo { includeInApk = false }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        isCoreLibraryDesugaringEnabled = true
    }
    buildFeatures { compose = true; buildConfig = true }
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons.core)
    debugImplementation(libs.compose.ui.tooling)
    implementation(libs.androidx.work.runtime)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.androidx.documentfile)
    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)
    coreLibraryDesugaring(libs.desugar.jdk.libs)
    testImplementation(libs.junit)
}
