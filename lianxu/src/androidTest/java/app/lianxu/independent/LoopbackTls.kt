package app.lianxu.independent

import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate

/** An in-memory identity per mock. Only its matching test client trusts it. */
internal class LoopbackTls {
    private val identity = HeldCertificate.Builder().addSubjectAlternativeName("localhost").build()
    val serverSockets = HandshakeCertificates.Builder().heldCertificate(identity).build().sslContext().serverSocketFactory
    val client = HandshakeCertificates.Builder().addTrustedCertificate(identity.certificate).build().sslContext()
}
