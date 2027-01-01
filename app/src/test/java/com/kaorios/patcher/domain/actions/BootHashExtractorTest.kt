package com.kaorios.patcher.domain.actions

import com.kaorios.boothash.BootHashExtractor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

class BootHashExtractorTest {

    private val validHash = "180f57b6c4a129e3d5f802468ace13579bdf2468ace013579bdf02468ace1234"
    private val zeroHash = "0".repeat(64)
    private val emptySha256 = "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855"

    private fun hexToBytes(hex: String): ByteArray =
        ByteArray(hex.length / 2) { i -> hex.substring(i * 2, i * 2 + 2).toInt(16).toByte() }

    private fun derLength(len: Int): ByteArray = when {
        len < 0x80 -> byteArrayOf(len.toByte())
        len <= 0xFF -> byteArrayOf(0x81.toByte(), len.toByte())
        len <= 0xFFFF -> byteArrayOf(0x82.toByte(), (len ushr 8).toByte(), len.toByte())
        else -> error("length too large for test helper: $len")
    }

    private fun derTlv(tag: ByteArray, value: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(tag)
        out.write(derLength(value.size))
        out.write(value)
        return out.toByteArray()
    }

    private fun derOctet(bytes: ByteArray) = derTlv(byteArrayOf(0x04), bytes)
    private fun derBool(value: Boolean) = derTlv(byteArrayOf(0x01), byteArrayOf(if (value) 0xFF.toByte() else 0x00))
    private fun derEnum(value: Int) = derTlv(byteArrayOf(0x0A), byteArrayOf(value.toByte()))
    private fun derInt(value: Int) = derTlv(byteArrayOf(0x02), byteArrayOf(value.toByte()))

    private fun derSeq(vararg items: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        items.forEach { out.write(it) }
        return derTlv(byteArrayOf(0x30), out.toByteArray())
    }

    private fun buildExtension(
        verifiedBootHash: ByteArray?,
        extraTeePaddingBytes: Int = 0
    ): ByteArray {
        val rotElements = mutableListOf(
            derOctet(ByteArray(32) { 0x11 }), // verifiedBootKey
            derBool(true),                     // deviceLocked
            derEnum(0)                         // verifiedBootState = Verified
        )
        if (verifiedBootHash != null) {
            rotElements += derOctet(verifiedBootHash)
        }
        val rotSeq = derSeq(*rotElements.toTypedArray())
        // Context-specific constructed tag [704] = 0xBF 0x85 0x40 (explicit SEQUENCE).
        val tag704 = derTlv(byteArrayOf(0xBF.toByte(), 0x85.toByte(), 0x40), rotSeq)

        val teeChildren = mutableListOf<ByteArray>()
        if (extraTeePaddingBytes > 0) {
            // Tag [710] osPatchLevel filler to force long-form DER lengths (>= 128 bytes).
            teeChildren += derTlv(byteArrayOf(0xBF.toByte(), 0x85.toByte(), 0x46), ByteArray(extraTeePaddingBytes) { 0x22 })
        }
        teeChildren += tag704
        val teeEnforced = derSeq(*teeChildren.toTypedArray())

        val keyDescription = derSeq(
            derInt(100),      // [0] attestationVersion
            derEnum(1),       // [1] attestationSecurityLevel (TEE)
            derInt(100),      // [2] keymasterVersion
            derEnum(1),       // [3] keymasterSecurityLevel (TEE)
            derOctet(byteArrayOf(1)), // [4] attestationChallenge
            derOctet(byteArrayOf()),  // [5] uniqueId
            derSeq(),         // [6] softwareEnforced
            teeEnforced       // [7] teeEnforced
        )
        return derOctet(keyDescription)
    }

    @Test
    fun extractsValidHashShortAndLongFormDer() {
        val shortExt = buildExtension(hexToBytes(validHash), extraTeePaddingBytes = 0)
        assertEquals(validHash, BootHashExtractor.extractVerifiedBootHashFromExtension(shortExt))

        val longExt = buildExtension(hexToBytes(validHash), extraTeePaddingBytes = 180)
        assertTrue("Expected long-form extension size >= 200", longExt.size >= 200)
        assertEquals(validHash, BootHashExtractor.extractVerifiedBootHashFromExtension(longExt))
    }

    @Test
    fun rejectsZeroEmptyMissingAndMalformedExtensions() {
        assertNull(BootHashExtractor.extractVerifiedBootHashFromExtension(buildExtension(hexToBytes(zeroHash))))
        assertNull(BootHashExtractor.extractVerifiedBootHashFromExtension(buildExtension(hexToBytes(emptySha256))))
        // Keymaster 3 RootOfTrust (3 fields, no verifiedBootHash)
        assertNull(BootHashExtractor.extractVerifiedBootHashFromExtension(buildExtension(null)))
        // Wrong length (31 bytes)
        assertNull(BootHashExtractor.extractVerifiedBootHashFromExtension(buildExtension(ByteArray(31) { 0x5A })))
        // Truncated & empty & null
        val good = buildExtension(hexToBytes(validHash))
        assertNull(BootHashExtractor.extractVerifiedBootHashFromExtension(good.copyOf(good.size - 5)))
        assertNull(BootHashExtractor.extractVerifiedBootHashFromExtension(ByteArray(0)))
        assertNull(BootHashExtractor.extractVerifiedBootHashFromExtension(null))
        // Indefinite length rejected
        assertNull(BootHashExtractor.extractVerifiedBootHashFromExtension(byteArrayOf(0x04, 0x80.toByte(), 0x00, 0x00)))
    }

    @Test
    fun validatesBootHashStrings() {
        assertTrue(BootHashExtractor.isValidBootHash(validHash))
        assertTrue(BootHashExtractor.isValidBootHash("  ${validHash.uppercase()}  "))
        assertFalse(BootHashExtractor.isValidBootHash(null))
        assertFalse(BootHashExtractor.isValidBootHash(""))
        assertFalse(BootHashExtractor.isValidBootHash(zeroHash))
        assertFalse(BootHashExtractor.isValidBootHash(emptySha256))
        assertFalse(BootHashExtractor.isValidBootHash(validHash.dropLast(1)))
        assertFalse(BootHashExtractor.isValidBootHash(validHash.dropLast(1) + "g"))
    }
}
