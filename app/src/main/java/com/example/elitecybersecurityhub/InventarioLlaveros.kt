package com.example.elitecybersecurityhub

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import org.json.JSONObject

class InventarioLlaveros : AppCompatActivity() {
    private lateinit var api: ApiDepartamentos
    private lateinit var apiLista: ApiDepartamentos
    private lateinit var buscar: EditText
    private val actualizador = Handler(Looper.getMainLooper())
    private val recarga = Runnable { cargar() }
    private var visible = false
    private var contenidoLista: String? = null
    private var consultaMostrada: String? = null
    private lateinit var lista: ListView
    private lateinit var estado: TextView
    private lateinit var acciones: LinearLayout
    private val correo get() = intent.getStringExtra(CORREO)
    private var guardando = false
    private var ofrecidaLlaveMovil = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!SesionUsuario.administraDepartamentos || SesionUsuario.tokenDepartamentos == null ||
            (correo != null && !SesionUsuario.esSudo)) {
            finish()
            return
        }
        api = ApiDepartamentos(this, this)
        apiLista = ApiDepartamentos(this, Any())
        mostrarPantallaAppiot(R.layout.activity_gestion_departamentos, R.id.gestionDepartamentosRaiz)
        lista = findViewById(R.id.gestionLista)
        estado = findViewById(R.id.gestionEstado)
        acciones = findViewById(R.id.gestionAcciones)
        buscar = findViewById(R.id.buscarInventarioLlaveros)
        buscar.isVisible = correo == null
        buscar.doAfterTextChanged {
            cancelarRecarga()
            programarRecarga(250)
        }
        findViewById<TextView>(R.id.gestionTitulo).text = if (correo == null) "Inventario de llaveros" else "Llaveros de $correo"
        boton("Registrar llavero físico") {
            if (SesionUsuario.esSudo) registrarFisico() else elegirDepartamento()
        }
        if (correo != null) boton("Asociar un llavero del inventario") { elegirLibre() }
        boton("Volver") { finish() }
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

    private fun elegirDepartamento() {
        api.enviar("departamentos", error = { estado.text = it }) { respuesta ->
            val departamentos = filas(respuesta)
            if (departamentos.isEmpty()) {
                estado.text = "No tienes departamentos activos para registrar llaveros."
                return@enviar
            }
            AlertDialog.Builder(this).setTitle("Departamento responsable")
                .setItems(departamentos.map { it.getString("nombre") }.toTypedArray()) { _, posicion ->
                    registrarFisico(departamentos[posicion])
                }
                .setNegativeButton(android.R.string.cancel, null).mostrarConEstiloDepartamentos()
        }
    }

    private fun registrarFisico(departamento: JSONObject? = null) {
        formularioLlavero(departamento?.getString("nombre"), elegirEstado = departamento != null) { nombre, identificador, inicial ->
            val datos = JSONObject().put("nombre", nombre).put("identificador", identificador)
            correo?.let { datos.put("correo", it) }
            departamento?.let { datos.put("departamento", it.getInt("id")).put("estado", inicial) }
            guardar("crear_llavero", datos)
        }
    }

    private fun cancelarRecarga() {
        actualizador.removeCallbacks(recarga)
        apiLista.cancelar()
    }

    private fun programarRecarga(demora: Long = 15_000L) {
        actualizador.removeCallbacks(recarga)
        if (visible && !guardando && SesionUsuario.tokenDepartamentos != null) {
            actualizador.postDelayed(recarga, demora)
        }
    }

    private fun cargar() {
        if (!visible || guardando || SesionUsuario.tokenDepartamentos == null) return
        cancelarRecarga()
        val consulta = buscar.text.toString().trim()
        if (contenidoLista == null) estado.text = "Cargando llaveros…"
        val parametros = buildMap {
            correo?.let { put("correo", it) }
            if (consulta.isNotEmpty()) put("buscar", consulta)
        }
        apiLista.enviar("inventario_llaveros", parametros = parametros, error = {
            estado.text = it
            programarRecarga()
        }) { respuesta ->
            val idUsuario = respuesta.optInt("usuario", 0)
            if (!ofrecidaLlaveMovil && idUsuario > 0 && idUsuario == SesionUsuario.idUsuario &&
                packageManager.hasSystemFeature(PackageManager.FEATURE_NFC_HOST_CARD_EMULATION)) {
                ofrecidaLlaveMovil = true
                boton("Registrar este teléfono como llave") { activarLlaveMovil() }
            }
            val llaveros = filas(respuesta)
            estado.text = when {
                llaveros.isNotEmpty() -> ""
                consulta.isNotEmpty() -> "No se encontraron llaveros que coincidan."
                else -> "No hay llaveros registrados."
            }
            val contenido = respuesta.getJSONArray("items").toString()
            if (contenido != contenidoLista || consulta != consultaMostrada) {
                mostrarLlaveros(llaveros, conservarPosicion = consulta == consultaMostrada)
                contenidoLista = contenido
                consultaMostrada = consulta
            }
            programarRecarga()
        }
    }

    private fun mostrarLlaveros(llaveros: List<JSONObject>, conservarPosicion: Boolean) {
        val posicion = lista.firstVisiblePosition
        val desplazamiento = lista.getChildAt(0)?.top ?: 0
        lista.adapter = ArrayAdapter(this, R.layout.appiot_fila_lista, llaveros.map { fila ->
            val titular = if (fila.isNull("titular")) "Sin titular" else fila.getString("titular")
            val habilitado = if (fila.getInt("general") == 1) "Habilitado" else "Inhabilitado"
            val tipo = if (fila.getInt("movil") == 1) "Llave móvil" else fila.getString("identificador")
            val departamento = if (fila.isNull("departamento_gestion")) "" else " · ${fila.getString("departamento_gestion")}"
            val inicial = if (fila.isNull("estado_inicial_depto")) "" else {
                if (fila.getInt("estado_inicial_depto") == 1) " · Inicial habilitado" else " · Inicial inhabilitado"
            }
            "${fila.getString("nombre")} · $tipo\n$titular · $habilitado$departamento$inicial"
        })
        if (conservarPosicion && llaveros.isNotEmpty()) {
            lista.setSelectionFromTop(posicion.coerceIn(llaveros.indices), desplazamiento)
        }
        lista.setOnItemClickListener { _, _, posicion, _ ->
            if (!guardando) editarLlavero(llaveros[posicion])
        }
    }

    private fun editarLlavero(llavero: JSONObject) {
        val id = llavero.getInt("id")
        val activo = llavero.getInt("general") == 1
        val titularActual = if (llavero.isNull("titular")) null else llavero.getString("titular")
        val tieneTitular = titularActual != null
        val opciones = mutableListOf<Pair<String, () -> Unit>>()
        if (SesionUsuario.esSudo) {
            val general = if (activo) "Inhabilitar en todos los departamentos" else "Habilitar estado general"
            opciones += general to {
                confirmar(general, "Este cambio afecta el estado general del llavero.") {
                    guardar("estado_general_llavero", JSONObject().put("llavero", id).put("estado", if (activo) 0 else 1))
                }
            }
            if (llavero.getInt("movil") == 0) {
                val accionTitular = if (tieneTitular) "Transferir a otro usuario" else "Asignar titular"
                opciones += accionTitular to { SelectorCuenta.titular(this, id, titularActual, ::cargar).mostrar() }
            }
        }
        if (llavero.optInt("puede_desasignar") == 1) {
            opciones += "Desasignar llavero" to {
                confirmarDesasignacionLlavero {
                    guardar("desasignar_llavero", JSONObject().put("llavero", id).put("usuario", llavero.getInt("titular_id")))
                }
            }
        }
        if (SesionUsuario.esSudo || llavero.optInt("creado_por_administrador") == 1) {
            opciones += "Eliminar llavero" to {
                confirmar("Eliminar llavero", "El llavero dejará de funcionar en todos los departamentos.") {
                    guardar("eliminar_llavero", JSONObject().put("llavero", id))
                }
            }
        }
        val dialogo = AlertDialog.Builder(this).setTitle(llavero.getString("nombre"))
            .setNegativeButton(android.R.string.cancel, null)
        if (opciones.isEmpty()) {
            dialogo.setMessage("Este llavero está reservado a Sudo.")
        } else {
            dialogo.setItems(opciones.map { it.first }.toTypedArray()) { _, indice -> opciones[indice].second() }
        }
        dialogo.mostrarConEstiloDepartamentos()
    }

    private fun elegirLibre() {
        val titular = correo ?: return
        seleccionarLlaveroLibre(api, { estado.text = it }) { llavero ->
            confirmar("Asociar llavero", "Se asociará a $titular sin conceder acceso a departamentos.") {
                cambiarTitular(llavero.getInt("id"), titular, null)
            }
        }
    }

    private fun cambiarTitular(id: Int, correo: String?, titularActual: String?) {
        guardar("titular_llavero", JSONObject().put("llavero", id).put("correo", correo ?: JSONObject.NULL)
            .put("titular_actual", titularActual ?: JSONObject.NULL))
    }

    private fun guardar(accion: String, datos: JSONObject) {
        if (guardando) return
        guardando = true
        cancelarRecarga()
        estado.text = "Guardando…"
        api.enviar(accion, datos, error = {
            guardando = false
            estado.text = it
            programarRecarga()
        }) {
            guardando = false
            cargar()
        }
    }

    private fun confirmar(titulo: String, mensaje: String, accion: () -> Unit) {
        AlertDialog.Builder(this).setTitle(titulo).setMessage(mensaje)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton("Confirmar") { _, _ -> accion() }.mostrarConEstiloDepartamentos()
    }

    private fun filas(respuesta: JSONObject): List<JSONObject> =
        respuesta.getJSONArray("items").let { items -> List(items.length()) { items.getJSONObject(it) } }

    companion object {
        private const val CORREO = "correo"

        internal fun abrir(contexto: Context, correo: String? = null) {
            contexto.startActivity(Intent(contexto, InventarioLlaveros::class.java).putExtra(CORREO, correo))
        }
    }
}
