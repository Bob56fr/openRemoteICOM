// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 RF-DIY.COM
// Protocole réseau Icom (RS-BA1) en Kotlin pur, écrit d'après docs/protocole-icom-lan.md.
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
    application
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

dependencies {
    testImplementation(kotlin("test"))
}

tasks.test {
    useJUnitPlatform()
}

// Essai contre le vrai poste, en réception seule : compte et mot de passe lus sur l'entrée standard.
// gradlew :icomlan:installDist, puis icomlan/build/install/icomlan/bin/icomlan.bat 192.168.1.84
application {
    mainClass.set("com.rfdiy.openremotetrxlan.icomlan.outil.SondeKt")
}
