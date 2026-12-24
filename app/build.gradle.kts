plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
android {
    namespace = "app.seventeen"
    compileSdk = 34
    defaultConfig {
        applicationId = "app.inknotes"
        minSdk = 26
        targetSdk = 34
        versionCode = 1
        versionName = "1.0"
    }
    // A fixed test key (not the Play Store key) so each test build installs over the last one.
    signingConfigs {
        create("test") { storeFile = rootProject.file("ci/test.keystore"); storePassword = "seventeen-test"; keyAlias = "test"; keyPassword = "seventeen-test" }
        // the real upload key for the Play Store: only used when the four SEVENTEEN_UPLOAD_* secrets are present (set once in GitHub, never in the code)
        val ks = System.getenv("SEVENTEEN_UPLOAD_KEYSTORE")
        if (ks != null && file(ks).exists()) create("upload") { storeFile = file(ks); storePassword = System.getenv("SEVENTEEN_UPLOAD_STORE_PASS"); keyAlias = System.getenv("SEVENTEEN_UPLOAD_KEY_ALIAS"); keyPassword = System.getenv("SEVENTEEN_UPLOAD_KEY_PASS") }
    }
    buildTypes {
        // everything the app does not use is left out and the rest is optimised, so it opens faster (build with -Pplain to compare)
        release { isMinifyEnabled = !project.hasProperty("plain"); isShrinkResources = !project.hasProperty("plain"); proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "keep.pro"); isDebuggable = false; signingConfig = signingConfigs.findByName("upload") ?: signingConfigs.getByName("test") }
        debug { signingConfig = signingConfigs.getByName("test") }
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true }
    testOptions { unitTests.isReturnDefaultValues = true; unitTests.isIncludeAndroidResources = true; unitTests.all { it.testLogging { exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL; events("passed", "failed"); showStandardStreams = true } } }
    composeOptions { kotlinCompilerExtensionVersion = "1.5.14" }
}
dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.profileinstaller:profileinstaller:1.3.1")
    implementation("androidx.activity:activity-compose:1.9.0")
    implementation(platform("androidx.compose:compose-bom:2024.06.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.13")
    testImplementation("androidx.test:core:1.5.0")
}
