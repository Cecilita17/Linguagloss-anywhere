plugins {
    id("org.jetbrains.kotlin.jvm")
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    api("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2")
    // Pinyin local (datos dentro del jar; sin red). Los polífonos se resuelven con reglas y frases propias.
    implementation("com.belerweb:pinyin4j:2.5.1")

    testImplementation(kotlin("test"))
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")
}

tasks.test {
    useJUnit()
    // Los tests de privacidad inspeccionan el código fuente de :app.
    systemProperty("project.root", rootProject.projectDir.absolutePath)
    testLogging { events("passed", "failed", "skipped"); showStandardStreams = false }
}
