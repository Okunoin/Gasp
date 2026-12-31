package com.gasp

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal data class Palette(
    val sidebar: Color, val workspace: Color, val surface: Color, val border: Color,
    val accent: Color, val text: Color, val secondary: Color, val selection: Color,
)

internal enum class Theme(val label: String, val palette: Palette) {
    Graphite("Graphite", Palette(Color(0xFF191A1D), Color(0xFF202124), Color(0xFF292B30), Color(0xFF36383F), Color(0xFFA294E8), Color(0xFFE4E4E7), Color(0xFF9B9DA7), Color(0xFF383345))),
    Midnight("Midnight", Palette(Color(0xFF111622), Color(0xFF161C29), Color(0xFF202939), Color(0xFF344055), Color(0xFF91B5F4), Color(0xFFE7EDF7), Color(0xFFA5B3C9), Color(0xFF293B57))),
    Light("Light", Palette(Color(0xFFF0F1F4), Color(0xFFFFFFFF), Color(0xFFF6F7FA), Color(0xFFD8DAE2), Color(0xFF6750B0), Color(0xFF25262C), Color(0xFF555965), Color(0xFFE9E4FA))),
}

internal data class WorkspaceState(val theme: Theme = Theme.Graphite)
internal fun selectTheme(state: WorkspaceState, theme: Theme) = state.copy(theme = theme)

@Composable
fun App() {
    var state by remember { mutableStateOf(WorkspaceState()) }
    val p = state.theme.palette
    BoxWithConstraints(Modifier.fillMaxSize().background(p.workspace)) {
        val showInspector = maxWidth >= 1000.dp
        val showSidebar = maxWidth >= 700.dp
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.weight(1f).fillMaxWidth()) {
                Column(Modifier.width(44.dp).fillMaxHeight().background(p.sidebar).padding(top = 16.dp, start = 12.dp)) {
                    Label("G", p.accent, 20)
                }
                if (showSidebar) {
                    Column(Modifier.width(248.dp).fillMaxHeight().background(p.sidebar).padding(16.dp)) {
                        Label("GASP", p.text, 16)
                        Spacer(Modifier.height(32.dp))
                        Label("КОЛЛЕКЦИЯ", p.secondary, 12)
                        Spacer(Modifier.height(16.dp))
                        Label("Все карточки", p.text)
                        Spacer(Modifier.height(24.dp))
                        Label("Технические данные", p.secondary)
                    }
                }
                Column(Modifier.weight(1f).fillMaxHeight()) {
                    Row(Modifier.fillMaxWidth().height(44.dp).background(p.surface).padding(horizontal = 16.dp, vertical = 12.dp)) {
                        Label("Коллекция", p.text)
                    }
                    Column(Modifier.weight(1f).fillMaxWidth().padding(24.dp)) {
                        Label("Коллекция", p.text, 26)
                        Spacer(Modifier.height(16.dp))
                        Label("Каркас приложения", p.secondary)
                        Spacer(Modifier.height(8.dp))
                        Label("Каталог и работа с данными появятся на следующих этапах.", p.secondary)
                        Spacer(Modifier.height(32.dp))
                        Label("Тема", p.text)
                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Theme.entries.forEach { theme ->
                                val selected = state.theme == theme
                                Box(Modifier.border(1.dp, if (selected) p.accent else p.border, RoundedCornerShape(6.dp))
                                    .background(if (selected) p.selection else p.surface, RoundedCornerShape(6.dp))
                                    .clickable { state = selectTheme(state, theme) }.focusable().padding(horizontal = 12.dp, vertical = 8.dp)) {
                                    Label((if (selected) "✓ " else "") + theme.label, p.text)
                                }
                            }
                        }
                    }
                }
                if (showInspector) {
                    Column(Modifier.width(288.dp).fillMaxHeight().background(p.surface).padding(16.dp)) {
                        Label("Инспектор", p.text, 16)
                        Spacer(Modifier.height(16.dp))
                        Label("Нет выбранной карточки", p.secondary)
                    }
                }
            }
            Row(Modifier.fillMaxWidth().height(24.dp).background(p.sidebar).padding(horizontal = 12.dp)) {
                Label("Gasp · локальное рабочее пространство", p.secondary, 12)
            }
        }
    }
}

@Composable
private fun Label(text: String, color: Color, size: Int = 14) {
    BasicText(text, style = TextStyle(color = color, fontSize = size.sp))
}
