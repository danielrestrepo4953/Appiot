package com.example.elitecybersecurityhub

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.content.pm.PackageManager
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONObject

class GestionDepartamentos : AppCompatActivity() {
    private lateinit var api: ApiDepartamentos
    private lateinit var apiLista: ApiDepartamentos
    private val actualizador = Handler(Looper.getMainLooper())
    private val recargaProgramada = Runnable { cargar() }
    private var visible = false
    private var cargando = false
    private var guardando = false
    private var contenidoLista: String? = null
    private lateinit var lista: ListView
    private lateinit var estado: TextView
    private lateinit var acciones: LinearLayout
    private val sensores get() = intent.getBooleanExtra("sensores", false)
    private val departamento get() = intent.getIntExtra("departamento", 0)
    private val usuario get() = intent.getIntExtra("usuario", 0)
    private val nombreDepartamento get() = intent.getStringExtra("nombreDepartamento").orEmpty()
    private val esSudo get() = SesionUsuario.esSudo
    private val parametros: Map<String, Int>
        get() = buildMap {
            if (departamento > 0) put("departamento", departamento)
            if (usuario > 0) put("usuario", usuario)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (SesionUsuario.tokenDepartamentos == null || (sensores && !SesionUsuario.administraDepartamentos)) {
            finish()
            return
        }
        mostrarPantallaAppiot(R.layout.activity_gestion_departamentos, R.id.gestionDepartamentosRaiz)

        lista = findViewById(R.id.gestionLista)
        estado = findViewById(R.id.gestionEstado)
        acciones = findViewById(R.id.gestionAcciones)
        findViewById<TextView>(R.id.gestionTitulo).text = when {
            usuario > 0 -> "Llaveros de ${intent.getStringExtra("nombreUsuario").orEmpty()}"
            departamento > 0 -> nombreDepartamento
            sensores -> getString(R.string.gestionar_sensores)
            else -> getString(R.string.departamentos_inicio)
        }
        if (!ApiDepartamentos.configurada || SesionUsuario.tokenDepartamentos == null) {
            estado.setText(R.string.departamentos_servicio_no_disponible)
            boton(getString(R.string.departamentos_volver)) { finish() }
            return
        }

        api = ApiDepartamentos(this, this)
        apiLista = ApiDepartamentos(this, Any())
        if (departamento > 0) boton(getString(R.string.departamentos_volver)) { finish() }
        when {
            usuario > 0 -> {
                boton("Asignar llavero del inventario") { registrarLlaveroDelInventario() }
                if (usuario == SesionUsuario.idUsuario &&
                    packageManager.hasSystemFeature(PackageManager.FEATURE_NFC_HOST_CARD_EMULATION)) {
                    boton("Registrar este teléfono como llave") { activarLlaveMovil() }
                }
            }
            departamento > 0 && !sensores -> {
                boton("Agregar miembro") { asignarMiembro() }
                if (esSudo) boton("Dar de baja departamento") { darDeBaja() }
            }
            sensores && departamento == 0 -> boton("Inventario de llaveros") {
                InventarioLlaveros.abrir(this)
            }
            !sensores && esSudo -> boton(getString(R.string.crear_departamento)) {
                startActivity(Intent(this, CrearDepartamento::class.java))
            }
        }
    }

    override fun onResume() {
        super.onResume()
        visible = true
        if (::apiLista.isInitialized) cargar()
    }

    override fun onPause() {
        visible = false
        if (::apiLista.isInitialized) cancelarRecarga()
        super.onPause()
    }

    override fun onDestroy() {
        if (::api.isInitialized) api.cancelar()
        super.onDestroy()
    }

    private fun boton(texto: String, accion: () -> Unit) {
        val boton = layoutInflater.inflate(R.layout.departamentos_boton, acciones, false) as Button
        boton.text = texto
        boton.setOnClickListener { if (!guardando) accion() }
        acciones.addView(boton)
    }

    private fun cancelarRecarga() {
        actualizador.removeCallbacks(recargaProgramada)
        apiLista.cancelar()
        cargando = false
    }

    private fun programarRecarga() {
        actualizador.removeCallbacks(recargaProgramada)
        if (visible) actualizador.postDelayed(recargaProgramada, 15_000L)
    }

    private fun cargar() {
        if (!visible || cargando || guardando || SesionUsuario.tokenDepartamentos == null) return
        actualizador.removeCallbacks(recargaProgramada)
        cargando = true
        val operacion = when {
            usuario > 0 -> "llaveros"
            departamento > 0 -> "miembros"
            sensores -> "departamentos"
            else -> "departamentos_acceso"
        }
        if (contenidoLista == null) estado.text = "Cargando…"
        apiLista.enviar(operacion, parametros = parametros, error = { mensaje ->
            cargando = false
            mostrarError(mensaje)
            if (SesionUsuario.tokenDepartamentos != null) programarRecarga()
        }) { respuesta ->
            cargando = false
            programarRecarga()
            val items = respuesta.getJSONArray("items")
            val filas = List(items.length()) { items.getJSONObject(it) }
            estado.text = when {
                filas.isNotEmpty() && usuario == 0 && departamento > 0 -> "Miembros"
                filas.isNotEmpty() && usuario > 0 -> nombreDepartamento
                filas.isNotEmpty() -> ""
                usuario > 0 -> "Este usuario no tiene llaveros en el departamento."
                departamento > 0 -> "El departamento no tiene miembros."
                else -> "No hay departamentos para mostrar."
            }
            val contenido = items.toString()
            if (contenido == contenidoLista) return@enviar
            contenidoLista = contenido
            val posicion = lista.firstVisiblePosition
            val desplazamiento = lista.getChildAt(0)?.top ?: 0
            lista.adapter = ArrayAdapter(this, R.layout.appiot_fila_lista, filas.map {
                when {
                    usuario > 0 -> resumenLlavero(it)
                    departamento > 0 -> "${nombreMiembro(it)} · ${it.getString("nombre_rol")}"
                    else -> it.getString("nombre")
                }
            })
            if (filas.isNotEmpty()) lista.setSelectionFromTop(posicion.coerceIn(filas.indices), desplazamiento)
            lista.setOnItemClickListener { _, _, indice, _ ->
                if (guardando) return@setOnItemClickListener
                val fila = filas[indice]
                when {
                    usuario > 0 -> gestionarLlavero(fila)
                    sensores && departamento > 0 -> abrir(departamento, nombreDepartamento, fila.getInt("id"), nombreMiembro(fila))
                    sensores -> abrir(fila.getInt("id"), fila.getString("nombre"))
                    departamento == 0 -> startActivity(Intent(this, PuertaDepartamento::class.java).apply {
                        putExtra("departamento", fila.getInt("id"))
                        putExtra("nombreDepartamento", fila.getString("nombre"))
                        putExtra("gestiona", fila.optInt("administra") == 1)
                    })
                    else -> gestionarMiembro(fila)
                }
            }
        }
    }

    private fun nombreMiembro(fila: JSONObject): String =
        listOf(fila.getString("nombre"), if (fila.isNull("apellido")) "" else fila.optString("apellido"))
            .filter { it.isNotBlank() }.joinToString(" ")

    private fun resumenLlavero(fila: JSONObject): String {
        val general = fila.getInt("general") == 1
        val especifico = fila.getInt("especifico") == 1
        fun texto(habilitado: Boolean) = if (habilitado) "habilitado" else "inhabilitado"
        val acceso = if (fila.optInt("tiene_permiso", 1) == 0) "sin acceso" else texto(especifico)
        return "${fila.getString("nombre")}\nGeneral: ${texto(general)} · Departamento: $acceso"
    }

    private fun abrir(depto: Int, nombre: String, miembro: Int = 0, persona: String = "") {
        startActivity(Intent(this, GestionDepartamentos::class.java).apply {
            putExtra("sensores", sensores)
            putExtra("departamento", depto)
            putExtra("nombreDepartamento", nombre)
            putExtra("usuario", miembro)
            putExtra("nombreUsuario", persona)
        })
    }

    private fun darDeBaja() {
        AlertDialog.Builder(this)
            .setTitle("Dar de baja $nombreDepartamento")
            .setMessage("Se revocará el acceso a este departamento.")
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Dar de baja") { _, _ -> guardar("baja", alcance()) { finish() } }
            .mostrarConEstiloDepartamentos()
    }

    private fun asignarMiembro() {
        fun asignar(rol: Int) {
            SelectorCuenta.miembro(this, departamento, rol, ::cargar).mostrar()
        }
        if (esSudo) {
            AlertDialog.Builder(this)
                .setTitle("Rol en el departamento")
                .setItems(arrayOf("Usuario", "Administrador")) { _, indice -> asignar(if (indice == 0) 3 else 2) }
                .setNegativeButton("Cancelar", null)
                .mostrarConEstiloDepartamentos()
        } else {
            asignar(3)
        }
    }

    private fun gestionarMiembro(miembro: JSONObject) {
        val rol = miembro.getInt("rol")
        if (!esSudo && rol != 3) return
        val opciones = if (esSudo && rol == 2) {
            arrayOf("Quitar del departamento", "Cambiar rol a Usuario")
        } else {
            arrayOf("Quitar del departamento")
        }
        AlertDialog.Builder(this).setTitle(nombreMiembro(miembro))
            .setItems(opciones) { _, indice ->
                if (indice == 0) quitarMiembro(miembro) else quitarRolAdministrador(miembro)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .mostrarConEstiloDepartamentos()
    }

    private fun quitarMiembro(miembro: JSONObject) {
        AlertDialog.Builder(this)
            .setTitle("Quitar del departamento")
            .setMessage("¿Quitar a ${nombreMiembro(miembro)} de $nombreDepartamento? " +
                "Sus llaveros quedarán inhabilitados para este departamento.")
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton("Quitar") { _, _ ->
                guardar("quitar_miembro", alcance().put("usuario", miembro.getInt("id")))
            }
            .mostrarConEstiloDepartamentos()
    }

    private fun quitarRolAdministrador(miembro: JSONObject) {
        AlertDialog.Builder(this)
            .setMessage(getString(R.string.confirmar_cambio_candidato, nombreMiembro(miembro),
                getString(R.string.candidato_usuario)))
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.guardar_departamento) { _, _ ->
                guardar("asignar", alcance().put("usuario", miembro.getInt("id"))
                    .put("rol", 3).put("cambiar_rol", true))
            }
            .mostrarConEstiloDepartamentos()
    }

    private fun registrarLlaveroDelInventario() {
        seleccionarLlaveroLibre(api, ::mostrarError, departamento) { llavero ->
            val bloqueo = if (llavero.getInt("general") == 0) {
                " El bloqueo general seguirá impidiendo el acceso."
            } else ""
            AlertDialog.Builder(this).setTitle("Asociar llavero")
                .setMessage("Se asignará ${llavero.getString("nombre")} al usuario para $nombreDepartamento. " +
                    if (llavero.optInt("estado_inicial_depto", 1) == 0) {
                        "El permiso quedará inicialmente inhabilitado.$bloqueo"
                    } else {
                        "El permiso quedará habilitado.$bloqueo"
                    })
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton("Confirmar") { _, _ ->
                    guardar("registrar_llavero", alcance().put("llavero", llavero.getInt("id")))
                }
                .mostrarConEstiloDepartamentos()
        }
    }

    private fun gestionarLlavero(fila: JSONObject) {
        if (fila.optInt("puede_desasignar") != 1) {
            cambiarEstado(fila)
            return
        }
        val estado = if (fila.getInt("especifico") == 1) "Inhabilitar acceso" else "Habilitar acceso"
        AlertDialog.Builder(this).setTitle(fila.getString("nombre"))
            .setItems(arrayOf(estado, "Desasignar llavero")) { _, indice ->
                if (indice == 0) {
                    cambiarEstado(fila)
                } else {
                    confirmarDesasignacionLlavero {
                        guardar("desasignar_llavero", alcance().put("llavero", fila.getInt("id")))
                    }
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .mostrarConEstiloDepartamentos()
    }

    private fun cambiarEstado(fila: JSONObject) {
        val habilitado = fila.getInt("especifico") == 1
        val accion = if (habilitado) "Inhabilitar" else "Habilitar"
        val bloqueo = if (!habilitado && fila.getInt("general") == 0) {
            " El llavero seguirá bloqueado mientras su estado general esté inhabilitado."
        } else ""
        AlertDialog.Builder(this)
            .setTitle(fila.getString("nombre"))
            .setMessage("¿$accion el acceso a $nombreDepartamento?$bloqueo")
            .setPositiveButton(accion) { _, _ ->
                guardar("estado_llavero", alcance().put("llavero", fila.getInt("id"))
                    .put("nivel", "departamento").put("estado", if (habilitado) 0 else 1))
            }
            .setNegativeButton(android.R.string.cancel, null)
            .mostrarConEstiloDepartamentos()
    }

    private fun alcance() = JSONObject(parametros)

    private fun guardar(accion: String, datos: JSONObject, exito: () -> Unit = ::cargar) {
        if (guardando) return
        guardando = true
        cancelarRecarga()
        estado.text = getString(R.string.departamento_guardando)
        api.enviar(accion, datos, error = { mensaje ->
            guardando = false
            mostrarError(mensaje)
            programarRecarga()
        }) {
            guardando = false
            exito()
        }
    }

    private fun mostrarError(mensaje: String) {
        estado.text = mensaje
    }
}
