package com.gasp

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState

fun main(args: Array<String>) = application {
    Window(onCloseRequest = ::exitApplication, title = "Gasp", state = rememberWindowState(width = 1280.dp, height = 720.dp)) {
        val model = remember { CollectionModel(persistSettings = "--smoke-test" !in args) }
        DisposableEffect(model) { onDispose { model.close() } }
        CollectionApp(model)
        if ("--smoke-test" in args) {
            LaunchedEffect(Unit) { exitApplication() }
        }
    }
}
