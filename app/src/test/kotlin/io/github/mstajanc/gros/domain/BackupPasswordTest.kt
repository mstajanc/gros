package io.github.mstajanc.gros.domain

import kotlin.test.assertEquals
import org.junit.Test

class BackupPasswordTest {

    private fun assertAll(expected: BackupPassword.Problem?, vararg passwords: String) =
        passwords.forEach { assertEquals(expected, BackupPassword.problem(it), it) }

    @Test
    fun `short password is rejected`() {
        assertAll(BackupPassword.Problem.TOO_SHORT, "", "kR7#mZ2q!")
    }

    @Test
    fun `few different characters are easy to guess`() {
        assertAll(BackupPassword.Problem.EASY_TO_GUESS, "aaaaaaaaaa", "abababababab", "1111122222")
    }

    @Test
    fun `short number is easy to guess`() {
        // Dátumy, telefónne čísla a iné čísla do 15 číslic sa dajú vyskúšať všetky.
        assertAll(BackupPassword.Problem.EASY_TO_GUESS, "1234567890", "0905718264", "19870514260398")
        assertAll(null, "8305172946017358")
    }

    @Test
    fun `common words and keyboard rows do not count`() {
        assertAll(
            BackupPassword.Problem.EASY_TO_GUESS,
            "heslo12345", "Heslo123456", "password2026", "qwertzuiop", "0987654321abc", "HESLOheslo1", "zálohagroš1",
        )
    }

    @Test
    fun `ordinary strong passwords pass`() {
        assertAll(null, "kR7#mZ2q!x", "modrý bicykel pod lipou", "Zelena-kava-73", "tri hrušky a slivka")
    }
}
