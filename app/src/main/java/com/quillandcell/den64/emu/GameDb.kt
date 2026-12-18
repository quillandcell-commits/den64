package com.quillandcell.den64.emu

/**
 * What the core's own ROM catalogue knows about a cartridge (assets/gamedb.tsv, generated from
 * mupen64plus.ini by tools/gen_gamedb.py). Keyed by Game.crcKey. Used only for smart defaults:
 * the player's own choice in game settings always wins.
 */
class GameDb(private val entries: Map<String, Entry>) {

    enum class Save(val code: String, val label: String?) {
        EEPROM_4K("E4", "EEPROM"), EEPROM_16K("E16", "EEPROM"), FLASH("FL", "Flash RAM"), SRAM("SR", "SRAM"),
        NONE("NO", null), UNKNOWN("??", null);

        val onCartridge: Boolean get() = label != null

        companion object {
            fun of(code: String) = Save.entries.firstOrNull { it.code == code } ?: UNKNOWN
        }
    }

    data class Entry(
        val save: Save,
        val usesMemoryPak: Boolean,
        val rumble: Boolean,
        val transferPak: Boolean,
        val players: Int?,
        /** The few games that misbehave with the 8 MB Expansion Pak (core catalogue: DisableExtraMem). */
        val disableExtraMem: Boolean = false,
    ) {
        /**
         * The accessory a player would want in the controller (ARCHITECTURE.md §6 / §12):
         *  - uses a Controller Pak at all → Memory Pak. Memory-card-only games can't save without
         *    it, and cartridge-save games with optional pak extras (ghosts, profiles) keep them;
         *  - otherwise, supports rumble → Rumble Pak;
         *  - anything else → null (keep the app default, a Memory Pak, which is harmless).
         */
        val recommendedPak: PakType?
            get() = when {
                usesMemoryPak -> PakType.MEMORY
                rumble -> PakType.RUMBLE
                else -> null
            }

        /** One line for the game sheet, e.g. "Saves on the cartridge (EEPROM) · Rumble Pak". */
        fun summary(): String = buildList {
            when {
                save.onCartridge -> add("Saves on the cartridge (${save.label})")
                usesMemoryPak -> add("Saves to a Controller Pak")
                save == Save.NONE -> add("No save data")
            }
            if (usesMemoryPak && save.onCartridge) add("extras on a Controller Pak")
            if (rumble) add("Rumble Pak")
            players?.takeIf { it > 1 }?.let { add("1–$it players") }
        }.joinToString(" · ")
    }

    operator fun get(crcKey: String): Entry? = entries[crcKey.uppercase()]

    /** Expansion Pak on unless the player turned it off, or (automatic) the game is known to need it off. */
    fun expansionPakFor(crcKey: String, chosen: Boolean?): Boolean = chosen ?: (get(crcKey)?.disableExtraMem != true)

    /** The pak a game boots with: the player's choice, else the smart default, else a Memory Pak. */
    fun pakFor(crcKey: String, chosen: PakType?): PakType = chosen ?: get(crcKey)?.recommendedPak ?: PakType.MEMORY

    val size: Int get() = entries.size

    companion object {
        const val ASSET = "gamedb.tsv"

        @Volatile internal var instance: GameDb? = null

        fun parse(lines: Sequence<String>): GameDb = GameDb(
            lines.filter { it.isNotBlank() && !it.startsWith("#") }.mapNotNull { line ->
                val f = line.split('\t')
                if (f.size < 4 || f[0].length != 17) return@mapNotNull null
                f[0].uppercase() to Entry(
                    save = Save.of(f[1]),
                    usesMemoryPak = 'M' in f[2],
                    rumble = 'R' in f[2],
                    transferPak = 'T' in f[2],
                    players = f[3].toIntOrNull(),
                    disableExtraMem = 'X' in f[2],
                )
            }.toMap(),
        )
    }
}
