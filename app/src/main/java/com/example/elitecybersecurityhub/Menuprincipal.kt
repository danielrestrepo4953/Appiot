package com.example.elitecybersecurityhub

import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.View
import android.widget.Button
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import cn.pedant.SweetAlert.SweetAlertDialog

class Menuprincipal : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!SesionUsuario.iniciada) {
            volverAlLogin()
            return
        }

        enableEdgeToEdge()
        setContentView(R.layout.activity_menuprincipal)

        val crud = findViewById<Button>(R.id.CRUDbtn)
        if (SesionUsuario.esSudo) {
            crud.visibility = View.VISIBLE
            crud.setOnClickListener {
                startActivity(Intent(this, Gestionusuarios::class.java))
            }
        }

        if (SesionUsuario.administraDepartamentos) {
            findViewById<Button>(R.id.gestionarDepartamentos).apply {
                visibility = View.VISIBLE
                setOnClickListener {
                    startActivity(Intent(this@Menuprincipal, GestionDepartamentos::class.java))
                }
            }
        }

        if (SesionUsuario.idUsuario != null &&
            packageManager.hasSystemFeature(PackageManager.FEATURE_NFC_HOST_CARD_EMULATION)) {
            findViewById<Button>(R.id.llaveMovil).apply {
                visibility = View.VISIBLE
                setOnClickListener { activarLlaveMovil() }
            }
        }

        findViewById<Button>(R.id.button7).setOnClickListener {
            SweetAlertDialog(this, SweetAlertDialog.WARNING_TYPE)
                .setTitleText("¿Estás seguro?")
                .setContentText("Se va a cerrar la sesión.")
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
                .setCancelClickListener { dialog ->
                    dialog.dismissWithAnimation()
                }
                .show()
        }
    }

    private fun volverAlLogin() {
        startActivity(Intent(this, MainActivity2::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        })
    }
}
