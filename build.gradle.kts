import java.nio.file.Files

plugins {
    java
    kotlin("jvm") version "2.3.0"
    id("net.fabricmc.fabric-loom") version "1.19-SNAPSHOT"
}

val kuraVersion = Regex("""const val VERSION\s*=\s*"[vV]?([^"]+)"""")
    .find(file("src/main/kotlin/dev/dyzjct/kura/Kura.kt").readText())
    ?.groupValues?.get(1)
    ?: error("Unable to read VERSION from Kura.kt")

version = "V$kuraVersion"

base {
    archivesName.set("OpenKura")
}

allprojects {
    providers.gradleProperty("kuraBuildRoot").orNull?.let { directory ->
        layout.buildDirectory.set(rootProject.file(directory).resolve(name))
    }
}

repositories {
    mavenLocal()
    mavenCentral()
}

val library = configurations.create("library")
configurations.implementation.get().extendsFrom(library)

dependencies {
    minecraft("com.mojang:minecraft:${property("minecraft_version")}")

    implementation("net.fabricmc:fabric-loader:${property("loader_version")}")
    implementation("net.fabricmc.fabric-api:fabric-api:${property("fabric_version")}")

    library(kotlin("stdlib"))
    library("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.1")
}

loom {
    accessWidenerPath.assign(file("src/main/resources/kura.accesswidener"))
}

kotlin {
    jvmToolchain(25)
    sourceSets.named("main") {
        kotlin.exclude(
            "**/AutoDupe.kt", "**/Clip.kt",
            "**/HitboxDesync.kt", "**/DisablerManager.kt",
            "**/AntiHunger.kt"
        )
    }
}

tasks {
    compileJava {
        options.encoding = "UTF-8"
        options.release.set(25)
    }

    compileKotlin {
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_25)
            languageVersion.set(org.jetbrains.kotlin.gradle.dsl.KotlinVersion.KOTLIN_2_3)
            apiVersion.set(org.jetbrains.kotlin.gradle.dsl.KotlinVersion.KOTLIN_2_3)
            freeCompilerArgs.addAll(
                "-opt-in=kotlin.RequiresOptIn",
                "-opt-in=kotlin.contracts.ExperimentalContracts",
                "-Xlambdas=indy",
                "-Xjvm-default=all",
                "-Xbackend-threads=0",
                "-Xno-source-debug-extension"
            )
        }
    }

    processResources {
        inputs.property("version", project.version)
        filesMatching("fabric.mod.json") {
            expand("version" to project.version)
        }
    }

    jar {
        duplicatesStrategy = DuplicatesStrategy.EXCLUDE
        doFirst {
            Files.deleteIfExists(archiveFile.get().asFile.toPath())
        }

        from(
            library.map {
                if (it.isDirectory) {
                    it
                } else {
                    zipTree(it)
                }
            }
        )

        exclude("META-INF/*.RSA", "META-INF/*.DSA", "META-INF/*.SF", "**/* *.class", "**/* *.json")
    }
}
