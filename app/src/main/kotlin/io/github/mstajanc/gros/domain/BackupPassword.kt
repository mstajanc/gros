package io.github.mstajanc.gros.domain

/**
 * Pravidlá pre heslo novej zálohy. Súbor zálohy opúšťa telefón a kto ho získa, môže heslá skúšať
 * bez obmedzenia, takže zjavne uhádnuteľné heslo sa odmietne. Pri importe sa nekontroluje nič,
 * aby sa dali otvoriť aj staršie zálohy.
 */
object BackupPassword {

    const val MIN_LENGTH = 10

    enum class Problem { TOO_SHORT, EASY_TO_GUESS }

    private const val MIN_DIFFERENT_CHARS = 5

    /** Kratšie číslo (dátum, telefón, PIN) sa dá uhádnuť vyskúšaním všetkých možností. */
    private const val MIN_DIGITS_ONLY_LENGTH = 16

    /** Koľko znakov musí ostať po vynechaní bežných slov a postupností. */
    private const val MIN_UNPREDICTABLE_CHARS = 6

    private const val MIN_RUN_LENGTH = 4

    private val commonWords = listOf("password", "heslo", "zaloha", "gros", "admin", "welcome", "iloveyou", "letmein")

    private val rows = listOf("01234567890", "abcdefghijklmnopqrstuvwxyz", "qwertyuiop", "qwertzuiop", "asdfghjkl", "zxcvbnm", "yxcvbnm")
        .flatMap { listOf(it, it.reversed()) }

    fun problem(password: String): Problem? {
        if (password.length < MIN_LENGTH) return Problem.TOO_SHORT
        val text = NoteNormalizer.normalize(password)
        val easy = text.toSet().size < MIN_DIFFERENT_CHARS ||
            (text.length < MIN_DIGITS_ONLY_LENGTH && text.all(Char::isDigit)) ||
            unpredictableChars(text) < MIN_UNPREDICTABLE_CHARS
        return if (easy) Problem.EASY_TO_GUESS else null
    }

    private fun unpredictableChars(text: String): Int {
        var count = 0
        var index = 0
        while (index < text.length) {
            val skip = maxOf(commonWords.maxOf { if (text.startsWith(it, index)) it.length else 0 }, runLength(text, index))
            if (skip > 0) {
                index += skip
            } else {
                count++
                index++
            }
        }
        return count
    }

    /** Dĺžka postupnosti z abecedy, číslic alebo radu klávesnice od [index]; kratšia než [MIN_RUN_LENGTH] je 0. */
    private fun runLength(text: String, index: Int): Int = rows.maxOf { row ->
        var length = 0
        while (index + length < text.length && row.contains(text.substring(index, index + length + 1))) length++
        if (length >= MIN_RUN_LENGTH) length else 0
    }
}
