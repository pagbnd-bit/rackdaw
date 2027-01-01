plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}
android {
    namespace = "org.rackdaw.app"
    compileSdk = 35
    defaultConfig {
        applicationId = "org.rackdaw.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 23
        versionName = "0.0.23"
        externalNativeBuild { cmake {
            arguments += listOf("-DANDROID_STL=c++_shared", "-DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON")
        } }
    }
    // GitHub Actions provides these; local builds keep Android Studio's debug key.
    System.getenv("SIGNING_KEYSTORE")?.let { path ->
        val key = signingConfigs.create("shared") {
            storeFile = file(path); storePassword = System.getenv("SIGNING_PASSWORD")
            keyAlias = "rackdaw"; keyPassword = System.getenv("SIGNING_PASSWORD")
        }
        buildTypes.getByName("debug").signingConfig = key
    }
    externalNativeBuild { cmake { path = file("src/main/cpp/CMakeLists.txt") } }
    buildFeatures { compose = true; prefab = true }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
}
dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.animation:animation")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("com.google.oboe:oboe:1.9.3")
}
