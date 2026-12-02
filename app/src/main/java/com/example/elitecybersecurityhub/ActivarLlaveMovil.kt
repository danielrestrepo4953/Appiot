package com.example.elitecybersecurityhub

import android.content.ClipData
import android.content.ClipboardManager
import android.nfc.NfcAdapter
import android.provider.Settings
import android.content.Intent
import android.util.Base64
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONObject

internal fun AppCompatActivity.activarLlaveMovil() {
    val usuario = SesionUsuario.idUsuario ?: return
    val nfc = NfcAdapter.getDefaultAdapter(this)
    if (nfc?.isEnabled != true) {
        AlertDialog.Builder(this).setTitle("Activa el NFC del teléfono")
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Ajustes") { _, _ -> startActivity(Intent(Settings.ACTION_NFC_SETTINGS)) }
            .mostrarConEstiloDepartamentos()
        return
    }
    val progreso = AlertDialog.Builder(this).setMessage("Preparando llave móvil…")
        .setCancelable(false).show()
    Thread {
        val publica = runCatching { Base64.encodeToString(LlaveMovil.clavePublica(usuario), Base64.NO_WRAP) }
        runOnUiThread {
            if (isFinishing || isDestroyed) return@runOnUiThread
            val datos = publica.getOrNull()
            if (datos == null) {
                progreso.dismiss()
                AlertDialog.Builder(this).setMessage("No se pudo preparar la llave en este teléfono.")
                    .setPositiveButton("Cerrar", null).mostrarConEstiloDepartamentos()
                return@runOnUiThread
            }
            ApiDepartamentos(this, this).enviar("llave_movil", JSONObject().put("clave_publica", datos),
                error = {
                    progreso.dismiss()
                    if (!isFinishing && !isDestroyed) {
                        AlertDialog.Builder(this).setMessage(it).setPositiveButton("Cerrar", null).mostrarConEstiloDepartamentos()
                    }
                }
            ) { respuesta ->
                progreso.dismiss()
                if (!isFinishing && !isDestroyed && SesionUsuario.idUsuario == usuario) {
                    SesionUsuario.usuarioLlaveMovil = usuario
                    val identificador = respuesta.getString("identificador")
                    AlertDialog.Builder(this).setTitle("Llave móvil preparada")
                        .setMessage("Comparte este identificador con quien administra el departamento para que habilite tu acceso.\n\n$identificador")
                        .setNegativeButton("Cerrar", null)
                        .setPositiveButton("Copiar identificador") { _, _ ->
                            getSystemService(ClipboardManager::class.java)
                                .setPrimaryClip(ClipData.newPlainText("Llave móvil", identificador))
                        }
                        .mostrarConEstiloDepartamentos()
                }
            }
        }
    }.start()
}
