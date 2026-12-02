package com.example.elitecybersecurityhub

internal object SesionUsuario {
    private enum class Acceso { SIN_SESION, USUARIO, SUDO }

    private const val ROL_SUDO = "1"
    private var acceso = Acceso.SIN_SESION

    var tokenDepartamentos: String? = null
        private set

    var administraDepartamentos: Boolean = false
        private set

    var idUsuario: Int? = null
        private set

    var nombreCuenta: String? = null
        private set

    var usuarioLlaveMovil: Int? = null

    val iniciada: Boolean
        get() = acceso != Acceso.SIN_SESION

    val esSudo: Boolean
        get() = acceso == Acceso.SUDO

    fun iniciar(
        rol: String, token: String? = null, administra: Boolean = false,
        usuario: Int? = null, nombre: String? = null
    ) {
        nombreCuenta = nombre?.trim()?.takeIf { it.isNotEmpty() }
        idUsuario = usuario
        usuarioLlaveMovil = null
        tokenDepartamentos = token
        administraDepartamentos = token != null && (administra || rol == ROL_SUDO)
        acceso = if (rol == ROL_SUDO) Acceso.SUDO else Acceso.USUARIO
    }

    fun actualizarPermisos(token: String, sudo: Boolean, administra: Boolean, nombre: String? = null) {
        if (tokenDepartamentos != token) return
        acceso = if (sudo) Acceso.SUDO else Acceso.USUARIO
        administraDepartamentos = sudo || administra
        if (nombre != null) nombreCuenta = nombre.trim().takeIf { it.isNotEmpty() }
    }

    fun invalidarTokenDepartamentos(token: String) {
        if (tokenDepartamentos != token) return
        nombreCuenta = null
        idUsuario = null
        usuarioLlaveMovil = null
        tokenDepartamentos = null
        administraDepartamentos = false
    }

    fun cerrar() {
        nombreCuenta = null
        idUsuario = null
        usuarioLlaveMovil = null
        tokenDepartamentos = null
        administraDepartamentos = false
        acceso = Acceso.SIN_SESION
    }
}
