package app.dsi_app.net

import org.junit.Assert.assertEquals
import org.junit.Test

class ErrorKindTest {
    @Test fun classifiesCommonFailures() {
        assertEquals(ErrorKind.UNREACHABLE, classifyError("Failed to connect to /10.0.2.2:8765"))
        assertEquals(ErrorKind.HOST_NOT_FOUND, classifyError("Unable to resolve host \"example.org\": No address associated with hostname"))
        assertEquals(ErrorKind.TIMEOUT, classifyError("SocketTimeoutException: timeout"))
        assertEquals(ErrorKind.TLS, classifyError("javax.net.ssl.SSLHandshakeException: certificate expired"))
        assertEquals(ErrorKind.DENIED, classifyError("HTTP 401"))
        assertEquals(ErrorKind.NOT_FOUND, classifyError("HTTP 404"))
        assertEquals(ErrorKind.SERVER, classifyError("HTTP 503"))
        assertEquals(ErrorKind.TOO_LARGE, classifyError("Card is too large"))
        assertEquals(ErrorKind.NOT_A_CARD, classifyError("Not a valid vCard: x"))
        assertEquals(ErrorKind.OTHER, classifyError("something odd"))
    }
}
