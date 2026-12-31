package io.github.mstajanc.gros.data.backup

import io.github.mstajanc.gros.domain.model.AccountType
import io.github.mstajanc.gros.domain.model.CategoryKind
import io.github.mstajanc.gros.domain.model.Frequency
import io.github.mstajanc.gros.domain.model.TransactionType
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import java.util.Base64
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import org.junit.Test

/** Formát obsahu zálohy (JSON + gzip) a jeho validácia. */
class BackupContentTest {

    private val today = LocalDate.of(2026, 12, 26)

    private val valid = BackupData(
        schemaVersion = 2,
        accounts = listOf(
            BackupAccount(1, "Bežný účet", AccountType.CHECKING, 120_000, true, false, 0, "BÚ", 0, "AQID"),
            BackupAccount(2, "Hotovosť", AccountType.CASH, 5_000, true, false, 1, "€", 1),
        ),
        categories = listOf(
            BackupCategory(10, null, "Auto", CategoryKind.EXPENSE, 2, false, 0),
            BackupCategory(11, 10, "Tankovanie", CategoryKind.EXPENSE, 2, false, 0),
            BackupCategory(20, null, "Výplata", CategoryKind.INCOME, 0, false, 0),
        ),
        transactions = listOf(
            BackupTransaction(100, TransactionType.EXPENSE, 6_120, "2026-11-20", 1, null, 11, "Shell", 200, 1L, 2L),
            BackupTransaction(101, TransactionType.INCOME, 180_000, "2026-11-01", 1, null, 20, null, null, 3L, 3L),
            BackupTransaction(102, TransactionType.TRANSFER, 10_000, "2026-11-02", 1, 2, null, null, null, 4L, 4L),
        ),
        recurringRules = listOf(
            BackupRule(200, "Tankovanie", TransactionType.EXPENSE, 6_120, 1, null, 11, Frequency.MONTHLY, 1, "2026-10-20", "2026-12-20", null, false),
        ),
        budgets = listOf(BackupBudget(300, 10, 20_000)),
    )

    private fun invalid(data: BackupData) = assertNotNull(BackupValidator.problem(data, today))

    private fun gzip(text: String): ByteArray {
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { it.write(text.encodeToByteArray()) }
        return out.toByteArray()
    }

    private fun assertError(expected: BackupError, block: () -> Unit) {
        assertEquals(expected, assertFailsWith<BackupException> { block() }.error)
    }

    @Test
    fun `codec round trips all tables`() {
        assertEquals(valid, BackupCodec.decode(BackupCodec.encode(valid), currentSchemaVersion = 2))
    }

    @Test
    fun `newer schema version is rejected`() {
        val newer = BackupCodec.encode(valid.copy(schemaVersion = 3))
        assertError(BackupError.NEWER_SCHEMA) { BackupCodec.decode(newer, currentSchemaVersion = 2) }
    }

    @Test
    fun `version 1 backup is migrated and accounts get badges`() {
        // Presný tvar zálohy z verzie 1.0.3, bez polí štítka.
        val old = """{"schemaVersion":1,"accounts":[
            {"id":2,"name":"Hotovosť","type":"CASH","openingBalanceCents":5000,"includeInTotal":true,"archived":false,"sortOrder":1},
            {"id":1,"name":"Bežný účet","type":"CHECKING","openingBalanceCents":120000,"includeInTotal":true,"archived":false,"sortOrder":0}],
            "categories":[
            {"id":10,"parentId":null,"name":"Auto","kind":"EXPENSE","color":2,"archived":false,"sortOrder":0},
            {"id":20,"parentId":null,"name":"Výplata","kind":"INCOME","color":0,"archived":false,"sortOrder":0}],
            "transactions":[],"recurringRules":[],"budgets":[]}"""
        val data = BackupCodec.decode(gzip(old), currentSchemaVersion = 2)
        assertEquals(2, data.schemaVersion)
        assertEquals(listOf("BÚ" to 0, "€" to 1), data.accounts.sortedBy { it.id }.map { it.badgeText to it.badgeColor })
        assertNull(BackupValidator.problem(data, today))
    }

    @Test
    fun `invalid account badges are rejected`() {
        fun badge(change: (BackupAccount) -> BackupAccount) = invalid(valid.copy(accounts = valid.accounts.map(change)))
        badge { it.copy(badgeText = "") }
        badge { it.copy(badgeText = "DLHÝ") }
        badge { it.copy(badgeColor = 6) }
        badge { it.copy(badgeImage = "toto nie je Base64!") }
        badge { it.copy(badgeImage = "") }
        badge { it.copy(badgeImage = "A".repeat(1_000_000)) }
        badge { it.copy(badgeImage = Base64.getEncoder().encodeToString(ByteArray(300_000))) }
    }

    @Test
    fun `broken gzip or json is invalid content`() {
        assertError(BackupError.INVALID_CONTENT) { BackupCodec.decode("nie je gzip".encodeToByteArray(), 1) }
        assertError(BackupError.INVALID_CONTENT) { BackupCodec.decode(gzip("{\"schemaVersion\": 1}"), 1) }
        assertError(BackupError.INVALID_CONTENT) { BackupCodec.decode(gzip("[1, 2]"), 1) }
        assertError(BackupError.INVALID_CONTENT) { BackupCodec.decode(gzip("{ nie je json"), 1) }
        // Neznáme pole znamená cudzí alebo novší formát.
        assertError(BackupError.INVALID_CONTENT) {
            BackupCodec.decode(gzip("""{"schemaVersion":1,"accounts":[],"categories":[],"transactions":[],"recurringRules":[],"budgets":[],"extra":1}"""), 1)
        }
    }

    @Test
    fun `valid backup passes`() {
        assertNull(BackupValidator.problem(valid, today))
    }

    @Test
    fun `duplicate ids are rejected`() {
        invalid(valid.copy(accounts = valid.accounts + valid.accounts.first()))
        invalid(valid.copy(transactions = valid.transactions + valid.transactions.first().copy(amountCents = 1)))
    }

    @Test
    fun `at least one active account and active main category of each kind is required`() {
        invalid(valid.copy(accounts = valid.accounts.map { it.copy(archived = true) }))
        invalid(valid.copy(categories = valid.categories.map { if (it.id == 20L) it.copy(archived = true) else it }))
    }

    @Test
    fun `categories keep two levels with the kind of their parent`() {
        invalid(valid.copy(categories = valid.categories + BackupCategory(12, 11, "Diesel", CategoryKind.EXPENSE, 2, false, 0)))
        invalid(valid.copy(categories = valid.categories + BackupCategory(21, 10, "Bonus", CategoryKind.INCOME, 2, false, 1)))
        invalid(valid.copy(categories = valid.categories + BackupCategory(13, 99, "Sirota", CategoryKind.EXPENSE, 2, false, 1)))
        invalid(valid.copy(categories = valid.categories.map { if (it.id == 10L) it.copy(color = 6) else it }))
    }

    @Test
    fun `transactions reference existing rows and follow posting rules`() {
        val tx = valid.transactions
        invalid(valid.copy(transactions = tx + tx[0].copy(id = 110, accountId = 9)))
        invalid(valid.copy(transactions = tx + tx[0].copy(id = 110, categoryId = 20)))
        invalid(valid.copy(transactions = tx + tx[2].copy(id = 110, categoryId = 10)))
        invalid(valid.copy(transactions = tx + tx[2].copy(id = 110, toAccountId = 1)))
        invalid(valid.copy(transactions = tx + tx[0].copy(id = 110, amountCents = 0)))
        invalid(valid.copy(transactions = tx + tx[0].copy(id = 110, recurringRuleId = 999)))
        invalid(valid.copy(transactions = tx + tx[0].copy(id = 110, date = "2026-13-01")))
    }

    @Test
    fun `rules and budgets follow their invariants`() {
        invalid(valid.copy(recurringRules = valid.recurringRules.map { it.copy(interval = 0) }))
        invalid(valid.copy(recurringRules = valid.recurringRules.map { it.copy(name = " ") }))
        invalid(valid.copy(budgets = listOf(BackupBudget(300, 11, 20_000))))
        invalid(valid.copy(budgets = listOf(BackupBudget(300, 20, 20_000))))
        invalid(valid.copy(budgets = valid.budgets + BackupBudget(301, 10, 5_000)))
    }

    @Test
    fun `decompressed content is limited`() {
        val bytes = BackupCodec.encode(valid)
        val size = GZIPInputStream(bytes.inputStream()).readBytes().size
        assertEquals(valid, BackupCodec.decode(bytes, 2, maxJsonBytes = size))
        assertError(BackupError.INVALID_CONTENT) { BackupCodec.decode(bytes, 2, maxJsonBytes = size - 1) }
    }

    @Test
    fun `everything the app lets the user enter passes the limits`() {
        val name = "x".repeat(60)
        val rule = valid.recurringRules.first()
        assertNull(
            BackupValidator.problem(
                valid.copy(
                    accounts = valid.accounts.map { it.copy(name = name) },
                    transactions = valid.transactions.map { it.copy(note = "x".repeat(200), date = "1900-01-01") },
                    // Výber dátumu končí rokom 2100; ďalší výskyt môže byť o 99 rokov neskôr.
                    recurringRules = listOf(
                        rule.copy(name = name, interval = 99, frequency = Frequency.YEARLY, anchorDate = "2100-12-31", nextDate = "2199-12-31"),
                    ),
                ),
                today,
            ),
        )
    }

    @Test
    fun `overlong texts are rejected`() {
        val long = "x".repeat(1_001)
        invalid(valid.copy(accounts = valid.accounts.map { it.copy(name = long) }))
        invalid(valid.copy(categories = valid.categories.map { it.copy(name = long) }))
        invalid(valid.copy(transactions = valid.transactions.map { it.copy(note = long) }))
        invalid(valid.copy(recurringRules = valid.recurringRules.map { it.copy(name = long) }))
    }

    @Test
    fun `dates and intervals out of range are rejected`() {
        val rule = valid.recurringRules.first()
        listOf("1899-12-31", "-999999999-01-01", "+10000-01-01").forEach { date ->
            invalid(valid.copy(transactions = valid.transactions.map { it.copy(date = date) }))
            invalid(valid.copy(recurringRules = listOf(rule.copy(anchorDate = date))))
            invalid(valid.copy(recurringRules = listOf(rule.copy(nextDate = date))))
            invalid(valid.copy(recurringRules = listOf(rule.copy(endDate = date))))
        }
        invalid(valid.copy(recurringRules = listOf(rule.copy(interval = 100))))
    }

    @Test
    fun `backup that would generate too many payments is rejected`() {
        // Týždenne od roku 1900 je vyše 6 600 platieb na jedno pravidlo.
        val old = valid.recurringRules.first().copy(frequency = Frequency.WEEKLY, anchorDate = "1900-01-01", nextDate = "1900-01-01")
        fun rules(change: (BackupRule) -> BackupRule = { it }) = valid.copy(
            transactions = emptyList(),
            recurringRules = (1L..20L).map { change(old.copy(id = it)) },
        )
        invalid(rules())
        // Jedno také pravidlo, pozastavené pravidlá a pravidlá s koncom sú v poriadku.
        assertNull(BackupValidator.problem(valid.copy(transactions = emptyList(), recurringRules = listOf(old)), today))
        assertNull(BackupValidator.problem(rules { it.copy(paused = true) }, today))
        assertNull(BackupValidator.problem(rules { it.copy(endDate = "1901-01-01") }, today))
    }
}
