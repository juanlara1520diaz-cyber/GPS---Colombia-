// App Android "GPS": mapa, rutas, navegación por voz, búsqueda y descargas, todo sin Internet.
// Se compila en GitHub Actions (build-app.yml); necesita el SDK de Android.
plugins {
    id("com.android.application")
    kotlin("android")
    kotlin("plugin.compose")
    kotlin("plugin.serialization")
}

android {
    namespace = "co.gps.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "co.gps.app"
        minSdk = 26
        targetSdk = 35
        versionCode = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()
        versionName = "0.1.${System.getenv("GITHUB_RUN_NUMBER") ?: "0"}"
        // El OPPO A5m y casi todos los teléfonos actuales son arm64; reduce el tamaño del APK.
        // Con -PabiAll se incluyen todas (para el emulador x86_64 de las pruebas).
        if (!project.hasProperty("abiAll")) ndk { abiFilters += listOf("arm64-v8a") }
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        // Firma fija si el flujo de GitHub entrega la clave (secreto APP_KEYSTORE_BASE64);
        // así cada APK nuevo se instala encima del anterior sin borrar los datos.
        val ks = System.getenv("APP_KEYSTORE_FILE")
        if (ks != null) create("fixed") {
            storeFile = file(ks)
            storePassword = System.getenv("APP_KEYSTORE_PASSWORD")
            keyAlias = System.getenv("APP_KEY_ALIAS")
            keyPassword = System.getenv("APP_KEY_PASSWORD")
        }
    }

    buildTypes {
        debug {
            signingConfigs.findByName("fixed")?.let { signingConfig = it }
        }
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("fixed") ?: signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true }
    androidResources { noCompress += listOf("pbf") }
}

kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

dependencies {
    implementation(project(":core"))

    // Mapa vectorial (BSD-2). Lee PMTiles locales.
    implementation("org.maplibre.gl:android-sdk:13.8.0")
    // Valhalla 3.9.2 compilado para Android (MIT). Debe coincidir con la versión del flujo build-maps.
    implementation("io.github.rallista:valhalla-mobile:0.6.6")
    // valhalla-mobile las trae solo en tiempo de ejecución; el código usa ValhallaConfigBuilder.
    implementation("io.github.rallista:valhalla-models-config:0.6.0")
    implementation("io.github.rallista:valhalla-models:0.6.0")

    implementation(platform("androidx.compose:compose-bom:2025.05.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.0")
    implementation("androidx.lifecycle:lifecycle-service:2.9.0")

    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")

    testImplementation(kotlin("test"))
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation(kotlin("test"))
    androidTestImplementation("androidx.test:rules:1.6.1")
    androidTestImplementation(platform("androidx.compose:compose-bom:2025.05.01"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
