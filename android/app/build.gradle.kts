plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "io.github.brettviren.tenday"
    compileSdk = 34

    defaultConfig {
        applicationId = "io.github.brettviren.tenday"
        minSdk = 30
        targetSdk = 34
        versionCode = 1
        versionName = "1.0"
    }

    // The app shows the web page itself, straight from the repository.
    sourceSets["main"].assets.srcDir("../../docs")

    // The release script provides the key. Without it the release APK is left unsigned.
    val keystore: String? = System.getenv("TENDAY_KEYSTORE")
    if (keystore != null) {
        signingConfigs.create("release") {
            storeFile = file(keystore)
            storePassword = System.getenv("TENDAY_KEYSTORE_PASSWORD")
            keyAlias = "tenday"
            keyPassword = storePassword
        }
    }

    buildTypes {
        release { signingConfig = signingConfigs.findByName("release") }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }

    testOptions.unitTests {
        isIncludeAndroidResources = true
        all {
            it.systemProperty("robolectric.graphicsMode", "NATIVE")
            it.maxParallelForks = 4 // one for each test class
        }
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.14.1")
}
