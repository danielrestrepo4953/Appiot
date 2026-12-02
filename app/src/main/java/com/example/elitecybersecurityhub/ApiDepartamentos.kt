package com.example.elitecybersecurityhub

import android.content.Context
import android.net.Uri
import com.android.volley.Request
import com.android.volley.toolbox.JsonObjectRequest
import com.android.volley.toolbox.Volley
import org.json.JSONObject

internal class ApiDepartamentos(context: Context, private val tag: Any) {
    private val contexto = context.applicationContext
    private val cola = obtenerCola(contexto)

    fun cancelar() = cola.cancelAll(tag)

    fun enviar(
        accion: String,
        cuerpo: JSONObject? = null,
        parametros: Map<String, Any> = emptyMap(),
        token: String? = SesionUsuario.tokenDepartamentos,
        error: (String) -> Unit = {},
        exito: (JSONObject) -> Unit = {}
    ) {
        val url = Uri.parse(BuildConfig.DEPARTAMENTOS_API_URL).buildUpon()
            .appendQueryParameter("accion", accion)
        parametros.forEach { (nombre, valor) -> url.appendQueryParameter(nombre, valor.toString()) }
        val metodo = if (cuerpo == null) Request.Method.GET else Request.Method.POST
        val solicitud = object : JsonObjectRequest(metodo, url.toString(), cuerpo, { exito(it) }, {
            val mensaje = it.networkResponse?.data?.toString(Charsets.UTF_8)?.let { datos ->
                runCatching { JSONObject(datos).getString("error") }.getOrNull()
            }
            if (token != null && it.networkResponse?.statusCode == 401) {
                SesionUsuario.invalidarTokenDepartamentos(token)
                error(contexto.getString(R.string.departamentos_sesion_vencida))
            } else {
                error(mensaje ?: "No se pudo conectar con el servidor.")
            }
        }) {
            override fun getHeaders(): Map<String, String> =
                token?.let { mapOf("Authorization" to "Bearer $it") }.orEmpty()
        }
        solicitud.tag = tag
        solicitud.setShouldCache(false)
        solicitud.retryPolicy = com.android.volley.DefaultRetryPolicy(8_000, 0, 1f)
        cola.add(solicitud)
    }

    companion object {
        private var colaCompartida: com.android.volley.RequestQueue? = null

        private fun obtenerCola(context: Context): com.android.volley.RequestQueue =
            colaCompartida ?: Volley.newRequestQueue(context.applicationContext).also { colaCompartida = it }

        val configurada: Boolean
            get() = BuildConfig.DEPARTAMENTOS_API_URL.isNotEmpty()
    }
}
