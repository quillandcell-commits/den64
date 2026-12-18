package com.quillandcell.den64.saves

import android.content.Context
import android.graphics.Bitmap
import com.quillandcell.den64.bridge.NativeBridge
import com.quillandcell.den64.data.AppDatabase
import com.quillandcell.den64.data.Game
import com.quillandcell.den64.data.SaveStateSlot
import com.quillandcell.den64.data.crcKey
import java.io.File

/**
 * Save states for the running game. Files are the source of truth (see [SaveSlots]); Room
 * keeps a row per slot for the library to query. Call from a background dispatcher: a state
 * is ~16 MB and the native calls block until the emulation thread has finished.
 */
class SaveStateRepository(context: Context, private val db: AppDatabase) {
    private val filesDir = context.filesDir

    fun has(game: Game, slot: Int) = SaveSlots.stateFile(filesDir, game.crcKey, slot).exists()

    fun list(game: Game): List<SaveSlots.Info> = SaveSlots.list(filesDir, game.crcKey)

    fun save(game: Game, slot: Int): Boolean {
        val state = SaveSlots.stateFile(filesDir, game.crcKey, slot)
        state.parentFile?.mkdirs()
        if (!NativeBridge.saveState(state.absolutePath)) return false
        val thumb = SaveSlots.thumbFile(filesDir, game.crcKey, slot)
        runCatching { NativeBridge.captureFrame()?.let { writeThumbnail(it.argb, it.width, it.height, thumb) } }
        return true
    }

    /**
     * The Recovery slot is written while playing, so a crash mid-write must never leave a broken
     * file behind: write next to it, then swap it in.
     */
    fun saveRecovery(game: Game): Boolean {
        val state = SaveSlots.stateFile(filesDir, game.crcKey, SaveSlots.RECOVERY)
        state.parentFile?.mkdirs()
        val tmp = File(state.path + ".tmp")
        if (!NativeBridge.saveState(tmp.absolutePath)) { tmp.delete(); return false }
        if (!tmp.renameTo(state)) { state.delete(); if (!tmp.renameTo(state)) return false }
        val thumb = SaveSlots.thumbFile(filesDir, game.crcKey, SaveSlots.RECOVERY)
        runCatching { NativeBridge.captureFrame()?.let { writeThumbnail(it.argb, it.width, it.height, thumb) } }
        return true
    }

    /** Room bookkeeping, kept separate so callers can run it as a suspend function. */
    suspend fun record(game: Game, slot: Int) {
        val dao = db.saveStates()
        val existing = dao.get(game.id, slot)
        val thumb = SaveSlots.thumbFile(filesDir, game.crcKey, slot)
        dao.upsert(
            SaveStateSlot(
                id = existing?.id ?: 0,
                gameId = game.id,
                slot = slot,
                statePath = SaveSlots.stateFile(filesDir, game.crcKey, slot).absolutePath,
                thumbnailPath = thumb.takeIf { it.exists() }?.absolutePath,
                createdAt = System.currentTimeMillis(),
                coreVersion = runCatching { NativeBridge.coreName() }.getOrDefault(""),
            ),
        )
    }

    fun load(game: Game, slot: Int): Boolean {
        val state = SaveSlots.stateFile(filesDir, game.crcKey, slot)
        return state.exists() && NativeBridge.loadState(state.absolutePath)
    }

    suspend fun delete(game: Game, slot: Int) {
        SaveSlots.stateFile(filesDir, game.crcKey, slot).delete()
        SaveSlots.thumbFile(filesDir, game.crcKey, slot).delete()
        db.saveStates().delete(game.id, slot)
    }

    private fun writeThumbnail(argb: IntArray, w: Int, h: Int, out: File) {
        val full = Bitmap.createBitmap(argb, w, h, Bitmap.Config.ARGB_8888)
        // N64 output is shown 4:3, whatever the internal resolution (640x240, 960x720, ...).
        val scaled = Bitmap.createScaledBitmap(full, 320, 240, true)
        val tmp = File(out.path + ".tmp")
        tmp.outputStream().use { scaled.compress(Bitmap.CompressFormat.PNG, 100, it) }
        tmp.renameTo(out)
        if (scaled !== full) scaled.recycle()
        full.recycle()
    }
}
