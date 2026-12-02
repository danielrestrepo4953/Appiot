package com.example.elitecybersecurityhub

import android.os.Handler
import android.os.Looper
import android.view.WindowManager
import android.widget.ArrayAdapter
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import com.example.elitecybersecurityhub.databinding.DialogSeleccionarMiembroBinding
import org.json.JSONObject

internal class SelectorCuenta private constructor(
    private val actividad: AppCompatActivity,
    titulo: String,
    private val busqueda: String,
    private val parametros: Map<String, Any>,
    private val operacion: String,
    private val habilitar: (Candidato) -> Boolean,
    private val mensaje: (Candidato) -> String,
    private val datos: (Candidato) -> JSONObject,
    private val alAsignar: () -> Unit
) {
    private val busquedas = ApiDepartamentos(actividad, Any())
    private val cambios = ApiDepartamentos(actividad, Any())
    private val handler = Handler(Looper.getMainLooper())
    private val vista = DialogSeleccionarMiembroBinding.inflate(actividad.layoutInflater)
    private val recargar = Runnable { cargar() }
    private var pagina = 1
    private var hayMas = false
    private var guardando = false
    private val dialogo = AlertDialog.Builder(actividad)
        .setTitle(titulo)
        .setView(vista.root)
        .setNegativeButton(android.R.string.cancel, null)
        .create()

    fun mostrar() {
        vista.buscarMiembro.doAfterTextChanged {
            pagina = 1
            cancelarBusqueda()
            limpiarLista()
            handler.postDelayed(recargar, 250)
        }
        vista.anteriorCandidatos.setOnClickListener { pagina--; cargar() }
        vista.siguienteCandidatos.setOnClickListener { pagina++; cargar() }
        dialogo.setOnDismissListener {
            cancelarBusqueda()
            cambios.cancelar()
        }
        vista.root.isFocusableInTouchMode = true
        vista.root.requestFocus()
        dialogo.window?.setSoftInputMode(
            WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN or WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        )
        dialogo.show()
        dialogo.estilizarBotonesDepartamentos()
        cargar()
    }

    private fun cancelarBusqueda() {
        handler.removeCallbacks(recargar)
        busquedas.cancelar()
    }

    private fun limpiarLista() {
        vista.listaCandidatos.adapter = null
        vista.paginasCandidatos.isVisible = false
        vista.estadoCandidatos.setText(R.string.candidatos_cargando)
    }

    private fun cargar(aviso: String? = null) {
        cancelarBusqueda()
        limpiarLista()
        busquedas.enviar(
            busqueda,
            parametros = parametros + mapOf("pagina" to pagina, "buscar" to vista.buscarMiembro.text.toString().trim()),
            error = { vista.estadoCandidatos.text = it }
        ) { respuesta ->
            val items = respuesta.getJSONArray("items")
            val candidatos = List(items.length()) { i ->
                val fila = items.getJSONObject(i)
                Candidato(
                    fila.getInt("id"),
                    listOf(fila.getString("nombre"), if (fila.isNull("apellido")) "" else fila.getString("apellido"))
                        .filter { it.isNotBlank() }.joinToString(" "),
                    fila.getString("email"),
                    if (fila.isNull("rol")) null else fila.getInt("rol"),
                    if (fila.isNull("nombre_rol")) null else fila.getString("nombre_rol")
                )
            }
            hayMas = respuesta.optBoolean("hay_mas")
            vista.estadoCandidatos.text = aviso ?: if (candidatos.isEmpty()) {
                actividad.getString(R.string.candidatos_vacio)
            } else ""
            vista.paginasCandidatos.isVisible = pagina > 1 || hayMas
            vista.anteriorCandidatos.isEnabled = pagina > 1
            vista.siguienteCandidatos.isEnabled = hayMas
            vista.listaCandidatos.adapter = object : ArrayAdapter<String>(
                actividad, R.layout.appiot_fila_lista, candidatos.map { candidato ->
                    val detalle = candidato.nombreRol?.let {
                        "\n" + actividad.getString(R.string.candidato_ya_pertenece, it)
                    }.orEmpty()
                    "${candidato.nombre}\n${candidato.email}$detalle"
                }
            ) {
                override fun areAllItemsEnabled() = false
                override fun isEnabled(position: Int) = habilitar(candidatos[position])
            }
            vista.listaCandidatos.setOnItemClickListener { _, _, posicion, _ ->
                val candidato = candidatos[posicion]
                if (!guardando && habilitar(candidato)) confirmar(candidato)
            }
        }
    }

    private fun confirmar(candidato: Candidato) {
        AlertDialog.Builder(actividad)
            .setMessage(mensaje(candidato))
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.guardar_departamento) { _, _ -> asignar(candidato) }
            .mostrarConEstiloDepartamentos()
    }

    private fun asignar(candidato: Candidato) {
        guardando = true
        cancelarBusqueda()
        vista.buscarMiembro.isEnabled = false
        vista.paginasCandidatos.isVisible = false
        vista.estadoCandidatos.setText(R.string.departamento_guardando)
        dialogo.setCancelable(false)
        dialogo.getButton(AlertDialog.BUTTON_NEGATIVE).isEnabled = false
        cambios.enviar(operacion, datos(candidato), error = { error ->
            guardando = false
            vista.buscarMiembro.isEnabled = true
            dialogo.setCancelable(true)
            dialogo.getButton(AlertDialog.BUTTON_NEGATIVE).isEnabled = true
            if (SesionUsuario.tokenDepartamentos != null) cargar(error)
            else vista.estadoCandidatos.text = error
        }) {
            dialogo.dismiss()
            alAsignar()
        }
    }

    private data class Candidato(val id: Int, val nombre: String, val email: String, val rol: Int?, val nombreRol: String?)

    companion object {
        fun miembro(actividad: AppCompatActivity, departamento: Int, rol: Int, alAsignar: () -> Unit): SelectorCuenta {
            val nombreRol = actividad.getString(if (rol == 2) R.string.candidato_administrador else R.string.candidato_usuario)
            return SelectorCuenta(
                actividad, actividad.getString(R.string.seleccionar_miembro, nombreRol), "candidatos",
                mapOf("departamento" to departamento, "rol" to rol),
                "asignar",
                habilitar = { it.rol == null || (rol == 2 && it.rol == 3) },
                mensaje = {
                    val id = if (it.rol == null) R.string.confirmar_asignacion else R.string.confirmar_cambio_candidato
                    actividad.getString(id, it.nombre, nombreRol)
                },
                datos = {
                    JSONObject().put("departamento", departamento).put("usuario", it.id)
                        .put("rol", rol).put("cambiar_rol", it.rol != null)
                },
                alAsignar = alAsignar
            )
        }

        fun titular(actividad: AppCompatActivity, llavero: Int, actual: String?, alAsignar: () -> Unit): SelectorCuenta {
            return SelectorCuenta(
                actividad, actividad.getString(R.string.seleccionar_titular), "candidatos_titular",
                emptyMap(), "titular_llavero",
                habilitar = { it.email != actual },
                mensaje = {
                    val id = if (actual == null) R.string.confirmar_titular else R.string.confirmar_transferencia_llavero
                    actividad.getString(id, it.nombre, it.email)
                },
                datos = {
                    JSONObject().put("llavero", llavero).put("usuario", it.id)
                        .put("titular_actual", actual ?: JSONObject.NULL)
                },
                alAsignar = alAsignar
            )
        }
    }
}
