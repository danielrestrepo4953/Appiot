package com.example.elitecybersecurityhub

import android.content.Intent
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import org.json.JSONObject

class GestionDepartamentos : AppCompatActivity() {
    private lateinit var api: ApiDepartamentos
    private lateinit var lista: ListView
    private lateinit var estado: TextView
    private lateinit var acciones: LinearLayout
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
        if (!SesionUsuario.administraDepartamentos) {
            finish()
            return
        }
        api = ApiDepartamentos(this, this)
        setContentView(R.layout.activity_gestion_departamentos)
        val raiz = findViewById<View>(R.id.gestionDepartamentosRaiz)
        val margen = raiz.paddingTop
        ViewCompat.setOnApplyWindowInsetsListener(raiz) { vista, insets ->
            val barras = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            vista.updatePadding(
                left = margen + barras.left, top = margen + barras.top,
                right = margen + barras.right, bottom = margen + barras.bottom
            )
            insets
        }

        lista = findViewById(R.id.gestionLista)
        estado = findViewById(R.id.gestionEstado)
        acciones = findViewById(R.id.gestionAcciones)
        findViewById<TextView>(R.id.gestionTitulo).text = when {
            usuario > 0 -> "Llaveros de ${intent.getStringExtra("nombreUsuario").orEmpty()}"
            departamento > 0 -> nombreDepartamento
            else -> getString(R.string.gestionar_departamentos)
        }
        if (departamento > 0) boton("Volver") { finish() }
        when {
            usuario > 0 -> boton("Agregar llavero") { agregarLlavero() }
            departamento > 0 -> {
                boton("Agregar miembro") { asignarMiembro() }
                if (esSudo) boton("Dar de baja departamento") { darDeBaja() }
            }
            esSudo -> boton("Crear departamento") {
                formulario("Crear departamento", listOf(Campo("Nombre"))) { (nombre) ->
                    guardar("crear", JSONObject().put("nombre", nombre))
                }
            }
        }
        boton("Actualizar") { cargar() }
    }

    override fun onResume() {
        super.onResume()
        if (::api.isInitialized) cargar()
    }

    override fun onDestroy() {
        if (::api.isInitialized) api.cancelar()
        super.onDestroy()
    }

    private fun boton(texto: String, accion: () -> Unit) {
        acciones.addView(Button(this).apply {
            text = texto
            setOnClickListener { accion() }
        })
    }

    private fun cargar() {
        val operacion = when {
            usuario > 0 -> "llaveros"
            departamento > 0 -> "miembros"
            else -> "departamentos"
        }
        estado.text = "Cargando…"
        lista.adapter = null
        api.enviar(operacion, parametros = parametros, error = ::mostrarError) { respuesta ->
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
            lista.adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, filas.map {
                when {
                    usuario > 0 -> resumenLlavero(it)
                    departamento > 0 -> "${nombreMiembro(it)} · ${it.getString("nombre_rol")}"
                    else -> it.getString("nombre")
                }
            })
            lista.setOnItemClickListener { _, _, indice, _ ->
                val fila = filas[indice]
                when {
                    usuario > 0 -> cambiarEstado(fila)
                    departamento > 0 -> abrir(departamento, nombreDepartamento, fila.getInt("id"), nombreMiembro(fila))
                    else -> abrir(fila.getInt("id"), fila.getString("nombre"))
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
        return "${fila.getString("nombre")}\nGeneral: ${texto(general)} · Departamento: ${texto(especifico)}"
    }

    private fun abrir(depto: Int, nombre: String, miembro: Int = 0, persona: String = "") {
        startActivity(Intent(this, GestionDepartamentos::class.java).apply {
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
            .show()
    }

    private fun asignarMiembro() {
        val campo = Campo("Correo de una cuenta existente", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS)
        fun asignar(rol: Int) {
            formulario("Asignar miembro", listOf(campo)) { (email) ->
                guardar("asignar", alcance().put("email", email).put("rol", rol))
            }
        }
        if (esSudo) {
            AlertDialog.Builder(this)
                .setTitle("Rol en el departamento")
                .setItems(arrayOf("Usuario", "Administrador")) { _, indice -> asignar(if (indice == 0) 3 else 2) }
                .setNegativeButton("Cancelar", null)
                .show()
        } else {
            asignar(3)
        }
    }

    private fun agregarLlavero() {
        formulario("Agregar llavero", listOf(Campo("Nombre"), Campo("Identificador que entrega el lector"))) { (nombre, id) ->
            guardar("agregar_llavero", alcance().put("nombre", nombre).put("identificador", id))
        }
    }

    private fun cambiarEstado(fila: JSONObject) {
        val niveles = if (esSudo) listOf("departamento", "general") else listOf("departamento")
        val opciones = niveles.map { nivel ->
            val activo = fila.getInt(if (nivel == "general") "general" else "especifico") == 1
            val accion = if (activo) "Inhabilitar" else "Habilitar"
            val alcance = if (nivel == "general") "en todos los departamentos" else "en este departamento"
            "$accion $alcance"
        }
        AlertDialog.Builder(this)
            .setTitle(fila.getString("nombre"))
            .setItems(opciones.toTypedArray()) { _, indice ->
                val nivel = niveles[indice]
                val campo = if (nivel == "general") "general" else "especifico"
                val nuevoEstado = if (fila.getInt(campo) == 1) 0 else 1
                val datos = alcance().put("llavero", fila.getInt("id")).put("nivel", nivel).put("estado", nuevoEstado)
                if (nivel == "general") {
                    AlertDialog.Builder(this)
                        .setMessage(opciones[indice] + " este llavero")
                        .setNegativeButton("Cancelar", null)
                        .setPositiveButton("Confirmar") { _, _ -> guardar("estado_llavero", datos) }
                        .show()
                } else {
                    guardar("estado_llavero", datos)
                }
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun alcance() = JSONObject(parametros)

    private fun guardar(accion: String, datos: JSONObject, exito: () -> Unit = ::cargar) {
        estado.text = "Guardando…"
        api.enviar(accion, datos, error = ::mostrarError) { exito() }
    }

    private fun mostrarError(mensaje: String) {
        estado.text = mensaje
    }

    private data class Campo(val etiqueta: String, val tipo: Int = InputType.TYPE_CLASS_TEXT)

    private fun formulario(titulo: String, campos: List<Campo>, guardar: (List<String>) -> Unit) {
        val contenido = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val entradas = campos.map { campo ->
            EditText(this).apply {
                hint = campo.etiqueta
                inputType = campo.tipo
                setSingleLine()
                contenido.addView(this)
            }
        }
        val dialogo = AlertDialog.Builder(this).setTitle(titulo).setView(contenido)
            .setNegativeButton("Cancelar", null).setPositiveButton("Guardar", null).create()
        dialogo.setOnShowListener {
            dialogo.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val vacio = entradas.firstOrNull { it.text.isBlank() }
                if (vacio != null) {
                    vacio.error = "Campo obligatorio"
                } else {
                    dialogo.dismiss()
                    guardar(entradas.map { it.text.toString().trim() })
                }
            }
        }
        dialogo.show()
    }
}
