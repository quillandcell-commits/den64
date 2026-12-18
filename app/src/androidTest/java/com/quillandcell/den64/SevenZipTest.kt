package com.quillandcell.den64

import android.os.ParcelFileDescriptor
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.quillandcell.den64.bridge.SevenZip
import com.quillandcell.den64.rom.RomByteOrder
import com.quillandcell.den64.rom.RomHeaderParser
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.ByteBuffer

/** libden7z on a real device: list, fast header read and full extract of .7z game files. */
@RunWith(AndroidJUnit4::class)
class SevenZipTest {
    private val testCtx = InstrumentationRegistry.getInstrumentation().context
    private val app = InstrumentationRegistry.getInstrumentation().targetContext

    private fun asset(name: String): File =
        File(app.cacheDir, name).also { f -> testCtx.assets.open(name).use { i -> f.outputStream().use { i.copyTo(it) } } }

    private val rom by lazy { testCtx.assets.open("n64-av-test.z64").use { it.readBytes() } }

    @Test
    fun singleGameArchive() {
        ParcelFileDescriptor.open(asset("n64-av-test.7z"), ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            val entries = SevenZip.list(pfd.fd)
            assertEquals(listOf("n64-av-test.z64"), entries.map { it.name })
            assertEquals(rom.size.toLong(), entries[0].size)
            val head = SevenZip.head(pfd.fd, 0, RomHeaderParser.HEADER_SIZE)
            assertEquals("N64 AV TEST", RomHeaderParser.parse(head)!!.title)
            val buf = ByteBuffer.allocateDirect(rom.size)
            assertEquals(rom.size, SevenZip.extract(pfd.fd, 0, buf))
            assertArrayEquals(rom, ByteArray(rom.size).also { buf.position(0); buf.get(it) })
        }
    }

    @Test
    fun solidCollectionWithSeveralGames() {
        ParcelFileDescriptor.open(asset("n64-av-collection.7z"), ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            val entries = SevenZip.list(pfd.fd)
            assertEquals(3, entries.size)
            val v64 = entries.first { it.name.endsWith(".v64") }
            val header = RomHeaderParser.parse(SevenZip.head(pfd.fd, v64.index, RomHeaderParser.HEADER_SIZE))!!
            assertEquals(RomByteOrder.BYTE_SWAPPED, header.byteOrder)
            val tooSmall = runCatching { SevenZip.extract(pfd.fd, v64.index, ByteBuffer.allocateDirect(16)) }.exceptionOrNull()
            assertEquals(SevenZip.ERR_TOO_SMALL, (tooSmall as SevenZip.SevenZipException).code)
        }
    }

    @Test
    fun notAnArchive() {
        ParcelFileDescriptor.open(asset("n64-av-test.z64"), ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            val e = runCatching { SevenZip.list(pfd.fd) }.exceptionOrNull()
            assertTrue(e is SevenZip.SevenZipException && e.code == SevenZip.ERR_OPEN)
        }
    }
}
