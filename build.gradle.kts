/*
 * Copyright (C) 2026 KnightHat
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kotlin.multiplatform.library)
    // What JitPack builds, every target this machine can build is published
    `maven-publish`
}

group = "me.knighthat"
// A release is a git tag, and JitPack gives its name here. Anything else is not a release.
version = System.getenv("VERSION") ?: "1.0.0-SNAPSHOT"

// The license goes with everything that is published, in the jars and in the POMs
tasks.withType<Jar>().configureEach {
    from(layout.projectDirectory.file("LICENSE")) { into("META-INF") }
}
publishing.publications.withType<MavenPublication>().configureEach {
    pom {
        name = "lyrics"
        description = "Finds and parses synced lyrics (LRC, TTML, LyricsPlus) from Kotlin Multiplatform"
        url = "https://github.com/knighthat/lyrics"
        licenses {
            license {
                name = "The Apache License, Version 2.0"
                url = "https://www.apache.org/licenses/LICENSE-2.0.txt"
            }
        }
        developers {
            developer {
                id = "knighthat"
                name = "KnightHat"
                url = "https://github.com/knighthat"
            }
        }
        scm {
            url = "https://github.com/knighthat/lyrics"
            connection = "scm:git:https://github.com/knighthat/lyrics.git"
        }
    }
}

kotlin {
    android {
        namespace = "me.knighthat.lyrics"
        compileSdk {
            version = release(37) { minorApiLevel = 1 }
        }
        minSdk = libs.versions.minSdk.get().toInt()
        compilerOptions.jvmTarget = JvmTarget.JVM_17

        withHostTest {}
    }
    jvm {
        compilerOptions.jvmTarget = JvmTarget.JVM_17
    }
    // JitPack builds on Linux, where Apple targets publish metadata pointing at jars that are never
    // built, so consumers get 404s. Only JitPack leaves them out. Anyone building this as a
    // submodule, on a Mac or not, still gets them.
    if (System.getenv("JITPACK") != "true") {
        iosArm64()
        iosSimulatorArm64()
        iosX64()
        macosArm64()
        tvosArm64()
        tvosSimulatorArm64()
        watchosArm64()
        watchosDeviceArm64()
        watchosSimulatorArm64()
    }
    linuxX64()
    linuxArm64()
    mingwX64()
    js {
        browser()
        nodejs()
    }
    @OptIn(ExperimentalWasmDsl::class)
    wasmJs {
        browser()
        nodejs()
    }

    sourceSets {
        commonMain.dependencies {
            // The sources are built with the client of the app
            api(libs.ktor.client.core)
            api(libs.kotlinx.coroutines.core)
            api(libs.kreate.common)
            api(libs.okio)
            implementation(libs.kotlinx.serialization.json)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.kotlinx.coroutines.test)
            implementation(libs.ktor.client.mock)
        }
        // Real services, only for the live tests
        jvmTest.dependencies {
            implementation(libs.ktor.client.cio)
        }
    }
}

// Live tests ask the real services, so `jvmTest` skips them and `liveTests` runs only them
tasks.named<Test>("jvmTest") {
    filter.excludeTestsMatching("*LiveTest")
}
tasks.register<Test>("liveTests") {
    description = "Runs the tests that ask the real lyrics services; needs the network"
    group = "verification"

    // The classes jvmTest runs, without running jvmTest itself
    val tests = kotlin.jvm().compilations.getByName("test")
    dependsOn(tests.compileTaskProvider)
    testClassesDirs = tests.output.classesDirs
    classpath = tests.output.allOutputs + tests.runtimeDependencyFiles!!
    useJUnit()
    filter.includeTestsMatching("*LiveTest")
    // The services change, so a passing run says nothing about the next
    outputs.upToDateWhen { false }
}
