package com.wiperspace.maas.ui.terminal

import com.termux.terminal.TerminalColors
import java.util.Properties

enum class TerminalTheme(
    val displayName: String,
    val bgHex: String,
    val fgHex: String,
    val cursorHex: String,
    val colorsHex: List<String>
) {
    CYBER_DARK(
        displayName = "MaaS Cyber",
        bgHex = "#0b0e14",
        fgHex = "#e6edf3",
        cursorHex = "#00ff9f",
        colorsHex = listOf(
            "#161b22", "#ff7b72", "#3fb950", "#d29922", "#58a6ff", "#bc8cff", "#39c5cf", "#f0f6fc",
            "#484f58", "#ffa198", "#56d364", "#e3b341", "#79c0ff", "#d2a8ff", "#56d4dd", "#ffffff"
        )
    ),
    MATRIX(
        displayName = "Matrix Green",
        bgHex = "#020703",
        fgHex = "#00ff66",
        cursorHex = "#00ff66",
        colorsHex = listOf(
            "#051307", "#ff4444", "#00dd55", "#88ee44", "#00bb66", "#44eeaa", "#00ffcc", "#99ffaa",
            "#0b2b10", "#ff6666", "#00ff66", "#aaff66", "#33cc88", "#77ffcc", "#33ffff", "#ffffff"
        )
    ),
    TOKYO_NIGHT(
        displayName = "Tokyo Night",
        bgHex = "#1a1b26",
        fgHex = "#c0caf5",
        cursorHex = "#7aa2f7",
        colorsHex = listOf(
            "#15161e", "#f7768e", "#9ece6a", "#e0af68", "#7aa2f7", "#bb9af7", "#7dcfff", "#a9b1d6",
            "#414868", "#f7768e", "#9ece6a", "#e0af68", "#7aa2f7", "#bb9af7", "#7dcfff", "#c0caf5"
        )
    ),
    DRACULA(
        displayName = "Dracula",
        bgHex = "#282a36",
        fgHex = "#f8f8f2",
        cursorHex = "#bd93f9",
        colorsHex = listOf(
            "#21222c", "#ff5555", "#50fa7b", "#f1fa8c", "#bd93f9", "#ff79c6", "#8be9fd", "#f8f8f2",
            "#6272a4", "#ff6e6e", "#69ff94", "#ffffa5", "#d6acff", "#ff92df", "#a4ffff", "#ffffff"
        )
    ),
    MONOKAI(
        displayName = "Monokai Pro",
        bgHex = "#19181a",
        fgHex = "#fcfcfa",
        cursorHex = "#ffd866",
        colorsHex = listOf(
            "#221f22", "#ff6188", "#a9dc76", "#ffd866", "#fc9867", "#ab9df2", "#78dce8", "#fcfcfa",
            "#727072", "#ff6188", "#a9dc76", "#ffd866", "#fc9867", "#ab9df2", "#78dce8", "#ffffff"
        )
    );

    fun applyTheme() {
        val props = Properties()
        props.setProperty("background", bgHex)
        props.setProperty("foreground", fgHex)
        props.setProperty("cursor", cursorHex)
        colorsHex.forEachIndexed { index, hex ->
            props.setProperty("color$index", hex)
        }
        try {
            TerminalColors.COLOR_SCHEME.updateWith(props)
        } catch (_: Exception) {}
    }
}