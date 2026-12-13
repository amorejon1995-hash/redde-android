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
        // 21: es el JDK con el que se construye y el runtime que jpackage empaqueta;
        // el módulo es solo de escritorio (Android sigue en 17 en sus propios módulos).
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_21)
    }
}

// El subconjunto PURO de :core que R0 necesita se extrae en tiempo de build (copia
// generada, nunca una copia versionada que pueda derivar): siempre se compila lo que
// :core tiene hoy. Es el subconjunto cerrado del transporte de chat: los modelos del
// chat, el cliente SSE y sus tipos — verificado fichero a fichero en la fase F0/R0.
val extractCorePure = tasks.register<Sync>("extractCorePure") {
    from("../core/src/main/java/com/onyx/app/data/model") {
        include(
            "ChatMessage.kt",
            "ChatRequest.kt",
            "Interrupt.kt",
            "ReplyCards.kt",
            "ReplyCardsMore.kt",
            "ServerConfig.kt",
            "Subagent.kt",
            "TurnMetrics.kt",
        )
    }
    into(layout.buildDirectory.dir("generated/corePure/com/onyx/app/data/model"))
    from("../core/src/main/java/com/onyx/app/data/net") {
        include(
            "ChatCompletionsClient.kt",
            "ChatWire.kt",
            "OnyxHttp.kt",
            "ProbeFailure.kt",
            "ServeJson.kt",
            "SseParser.kt",
            "StreamLeak.kt",
            "TransportError.kt",
            "TurnEvent.kt",
        )
    }
    into(layout.buildDirectory.dir("generated/corePure/com/onyx/app/data/net"))
}

sourceSets {
    named("main") {
        kotlin {
            srcDirs(
                "src/main/kotlin",
                "../core/src/main/java/com/onyx/app/localization",
                layout.buildDirectory.dir("generated/corePure"),
            )
        }
    }
}

tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>().configureEach {
    dependsOn(extractCorePure)
}

dependencies {
    implementation("org.jetbrains.compose.desktop:desktop-jvm-linux-x64:1.13.0")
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
