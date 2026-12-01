package com.example.elitecybersecurityhub

internal object SesionUsuario {
    private enum class Acceso { SIN_SESION, USUARIO, SUDO }

    private const val ROL_SUDO = "1"
    private var acceso = Acceso.SIN_SESION

    val iniciada: Boolean
        get() = acceso != Acceso.SIN_SESION

    val esSudo: Boolean
        get() = acceso == Acceso.SUDO

    fun iniciar(rol: String) {
        acceso = if (rol == ROL_SUDO) Acceso.SUDO else Acceso.USUARIO
    }

    fun cerrar() {
        acceso = Acceso.SIN_SESION
    }
}
