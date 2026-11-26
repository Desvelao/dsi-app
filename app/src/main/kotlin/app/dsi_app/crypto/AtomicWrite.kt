package app.dsi_app.crypto

import android.util.AtomicFile
import java.io.File

/** Replaces [this] file with [bytes] atomically: a crash mid-write leaves the previous content intact. */
fun File.writeBytesAtomic(bytes: ByteArray) {
    val atomic = AtomicFile(this)
    val out = atomic.startWrite()
    try {
        out.write(bytes)
        atomic.finishWrite(out)
    } catch (e: Exception) {
        atomic.failWrite(out)
        throw e
    }
}
