import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "app.motioncues"
    compileSdk = 37 // current AndroidX requires it; runtime target stays Android 16

    defaultConfig {
        applicationId = "app.motioncues"
        minSdk = 31 // Android 12
        targetSdk = 36 // Android 16
        versionCode = 103
        versionName = "1.0.3"
    }

    // Release key lives outside the repository (Documents\MotionCues-Keys). Without it the release
    // build is left unsigned; the debug build never needs it.
    val keyProps = Properties()
    val keyFile = File(System.getProperty("user.home"), "Documents/MotionCues-Keys/keystore.properties")
    if (keyFile.isFile) keyFile.inputStream().use { keyProps.load(it) }

    signingConfigs {
        if (keyProps.isNotEmpty()) {
            create("release") {
                storeFile = file(keyProps.getProperty("storeFile"))
                storePassword = keyProps.getProperty("storePassword")
                keyAlias = keyProps.getProperty("keyAlias")
                keyPassword = keyProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfigs.findByName("release")?.let { signingConfig = it }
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
        // Compressed dex: the debug APK stays under the 30 MB limit for sending it in the chat.
        dex { useLegacyPackaging = true }
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.play.services.location)
    debugImplementation(libs.androidx.compose.ui.tooling)
    testImplementation(libs.junit)
}

// Optional host-side rendering, excluded from normal builds and unit tests.
if (providers.gradleProperty("uiAudit").isPresent) {
    android.testOptions.unitTests.isIncludeAndroidResources = true
    android.sourceSets["test"].java.srcDir("../tools/render")
    dependencies { testImplementation("org.robolectric:robolectric:4.16.1") }
    tasks.withType<Test>().configureEach {
        systemProperty("robolectric.dependency.repo.url", "https://repo.maven.apache.org/maven2")
        maxHeapSize = "2g"
    }
}
