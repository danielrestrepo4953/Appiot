package com.example.elitecybersecurityhub

import android.view.LayoutInflater
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.ListView
import android.widget.TextView
import androidx.appcompat.view.ContextThemeWrapper
import androidx.appcompat.widget.SearchView
import androidx.recyclerview.widget.RecyclerView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.airbnb.lottie.LottieAnimationView
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PantallasAppiotTest {
    @Test
    fun lasPantallasRedisenadasConservanLosControlesQueUsaCadaActividad() {
        val instrumentacion = InstrumentationRegistry.getInstrumentation()
        instrumentacion.runOnMainSync {
            val contexto = ContextThemeWrapper(instrumentacion.targetContext, R.style.Theme_EliteCybersecurityHub)
            val inflater = LayoutInflater.from(contexto)
            fun verificar(layout: Int, vararg controles: Pair<Int, Class<out View>>) {
                val pantalla = inflater.inflate(layout, null)
                for ((id, tipo) in controles) {
                    assertTrue(contexto.resources.getResourceEntryName(id), tipo.isInstance(pantalla.findViewById<View>(id)))
                }
            }

            verificar(R.layout.activity_splash, R.id.splashAnimation to LottieAnimationView::class.java)
            verificar(R.layout.activity_recuperar_contrasena, R.id.correover to EditText::class.java,
                R.id.codigo to EditText::class.java, R.id.textView7 to TextView::class.java,
                R.id.verificarbtn to Button::class.java, R.id.retroceder to ImageView::class.java)
            verificar(R.layout.activity_crearcontrasena, R.id.crearcon to EditText::class.java,
                R.id.repetircon to EditText::class.java, R.id.crear to Button::class.java)
            verificar(R.layout.activity_gestionusuarios, R.id.ingresarusuarios to Button::class.java,
                R.id.button4 to Button::class.java)
            verificar(R.layout.activity_registrarusuario, R.id.nombres2 to EditText::class.java,
                R.id.apellidos2 to EditText::class.java, R.id.correoregistrar2 to EditText::class.java,
                R.id.contrasenaregistrar2 to EditText::class.java, R.id.confirmarcontrasena2 to EditText::class.java,
                R.id.registrobtn to Button::class.java)
            verificar(R.layout.activity_listausuarios, R.id.rvUsuarios to RecyclerView::class.java,
                R.id.searchViewUsuarios to SearchView::class.java)
            verificar(R.layout.activity_itemusuario, R.id.tvNombreCompleto to TextView::class.java,
                R.id.tvCorreoItem to TextView::class.java)
            verificar(R.layout.activity_usuariocrud, R.id.idtext to EditText::class.java,
                R.id.modnombre to EditText::class.java, R.id.modapellido to EditText::class.java,
                R.id.modemail to EditText::class.java, R.id.modbtn to Button::class.java,
                R.id.eliminarbtn to Button::class.java, R.id.llaverosDelUsuario to Button::class.java)
            verificar(R.layout.activity_crear_departamento, R.id.crearDepartamentoNombre to EditText::class.java,
                R.id.crearDepartamentoGuardar to Button::class.java, R.id.crearDepartamentoCancelar to Button::class.java)
            verificar(R.layout.activity_gestion_departamentos, R.id.gestionTitulo to TextView::class.java,
                R.id.buscarInventarioLlaveros to EditText::class.java, R.id.gestionLista to ListView::class.java)
            verificar(R.layout.dialog_seleccionar_miembro, R.id.buscarMiembro to EditText::class.java,
                R.id.listaCandidatos to ListView::class.java)
        }
    }
}
