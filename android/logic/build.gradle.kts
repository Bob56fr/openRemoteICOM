// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 RF-DIY.COM
// État du poste, sécurité d'émission, réglages à la connexion (CAHIER-DES-CHARGES.md § 6 et § 7). Kotlin pur.
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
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
    api(project(":icomlan"))
    // Repris d'openRemoteTRX (lot L3), à réduire : types du protocole de la station, textes, QR code.
    api(project(":protocol"))
    implementation(libs.serialization.json)
    implementation(libs.zxing.core)
    testImplementation(kotlin("test"))
}

tasks.test {
    useJUnitPlatform()
}

// Essai d'émission sur le vrai poste, SUR CHARGE FICTIVE : gradlew :logic:installDist, puis
// logic/build/install/logic/bin/logic.bat 192.168.1.84 (compte et mot de passe sur l'entrée standard)
application {
    mainClass.set("com.rfdiy.openremotetrxlan.logic.outil.EssaiEmissionKt")
}
