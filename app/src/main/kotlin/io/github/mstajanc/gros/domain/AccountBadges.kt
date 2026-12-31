package io.github.mstajanc.gros.domain

import io.github.mstajanc.gros.domain.model.AccountBadge
import io.github.mstajanc.gros.domain.model.AccountType
import io.github.mstajanc.gros.domain.rules.CategoryRules
import java.util.Locale

/**
 * Automatický štítok účtu: dostanú ho účty spred verzie 1.1.0 (migrácia, stará záloha) aj nové
 * účty, kým si používateľ nezvolí vlastný.
 */
object AccountBadges {

    const val MAX_TEXT_LENGTH = 3
    private const val FALLBACK = "?"
    private const val CASH = "€"
    private val slovak = Locale.forLanguageTag("sk")

    /** Dĺžka v znakoch, nie v jednotkách UTF-16, aby sa emoji nerozdelilo na polovicu. */
    fun length(text: String): Int = text.codePointCount(0, text.length)

    /** Najviac prvých [MAX_TEXT_LENGTH] znakov. */
    fun limit(text: String): String =
        if (length(text) <= MAX_TEXT_LENGTH) text else text.substring(0, text.offsetByCodePoints(0, MAX_TEXT_LENGTH))

    /**
     * Štítok z názvu: hotovosť „€“, viac slov začiatočné písmená („Bežný účet“ → „BÚ“), jedno slovo
     * prvé dve („Sporenie“ → „SP“). Keď je štítok v [taken], skúsi sa ďalšia možnosť; ak nie je
     * voľná žiadna, ostane prvá – účty potom rozlíši farba.
     */
    fun defaultText(name: String, type: AccountType, taken: Collection<String> = emptyList()): String {
        val words = name.split(Regex("[^\\p{L}\\p{M}\\p{N}]+")).filter { it.isNotEmpty() }
        fun String.first(count: Int) = substring(0, offsetByCodePoints(0, minOf(count, length(this))))
        val candidates = buildList {
            if (type == AccountType.CASH) add(CASH)
            if (words.size >= 2) {
                add(words[0].first(1) + words[1].first(1))
                add(words.first().first(1) + words.last().first(1))
                add(words.take(MAX_TEXT_LENGTH).joinToString("") { it.first(1) })
            }
            if (words.isNotEmpty()) {
                add(words.first().first(2))
                add(words.first().first(3))
            }
        }.map { it.uppercase(slovak) }
        return candidates.firstOrNull { it !in taken } ?: candidates.firstOrNull() ?: FALLBACK
    }

    /** Najmenej použitá farba palety, pri zhode prvá v poradí. */
    fun defaultColor(used: Collection<Int>): Int =
        (0 until CategoryRules.COLOR_COUNT).minBy { color -> used.count { it == color } }

    fun default(name: String, type: AccountType, existing: Collection<AccountBadge>): AccountBadge = AccountBadge(
        text = defaultText(name, type, existing.map { it.text }),
        color = defaultColor(existing.map { it.color }),
    )

    /** Štítky pre celý zoznam účtov naraz, v danom poradí. */
    fun defaults(accounts: List<Pair<String, AccountType>>): List<AccountBadge> =
        accounts.fold(emptyList()) { badges, (name, type) -> badges + default(name, type, badges) }
}
