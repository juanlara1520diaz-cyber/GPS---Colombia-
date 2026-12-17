// El plugin de Android solo se carga si hay SDK (ver settings.gradle.kts): así el
// núcleo en Kotlin puro se compila y prueba en cualquier máquina con Java.
buildscript {
    val hasAndroidSdk = System.getenv("ANDROID_HOME") != null || System.getenv("ANDROID_SDK_ROOT") != null ||
        file("local.properties").let { it.exists() && it.readText().contains("sdk.dir") }
    repositories {
        google()
        mavenCentral()
    }
    dependencies {
        if (hasAndroidSdk) classpath("com.android.tools.build:gradle:8.11.1")
    }
}

plugins {
    kotlin("jvm") version "2.2.10" apply false
    kotlin("android") version "2.2.10" apply false
    kotlin("plugin.compose") version "2.2.10" apply false
    kotlin("plugin.serialization") version "2.2.10" apply false
}
