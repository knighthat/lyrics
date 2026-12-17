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

plugins {
    alias(libs.plugins.kotlin.multiplatform)
}

kotlin {
    linuxX64 { binaries.executable { entryPoint = "me.knighthat.lyrics.example.main" } }
    mingwX64 { binaries.executable { entryPoint = "me.knighthat.lyrics.example.main" } }
    macosArm64 { binaries.executable { entryPoint = "me.knighthat.lyrics.example.main" } }

    sourceSets {
        commonMain.dependencies {
            implementation(libs.lyrics)
            implementation(libs.kotlinx.coroutines.core)
            implementation(libs.kotlinx.serialization.json)
        }
        // Each system has its own engine; Linux needs libcurl installed
        linuxMain.dependencies { implementation(libs.ktor.client.curl) }
        mingwMain.dependencies { implementation(libs.ktor.client.winhttp) }
        macosMain.dependencies { implementation(libs.ktor.client.darwin) }
    }
}
