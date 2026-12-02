package com.example.elitecybersecurityhub

import android.app.Application
import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModelProvider
import org.json.JSONObject

class CrearDepartamento : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!SesionUsuario.esSudo || !SesionUsuario.administraDepartamentos) {
            finish()
            return
        }

        mostrarPantallaAppiot(R.layout.activity_crear_departamento, R.id.crearDepartamentoRaiz)
        val nombre = findViewById<EditText>(R.id.crearDepartamentoNombre)
        val guardar = findViewById<Button>(R.id.crearDepartamentoGuardar)
        val cancelar = findViewById<Button>(R.id.crearDepartamentoCancelar)
        val estado = findViewById<TextView>(R.id.crearDepartamentoEstado)
        val modelo = ViewModelProvider(this)[CreacionDepartamentoViewModel::class.java]
        val bloquearRetroceso = object : OnBackPressedCallback(false) {
            override fun handleOnBackPressed() = Unit
        }
        onBackPressedDispatcher.addCallback(this, bloquearRetroceso)

        cancelar.setOnClickListener { finish() }
        guardar.setOnClickListener {
            val valor = nombre.text.toString().trim()
            if (valor.isEmpty()) {
                nombre.error = getString(R.string.nombre_departamento_obligatorio)
                nombre.requestFocus()
            } else {
                modelo.guardar(valor)
            }
        }
        modelo.estado.observe(this) { resultado ->
            if (resultado.completado) {
                finish()
                return@observe
            }
            bloquearRetroceso.isEnabled = resultado.guardando
            nombre.isEnabled = !resultado.guardando
            guardar.isEnabled = !resultado.guardando
            cancelar.isEnabled = !resultado.guardando
            estado.text = if (resultado.guardando) getString(R.string.departamento_guardando) else resultado.error
            estado.isVisible = resultado.guardando || resultado.error != null
        }
    }
}

internal class CreacionDepartamentoViewModel(application: Application) : AndroidViewModel(application) {
    data class Estado(
        val guardando: Boolean = false,
        val completado: Boolean = false,
        val error: String? = null,
    )

    val estado = MutableLiveData(Estado())
    private val api = ApiDepartamentos(application, this)

    fun guardar(nombre: String) {
        if (estado.value?.guardando == true || estado.value?.completado == true) return
        estado.value = Estado(guardando = true)
        api.enviar("crear", JSONObject().put("nombre", nombre), error = {
            estado.value = Estado(error = it)
        }) {
            estado.value = Estado(completado = true)
        }
    }

    override fun onCleared() {
        api.cancelar()
        super.onCleared()
    }
}
