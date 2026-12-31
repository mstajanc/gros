package io.github.mstajanc.gros.data.backup

import io.github.mstajanc.gros.domain.Money
import io.github.mstajanc.gros.domain.model.CategoryKind
import io.github.mstajanc.gros.domain.model.Frequency
import io.github.mstajanc.gros.domain.model.TransactionType
import io.github.mstajanc.gros.domain.rules.AccountRules
import io.github.mstajanc.gros.domain.rules.CategoryRules
import io.github.mstajanc.gros.domain.rules.RecurringRuleRules
import java.time.LocalDate
import java.time.format.DateTimeParseException
import java.time.temporal.ChronoUnit

/**
 * Kontrola obsahu zálohy pred zápisom: jedinečné `id`, referencie medzi tabuľkami a invarianty
 * dátového modelu. Nevalidná záloha sa odmietne celá; nič sa neopravuje potichu.
 *
 * Limity dĺžok, dátumov a počtu platieb chránia appku pred súborom, ktorý by ju po importe zahltil.
 * Sú zámerne voľnejšie než formuláre, takže nimi prejde všetko, čo sa v appke dá zadať.
 */
object BackupValidator {

    private const val MAX_NAME_LENGTH = 200
    private const val MAX_NOTE_LENGTH = 1_000
    private val YEARS = 1900..2999

    /** Koľko platieb môžu pravidlá zálohy spolu dobehnúť pri prvom behu generátora. */
    private const val MAX_DUE_PAYMENTS = 100_000L

    /** Vráti popis prvého problému (pre testy a ladenie; používateľ vidí len všeobecnú chybu) alebo `null`. */
    fun problem(data: BackupData, today: LocalDate): String? {
        val accounts = data.accounts.associateBy { it.id }
        val categories = data.categories.associateBy { it.id }
        val rules = data.recurringRules.associateBy { it.id }

        fun duplicate(ids: List<Long>) = ids.size != ids.toSet().size
        when {
            duplicate(data.accounts.map { it.id }) -> return "duplicitné id účtu"
            duplicate(data.categories.map { it.id }) -> return "duplicitné id kategórie"
            duplicate(data.transactions.map { it.id }) -> return "duplicitné id transakcie"
            duplicate(data.recurringRules.map { it.id }) -> return "duplicitné id pravidla"
            duplicate(data.budgets.map { it.id }) -> return "duplicitné id rozpočtu"
        }

        // Účty: aspoň jeden aktívny, názvy neprázdne, počiatočný stav v povolenom rozsahu.
        if (data.accounts.none { !it.archived }) return "žiadny aktívny účet"
        data.accounts.forEach {
            if (it.name.isBlank()) return "účet bez názvu"
            if (it.name.length > MAX_NAME_LENGTH) return "účet: pridlhý názov"
            if (it.openingBalanceCents !in -Money.MAX_CENTS..Money.MAX_CENTS) return "počiatočný stav mimo rozsahu"
            // Priveľký text sa ani nedekóduje; Base64 je o tretinu dlhší než obsah.
            if (it.badgeImage != null && it.badgeImage.length > AccountRules.MAX_IMAGE_BYTES * 2) return "účet: priveľký obrázok"
            val badge = it.badgeOrNull() ?: return "účet: nečitateľný obrázok"
            if (AccountRules.validateBadge(badge) != null) return "účet: neplatný štítok"
        }

        // Kategórie: najviac dve úrovne, rodič existuje a má rovnaký druh, farba z palety.
        data.categories.forEach { category ->
            if (category.name.isBlank()) return "kategória bez názvu"
            if (category.name.length > MAX_NAME_LENGTH) return "kategória: pridlhý názov"
            if (category.color !in 0 until CategoryRules.COLOR_COUNT) return "farba kategórie mimo palety"
            val parentId = category.parentId ?: return@forEach
            val parent = categories[parentId] ?: return "chýba rodič kategórie"
            if (parent.parentId != null) return "tretia úroveň kategórií"
            if (parent.kind != category.kind) return "podkategória iného druhu"
        }
        CategoryKind.entries.forEach { kind ->
            if (data.categories.none { it.parentId == null && it.kind == kind && !it.archived }) {
                return "chýba aktívna hlavná kategória druhu $kind"
            }
        }

        fun posting(type: TransactionType, amount: Long, accountId: Long, toAccountId: Long?, categoryId: Long?): String? {
            if (amount !in 1..Money.MAX_CENTS) return "suma mimo rozsahu"
            if (accountId !in accounts) return "chýba účet"
            return if (type == TransactionType.TRANSFER) {
                when {
                    toAccountId == null || toAccountId !in accounts -> "chýba cieľový účet prevodu"
                    toAccountId == accountId -> "prevod na ten istý účet"
                    categoryId != null -> "prevod s kategóriou"
                    else -> null
                }
            } else {
                val category = categoryId?.let(categories::get)
                val expected = if (type == TransactionType.EXPENSE) CategoryKind.EXPENSE else CategoryKind.INCOME
                when {
                    toAccountId != null -> "cieľový účet mimo prevodu"
                    category == null -> "chýba kategória"
                    category.kind != expected -> "kategória iného druhu"
                    else -> null
                }
            }
        }

        data.transactions.forEach { tx ->
            posting(tx.type, tx.amountCents, tx.accountId, tx.toAccountId, tx.categoryId)?.let { return "transakcia: $it" }
            if (parseDate(tx.date) == null) return "transakcia: neplatný dátum"
            if (tx.note != null && tx.note.length > MAX_NOTE_LENGTH) return "transakcia: pridlhá poznámka"
            if (tx.recurringRuleId != null && tx.recurringRuleId !in rules) return "transakcia: chýba pravidlo"
        }
        var duePayments = 0L
        data.recurringRules.forEach { rule ->
            posting(rule.type, rule.amountCents, rule.accountId, rule.toAccountId, rule.categoryId)?.let { return "pravidlo: $it" }
            if (rule.name.isBlank()) return "pravidlo bez názvu"
            if (rule.name.length > MAX_NAME_LENGTH) return "pravidlo: pridlhý názov"
            if (rule.interval !in 1..RecurringRuleRules.MAX_INTERVAL) return "pravidlo: interval mimo rozsahu"
            val next = parseDate(rule.nextDate)
            val end = rule.endDate?.let { parseDate(it) ?: return "pravidlo: neplatný dátum" }
            if (next == null || parseDate(rule.anchorDate) == null) return "pravidlo: neplatný dátum"
            if (!rule.paused) duePayments += duePayments(rule, next, if (end != null && end < today) end else today)
            if (duePayments > MAX_DUE_PAYMENTS) return "pravidlá: priveľa zmeškaných platieb"
        }

        if (duplicate(data.budgets.map { it.categoryId })) return "dva rozpočty jednej kategórie"
        data.budgets.forEach { budget ->
            val category = categories[budget.categoryId] ?: return "rozpočet: chýba kategória"
            if (category.parentId != null || category.kind != CategoryKind.EXPENSE) return "rozpočet mimo hlavnej výdavkovej kategórie"
            if (budget.monthlyLimitCents !in 1..Money.MAX_CENTS) return "rozpočet: limit mimo rozsahu"
        }
        return null
    }

    fun validate(data: BackupData, today: LocalDate) {
        if (problem(data, today) != null) throw BackupException(BackupError.INVALID_CONTENT)
    }

    /** Počet výskytov od [next] do [last] vrátane. */
    private fun duePayments(rule: BackupRule, next: LocalDate, last: LocalDate): Long {
        if (next > last) return 0
        val unit = when (rule.frequency) {
            Frequency.WEEKLY -> ChronoUnit.WEEKS
            Frequency.MONTHLY -> ChronoUnit.MONTHS
            Frequency.YEARLY -> ChronoUnit.YEARS
        }
        return unit.between(next, last) / rule.interval + 1
    }

    private fun parseDate(text: String): LocalDate? = try {
        LocalDate.parse(text).takeIf { it.year in YEARS }
    } catch (_: DateTimeParseException) {
        null
    }
}
