package pup.app.mimir.data

import android.content.Context
import android.net.Uri
import pup.app.mimir.domain.ImageReader
import java.io.FileInputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel

/**
 * Opens a Storage Access Framework file for random-access reads and passes [block] a reader and the
 * file's size. Reading at an offset lets header checks look at a few bytes of a multi-gigabyte image
 * without copying it first.
 */
internal fun <T> Context.withImageReader(uri: Uri, block: (ImageReader, Long) -> T): T {
    val descriptor = contentResolver.openFileDescriptor(uri, "r")
        ?: throw IOException("Unable to read $uri")
    return descriptor.use {
        FileInputStream(it.fileDescriptor).channel.use { channel ->
            block(ChannelImageReader(channel), channel.size())
        }
    }
}

private class ChannelImageReader(private val channel: FileChannel) : ImageReader {
    override fun readFully(position: Long, buffer: ByteArray, offset: Int, length: Int) {
        val target = ByteBuffer.wrap(buffer, offset, length)
        while (target.hasRemaining()) {
            val read = channel.read(target, position + (target.position() - offset))
            if (read < 0) throw IOException("Unexpected end of disc image.")
        }
    }
}
