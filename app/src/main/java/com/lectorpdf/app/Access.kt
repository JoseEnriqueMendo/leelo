package com.lectorpdf.app

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext

/**
 * Devuelve la acción de pedir acceso a todos los PDF.
 * Android 11+: abre la pantalla del sistema "Acceso a todos los archivos" para Leelo (la lista se recarga al volver).
 * Android 8-10: diálogo normal de permiso de almacenamiento.
 */
@Composable
fun rememberAllFilesAccess(onGranted: () -> Unit): () -> Unit {
    val context = LocalContext.current
    val legacy = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) onGranted() }
    return {
        if (Build.VERSION.SDK_INT >= 30) {
            val app = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${context.packageName}"))
            runCatching { context.startActivity(app) }
                .onFailure { runCatching { context.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) } }
        } else {
            legacy.launch(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
    }
}
