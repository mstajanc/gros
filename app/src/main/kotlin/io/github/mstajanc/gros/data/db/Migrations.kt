package io.github.mstajanc.gros.data.db

import androidx.room3.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL
import io.github.mstajanc.gros.domain.AccountBadges
import io.github.mstajanc.gros.domain.model.AccountType

/**
 * Štítok účtu (1.1.0): text, farba a nepovinný obrázok. Existujúce účty dostanú štítok automaticky,
 * v poradí, v akom ich má používateľ zoradené. Nič iné sa nemení. Room migráciu spúšťa v transakcii.
 */
val MIGRATION_1_2 = object : Migration(1, 2) {
    override suspend fun migrate(connection: SQLiteConnection) {
        connection.execSQL("ALTER TABLE accounts ADD COLUMN badgeText TEXT NOT NULL DEFAULT ''")
        connection.execSQL("ALTER TABLE accounts ADD COLUMN badgeColor INTEGER NOT NULL DEFAULT 0")
        connection.execSQL("ALTER TABLE accounts ADD COLUMN badgeImage BLOB")

        val ids = mutableListOf<Long>()
        val accounts = mutableListOf<Pair<String, AccountType>>()
        connection.prepare("SELECT id, name, type FROM accounts ORDER BY sortOrder, id").use { rows ->
            while (rows.step()) {
                ids += rows.getLong(0)
                accounts += rows.getText(1) to AccountType.valueOf(rows.getText(2))
            }
        }
        val badges = AccountBadges.defaults(accounts)
        connection.prepare("UPDATE accounts SET badgeText = ?, badgeColor = ? WHERE id = ?").use { update ->
            ids.forEachIndexed { index, id ->
                update.bindText(1, badges[index].text)
                update.bindLong(2, badges[index].color.toLong())
                update.bindLong(3, id)
                update.step()
                update.reset()
            }
        }
    }
}
