package com.example.elitecybersecurityhub

import android.graphics.Color
import android.widget.EditText
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.annotation.IdRes
import androidx.annotation.LayoutRes
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding

internal fun AppCompatActivity.mostrarPantallaAppiot(@LayoutRes layout: Int, @IdRes contenido: Int = R.id.main) {
    enableEdgeToEdge(
        statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        navigationBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
    )
    setContentView(layout)
    ViewCompat.setOnApplyWindowInsetsListener(findViewById(contenido)) { vista, insets ->
        val espacio = insets.getInsets(
            WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout() or
                WindowInsetsCompat.Type.ime()
        )
        vista.updatePadding(left = espacio.left, top = espacio.top, right = espacio.right, bottom = espacio.bottom)
        insets
    }
}

internal fun EditText.estilizarCampoAppiot() {
    val alto = (52 * resources.displayMetrics.density).toInt()
    val margen = (12 * resources.displayMetrics.density).toInt()
    minHeight = alto
    setPadding(margen, paddingTop, margen, paddingBottom)
    setBackgroundResource(R.drawable.appiot_busqueda_fondo)
    setTextColor(ContextCompat.getColor(context, R.color.login_texto))
    setHintTextColor(ContextCompat.getColor(context, R.color.login_texto_secundario))
}

internal fun AlertDialog.Builder.mostrarConEstiloDepartamentos() {
    show().estilizarBotonesDepartamentos()
}

internal fun AlertDialog.estilizarBotonesDepartamentos() {
    for (tipo in listOf(AlertDialog.BUTTON_POSITIVE, AlertDialog.BUTTON_NEGATIVE)) {
        getButton(tipo)?.apply {
            backgroundTintList = null
            val principal = tipo == AlertDialog.BUTTON_POSITIVE
            setBackgroundResource(if (principal) R.drawable.departamentos_boton_dialogo else R.drawable.appiot_boton_dialogo_secundario)
            setTextColor(if (principal) Color.WHITE else ContextCompat.getColor(context, R.color.login_texto))
            isAllCaps = false
        }
    }
}
