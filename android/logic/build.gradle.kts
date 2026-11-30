// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 RF-DIY.COM
// État du poste, sécurité d'émission, réglages à la connexion (CAHIER-DES-CHARGES.md § 6 et § 7). Kotlin pur.
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

dependencies {
    api(project(":icomlan"))
    testImplementation(kotlin("test"))
}

tasks.test {
    useJUnitPlatform()
}
