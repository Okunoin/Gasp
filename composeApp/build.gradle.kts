plugins {
    alias(libs.plugins.ksp)
    alias(libs.plugins.room)
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.compose.compiler)
}

kotlin {
    jvm("desktop")
    jvmToolchain(17)
    sourceSets {
        commonMain.dependencies {
            implementation(compose.runtime)
            implementation(compose.foundation)
            implementation(libs.room.runtime)
            implementation(libs.sqlite.bundled)
            implementation(libs.coroutines.core)
            implementation(libs.serialization.json)
        }
        commonTest.dependencies { implementation(kotlin("test")) }
        val desktopMain by getting { dependencies { implementation(compose.desktop.currentOs); implementation(libs.coroutines.swing) } }
        val desktopTest by getting { dependencies { implementation(libs.compose.ui.test) } }
    }
}

compose.desktop {
    application { mainClass = "com.gasp.MainKt" }
}

room { schemaDirectory("$projectDir/schemas") }
dependencies { add("kspDesktop", libs.room.compiler) }
