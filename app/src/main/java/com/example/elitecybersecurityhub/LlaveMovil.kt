package com.example.elitecybersecurityhub

import android.nfc.cardemulation.HostApduService
import android.os.Bundle
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.Signature
import java.security.spec.ECGenParameterSpec

internal object LlaveMovil {
    private fun alias(usuario: Int) = "appiot-nfc-$usuario"
    private fun almacen() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    fun clavePublica(usuario: Int): ByteArray {
        val nombre = alias(usuario)
        val almacen = almacen()
        if (!almacen.containsAlias(nombre)) {
            KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore").apply {
                initialize(
                    KeyGenParameterSpec.Builder(nombre, KeyProperties.PURPOSE_SIGN)
                        .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                        .setDigests(KeyProperties.DIGEST_SHA256)
                        .build()
                )
                generateKeyPair()
            }
        }
        return requireNotNull(almacen().getCertificate(nombre)).publicKey.encoded
    }

    fun responder(usuario: Int, desafio: ByteArray): ByteArray {
        val entrada = almacen().getEntry(alias(usuario), null) as KeyStore.PrivateKeyEntry
        val id = MessageDigest.getInstance("SHA-256").digest(entrada.certificate.publicKey.encoded)
        val firma = Signature.getInstance("SHA256withECDSA").run {
            initSign(entrada.privateKey)
            update(desafio)
            sign()
        }
        return id + firma
    }
}

class LlaveMovilNfcService : HostApduService() {
    private var seleccionada = false
    private val correcto = byteArrayOf(0x90.toByte(), 0x00)
    private val rechazado = byteArrayOf(0x69, 0x85.toByte())
    private val seleccionar = byteArrayOf(0x00, 0xA4.toByte(), 0x04, 0x00, 0x07,
        0xF0.toByte(), 0x41, 0x50, 0x50, 0x49, 0x4F, 0x54)

    override fun processCommandApdu(comando: ByteArray?, extras: Bundle?): ByteArray {
        val usuario = SesionUsuario.usuarioLlaveMovil ?: return rechazado
        if (comando == null) return rechazado
        if (comando.contentEquals(seleccionar) ||
            comando.contentEquals(seleccionar + byteArrayOf(0))) {
            seleccionada = true
            return correcto
        }
        val cabecera = byteArrayOf(0x80.toByte(), 0x10, 0x00, 0x00, 0x20)
        if (!seleccionada || comando.size !in 37..38 ||
            !comando.copyOfRange(0, 5).contentEquals(cabecera) ||
            (comando.size == 38 && comando.last() != 0.toByte())) return rechazado
        seleccionada = false
        return runCatching { LlaveMovil.responder(usuario, comando.copyOfRange(5, 37)) + correcto }
            .getOrDefault(rechazado)
    }

    override fun onDeactivated(reason: Int) {
        seleccionada = false
    }
}
