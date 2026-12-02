package com.example.elitecybersecurityhub

import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONObject

internal fun AppCompatActivity.formularioLlavero(
    departamento: String? = null,
    elegirEstado: Boolean = false,
    guardar: (String, String, Int) -> Unit
) {
    val contenido = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    val margen = (20 * resources.displayMetrics.density).toInt()
    contenido.setPadding(margen, margen / 2, margen, margen / 2)
    contenido.setBackgroundColor(android.graphics.Color.WHITE)
    val nombre = EditText(this).apply {
        hint = "Nombre del llavero"
        setSingleLine()
        estilizarCampoAppiot()
    }
    val identificador = EditText(this).apply {
        hint = "Identificador del lector"
        setSingleLine()
        estilizarCampoAppiot()
    }
    contenido.addView(nombre)
    contenido.addView(identificador, LinearLayout.LayoutParams(-1, -2).apply { topMargin = margen / 2 })
    if (departamento != null) {
        contenido.addView(TextView(this).apply {
            setTextColor(androidx.core.content.ContextCompat.getColor(context, R.color.login_texto_secundario))
            text = if (elegirEstado) "Departamento responsable: $departamento. El llavero se creará sin titular."
            else getString(R.string.llavero_habilitacion_automatica, departamento)
        })
    }
    val habilitado = CheckBox(this).apply {
        text = "Habilitado inicialmente para este departamento"
        isChecked = true
        setTextColor(androidx.core.content.ContextCompat.getColor(context, R.color.login_texto))
    }
    if (elegirEstado) contenido.addView(habilitado)
    val dialogo = AlertDialog.Builder(this).setTitle("Registrar llavero físico")
        .setView(ScrollView(this).apply { addView(contenido) })
        .setNegativeButton(android.R.string.cancel, null).setPositiveButton("Registrar", null).create()
    dialogo.setOnShowListener {
        dialogo.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            when {
                nombre.text.isBlank() -> nombre.error = "Ingresa el nombre"
                identificador.text.isBlank() -> identificador.error = "Ingresa el identificador"
                else -> {
                    dialogo.dismiss()
                    guardar(nombre.text.toString().trim(), identificador.text.toString().trim(), if (habilitado.isChecked) 1 else 0)
                }
            }
        }
    }
    dialogo.show()
    dialogo.estilizarBotonesDepartamentos()
}

internal fun AppCompatActivity.seleccionarLlaveroLibre(
    api: ApiDepartamentos,
    mostrarEstado: (String) -> Unit,
    departamento: Int? = null,
    seleccionar: (JSONObject) -> Unit
) {
    mostrarEstado("Buscando llaveros sin titular…")
    val filtros = buildMap {
        put("sin_titular", 1)
        departamento?.let { put("departamento", it) }
    }
    api.enviar("inventario_llaveros", parametros = filtros, error = mostrarEstado) { respuesta ->
        val items = respuesta.getJSONArray("items")
        val llaveros = List(items.length()) { items.getJSONObject(it) }
        if (llaveros.isEmpty()) {
            mostrarEstado("No hay llaveros físicos sin titular.")
        } else {
            mostrarEstado("")
            val opciones = llaveros.map {
                val bloqueo = if (it.getInt("general") == 0) " · Bloqueado" else ""
                val inicial = if (it.optInt("estado_inicial_depto", 1) == 0) " · Acceso inicial inhabilitado" else ""
                "${it.getString("nombre")} · ${it.getString("identificador")}$bloqueo$inicial"
            }
            AlertDialog.Builder(this).setTitle("Llaveros sin titular")
                .setItems(opciones.toTypedArray()) { _, indice -> seleccionar(llaveros[indice]) }
                .setNegativeButton(android.R.string.cancel, null)
                .mostrarConEstiloDepartamentos()
        }
    }
}

internal fun AppCompatActivity.confirmarDesasignacionLlavero(accion: () -> Unit) {
    AlertDialog.Builder(this)
        .setTitle("Desasignar llavero")
        .setMessage("El llavero volverá al inventario sin titular y se revocarán sus permisos vigentes.")
        .setNegativeButton(android.R.string.cancel, null)
        .setPositiveButton("Desasignar") { _, _ -> accion() }
        .mostrarConEstiloDepartamentos()
}
