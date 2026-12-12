package br.com.tfeventos.vmixcut.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

object TfColors {
    val Bg = Color(0xFF0B0E13)
    val Panel = Color(0xFF151A23)
    val Button = Color(0xFF1F2733)
    val Border = Color(0xFF2B3544)
    val Text = Color(0xFFE8ECF2)
    val TextDim = Color(0xFF8793A5)

    val Pgm = Color(0xFFE53935)
    val PgmDark = Color(0xFF6E1816)
    val Prv = Color(0xFF43A047)
    val PrvDark = Color(0xFF1A4D1E)
    val Overlay = Color(0xFF26C6DA)
    val OverlayDark = Color(0xFF0E4F58)

    val Ok = Color(0xFF2ECC71)
    val Warn = Color(0xFFFFB300)
    val Bad = Color(0xFFFF5252)

    val Rec = Color(0xFFFF1744)
    val Ext = Color(0xFFFFA726)
    val Full = Color(0xFF42A5F5)
    val Stream = Color(0xFFAB47BC)
    val Auto = Color(0xFF3D5AFE)

    val MeterGreen = Color(0xFF22C55E)
    val MeterYellow = Color(0xFFFACC15)
    val MeterRed = Color(0xFFEF4444)
    val MeterBack = Color(0xFF222A36)
}

@Composable
fun TfTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = TfColors.Overlay,
            onPrimary = Color.Black,
            background = TfColors.Bg,
            onBackground = TfColors.Text,
            surface = TfColors.Panel,
            onSurface = TfColors.Text,
        ),
        content = content,
    )
}
