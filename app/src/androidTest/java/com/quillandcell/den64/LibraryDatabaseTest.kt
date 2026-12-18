package com.quillandcell.den64

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.quillandcell.den64.data.AppDatabase
import com.quillandcell.den64.data.Game
import com.quillandcell.den64.data.GameSettings
import com.quillandcell.den64.data.LibraryFolder
import com.quillandcell.den64.data.markMissing
import com.quillandcell.den64.rom.RomContainer
import com.quillandcell.den64.emu.GraphicsPreset
import com.quillandcell.den64.emu.PakType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LibraryDatabaseTest {
    private lateinit var db: AppDatabase

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(
            InstrumentationRegistry.getInstrumentation().targetContext, AppDatabase::class.java,
        ).build()
    }

    @After
    fun tearDown() = db.close()

    private fun game(folderId: Long, uri: String, title: String) = Game(
        folderId = folderId, documentUri = uri, fileName = "$title.z64", fileSize = 8L shl 20,
        fileLastModified = 0, container = RomContainer.Z64, headerTitle = title, gameCode = "NXXE",
        regionCode = "E", revision = 0, crc1 = 1, crc2 = 2, displayTitle = title, addedAt = 0,
    )

    @Test
    fun scanUpsertSettingsAndCascade() = runBlocking {
        val folderId = db.folders().insert(LibraryFolder(treeUri = "content://tree/roms", displayName = "ROMs", addedAt = 0))
        val a = db.games().upsert(game(folderId, "content://doc/a", "Beta"))
        db.games().upsert(game(folderId, "content://doc/b", "alpha"))
        db.gameSettings().upsert(GameSettings(gameId = a, graphicsPreset = GraphicsPreset.ACCURATE, pakType = PakType.RUMBLE))

        val lib = db.games().observeLibrary().first()
        assertEquals(listOf("alpha", "Beta"), lib.map { it.game.displayTitle }) // case-insensitive sort
        assertEquals(PakType.RUMBLE, lib.first { it.game.id == a }.settings?.pakType)

        db.games().markMissing(folderId, listOf(a))
        assertEquals(listOf("Beta"), db.games().observeLibrary().first().map { it.game.displayTitle })

        db.folders().delete(db.folders().observeAll().first().single())
        assertTrue(db.games().inFolder(folderId).isEmpty())
        assertEquals(null, db.gameSettings().get(a))
    }

    @Test
    fun markMissingHandlesMoreThan999Games() = runBlocking {
        val folderId = db.folders().insert(LibraryFolder(treeUri = "content://tree/big", displayName = "Big", addedAt = 0))
        val ids = (0 until 1500).map { db.games().upsert(game(folderId, "content://doc/g$it", "Game $it")) }
        db.games().markMissing(folderId, ids.take(200)) // 1300 games vanished
        assertEquals(200, db.games().inFolder(folderId).count { !it.missing })
    }
}
