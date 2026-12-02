package com.example.elitecybersecurityhub

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.core.widget.doAfterTextChanged
import cn.pedant.SweetAlert.SweetAlertDialog
import com.android.volley.Request
import com.android.volley.RequestQueue
import com.android.volley.toolbox.JsonObjectRequest
import com.android.volley.toolbox.Volley
import com.google.android.material.textfield.TextInputLayout
import org.json.JSONException
import org.json.JSONObject

class MainActivity2 : AppCompatActivity() {
    private lateinit var correologin: EditText
    private lateinit var contralogin: EditText
    private lateinit var dato: RequestQueue

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
        )
        setContentView(R.layout.activity_main2)
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.loginScroll)) { vista, insets ->
            val espacio = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout() or
                    WindowInsetsCompat.Type.ime()
            )
            vista.updatePadding(left = espacio.left, top = espacio.top, right = espacio.right, bottom = espacio.bottom)
            insets
        }
        correologin = findViewById(R.id.user_identificador)
        contralogin = findViewById(R.id.passlogin)
        val botonIngresar = findViewById<Button>(R.id.loginbtn)
        val recuperar = findViewById<Button>(R.id.recuperarbtn)
        val campoCorreo = findViewById<TextInputLayout>(R.id.loginCampoCorreo)
        val campoContrasena = findViewById<TextInputLayout>(R.id.loginCampoContrasena)
        dato = Volley.newRequestQueue(this)

        fun validarEmail(email: String): Boolean {
            val regex = Regex(
                "^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$"
            )
            return regex.matches(email)
        }

        fun validarContrasena(password: String): Boolean {
            val regex = Regex(
                "^(?=.*[a-z])(?=.*[A-Z])(?=.*\\d)(?=.*[@$!%*?&.#_\\-])[A-Za-z\\d@$!%*?&.#_\\-]{8,}$"
            )
            return regex.matches(password)
        }

        fun mostrarError() {
            SweetAlertDialog(this, SweetAlertDialog.ERROR_TYPE)
                .setTitleText("Error")
                .setContentText("Error en los datos ingresados.")
                .setConfirmText("Cerrar")
                .setConfirmClickListener { dialog ->
                    dialog.dismissWithAnimation()
                }
                .show()
        }

        fun mostrarCargando(
            rol: String, token: String? = null, administra: Boolean = false,
            usuario: Int? = null, nombre: String? = null
        ) {
            val pDialog = SweetAlertDialog(this, SweetAlertDialog.PROGRESS_TYPE)
            pDialog.titleText = "Cargando..."
            pDialog.setCancelable(false)
            pDialog.show()
            Handler(Looper.getMainLooper()).postDelayed({
                if (isFinishing || isDestroyed) return@postDelayed
                pDialog.dismissWithAnimation()
                SesionUsuario.iniciar(rol, token, administra, usuario, nombre)
                startActivity(Intent(this, Menuprincipal::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                })

            }, 3000) // 3000 milisegundos = 3 segundos
        }

        fun mostrarErrorEstado() {
            SweetAlertDialog(this, SweetAlertDialog.ERROR_TYPE)
                .setTitleText("Error")
                .setContentText("La cuenta ha sido deshabilitada.")
                .setConfirmText("Cerrar")
                .setConfirmClickListener { dialog ->
                    dialog.dismissWithAnimation()
                }
                .show()
        }

        fun consultarEstado(usu: String) {
            val url = "http://100.26.70.56/verificarestado.php?usu=$usu"
            val request = JsonObjectRequest(
                Request.Method.GET, url, null,
                { response ->
                    try {
                        if (isFinishing || isDestroyed) return@JsonObjectRequest
                        if (response.getString("estado") == "1") {
                            mostrarCargando(response.optString("rol"))
                        } else {
                            mostrarErrorEstado()
                        }
                    } catch (e: JSONException) {
                        e.printStackTrace()
                    }
                },
                { error ->
                    error.printStackTrace()
                }
            )
            dato.add(request)
        }

        fun consultarDatos(usu: String, pass: String) {
            if (ApiDepartamentos.configurada) {
                ApiDepartamentos(this, this).enviar(
                    "sesion",
                    JSONObject().put("email", usu).put("clave", pass),
                    token = null,
                    error = { mensaje ->
                        if (!isFinishing && !isDestroyed) {
                            SweetAlertDialog(this, SweetAlertDialog.ERROR_TYPE)
                                .setTitleText("Error al iniciar sesión")
                                .setContentText(mensaje)
                                .show()
                        }
                    }
                ) { respuesta ->
                    val rol = if (respuesta.optBoolean("sudo")) "1" else ""
                    if (!isFinishing && !isDestroyed) {
                        mostrarCargando(
                            rol, respuesta.getString("token"), respuesta.optBoolean("administra"),
                            respuesta.getInt("usuario"),
                            if (respuesta.isNull("nombre_completo")) null else respuesta.getString("nombre_completo")
                        )
                    }
                }
                return
            }
            val url = "http://100.26.70.56/apiconsultausu.php?usu=$usu&pass=$pass"
            val request = JsonObjectRequest(
                Request.Method.GET, url, null,
                { response ->
                    try {
                        val estado = response.getString("estado")
                        if (estado == "0" || estado.lowercase() == "false" || estado.toIntOrNull() == 0) {
                            mostrarError()
                        } else {

                            consultarEstado(usu)
                        }
                    } catch (e: JSONException) {
                        e.printStackTrace()
                    }
                },
                { error ->
                    error.printStackTrace()
                }
            )
            dato.add(request)
        }



        correologin.doAfterTextChanged { campoCorreo.error = null }
        contralogin.doAfterTextChanged { campoContrasena.error = null }
        contralogin.setOnEditorActionListener { _, accion, _ ->
            if (accion == EditorInfo.IME_ACTION_DONE) botonIngresar.performClick() else false
        }

        botonIngresar.setOnClickListener {
            val email = correologin.text.toString().trim()
            val clave = contralogin.text.toString().trim()
            campoCorreo.error = when {
                email.isEmpty() -> getString(R.string.login_correo_obligatorio)
                !validarEmail(email) -> getString(R.string.login_correo_invalido)
                else -> null
            }
            campoContrasena.error = when {
                clave.isEmpty() -> getString(R.string.login_contrasena_obligatoria)
                !validarContrasena(clave) -> getString(R.string.login_contrasena_invalida)
                else -> null
            }
            when {
                campoCorreo.error != null -> correologin.requestFocus()
                campoContrasena.error != null -> contralogin.requestFocus()
                else -> consultarDatos(email, clave)
            }
        }
        recuperar.setOnClickListener {
            startActivity(Intent(this, RecuperarContrasena::class.java))
        }
    }
}
