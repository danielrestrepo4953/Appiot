package com.example.elitecybersecurityhub

import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SesionUsuarioTest {
    @After
    fun cerrarSesion() {
        SesionUsuario.cerrar()
    }

    @Test
    fun soloSudoPuedeAccederAlCrud() {
        for (rol in listOf("2", "3", "", "desconocido")) {
            SesionUsuario.iniciar("1")
            assertTrue(SesionUsuario.esSudo)

            SesionUsuario.iniciar(rol)
            assertTrue(SesionUsuario.iniciada)
            assertFalse(SesionUsuario.esSudo)
        }
    }

    @Test
    fun cerrarSesionRevocaElAccesoDeSudo() {
        SesionUsuario.iniciar("1")
        SesionUsuario.cerrar()

        assertFalse(SesionUsuario.iniciada)
        assertFalse(SesionUsuario.esSudo)
    }
}
