package com.example.elitecybersecurityhub

import android.content.Intent
import android.content.res.ColorStateList
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

class PuertaDepartamento : AppCompatActivity() {
    private val departamento get() = intent.getIntExtra("departamento", 0)
    private val nombre get() = intent.getStringExtra("nombreDepartamento").orEmpty()
    private val handler = Handler(Looper.getMainLooper())
    private val consultar = Runnable { cargarEstado() }
    private val cuenta = object : Runnable {
        override fun run() {
            mostrarEstado()
            if (visible) handler.postDelayed(this, 500)
        }
    }
    private lateinit var api: ApiDepartamentos
    private lateinit var lecturas: ApiDepartamentos
    private lateinit var historialApi: ApiDepartamentos
    private lateinit var botonPuerta: Button
    private lateinit var masHistorial: Button
    private lateinit var estado: TextView
    private lateinit var errores: TextView
    private lateinit var lista: ListView
    private lateinit var acciones: LinearLayout
    private var visible = false
    private var operando = false
    private var abierta: Boolean? = null
    private var cerrarEn = 0L
    private var siguienteEvento: Long? = null
    private var contenidoHistorial: String? = null
    private var filasHistorial: List<String> = emptyList()
    private var paginando = false
    private var ultimaConsultaHistorial = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (departamento <= 0 || SesionUsuario.tokenDepartamentos == null) {
            finish()
            return
        }
        api = ApiDepartamentos(this, this)
        lecturas = ApiDepartamentos(this, Any())
        historialApi = ApiDepartamentos(this, Any())
        mostrarPantallaAppiot(R.layout.activity_gestion_departamentos, R.id.gestionDepartamentosRaiz)
        findViewById<TextView>(R.id.gestionTitulo).text = nombre
        acciones = findViewById(R.id.gestionAcciones)
        lista = findViewById(R.id.gestionLista)
        errores = findViewById(R.id.gestionEstado)
        estado = TextView(this).apply {
            gravity = android.view.Gravity.CENTER
            setTextColor(ContextCompat.getColor(context, R.color.login_texto_secundario))
        }
        acciones.addView(estado)
        botonPuerta = boton("Abrir") { operar() }
        botonPuerta.isEnabled = false
        if (intent.getBooleanExtra("gestiona", false)) {
            boton("Gestionar miembros") {
                startActivity(Intent(this, GestionDepartamentos::class.java).apply {
                    putExtra("departamento", departamento)
                    putExtra("nombreDepartamento", nombre)
                })
            }
        }
        val encabezado = TextView(this).apply {
            text = "Historial de apertura y cierre"
            setTextAppearance(android.R.style.TextAppearance_Material_Subhead)
            setTextColor(ContextCompat.getColor(context, R.color.login_texto))
            val margen = (8 * resources.displayMetrics.density).toInt()
            setPadding(margen, margen, margen, margen)
        }
        lista.addHeaderView(encabezado, null, false)
        masHistorial = layoutInflater.inflate(R.layout.departamentos_boton, lista, false) as Button
        masHistorial.text = "Cargar eventos anteriores"
        masHistorial.setOnClickListener { siguienteEvento?.let { cargarHistorial(it) } }
        masHistorial.visibility = Button.GONE
        lista.addFooterView(masHistorial, null, false)
        mostrarEstado()
    }

    override fun onResume() {
        super.onResume()
        if (!::api.isInitialized) return
        visible = true
        abierta = null
        mostrarEstado()
        cargarEstado()
        if (!paginando) cargarHistorial()
        handler.post(cuenta)
    }

    override fun onPause() {
        visible = false
        handler.removeCallbacks(consultar)
        handler.removeCallbacks(cuenta)
        if (::lecturas.isInitialized) lecturas.cancelar()
        if (::historialApi.isInitialized) historialApi.cancelar()
        super.onPause()
    }

    override fun onDestroy() {
        if (::api.isInitialized) api.cancelar()
        super.onDestroy()
    }

    private fun boton(texto: String, accion: () -> Unit): Button {
        val vista = layoutInflater.inflate(R.layout.departamentos_boton, acciones, false) as Button
        vista.text = texto
        vista.setOnClickListener { accion() }
        acciones.addView(vista)
        return vista
    }

    private fun cargarEstado() {
        if (!visible || operando || SesionUsuario.tokenDepartamentos == null) return
        lecturas.enviar("estado_puerta", parametros = mapOf("departamento" to departamento), error = {
            abierta = null
            mostrarEstado()
            errores.text = it
            historialApi.cancelar()
            lista.adapter = null
            contenidoHistorial = null
            filasHistorial = emptyList()
            siguienteEvento = null
            paginando = false
            masHistorial.visibility = Button.GONE
            programarConsulta()
        }) {
            val cambio = abierta != it.getBoolean("abierta")
            actualizarEstado(it)
            if (!paginando && (cambio || SystemClock.elapsedRealtime() - ultimaConsultaHistorial >= 10_000L)) {
                cargarHistorial()
            }
            programarConsulta()
        }
    }

    private fun programarConsulta() {
        handler.removeCallbacks(consultar)
        if (visible && SesionUsuario.tokenDepartamentos != null) {
            val demora = if (abierta == true) {
                (cerrarEn - SystemClock.elapsedRealtime() + 30L).coerceIn(100L, 2_000L)
            } else 2_000L
            handler.postDelayed(consultar, demora)
        }
    }

    private fun actualizarEstado(datos: JSONObject) {
        abierta = datos.getBoolean("abierta")
        cerrarEn = SystemClock.elapsedRealtime() + datos.getLong("restante_ms")
        mostrarEstado()
    }

    private fun mostrarEstado() {
        val restante = ((cerrarEn - SystemClock.elapsedRealtime() + 999L) / 1000L).coerceAtLeast(0)
        val esAbierta = abierta == true
        estado.text = when (abierta) {
            null -> "Puerta simulada · Estado sin confirmar"
            false -> "Puerta simulada · Cerrada"
            true -> if (restante > 0) "Puerta simulada · Cierra en $restante s" else "Puerta simulada · Verificando cierre…"
        }
        botonPuerta.text = if (esAbierta) "Cerrar" else "Abrir"
        val color = if (esAbierta) R.color.departamentos_rojo else R.color.puerta_abrir_verde
        botonPuerta.backgroundTintList = ColorStateList.valueOf(ContextCompat.getColor(this, color))
        botonPuerta.isEnabled = !operando && abierta != null && (!esAbierta || restante > 0) &&
            SesionUsuario.tokenDepartamentos != null
    }

    private fun operar() {
        val actual = abierta ?: return
        if (operando) return
        operando = true
        errores.text = ""
        handler.removeCallbacks(consultar)
        lecturas.cancelar()
        mostrarEstado()
        val datos = JSONObject().put("departamento", departamento).put("operacion", if (actual) "cerrar" else "abrir")
        api.enviar("operar_puerta", datos, error = {
            operando = false
            errores.text = it
            abierta = null
            mostrarEstado()
            if (visible && SesionUsuario.tokenDepartamentos != null) cargarEstado()
        }) {
            operando = false
            actualizarEstado(it)
            if (visible) {
                cargarHistorial()
                programarConsulta()
            }
        }
    }

    private fun cargarHistorial(antes: Long? = null) {
        ultimaConsultaHistorial = SystemClock.elapsedRealtime()
        historialApi.cancelar()
        val parametros = buildMap<String, Any> {
            put("departamento", departamento)
            if (antes != null) put("antes", antes)
        }
        masHistorial.isEnabled = false
        historialApi.enviar("historial_puerta", parametros = parametros, error = {
            errores.text = it
            masHistorial.isEnabled = true
        }) { respuesta ->
            val eventos = respuesta.getJSONArray("items")
            val contenido = eventos.toString()
            paginando = antes != null
            siguienteEvento = if (respuesta.optBoolean("hay_mas")) eventos.getJSONObject(eventos.length() - 1).getLong("id") else null
            masHistorial.isEnabled = true
            masHistorial.visibility = if (siguienteEvento == null) Button.GONE else Button.VISIBLE
            if (contenido != contenidoHistorial || antes != null) {
                contenidoHistorial = contenido
                val filas = List(eventos.length()) { resumir(eventos.getJSONObject(it)) }
                val posicion = lista.firstVisiblePosition
                val margen = lista.getChildAt(0)?.top ?: 0
                filasHistorial = if (antes == null) filas else filasHistorial + filas
                lista.adapter = ArrayAdapter(this, R.layout.appiot_fila_lista,
                    filasHistorial.ifEmpty { listOf("Aún no hay eventos.") })
                if (antes != null) lista.setSelectionFromTop(posicion, margen)
            }
        }
    }

    private fun resumir(evento: JSONObject): String {
        val fechaApi = evento.getString("fecha")
        val formatoApi = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.ROOT).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val fecha = formatoApi.parse(fechaApi)?.let {
            SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()).format(it)
        } ?: fechaApi
        val tipo = evento.getString("accion")
        val exito = evento.getInt("exitoso") == 1
        val origen = when (evento.optString("origen")) {
            "app_movil" -> "App móvil"
            "telefono_nfc" -> "Teléfono NFC"
            "llavero_fisico" -> "Llavero físico"
            "sistema" -> "Sistema"
            else -> if (tipo == "cierre_automatico") "Sistema" else "Sin registro"
        }
        val accion = when (tipo) {
            "abrir" -> "Apertura"
            "cerrar" -> "Cierre"
            "validar_acceso" -> if (exito) "Acceso autorizado" else "Acceso rechazado"
            else -> "Cierre automático"
        }
        val resultado = if (tipo == "validar_acceso") "" else if (exito) " · Exitoso" else " · Fallido"
        val motivo = if (evento.isNull("motivo")) "" else " · ${evento.getString("motivo")}"
        return "$fecha · ${evento.getString("actor")}\n$accion · $origen$resultado$motivo"
    }
}
