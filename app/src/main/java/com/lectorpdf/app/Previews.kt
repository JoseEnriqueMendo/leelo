package com.lectorpdf.app

import android.content.res.Configuration
import android.net.Uri
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview

// Redmi Note 10S: 1080×2400, 6.43", ~409 dpi.
private const val REDMI_NOTE_10S = "spec:width=1080px,height=2400px,dpi=409"

private val sample = listOf(
    "(VOL 2) EL PRÍNCIPE DEL CÍRCULO.pdf" to 8_900_000L,
    "(VOL 1)Teisou Gyakuten Sekai no Otoko.pdf" to 10_000_000L,
    "(VOL 1)Aunque La Proporcion De Genero.pdf" to 3_600_000L,
    "Las diosas de los cuatro colores - Vol 1.pdf" to 4_100_000L,
    "[UwLN] Después de que mi amiga de la infancia.pdf" to 3_300_000L,
).mapIndexed { i, (n, s) -> PdfFile(Uri.parse("content://preview/$i"), n, s, 1_795_000_000_000L - i * 86_400_000L) }

@Composable
private fun FileListPreview() = AppTheme {
    Surface { Column { sample.forEach { FileRow(it, onOpen = {}, onPreview = {}, onChanged = {}) } } }
}

@Preview(name = "Oscuro", device = REDMI_NOTE_10S, uiMode = Configuration.UI_MODE_NIGHT_YES, showSystemUi = true)
@Composable
private fun FileListDark() = FileListPreview()

@Preview(name = "Claro", device = REDMI_NOTE_10S, showSystemUi = true)
@Composable
private fun FileListLight() = FileListPreview()
