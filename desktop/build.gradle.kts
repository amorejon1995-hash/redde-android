// Redde para Linux — módulo :desktop (R0, proyecto redde-linux).
//
// App de escritorio JVM con Compose Multiplatform Desktop 1.13.0 sobre Kotlin 2.4.20
// (las versiones que la fase F0 fijó: ver ~/workspace/redde-linux/viabilidad.md §C/§E).
//
// Reutilización de :core SIN tocar Android: este módulo no depende de la librería AGP
// :core (una librería Android no la puede consumir un módulo JVM), sino que COMPILA
// directamente el subconjunto PURO de :core — los paquetes data/model y localization
// completos y los ficheros puros de data/net que el chat necesita — desde sus fuentes.
// Las fuentes de :core no se modifican: la batería de Android compila y prueba lo mismo
// de siempre, y este módulo solo lee esos ficheros. Los únicos ficheros excluidos del
// subconjunto son los que arrastran dependencias fuera del subconjunto (cron/goals del
// lado Dashboard), que R0 no usa.
plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.jetbrains.compose)
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

sourceSets {
    named("main") {
        kotlin {
            srcDirs(
                "src/main/kotlin",
                "../core/src/main/java/com/onyx/app/data/model",
                "../core/src/main/java/com/onyx/app/localization",
            )
            srcDir("../core/src/main/java/com/onyx/app/data/net") {
                include(
                    "ChatCompletionsClient.kt",
                    "ChatWire.kt",
                    "OnyxHttp.kt",
                    "ServeJson.kt",
                    "TransportError.kt",
                    "TurnEvent.kt",
                )
            }
            exclude(
                // Arrastran tipos de cron/goals del Dashboard que R0 no porta.
                "**/CronTime.kt",
                "**/DailyJob.kt",
                "**/GoalReport.kt",
                "**/TodayList.kt",
            )
        }
    }
}

dependencies {
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation(compose.foundation)
    implementation(compose.ui)
    implementation(libs.okhttp)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.coroutines.swing)
}

compose.desktop {
    application {
        mainClass = "com.onyx.app.desktop.MainKt"
        nativeDistributions {
            targetFormats(org.jetbrains.compose.desktop.application.dsl.TargetFormat.AppImage)
            packageName = "Redde"
            packageVersion = "0.1.0"
            description = "Redde para Linux — paridad con la app de Mac (R0)"
            vendor = "Goosehouse LLC / port de Alfredo"
        }
    }
}
