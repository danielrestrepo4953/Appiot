package com.example.elitecybersecurityhub

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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

    @Test
    fun administrarDepartamentosRequiereUnaSesionDeLaApi() {
        SesionUsuario.iniciar("1")
        assertFalse(SesionUsuario.administraDepartamentos)

        SesionUsuario.iniciar("1", token = "sudo")
        assertTrue(SesionUsuario.administraDepartamentos)

        SesionUsuario.iniciar("", token = "administrador", administra = true)
        assertTrue(SesionUsuario.administraDepartamentos)

        SesionUsuario.iniciar("", token = "usuario")
        assertFalse(SesionUsuario.administraDepartamentos)
    }

    @Test
    fun unaRespuestaVencidaNoInvalidaUnaSesionMasNueva() {
        SesionUsuario.iniciar("1", token = "nuevo", usuario = 1)
        SesionUsuario.invalidarTokenDepartamentos("anterior")
        assertTrue(SesionUsuario.administraDepartamentos)

        SesionUsuario.invalidarTokenDepartamentos("nuevo")
        assertFalse(SesionUsuario.administraDepartamentos)
        assertNull(SesionUsuario.idUsuario)
    }

    @Test
    fun losPermisosActualizadosControlanElAccesoASensores() {
        SesionUsuario.iniciar("", token = "sesion")
        SesionUsuario.actualizarPermisos("anterior", sudo = true, administra = false)
        assertFalse(SesionUsuario.esSudo)
        assertFalse(SesionUsuario.administraDepartamentos)

        SesionUsuario.actualizarPermisos("sesion", sudo = false, administra = true)
        assertTrue(SesionUsuario.administraDepartamentos)

        SesionUsuario.actualizarPermisos("sesion", sudo = false, administra = false)
        assertFalse(SesionUsuario.administraDepartamentos)
    }

    @Test
    fun elNombrePerteneceALaSesionActual() {
        SesionUsuario.iniciar("", token = "actual", nombre = "  Ada Lovelace  ")
        SesionUsuario.actualizarPermisos("anterior", sudo = true, administra = true, nombre = "Otro Usuario")
        assertEquals("Ada Lovelace", SesionUsuario.nombreCuenta)

        SesionUsuario.actualizarPermisos("actual", sudo = false, administra = false)
        assertEquals("Ada Lovelace", SesionUsuario.nombreCuenta)
        SesionUsuario.actualizarPermisos("actual", sudo = false, administra = false, nombre = "Ada Byron")
        assertEquals("Ada Byron", SesionUsuario.nombreCuenta)

        SesionUsuario.cerrar()
        assertNull(SesionUsuario.nombreCuenta)
        SesionUsuario.iniciar("", token = "otra")
        assertNull(SesionUsuario.nombreCuenta)
    }
}
