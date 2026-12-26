package io.github.nikhil914.pdfapp.engine.kite

import io.github.nikhil914.pdfapp.engine.IdentityException
import io.github.nikhil914.pdfapp.engine.IdentityException.Reason
import io.github.nikhil914.pdfapp.engine.SigningIdentity
import io.github.nikhil914.pdfapp.engine.SigningIdentityReader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.Signature
import java.security.cert.X509Certificate
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

object Pkcs12Reader : SigningIdentityReader {
    override suspend fun read(bytes: ByteArray, password: String): SigningIdentity = withContext(Dispatchers.Default) {
        val secret = password.toCharArray()
        try {
            val store = KeyStore.getInstance("PKCS12").apply { load(bytes.inputStream(), secret) }
            val alias = store.aliases().toList().firstOrNull(store::isKeyEntry) ?: throw IdentityException(Reason.NoPrivateKey)
            val key = store.getKey(alias, secret) as? PrivateKey ?: throw IdentityException(Reason.NoPrivateKey)
            val chain = store.getCertificateChain(alias).orEmpty().filterIsInstance<X509Certificate>()
            if (chain.isEmpty()) throw IdentityException(Reason.NoPrivateKey)
            if (key.algorithm !in setOf("RSA", "EC")) throw IdentityException(Reason.UnsupportedKey)
            CertificateIdentity(key, chain)
        } catch (failure: IOException) {
            throw IdentityException(Reason.WrongPasswordOrDamaged, failure)
        } catch (failure: GeneralSecurityException) {
            throw IdentityException(Reason.WrongPasswordOrDamaged, failure)
        } finally {
            secret.fill('\u0000')
        }
    }
}

internal class CertificateIdentity(private val key: PrivateKey, private val chain: List<X509Certificate>) : SigningIdentity {
    private val signer = chain.first()

    override val name: String = signer.subjectX500Principal.name.commonName()
    override val issuer: String = signer.issuerX500Principal.name.commonName()
    override val validFrom: Long = signer.notBefore.time
    override val validUntil: Long = signer.notAfter.time
    override val certificate: ByteArray get() = signer.encoded

    override suspend fun sign(digest: ByteArray, timeMillis: Long): ByteArray = withContext(Dispatchers.Default) {
        val attributes = signedAttributes(digest, timeMillis)
        val signature = Signature.getInstance(if (key.algorithm == "EC") "SHA256withECDSA" else "SHA256withRSA").run {
            initSign(key)
            // The signature covers the attributes as a SET, though they are stored under another tag.
            update(Der.set(attributes))
            sign()
        }
        val algorithm = if (key.algorithm == "EC") {
            Der.sequence(Der.oid(1, 2, 840, 10045, 4, 3, 2))
        } else {
            Der.sequence(Der.oid(1, 2, 840, 113549, 1, 1, 1), Der.NULL)
        }
        val signerInfo = Der.sequence(
            Der.integer(1),
            Der.sequence(signer.issuerX500Principal.encoded, Der.integer(signer.serialNumber)),
            SHA256,
            Der.tagged(0, attributes),
            algorithm,
            Der.octets(signature),
        )
        val signedData = Der.sequence(
            Der.integer(1),
            Der.set(listOf(SHA256)),
            Der.sequence(DATA),
            Der.tagged(0, chain.map { it.encoded }),
            Der.set(listOf(signerInfo)),
        )
        Der.sequence(Der.oid(1, 2, 840, 113549, 1, 7, 2), Der.tagged(0, listOf(signedData)))
    }

    private fun signedAttributes(digest: ByteArray, timeMillis: Long): List<ByteArray> {
        fun attribute(type: ByteArray, value: ByteArray) = Der.sequence(type, Der.set(listOf(value)))
        val certificateHash = MessageDigest.getInstance("SHA-256").digest(signer.encoded)
        return Der.sorted(
            listOf(
                attribute(Der.oid(1, 2, 840, 113549, 1, 9, 3), DATA),
                attribute(Der.oid(1, 2, 840, 113549, 1, 9, 4), Der.octets(digest)),
                attribute(Der.oid(1, 2, 840, 113549, 1, 9, 5), Der.time(timeMillis)),
                // Ties the signature to this certificate (RFC 5035).
                attribute(
                    Der.oid(1, 2, 840, 113549, 1, 9, 16, 2, 47),
                    Der.sequence(Der.sequence(Der.sequence(Der.octets(certificateHash)))),
                ),
            ),
        )
    }

    private companion object {
        val SHA256 = Der.sequence(Der.oid(2, 16, 840, 1, 101, 3, 4, 2, 1), Der.NULL)
        val DATA = Der.oid(1, 2, 840, 113549, 1, 7, 1)
    }
}

private fun String.commonName(): String =
    // RFC 2253 names escape commas inside a value with a backslash.
    split(Regex("""(?<!\\),""")).map { it.trim() }.firstOrNull { it.startsWith("CN=") }
        ?.removePrefix("CN=")?.replace(Regex("""\\(.)"""), "$1")
        ?: this

/** The few ASN.1 types a CMS signature needs, in DER. */
private object Der {
    val NULL = byteArrayOf(5, 0)

    fun sequence(vararg parts: ByteArray) = wrap(0x30, parts.toList())

    fun set(parts: List<ByteArray>) = wrap(0x31, sorted(parts))

    fun tagged(number: Int, parts: List<ByteArray>) = wrap(0xA0 or number, parts)

    fun octets(value: ByteArray) = wrap(4, listOf(value))

    fun integer(value: Long) = integer(value.toBigInteger())

    fun integer(value: java.math.BigInteger) = wrap(2, listOf(value.toByteArray()))

    fun time(millis: Long): ByteArray {
        val utc = Instant.ofEpochMilli(millis).atOffset(ZoneOffset.UTC)
        val short = utc.year in 1950..2049
        val text = DateTimeFormatter.ofPattern(if (short) "yyMMddHHmmss'Z'" else "yyyyMMddHHmmss'Z'").format(utc)
        return wrap(if (short) 0x17 else 0x18, listOf(text.encodeToByteArray()))
    }

    fun oid(vararg arcs: Int): ByteArray {
        val body = ArrayList<Byte>()
        for (arc in listOf(arcs[0] * 40 + arcs[1]) + arcs.drop(2)) {
            var shift = 28
            while (shift > 0 && arc ushr shift == 0) shift -= 7
            while (shift >= 0) {
                body += ((arc ushr shift and 0x7F) or if (shift > 0) 0x80 else 0).toByte()
                shift -= 7
            }
        }
        return wrap(6, listOf(body.toByteArray()))
    }

    /** DER orders the members of a set by their bytes. */
    fun sorted(parts: List<ByteArray>): List<ByteArray> = parts.sortedWith { a, b ->
        for (index in 0 until minOf(a.size, b.size)) {
            val difference = (a[index].toInt() and 0xFF) - (b[index].toInt() and 0xFF)
            if (difference != 0) return@sortedWith difference
        }
        a.size - b.size
    }

    private fun wrap(tag: Int, parts: List<ByteArray>): ByteArray {
        val size = parts.sumOf { it.size }
        val length = if (size < 0x80) {
            byteArrayOf(size.toByte())
        } else {
            val digits = size.toBigInteger().toByteArray().dropWhile { it == 0.toByte() }
            byteArrayOf((0x80 or digits.size).toByte()) + digits
        }
        return parts.fold(byteArrayOf(tag.toByte()) + length) { all, part -> all + part }
    }
}
