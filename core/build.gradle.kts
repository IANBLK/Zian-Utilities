plugins {
    kotlin("jvm")
}

kotlin {
    jvmToolchain(21)
    // API 2.2: runs on Kotlin for Forge 5.10+ even though we compile with Kotlin 2.4.
    compilerOptions { apiVersion.set(org.jetbrains.kotlin.gradle.dsl.KotlinVersion.KOTLIN_2_2); languageVersion.set(org.jetbrains.kotlin.gradle.dsl.KotlinVersion.KOTLIN_2_2) }
}

dependencies {
    testImplementation(kotlin("test"))
}

tasks.test {
    useJUnitPlatform()
    if (System.getProperty("os.name").lowercase().contains("windows")) systemProperty("junit.jupiter.tempdir.cleanup.mode.default", "NEVER")
}

tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>().configureEach {
    compilerOptions {
        freeCompilerArgs.add("-Xjsr305=strict")
    }
}

repositories {
    mavenCentral()
    maven("https://cursemaven.com") { content { includeGroup("curse.maven") } }
}
dependencies { testRuntimeOnly("curse.maven:zian-core-1883399:10400519") }
