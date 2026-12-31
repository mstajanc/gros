package io.github.mstajanc.gros.data

import android.content.Context
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.AndroidSQLiteDriver
import androidx.sqlite.execSQL
import androidx.test.core.app.ApplicationProvider
import io.github.mstajanc.gros.data.db.GrosDatabase
import io.github.mstajanc.gros.data.db.toDomain
import io.github.mstajanc.gros.domain.model.AccountBadge
import io.github.mstajanc.gros.domain.model.AccountType
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Migrácie nad skutočným súborom databázy. Stará databáza sa vytvorí z exportovanej schémy, potom
 * ju otvorí appka; Room pri tom overí, že výsledok sa presne zhoduje so súčasnou schémou.
 */
@RunWith(RobolectricTestRunner::class)
class MigrationTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()

    private fun createVersion1(fill: (SQLiteConnection) -> Unit) {
        val file = context.getDatabasePath(GrosDatabase.NAME).also { it.parentFile!!.mkdirs() }
        val schema = Json.parseToJsonElement(File("schemas/${GrosDatabase::class.java.name}/1.json").readText())
            .jsonObject.getValue("database").jsonObject
        AndroidSQLiteDriver().open(file.path).use { db ->
            for (entity in schema.getValue("entities").jsonArray.map { it.jsonObject }) {
                val table = entity.getValue("tableName").jsonPrimitive.content
                db.execSQL(entity.getValue("createSql").jsonPrimitive.content.replace("\${TABLE_NAME}", table))
                entity["indices"]?.jsonArray?.forEach {
                    db.execSQL(it.jsonObject.getValue("createSql").jsonPrimitive.content.replace("\${TABLE_NAME}", table))
                }
            }
            schema.getValue("setupQueries").jsonArray.forEach { db.execSQL(it.jsonPrimitive.content) }
            fill(db)
            db.execSQL("PRAGMA user_version = 1")
        }
    }

    @Test
    fun `version 1 keeps all data and accounts get badges`() = runTest {
        createVersion1 { db ->
            db.execSQL("INSERT INTO accounts VALUES (1, 'Sporenie', 'SAVINGS', 500000, 0, 0, 2)")
            db.execSQL("INSERT INTO accounts VALUES (2, 'Bežný účet', 'CHECKING', 120000, 1, 0, 0)")
            db.execSQL("INSERT INTO accounts VALUES (5, 'Peňaženka', 'CASH', -2500, 1, 1, 1)")
            db.execSQL("INSERT INTO categories VALUES (10, NULL, 'Potraviny', 'EXPENSE', 3, 0, 0)")
            db.execSQL(
                "INSERT INTO recurring_rules (id, name, type, amountCents, accountId, toAccountId, categoryId, frequency, " +
                    "interval, anchorDate, nextDate, endDate, paused) VALUES " +
                    "(7, 'Na sporenie', 'TRANSFER', 30000, 2, 1, NULL, 'MONTHLY', 1, '2026-12-27', '2027-01-27', NULL, 0)",
            )
            db.execSQL(
                "INSERT INTO transactions (id, type, amountCents, date, accountId, toAccountId, categoryId, note, noteSearch, " +
                    "recurringRuleId, createdAt, updatedAt) VALUES " +
                    "(3, 'EXPENSE', 1250, '2026-12-28', 2, NULL, 10, 'Lidl', 'lidl', NULL, 1, 2), " +
                    "(4, 'TRANSFER', 30000, '2026-12-27', 2, 1, NULL, 'Na sporenie', 'na sporenie', 7, 3, 4)",
            )
            db.execSQL("INSERT INTO budgets (id, categoryId, monthlyLimitCents) VALUES (9, 10, 20000)")
        }

        val db = GrosDatabase.create(context)
        try {
            val accounts = db.accountDao().getAll().map { it.toDomain() }
            assertEquals(listOf("Bežný účet", "Peňaženka", "Sporenie"), accounts.map { it.name })
            assertEquals(listOf(AccountBadge("BÚ", 0), AccountBadge("€", 1), AccountBadge("SP", 2)), accounts.map { it.badge })
            val savings = accounts.last()
            assertEquals(1L, savings.id)
            assertEquals(AccountType.SAVINGS, savings.type)
            assertEquals(500_000L, savings.openingBalanceCents)
            assertEquals(false, savings.includeInTotal)
            assertEquals(listOf(true), accounts.filter { it.id == 5L }.map { it.archived })

            val transactions = db.transactionDao().getAll().associateBy { it.id }
            assertEquals(setOf(3L, 4L), transactions.keys)
            assertEquals("Lidl", transactions.getValue(3).note)
            assertEquals(1L, transactions.getValue(4).toAccountId)
            assertEquals(7L, transactions.getValue(4).recurringRuleId)
            assertEquals("Na sporenie", db.recurringRuleDao().getAll().single().name)
            assertEquals(20_000L, db.backupDao().getBudgets().single().monthlyLimitCents)
            assertNull(accounts.first().badge.image)
        } finally {
            db.close()
        }
    }

    @Test
    fun `empty version 1 opens too`() = runTest {
        createVersion1 {}
        val db = GrosDatabase.create(context)
        try {
            assertEquals(emptyList(), db.accountDao().getAll())
        } finally {
            db.close()
        }
    }
}
