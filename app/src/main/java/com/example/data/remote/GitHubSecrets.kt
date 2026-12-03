package com.example.data.remote

import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.math.BigInteger
import java.security.SecureRandom
import java.util.concurrent.TimeUnit

/**
 * Uploads GitHub Actions repository secrets (e.g. the signing keystore and
 * its passwords) so they never have to be committed to the builder repo or
 * embedded in workflow YAML.
 *
 * GitHub requires secret values to be encrypted with a libsodium sealed box
 * (crypto_box_seal: ephemeral X25519 + XSalsa20-Poly1305) against the
 * repository public key. No libsodium/BouncyCastle dependency is on the
 * classpath, so the sealed box is implemented here in pure Kotlin
 * (X25519 via BigInteger field arithmetic, HSalsa20/Salsa20, Poly1305,
 * BLAKE2b). The algorithm was mirror-tested against PyNaCl's SealedBox
 * decryption and the RFC 7748 X25519 test vector.
 *
 * The GitHub token is passed in by the caller (stored via SettingsDataStore)
 * and is never logged or persisted here.
 */
object GitHubSecrets {

    private const val API_BASE = "https://api.github.com"

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(25, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .writeTimeout(45, TimeUnit.SECONDS)
            .build()
    }

    private fun requestBuilder(token: String, url: String): Request.Builder =
        Request.Builder()
            .url(url)
            .header("Accept", "application/vnd.github+json")
            .header("X-GitHub-Api-Version", "2022-11-28")
            .header("User-Agent", "APKForge-Android/1.0")
            .header("Authorization", "Bearer ${token.trim()}")

    /**
     * Creates or updates one Actions secret on [owner]/[repo].
     * Returns failure with a human-readable message (never echoing values).
     */
    suspend fun uploadSecret(
        token: String,
        owner: String,
        repo: String,
        secretName: String,
        secretValue: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            require(token.isNotBlank()) { "Add your GitHub token first." }
            require(secretName.matches(Regex("[A-Z_][A-Z0-9_]*"))) {
                "Invalid secret name: $secretName"
            }

            // 1. Repository public key for sealed-box encryption.
            val keyRequest = requestBuilder(
                token,
                "$API_BASE/repos/$owner/$repo/actions/secrets/public-key"
            ).get().build()
            val (keyId, publicKey) = client.newCall(keyRequest).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    error(
                        "Could not fetch the repository secret key (HTTP ${response.code}). " +
                            "Check the token has access to $owner/$repo."
                    )
                }
                val json = JSONObject(body)
                val id = json.optString("key_id")
                val key = json.optString("key")
                require(id.isNotBlank() && key.isNotBlank()) {
                    "GitHub returned no repository secret key."
                }
                id to Base64.decode(key, Base64.DEFAULT)
            }
            require(publicKey.size == 32) { "Unexpected repository public key length." }

            // 2. Encrypt and upload.
            val encrypted = SealedBox.seal(secretValue.toByteArray(Charsets.UTF_8), publicKey)
            val payload = JSONObject()
                .put("encrypted_value", Base64.encodeToString(encrypted, Base64.NO_WRAP))
                .put("key_id", keyId)
                .toString()
            val putRequest = requestBuilder(
                token,
                "$API_BASE/repos/$owner/$repo/actions/secrets/$secretName"
            ).put(payload.toRequestBody("application/json".toMediaType())).build()
            client.newCall(putRequest).execute().use { response ->
                if (!response.isSuccessful) {
                    error(
                        "Uploading secret $secretName failed (HTTP ${response.code}). " +
                            "The token needs permission to manage Actions secrets on $owner/$repo."
                    )
                }
            }
        }
    }

    /**
     * Uploads the four signing secrets the generated workflow reads:
     * KEYSTORE_BASE64, KEYSTORE_PASSWORD, KEY_ALIAS, KEY_PASSWORD.
     * Stops at the first failure and reports which secret failed.
     */
    suspend fun uploadSigningSecrets(
        token: String,
        owner: String,
        repo: String,
        keystoreBytes: ByteArray,
        storePassword: String,
        keyAlias: String,
        keyPassword: String,
        onStatus: (String) -> Unit = {}
    ): Result<Unit> {
        val secrets = listOf(
            "KEYSTORE_BASE64" to Base64.encodeToString(keystoreBytes, Base64.NO_WRAP),
            "KEYSTORE_PASSWORD" to storePassword,
            "KEY_ALIAS" to keyAlias,
            "KEY_PASSWORD" to keyPassword
        )
        for ((name, value) in secrets) {
            onStatus("Uploading secret $name…")
            val result = uploadSecret(token, owner, repo, name, value)
            if (result.isFailure) {
                return Result.failure(
                    IllegalStateException(
                        "Failed at $name: ${result.exceptionOrNull()?.message ?: "unknown error"}"
                    )
                )
            }
        }
        onStatus("Signing secrets uploaded to $owner/$repo.")
        return Result.success(Unit)
    }
}

/** libsodium crypto_box_seal, pure Kotlin. See [GitHubSecrets] docs. */
internal object SealedBox {

    private val random = SecureRandom()

    fun seal(message: ByteArray, recipientPublicKey: ByteArray): ByteArray {
        require(recipientPublicKey.size == 32)
        val ephemeralSecret = ByteArray(32).also { random.nextBytes(it) }
        val ephemeralPublic = X25519.scalarMultBase(ephemeralSecret)
        val shared = X25519.scalarMult(ephemeralSecret, recipientPublicKey)
        require(shared.any { it != 0.toByte() }) { "Invalid recipient public key." }
        // crypto_box_beforenm: HSalsa20(shared, zero nonce)
        val boxKey = Salsa.hsalsa20(shared, ByteArray(16))
        val nonce = Blake2b.hash(ephemeralPublic + recipientPublicKey, 24)
        return ephemeralPublic + Salsa.secretBox(message, nonce, boxKey)
    }
}

internal object X25519 {
    private val p: BigInteger =
        BigInteger.ONE.shiftLeft(255).subtract(BigInteger.valueOf(19))
    private val a24: BigInteger = BigInteger.valueOf(121665)

    fun scalarMultBase(secret: ByteArray): ByteArray =
        scalarMult(secret, ByteArray(32).also { it[0] = 9 })

    fun scalarMult(secret: ByteArray, uBytes: ByteArray): ByteArray {
        val k = secret.copyOf()
        k[0] = (k[0].toInt() and 248).toByte()
        k[31] = ((k[31].toInt() and 127) or 64).toByte()
        val n = littleEndianToBigInteger(k)
        val uMasked = uBytes.copyOf()
        uMasked[31] = (uMasked[31].toInt() and 127).toByte()
        val x1 = littleEndianToBigInteger(uMasked).mod(p)

        var x2 = BigInteger.ONE
        var z2 = BigInteger.ZERO
        var x3 = x1
        var z3 = BigInteger.ONE
        var swap = 0
        for (t in 254 downTo 0) {
            val bit = if (n.testBit(t)) 1 else 0
            swap = swap xor bit
            if (swap == 1) {
                var tmp = x2; x2 = x3; x3 = tmp
                tmp = z2; z2 = z3; z3 = tmp
            }
            swap = bit
            val a = x2.add(z2).mod(p)
            val aa = a.multiply(a).mod(p)
            val b = x2.subtract(z2).mod(p)
            val bb = b.multiply(b).mod(p)
            val e = aa.subtract(bb).mod(p)
            val c = x3.add(z3).mod(p)
            val d = x3.subtract(z3).mod(p)
            val da = d.multiply(a).mod(p)
            val cb = c.multiply(b).mod(p)
            x3 = da.add(cb).let { it.multiply(it).mod(p) }
            z3 = x1.multiply(da.subtract(cb).let { it.multiply(it).mod(p) }).mod(p)
            x2 = aa.multiply(bb).mod(p)
            z2 = e.multiply(aa.add(a24.multiply(e))).mod(p)
        }
        if (swap == 1) {
            var tmp = x2; x2 = x3; x3 = tmp
            tmp = z2; z2 = z3; z3 = tmp
        }
        val result = x2.multiply(z2.modInverse(p)).mod(p)
        return bigIntegerToLittleEndian(result, 32)
    }

    private fun littleEndianToBigInteger(bytes: ByteArray): BigInteger {
        var value = BigInteger.ZERO
        for (i in bytes.indices.reversed()) {
            value = value.shiftLeft(8).or(BigInteger.valueOf(bytes[i].toLong() and 0xff))
        }
        return value
    }

    private fun bigIntegerToLittleEndian(value: BigInteger, length: Int): ByteArray {
        val out = ByteArray(length)
        var remaining = value
        val mask = BigInteger.valueOf(0xff)
        for (i in 0 until length) {
            out[i] = remaining.and(mask).toByte()
            remaining = remaining.shiftRight(8)
        }
        return out
    }
}

internal object Salsa {
    private val sigma = "expand 32-byte k".toByteArray(Charsets.US_ASCII)

    private fun load32(bytes: ByteArray, offset: Int): Int =
        (bytes[offset].toInt() and 0xff) or
            ((bytes[offset + 1].toInt() and 0xff) shl 8) or
            ((bytes[offset + 2].toInt() and 0xff) shl 16) or
            ((bytes[offset + 3].toInt() and 0xff) shl 24)

    private fun store32(out: ByteArray, offset: Int, value: Int) {
        out[offset] = value.toByte()
        out[offset + 1] = (value ushr 8).toByte()
        out[offset + 2] = (value ushr 16).toByte()
        out[offset + 3] = (value ushr 24).toByte()
    }

    private fun quarterRound(x: IntArray, a: Int, b: Int, c: Int, d: Int) {
        x[b] = x[b] xor Integer.rotateLeft(x[a] + x[d], 7)
        x[c] = x[c] xor Integer.rotateLeft(x[b] + x[a], 9)
        x[d] = x[d] xor Integer.rotateLeft(x[c] + x[b], 13)
        x[a] = x[a] xor Integer.rotateLeft(x[d] + x[c], 18)
    }

    private fun core(input: ByteArray, hsalsa: Boolean): ByteArray {
        val x = IntArray(16) { load32(input, it * 4) }
        val original = x.copyOf()
        repeat(10) {
            quarterRound(x, 0, 4, 8, 12)
            quarterRound(x, 5, 9, 13, 1)
            quarterRound(x, 10, 14, 2, 6)
            quarterRound(x, 15, 3, 7, 11)
            quarterRound(x, 0, 1, 2, 3)
            quarterRound(x, 5, 6, 7, 4)
            quarterRound(x, 10, 11, 8, 9)
            quarterRound(x, 15, 12, 13, 14)
        }
        return if (hsalsa) {
            val out = ByteArray(32)
            val indices = intArrayOf(0, 5, 10, 15, 6, 7, 8, 9)
            for (i in indices.indices) store32(out, i * 4, x[indices[i]])
            out
        } else {
            val out = ByteArray(64)
            for (i in 0 until 16) store32(out, i * 4, x[i] + original[i])
            out
        }
    }

    fun hsalsa20(key: ByteArray, nonce16: ByteArray): ByteArray {
        val input = ByteArray(64)
        sigma.copyInto(input, 0, 0, 4)
        key.copyInto(input, 4, 0, 16)
        sigma.copyInto(input, 20, 4, 8)
        nonce16.copyInto(input, 24, 0, 16)
        sigma.copyInto(input, 40, 8, 12)
        key.copyInto(input, 44, 16, 32)
        sigma.copyInto(input, 60, 12, 16)
        return core(input, hsalsa = true)
    }

    private fun salsa20Stream(key: ByteArray, nonce8: ByteArray, length: Int): ByteArray {
        val out = ByteArray(length)
        var counter = 0L
        var offset = 0
        while (offset < length) {
            val input = ByteArray(64)
            sigma.copyInto(input, 0, 0, 4)
            key.copyInto(input, 4, 0, 16)
            sigma.copyInto(input, 20, 4, 8)
            nonce8.copyInto(input, 24, 0, 8)
            for (i in 0 until 8) input[32 + i] = (counter ushr (8 * i)).toByte()
            sigma.copyInto(input, 40, 8, 12)
            key.copyInto(input, 44, 16, 32)
            sigma.copyInto(input, 60, 12, 16)
            val block = core(input, hsalsa = false)
            val take = minOf(64, length - offset)
            block.copyInto(out, offset, 0, take)
            offset += take
            counter++
        }
        return out
    }

    private fun xsalsa20Stream(key: ByteArray, nonce24: ByteArray, length: Int): ByteArray {
        val subKey = hsalsa20(key, nonce24.copyOfRange(0, 16))
        return salsa20Stream(subKey, nonce24.copyOfRange(16, 24), length)
    }

    /** XSalsa20-Poly1305 secretbox: 16-byte MAC followed by ciphertext. */
    fun secretBox(message: ByteArray, nonce24: ByteArray, key: ByteArray): ByteArray {
        val stream = xsalsa20Stream(key, nonce24, 32 + message.size)
        val cipher = ByteArray(message.size)
        for (i in message.indices) {
            cipher[i] = (message[i].toInt() xor stream[32 + i].toInt()).toByte()
        }
        val mac = Poly1305.mac(cipher, stream.copyOfRange(0, 32))
        return mac + cipher
    }
}

internal object Poly1305 {
    private val prime: BigInteger =
        BigInteger.ONE.shiftLeft(130).subtract(BigInteger.valueOf(5))
    private val clampMask = BigInteger("0ffffffc0ffffffc0ffffffc0fffffff", 16)

    fun mac(message: ByteArray, key32: ByteArray): ByteArray {
        val r = littleEndian(key32.copyOfRange(0, 16)).and(clampMask)
        val s = littleEndian(key32.copyOfRange(16, 32))
        var acc = BigInteger.ZERO
        var offset = 0
        while (offset < message.size) {
            val chunkLength = minOf(16, message.size - offset)
            val chunk = message.copyOfRange(offset, offset + chunkLength)
            val n = littleEndian(chunk).add(BigInteger.ONE.shiftLeft(8 * chunkLength))
            acc = acc.add(n).multiply(r).mod(prime)
            offset += chunkLength
        }
        val tag = acc.add(s).mod(BigInteger.ONE.shiftLeft(128))
        val out = ByteArray(16)
        var remaining = tag
        val mask = BigInteger.valueOf(0xff)
        for (i in 0 until 16) {
            out[i] = remaining.and(mask).toByte()
            remaining = remaining.shiftRight(8)
        }
        return out
    }

    private fun littleEndian(bytes: ByteArray): BigInteger {
        var value = BigInteger.ZERO
        for (i in bytes.indices.reversed()) {
            value = value.shiftLeft(8).or(BigInteger.valueOf(bytes[i].toLong() and 0xff))
        }
        return value
    }
}

internal object Blake2b {
    private val iv = longArrayOf(
        0x6a09e667f3bcc908uL.toLong(), 0xbb67ae8584caa73buL.toLong(),
        0x3c6ef372fe94f82buL.toLong(), 0xa54ff53a5f1d36f1uL.toLong(),
        0x510e527fade682d1uL.toLong(), 0x9b05688c2b3e6c1fuL.toLong(),
        0x1f83d9abfb41bd6buL.toLong(), 0x5be0cd19137e2179uL.toLong()
    )
    private val sigma = arrayOf(
        intArrayOf(0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15),
        intArrayOf(14, 10, 4, 8, 9, 15, 13, 6, 1, 12, 0, 2, 11, 7, 5, 3),
        intArrayOf(11, 8, 12, 0, 5, 2, 15, 13, 10, 14, 3, 6, 7, 1, 9, 4),
        intArrayOf(7, 9, 3, 1, 13, 12, 11, 14, 2, 6, 5, 10, 4, 0, 15, 8),
        intArrayOf(9, 0, 5, 7, 2, 4, 10, 15, 14, 1, 11, 12, 6, 8, 3, 13),
        intArrayOf(2, 12, 6, 10, 0, 11, 8, 3, 4, 13, 7, 5, 15, 14, 1, 9),
        intArrayOf(12, 5, 1, 15, 14, 13, 4, 10, 0, 7, 6, 3, 9, 2, 8, 11),
        intArrayOf(13, 11, 7, 14, 12, 1, 3, 9, 5, 0, 15, 4, 8, 6, 2, 10),
        intArrayOf(6, 15, 14, 9, 11, 3, 0, 8, 12, 2, 13, 7, 1, 4, 10, 5),
        intArrayOf(10, 2, 8, 4, 7, 6, 1, 5, 15, 11, 9, 14, 3, 12, 13, 0),
        intArrayOf(0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15),
        intArrayOf(14, 10, 4, 8, 9, 15, 13, 6, 1, 12, 0, 2, 11, 7, 5, 3)
    )

    fun hash(data: ByteArray, outLength: Int): ByteArray {
        require(outLength in 1..64)
        val h = iv.copyOf()
        h[0] = h[0] xor (0x01010000L xor outLength.toLong())

        fun load64(bytes: ByteArray, offset: Int): Long {
            var value = 0L
            for (i in 7 downTo 0) {
                value = (value shl 8) or (bytes[offset + i].toLong() and 0xff)
            }
            return value
        }

        fun compress(block: ByteArray, bytesSoFar: Long, last: Boolean) {
            val m = LongArray(16) { load64(block, it * 8) }
            val v = LongArray(16)
            h.copyInto(v, 0)
            iv.copyInto(v, 8)
            v[12] = v[12] xor bytesSoFar
            if (last) v[14] = v[14].inv()

            fun g(a: Int, b: Int, c: Int, d: Int, x: Long, y: Long) {
                v[a] = v[a] + v[b] + x
                v[d] = java.lang.Long.rotateRight(v[d] xor v[a], 32)
                v[c] = v[c] + v[d]
                v[b] = java.lang.Long.rotateRight(v[b] xor v[c], 24)
                v[a] = v[a] + v[b] + y
                v[d] = java.lang.Long.rotateRight(v[d] xor v[a], 16)
                v[c] = v[c] + v[d]
                v[b] = java.lang.Long.rotateRight(v[b] xor v[c], 63)
            }

            for (round in 0 until 12) {
                val s = sigma[round]
                g(0, 4, 8, 12, m[s[0]], m[s[1]])
                g(1, 5, 9, 13, m[s[2]], m[s[3]])
                g(2, 6, 10, 14, m[s[4]], m[s[5]])
                g(3, 7, 11, 15, m[s[6]], m[s[7]])
                g(0, 5, 10, 15, m[s[8]], m[s[9]])
                g(1, 6, 11, 12, m[s[10]], m[s[11]])
                g(2, 7, 8, 13, m[s[12]], m[s[13]])
                g(3, 4, 9, 14, m[s[14]], m[s[15]])
            }
            for (i in 0 until 8) h[i] = h[i] xor v[i] xor v[i + 8]
        }

        var offset = 0
        var remaining = data.size
        while (remaining > 128) {
            compress(data.copyOfRange(offset, offset + 128), (offset + 128).toLong(), false)
            offset += 128
            remaining -= 128
        }
        val finalBlock = ByteArray(128)
        data.copyInto(finalBlock, 0, offset, offset + remaining)
        compress(finalBlock, data.size.toLong(), true)

        val out = ByteArray(outLength)
        for (i in 0 until outLength) {
            out[i] = (h[i / 8] ushr (8 * (i % 8))).toByte()
        }
        return out
    }
}
