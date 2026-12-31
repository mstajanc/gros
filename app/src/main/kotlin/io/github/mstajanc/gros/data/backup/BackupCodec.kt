package io.github.mstajanc.gros.data.backup

import io.github.mstajanc.gros.domain.AccountBadges
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/** JSON s poľom `schemaVersion`, potom gzip. Všetko v pamäti, nič sa nezapisuje na disk. */
object BackupCodec {

    /**
     * Najviac toľko bajtov sa rozbalí. Transakcia má v JSON asi 200 bajtov, takže limit stačí na vyše
     * 300 000 transakcií; malý súbor, ktorý sa rozbalí na gigabajty, by inak appke minul pamäť.
     */
    const val MAX_JSON_BYTES = 64 * 1024 * 1024

    private val json = Json {
        encodeDefaults = true
        // Neznáme polia znamenajú novší alebo cudzí formát; radšej odmietnuť než potichu zahodiť dáta.
        ignoreUnknownKeys = false
    }

    /** Verzia sa číta samostatne, aby sa novšia záloha s neznámymi poľami ohlásila ako novšia. */
    @Serializable
    private class Head(val schemaVersion: Int)

    private val headJson = Json { ignoreUnknownKeys = true }

    fun encode(data: BackupData): ByteArray {
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { it.write(json.encodeToString(BackupData.serializer(), data).encodeToByteArray()) }
        return out.toByteArray()
    }

    /**
     * Rozbalí a načíta zálohu. Novšia `schemaVersion` sa odmietne, staršia sa zmigruje na súčasnú.
     */
    fun decode(bytes: ByteArray, currentSchemaVersion: Int, maxJsonBytes: Int = MAX_JSON_BYTES): BackupData {
        val text = try {
            val content = GZIPInputStream(ByteArrayInputStream(bytes)).use { it.readNBytes(maxJsonBytes + 1) }
            if (content.size > maxJsonBytes) throw BackupException(BackupError.INVALID_CONTENT)
            content.decodeToString()
        } catch (e: IOException) {
            throw BackupException(BackupError.INVALID_CONTENT, e)
        }
        try {
            val version = headJson.decodeFromString(Head.serializer(), text).schemaVersion
            if (version > currentSchemaVersion) throw BackupException(BackupError.NEWER_SCHEMA)
            if (version < 1) throw BackupException(BackupError.INVALID_CONTENT)
            return migrate(json.decodeFromString(BackupData.serializer(), text))
        } catch (e: SerializationException) {
            throw BackupException(BackupError.INVALID_CONTENT, e)
        } catch (e: IllegalArgumentException) {
            throw BackupException(BackupError.INVALID_CONTENT, e)
        }
    }

    /** 1 → 2: účty dostanú automatický štítok, rovnako ako pri migrácii databázy. */
    private fun migrate(data: BackupData): BackupData {
        if (data.schemaVersion >= 2) return data
        val ordered = data.accounts.sortedWith(compareBy({ it.sortOrder }, { it.id }))
        val badges = AccountBadges.defaults(ordered.map { it.name to it.type })
        return data.copy(
            schemaVersion = 2,
            accounts = ordered.zip(badges) { account, badge ->
                account.copy(badgeText = badge.text, badgeColor = badge.color, badgeImage = null)
            },
        )
    }
}
