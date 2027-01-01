plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}
android {
    namespace = "kz.naman.alkopoisk"
    compileSdk = 36
    defaultConfig {
        applicationId = "kz.naman.alkopoisk"
        minSdk = 26
        targetSdk = 36
        versionCode = (System.getenv("GITHUB_RUN_NUMBER")?.toInt() ?: 0) + 1
        versionName = "1.0.$versionCode"
        buildConfigField("String", "UPDATES", "\"https://api.github.com/repos/rusnaman-sys/alkopoisk/releases/latest\"")
    }
    signingConfigs {
        // Одноразовый открытый ключ для тестовых сборок (пакет .test). Основной ключ, release.jks, здесь не используется
        create("test") {
            storeFile = rootProject.file("keystore/test.jks")
            storePassword = "android"; keyAlias = "androiddebugkey"; keyPassword = "android"
        }
    }
    buildTypes {
        debug {
            applicationIdSuffix = ".preview"
            versionNameSuffix = "-preview"
        }
        release {
            applicationIdSuffix = ".test"
            signingConfig = signingConfigs.getByName("test")
            // Библиотеки ML Kit весят больше всего остального: телефонам хватает ARM, x86 нужен только эмулятору (сборка debug)
            ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
        }
        // Для Google Play: основной пакет и никаких обновлений мимо магазина. Собирать bundlePlay
        create("play") {
            initWith(getByName("release"))
            applicationIdSuffix = null
            buildConfigField("String", "UPDATES", "\"\"")
            matchingFallbacks += "release"
        }
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true; buildConfig = true }
    // Нативные библиотеки в APK сжаты: обновление качается целиком, размер скачивания важнее
    packaging { jniLibs { useLegacyPackaging = true } }
    testOptions { unitTests.isReturnDefaultValues = true; unitTests.isIncludeAndroidResources = true }
}
tasks.withType<Test> { systemProperty("live", System.getProperty("live") ?: ""); System.getenv("ROBO_REPO")?.let { systemProperty("robolectric.dependency.repo.url", it) }; testLogging.showStandardStreams = true }
dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.9.0")
    implementation("com.google.mlkit:text-recognition:16.0.1")
    implementation("com.google.mlkit:barcode-scanning:17.3.0")
    implementation("androidx.camera:camera-camera2:1.4.2")
    implementation("androidx.camera:camera-lifecycle:1.4.2")
    implementation("androidx.camera:camera-view:1.4.2")
    implementation("androidx.work:work-runtime-ktx:2.9.1")
    implementation(project(":core"))
    implementation("io.coil-kt:coil-compose:2.7.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.14.1")
    testImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
    testImplementation("org.json:json:20240303")
}
