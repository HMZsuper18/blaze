package com.hamzah.blaze.transfer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.ECGenParameterSpec

class SelfSignedCertTest {
    @Test
    fun generatedCertificateParsesAndVerifiesWithItsPublicKey() {
        val generator = KeyPairGenerator.getInstance("EC")
        generator.initialize(ECGenParameterSpec("secp256r1"))
        val pair = generator.generateKeyPair()
        val cert = SelfSignedCert.generate(pair, "Blaze-Test")
        cert.checkValidity()
        cert.verify(pair.public)
        assertEquals("CN=Blaze-Test", cert.subjectX500Principal.name)
        assertEquals("CN=Blaze-Test", cert.issuerX500Principal.name)
        assertEquals("EC", cert.publicKey.algorithm)
        val probe = "hello".toByteArray()
        val signer = Signature.getInstance("SHA256withECDSA").apply {
            initSign(pair.getPrivate())
            update(probe)
        }
        val signature = signer.sign()
        val verifier = Signature.getInstance("SHA256withECDSA").apply {
            initVerify(cert.publicKey)
            update(probe)
        }
        assertTrue(verifier.verify(signature))
        assertNotNull(cert.encoded)
    }
}
