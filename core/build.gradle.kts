// Lógica de navegación sin dependencias de Android: geometría, lectura de rutas
// de Valhalla, progreso sobre la ruta, detección de desvío, avisos de voz,
// nomenclatura de direcciones y manifiesto de mapas.
plugins {
    `java-library`
    kotlin("jvm")
    kotlin("plugin.serialization")
}

// Bytecode Java 17 (lo que usa Android), compilable con cualquier JDK >= 17.
java { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

dependencies {
    api("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")
    testImplementation(kotlin("test"))
    testImplementation("org.junit.jupiter:junit-jupiter:5.13.4")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.test {
    useJUnitPlatform()
    testLogging { events("failed"); exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
}
