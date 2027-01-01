package com.gasp

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import javax.swing.JOptionPane

fun main(args: Array<String>) = application {
    val model = remember { CollectionModel(persistSettings = "--smoke-test" !in args) }
    DisposableEffect(model) { onDispose { model.close() } }
    Window(onCloseRequest = {
        when {
            model.state.value.saving || model.state.value.loading -> JOptionPane.showMessageDialog(null, "Дождитесь завершения операции.", "Gasp", JOptionPane.INFORMATION_MESSAGE)
            (model.state.value.editing || model.state.value.tableEdit != null || model.state.value.pastePreview != null || model.state.value.technicalDirty) -> if (JOptionPane.showConfirmDialog(null, "Несохранённые изменения будут потеряны. Закрыть окно?", "Gasp", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE) == JOptionPane.YES_OPTION) exitApplication()
            else -> exitApplication()
        }
    }, title = "Gasp", state = rememberWindowState(width = 1280.dp, height = 720.dp)) {
        CollectionApp(model)
        if ("--smoke-test" in args) {
            LaunchedEffect(Unit) { exitApplication() }
        }
    }
}
