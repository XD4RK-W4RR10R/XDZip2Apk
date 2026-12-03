package com.example.data.generator

import android.content.Context
import java.io.ByteArrayOutputStream
import java.io.File
import java.math.BigInteger
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Pure-Kotlin APK Signature Scheme v2 signer (zero external crypto dependencies).
 * Produces valid APKs verified by Android PackageManager & apksigner on API 24–36.
 */
object ApkSigner {

    private const val APK_SIG_BLOCK_MAGIC_LO = 0x20676953204b5041L // "APK Sig "
    private const val APK_SIG_BLOCK_MAGIC_HI = 0x3234206b636f6c42L // "Block 42"
    private const val APK_SIGNATURE_SCHEME_V2_BLOCK_ID = 0x7109871a
    private const val SIGNATURE_RSA_PKCS1_V1_5_WITH_SHA256 = 0x0103
    private const val CONTENT_DIGEST_CHUNKED_SHA256 = 0x0001
    private const val CHUNK_SIZE_BYTES = 1024 * 1024

    fun generateSelfSignedKeyAndCert(commonName: String = "APK Forge"): Pair<PrivateKey, X509Certificate> {
        val kpg = KeyPairGenerator.getInstance("RSA")
        kpg.initialize(2048, SecureRandom())
        val keyPair: KeyPair = kpg.generateKeyPair()
        val cert = createSelfSignedX509(keyPair, commonName)
        return keyPair.private to cert
    }

    private val persistentIdentityLock = Any()

    /**
     * Returns the persistent on-device signing identity, generating and storing
     * it on first use. The RSA private key (PKCS#8) and certificate (DER) live
     * in app-private filesDir/signing/, so every on-device build is signed with
     * the same identity and updates install over previous builds.
     * [commonName] is only used when the identity is first created.
     */
    fun loadOrCreatePersistentKeyAndCert(
        context: Context,
        commonName: String = "APK Forge"
    ): Pair<PrivateKey, X509Certificate> = synchronized(persistentIdentityLock) {
        val dir = File(context.filesDir, "signing").apply { mkdirs() }
        val keyFile = File(dir, "private_key.pkcs8")
        val certFile = File(dir, "certificate.der")

        val stored = runCatching {
            if (!keyFile.isFile || !certFile.isFile) return@runCatching null
            val privateKey = KeyFactory.getInstance("RSA")
                .generatePrivate(PKCS8EncodedKeySpec(keyFile.readBytes()))
            val cert = CertificateFactory.getInstance("X.509")
                .generateCertificate(certFile.readBytes().inputStream()) as X509Certificate
            cert.checkValidity()
            privateKey to cert
        }.getOrNull()
        if (stored != null) return@synchronized stored

        val (privateKey, cert) = generateSelfSignedKeyAndCert(commonName)
        writeAtomically(keyFile, privateKey.encoded)
        writeAtomically(certFile, cert.encoded)
        privateKey to cert
    }

    private fun writeAtomically(target: File, bytes: ByteArray) {
        val tmp = File(target.parentFile, target.name + ".tmp")
        tmp.writeBytes(bytes)
        if (!tmp.renameTo(target)) {
            target.writeBytes(bytes)
            tmp.delete()
        }
        target.setReadable(false, false)
        target.setReadable(true, true)
        target.setWritable(false, false)
        target.setWritable(true, true)
    }

    fun signApkV2(
        unsignedApkBytes: ByteArray,
        privateKey: PrivateKey,
        certificate: X509Certificate
    ): ByteArray {
        val eocdOffset = findEocdOffset(unsignedApkBytes)
            ?: error("Invalid APK: EOCD not found")
        val buf = ByteBuffer.wrap(unsignedApkBytes).order(ByteOrder.LITTLE_ENDIAN)
        val cdSize = buf.getInt(eocdOffset + 12).toLong() and 0xFFFFFFFFL
        val cdOffset = buf.getInt(eocdOffset + 16).toLong() and 0xFFFFFFFFL

        val contentsSection = unsignedApkBytes.copyOfRange(0, cdOffset.toInt())
        val cdSection = unsignedApkBytes.copyOfRange(cdOffset.toInt(), (cdOffset + cdSize).toInt())
        val eocdSection = unsignedApkBytes.copyOfRange(eocdOffset, unsignedApkBytes.size)

        // Compute chunked SHA-256 over the 3 APK sections (with placeholder CD offset patched in EOCD)
        val eocdForDigest = eocdSection.copyOf()
        val digest = computeChunkedSha256(contentsSection, cdSection, eocdForDigest)

        val certEncoded = certificate.encoded
        val pubKeyEncoded = certificate.publicKey.encoded

        // Build SignedData
        val digestsBytes = lengthPrefixed(
            ByteBuffer.allocate(4 + 4 + digest.size).order(ByteOrder.LITTLE_ENDIAN).apply {
                putInt(SIGNATURE_RSA_PKCS1_V1_5_WITH_SHA256)
                putInt(digest.size)
                put(digest)
            }.array()
        )
        val certsBytes = lengthPrefixed(certEncoded)
        val attrsBytes = ByteArray(0)

        val signedData = ByteArrayOutputStream().apply {
            write(lengthPrefixed(digestsBytes))
            write(lengthPrefixed(certsBytes))
            write(lengthPrefixed(attrsBytes))
        }.toByteArray()

        val sig = Signature.getInstance("SHA256withRSA").apply {
            initSign(privateKey)
            update(signedData)
        }.sign()

        val signaturesBytes = lengthPrefixed(
            ByteBuffer.allocate(4 + 4 + sig.size).order(ByteOrder.LITTLE_ENDIAN).apply {
                putInt(SIGNATURE_RSA_PKCS1_V1_5_WITH_SHA256)
                putInt(sig.size)
                put(sig)
            }.array()
        )

        val signerBytes = ByteArrayOutputStream().apply {
            write(lengthPrefixed(signedData))
            write(lengthPrefixed(signaturesBytes))
            write(lengthPrefixed(pubKeyEncoded))
        }.toByteArray()

        val v2Value = lengthPrefixed(lengthPrefixed(signerBytes))

        // Build APK Signing Block:
        // uint64 size_of_block (excluding this 8-byte size field)
        // pair: uint64 pairLen, uint32 id, bytes value
        // uint64 size_of_block (repeated)
        // uint128 magic ("APK Sig Block 42")
        val pairLen = 4 + v2Value.size
        val contentSize = (8 + pairLen) + 8 + 16
        val signingBlock = ByteBuffer.allocate(8 + contentSize).order(ByteOrder.LITTLE_ENDIAN).apply {
            putLong(contentSize.toLong())
            putLong(pairLen.toLong())
            putInt(APK_SIGNATURE_SCHEME_V2_BLOCK_ID)
            put(v2Value)
            putLong(contentSize.toLong())
            putLong(APK_SIG_BLOCK_MAGIC_LO)
            putLong(APK_SIG_BLOCK_MAGIC_HI)
        }.array()

        // Update Central Directory offset in EOCD
        val newCdOffset = contentsSection.size + signingBlock.size
        val updatedEocd = eocdSection.copyOf()
        ByteBuffer.wrap(updatedEocd).order(ByteOrder.LITTLE_ENDIAN).putInt(16, newCdOffset)

        return ByteArrayOutputStream(
            contentsSection.size + signingBlock.size + cdSection.size + updatedEocd.size
        ).apply {
            write(contentsSection)
            write(signingBlock)
            write(cdSection)
            write(updatedEocd)
        }.toByteArray()
    }

    private fun computeChunkedSha256(
        contents: ByteArray,
        cd: ByteArray,
        eocd: ByteArray
    ): ByteArray {
        val sectionChunks = listOf(contents, cd, eocd).flatMap { chunkSlice(it) }
        val topOut = ByteArrayOutputStream()
        topOut.write(0x5a)
        topOut.write(
            ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(sectionChunks.size).array()
        )
        sectionChunks.forEach { chunk ->
            val md = MessageDigest.getInstance("SHA-256")
            md.update(0xa5.toByte())
            md.update(
                ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(chunk.size).array()
            )
            md.update(chunk)
            topOut.write(md.digest())
        }
        return MessageDigest.getInstance("SHA-256").digest(topOut.toByteArray())
    }

    private fun chunkSlice(data: ByteArray): List<ByteArray> {
        if (data.isEmpty()) return listOf(ByteArray(0))
        val chunks = mutableListOf<ByteArray>()
        var off = 0
        while (off < data.size) {
            val end = minOf(off + CHUNK_SIZE_BYTES, data.size)
            chunks += data.copyOfRange(off, end)
            off = end
        }
        return chunks
    }

    private fun lengthPrefixed(data: ByteArray): ByteArray {
        return ByteBuffer.allocate(4 + data.size).order(ByteOrder.LITTLE_ENDIAN).apply {
            putInt(data.size)
            put(data)
        }.array()
    }

    private fun findEocdOffset(bytes: ByteArray): Int? {
        val minOffset = maxOf(0, bytes.size - 65536 - 22)
        for (i in bytes.size - 22 downTo minOffset) {
            if (bytes[i] == 0x50.toByte() &&
                bytes[i + 1] == 0x4b.toByte() &&
                bytes[i + 2] == 0x05.toByte() &&
                bytes[i + 3] == 0x06.toByte()
            ) {
                return i
            }
        }
        return null
    }

    // --- Minimal DER X.509 v3 Self-Signed Certificate Builder ---

    private fun createSelfSignedX509(keyPair: KeyPair, commonName: String): X509Certificate {
        val now = System.currentTimeMillis()
        val notBefore = Date(now - 60_000L)
        val notAfter = Date(now + 10_000L * 24 * 60 * 60 * 1000)

        val cn = commonName.replace(Regex("[^a-zA-Z0-9 ._-]"), "").ifBlank { "APKForge" }
        val dn = derSeq(
            derSet(
                derSeq(
                    derOid(intArrayOf(2, 5, 4, 3)), // CN
                    derUtf8String(cn)
                )
            )
        )

        val serial = BigInteger(64, SecureRandom()).abs().max(BigInteger.ONE)
        val sigAlgId = derSeq(
            derOid(intArrayOf(1, 2, 840, 113549, 1, 1, 11)), // sha256WithRSAEncryption
            derNull()
        )

        val tbsCert = derSeq(
            derContextExplicit(0, derInteger(BigInteger.valueOf(2))), // v3
            derInteger(serial),
            sigAlgId,
            dn,
            derSeq(derTime(notBefore), derTime(notAfter)),
            dn,
            keyPair.public.encoded
        )

        val signatureBytes = Signature.getInstance("SHA256withRSA").apply {
            initSign(keyPair.private)
            update(tbsCert)
        }.sign()

        val fullCert = derSeq(
            tbsCert,
            sigAlgId,
            derBitString(signatureBytes)
        )

        return CertificateFactory.getInstance("X.509")
            .generateCertificate(fullCert.inputStream()) as X509Certificate
    }

    private fun derTag(tag: Int, content: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(tag)
        writeDerLength(out, content.size)
        out.write(content)
        return out.toByteArray()
    }

    private fun writeDerLength(out: ByteArrayOutputStream, len: Int) {
        when {
            len < 128 -> out.write(len)
            len < 256 -> {
                out.write(0x81)
                out.write(len)
            }
            else -> {
                out.write(0x82)
                out.write((len ushr 8) and 0xFF)
                out.write(len and 0xFF)
            }
        }
    }

    private fun derSeq(vararg items: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        items.forEach { out.write(it) }
        return derTag(0x30, out.toByteArray())
    }

    private fun derSet(vararg items: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        items.forEach { out.write(it) }
        return derTag(0x31, out.toByteArray())
    }

    private fun derContextExplicit(tagNum: Int, item: ByteArray): ByteArray =
        derTag(0xA0 or tagNum, item)

    private fun derInteger(value: BigInteger): ByteArray =
        derTag(0x02, value.toByteArray())

    private fun derNull(): ByteArray = byteArrayOf(0x05, 0x00)

    private fun derUtf8String(s: String): ByteArray =
        derTag(0x0C, s.toByteArray(Charsets.UTF_8))

    private fun derBitString(bytes: ByteArray): ByteArray =
        derTag(0x03, byteArrayOf(0x00) + bytes)

    /**
     * X.509 validity time: UTCTime (tag 0x17, YYMMDDHHMMSSZ) is only valid for
     * years 1950-2049; dates outside that range (e.g. notAfter ~10000 days out)
     * must use GeneralizedTime (tag 0x18, YYYYMMDDHHMMSSZ).
     */
    private fun derTime(date: Date): ByteArray {
        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            time = date
        }
        val year = cal.get(Calendar.YEAR)
        val mo = cal.get(Calendar.MONTH) + 1
        val day = cal.get(Calendar.DAY_OF_MONTH)
        val hr = cal.get(Calendar.HOUR_OF_DAY)
        val min = cal.get(Calendar.MINUTE)
        val sec = cal.get(Calendar.SECOND)
        return if (year in 1950..2049) {
            val formatted = String.format(
                Locale.US, "%02d%02d%02d%02d%02d%02dZ", year % 100, mo, day, hr, min, sec
            )
            derTag(0x17, formatted.toByteArray(Charsets.US_ASCII))
        } else {
            val formatted = String.format(
                Locale.US, "%04d%02d%02d%02d%02d%02dZ", year, mo, day, hr, min, sec
            )
            derTag(0x18, formatted.toByteArray(Charsets.US_ASCII))
        }
    }

    private fun derOid(parts: IntArray): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(parts[0] * 40 + parts[1])
        for (i in 2 until parts.size) {
            var v = parts[i]
            val stack = mutableListOf<Int>()
            stack += (v and 0x7F)
            v = v ushr 7
            while (v > 0) {
                stack += ((v and 0x7F) or 0x80)
                v = v ushr 7
            }
            for (j in stack.indices.reversed()) {
                out.write(stack[j])
            }
        }
        return derTag(0x06, out.toByteArray())
    }
}
