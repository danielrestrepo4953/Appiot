package com.example.elitecybersecurityhub

import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.Button
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.PopupMenu
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import cn.pedant.SweetAlert.SweetAlertDialog

class Menuprincipal : AppCompatActivity() {
    private val tagCapacidades = Any()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!SesionUsuario.iniciada) {
            volverAlLogin()
            return
        }

        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
        )
        setContentView(R.layout.activity_menuprincipal)
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.menuPrincipalScroll)) { vista, insets ->
            val espacio = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            vista.updatePadding(left = espacio.left, top = espacio.top, right = espacio.right, bottom = espacio.bottom)
            insets
        }

        findViewById<Button>(R.id.CRUDbtn).setOnClickListener {
            if (SesionUsuario.esSudo) startActivity(Intent(this, Gestionusuarios::class.java))
        }

        findViewById<Button>(R.id.gestionarDepartamentos).setOnClickListener {
            if (SesionUsuario.tokenDepartamentos != null) {
                startActivity(Intent(this, GestionDepartamentos::class.java))
            }
        }

        findViewById<Button>(R.id.gestionarSensores).setOnClickListener {
            if (SesionUsuario.administraDepartamentos) {
                startActivity(Intent(this, GestionDepartamentos::class.java).putExtra("sensores", true))
            }
        }

        findViewById<Button>(R.id.llaveMovil).setOnClickListener { activarLlaveMovil() }

        findViewById<Button>(R.id.menuCuenta).setOnClickListener { ancla ->
            PopupMenu(this, ancla, Gravity.END).apply {
                menu.add(R.string.menu_principal_cerrar).setOnMenuItemClickListener {
                    confirmarCierre()
                    true
                }
                show()
            }
        }
    }

    private fun confirmarCierre() {
        SweetAlertDialog(this, SweetAlertDialog.WARNING_TYPE)
            .setTitleText(getString(R.string.menu_principal_cerrar))
            .setContentText(getString(R.string.menu_principal_confirmar_cierre))
            .setConfirmText("Sí")
            .setCancelText("No")
            .setConfirmClickListener { dialog ->
                dialog.dismissWithAnimation()
                if (SesionUsuario.tokenDepartamentos != null) {
                    ApiDepartamentos(applicationContext, this).enviar("cerrar", org.json.JSONObject())
                }
                SesionUsuario.cerrar()
                volverAlLogin()
            }
            .setCancelClickListener { dialog -> dialog.dismissWithAnimation() }
            .show()
    }

    override fun onResume() {
        super.onResume()
        if (!SesionUsuario.iniciada) return
        mostrarAcciones()
        val token = SesionUsuario.tokenDepartamentos ?: return
        ApiDepartamentos(this, tagCapacidades).enviar("capacidades", token = token, error = {
            if (!isFinishing && !isDestroyed) mostrarAcciones()
        }) { permisos ->
            SesionUsuario.actualizarPermisos(
                token, permisos.optBoolean("sudo"), permisos.optBoolean("administra"),
                if (permisos.isNull("nombre_completo")) null else permisos.getString("nombre_completo")
            )
            if (!isFinishing && !isDestroyed) mostrarAcciones()
        }
    }

    override fun onDestroy() {
        ApiDepartamentos(this, tagCapacidades).cancelar()
        super.onDestroy()
    }

    private fun mostrarAcciones() {
        findViewById<Button>(R.id.menuCuenta).text = SesionUsuario.nombreCuenta ?: getString(R.string.menu_principal_cuenta)
        findViewById<Button>(R.id.CRUDbtn).visibility = if (SesionUsuario.esSudo) View.VISIBLE else View.GONE
        findViewById<Button>(R.id.gestionarDepartamentos).visibility =
            if (SesionUsuario.tokenDepartamentos != null) View.VISIBLE else View.GONE
        findViewById<Button>(R.id.gestionarSensores).visibility =
            if (SesionUsuario.administraDepartamentos) View.VISIBLE else View.GONE
        findViewById<Button>(R.id.llaveMovil).visibility =
            if (SesionUsuario.idUsuario != null &&
                packageManager.hasSystemFeature(PackageManager.FEATURE_NFC_HOST_CARD_EMULATION)) {
                View.VISIBLE
            } else {
                View.GONE
            }
        findViewById<View>(R.id.menuAcciones).visibility =
            if (SesionUsuario.esSudo || SesionUsuario.tokenDepartamentos != null) View.VISIBLE else View.GONE
    }

    private fun volverAlLogin() {
        startActivity(Intent(this, MainActivity2::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        })
    }
}
