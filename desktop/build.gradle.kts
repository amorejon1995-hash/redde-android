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

// El subconjunto PURO de :core que la app necesita se extrae en tiempo de build (copia
// generada, nunca una copia versionada que pueda derivar): siempre se compila lo que
// :core tiene hoy. R0 extrajo el transporte de chat; la 1.0 añade el cierre completo
// del Dashboard del cliente Android — ServeClient con su estado de autenticación y las
// APIs de superficie (sesiones, kanban, cron, skills, toolsets, archivos, gateway) y el
// chat del Dashboard por WebSocket (HermesServeChat/ServeRpc) — verificado fichero a
// fichero: todos puros (solo kotlin/kotlinx/OkHttp/JDK y paquetes del propio cierre).
val extractCorePure = tasks.register<Sync>("extractCorePure") {
    from("../core/src/main/java/com/onyx/app/data/model") {
        include(
            "CardNote.kt",
            "ChatMessage.kt",
            "ChatRequest.kt",
            "Conversation.kt",
            "Interrupt.kt",
            "OutboxItem.kt",
            "ReplyCards.kt",
            "ReplyCardsMore.kt",
            "ServerConfig.kt",
            "Subagent.kt",
            "TurnMetrics.kt",
        )
    }
    into(layout.buildDirectory.dir("generated/corePure/com/onyx/app/data/model"))
    from("../core/src/main/java/com/onyx/app/data/model/serve") {
        include("BotProfile.kt")
    }
    into(layout.buildDirectory.dir("generated/corePure/com/onyx/app/data/model/serve"))
    from("../core/src/main/java/com/onyx/app/data/model/serve") {
        include("ServeModels.kt")
    }
    into(layout.buildDirectory.dir("generated/corePure/com/onyx/app/data/model/serve"))
    from("../core/src/main/java/com/onyx/app/data/net") {
        include(
            "ChatCompletionsClient.kt",
            "ChatProjects.kt",
            "ChatWire.kt",
            "DashboardAuthState.kt",
            "HermesServeChat.kt",
            "OnyxHttp.kt",
            "ProbeFailure.kt",
            "RpcChannel.kt",
            "ServeActivityRpc.kt",
            "ServeProfilesApi.kt",
            "ServeClient.kt",
            "ServeCookieJar.kt",
            "ServeCronApi.kt",
            "ServeFilesApi.kt",
            "ServeGatewayApi.kt",
            "ServeInterruptRpc.kt",
            "ServeJson.kt",
            "ServeKanbanApi.kt",
            "ServeRpc.kt",
            "ServeRunStop.kt",
            "ServeChannelKey.kt",
            "ServeSessionMessages.kt",
            "ServeSessionsApi.kt",
            "ServeSkillsApi.kt",
            "SessionTranscript.kt",
            "ServeSubagentRpc.kt",
            "ServeToolsetsApi.kt",
            "SseParser.kt",
            "StreamLeak.kt",
            "TransportError.kt",
            "TurnDeparture.kt",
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
    implementation("org.jetbrains.compose.material3:material3:1.13.0")
    implementation("org.jetbrains.compose.foundation:foundation:1.13.0")
    implementation("org.jetbrains.compose.ui:ui:1.13.0")
    implementation(libs.okhttp)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.coroutines.swing)
    testImplementation("junit:junit:4.13.2")
}

tasks.withType<Test> {
    useJUnit()
}

compose.desktop {
    application {
        mainClass = "com.onyx.app.desktop.MainKt"
        nativeDistributions {
            targetFormats(org.jetbrains.compose.desktop.application.dsl.TargetFormat.AppImage)
            packageName = "Redde"
            packageVersion = "1.1.0"
            description = "Redde para Linux 1.1 — paridad idéntica con la app de Mac (diseño, gráficos y funciones)"
            linux {
                iconFile.set(project.file("src/main/resources/redde-icon.png"))
            }
            vendor = "Goosehouse LLC / port de Alfredo"
        }
    }
}
