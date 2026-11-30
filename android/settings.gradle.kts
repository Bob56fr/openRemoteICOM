// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 RF-DIY.COM
// Application Android openRemoteTRXlan : CAHIER-DES-CHARGES.md
pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}
rootProject.name = "openRemoteTRXlan"
// Kotlin pur, testé sur PC : protocole réseau Icom (RS-BA1), CI-V, faux poste (:icomlan) ; état du poste et
// sécurité d'émission (:logic).
include(":icomlan", ":protocol", ":logic")
// Android : service, son, Android Auto (:core) ; écrans repris d'openRemoteTRX (:app).
include(":core", ":app")
