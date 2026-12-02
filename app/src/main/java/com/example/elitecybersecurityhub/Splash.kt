package com.example.elitecybersecurityhub

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.WindowManager
import androidx.appcompat.app.AppCompatActivity
import com.airbnb.lottie.LottieAnimationView

class Splash : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        mostrarPantallaAppiot(R.layout.activity_splash)
        findViewById<LottieAnimationView>(R.id.splashAnimation).apply {
            setFailureListener { error ->
                Log.w("Splash", "No se pudo cargar la animación de inicio", error)
                setImageResource(R.drawable.umenizulu)
            }
            setAnimation(R.raw.loading)
            playAnimation()
        }
        this.getWindow().setFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN,
            WindowManager.LayoutParams.FLAG_FULLSCREEN);

        Handler(Looper.getMainLooper()).postDelayed({
            // Cargamos el Activity principal
            val intent = Intent(this, MainActivity2::class.java)
            startActivity(intent)
            // Cerramos el Activity Principal que en este caso es el MainActivity
            finish()
        }, 7000) // Tiempo de espera en milisegundos

    }
}