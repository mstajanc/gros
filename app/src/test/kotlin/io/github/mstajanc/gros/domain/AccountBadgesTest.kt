package io.github.mstajanc.gros.domain

import io.github.mstajanc.gros.domain.model.AccountBadge
import io.github.mstajanc.gros.domain.model.AccountImage
import io.github.mstajanc.gros.domain.model.AccountType
import io.github.mstajanc.gros.domain.rules.AccountRules
import io.github.mstajanc.gros.domain.rules.Violation
import kotlin.test.assertEquals
import kotlin.test.assertNull
import org.junit.Test

class AccountBadgesTest {

    private fun text(name: String, vararg taken: String, type: AccountType = AccountType.CHECKING) =
        AccountBadges.defaultText(name, type, taken.toList())

    @Test
    fun `default text comes from initials or the first letters`() {
        assertEquals("BÚ", text("Bežný účet"))
        assertEquals("SP", text("Sporenie"))
        assertEquals("ŠÚ", text("  šetriaci   účet "))
        assertEquals("X", text("x"))
        assertEquals("DŽ", text("Domácnosť – živobytie"))
        assertEquals("?", text("– · –"))
    }

    @Test
    fun `cash has the euro sign`() {
        assertEquals("€", text("Hotovosť", type = AccountType.CASH))
        assertEquals("HO", text("Hotovosť", "€", type = AccountType.CASH))
    }

    @Test
    fun `taken text is avoided while there is another option`() {
        assertEquals("BT", text("Bežný účet Tatra", "BÚ"))
        assertEquals("BÚT", text("Bežný účet Tatra", "BÚ", "BT"))
        assertEquals("SP", text("Sporenie", "SP", "SPO"))
    }

    @Test
    fun `colours are spread evenly`() {
        assertEquals(0, AccountBadges.defaultColor(emptyList()))
        assertEquals(1, AccountBadges.defaultColor(listOf(0, 2)))
        assertEquals(0, AccountBadges.defaultColor(listOf(0, 1, 2, 3, 4, 5)))
    }

    @Test
    fun `every default badge is valid`() {
        val names = listOf("Bežný účet", "Hotovosť", "Sporenie", "Sporenie", "🏦 Banka", "1", "???", "a b c d")
        AccountBadges.defaults(names.map { it to AccountType.CHECKING }).forEach { assertNull(AccountRules.validateBadge(it)) }
    }

    @Test
    fun `text is limited to three characters without splitting an emoji`() {
        assertEquals("ABC", AccountBadges.limit("ABCD"))
        assertEquals("🏦🏦🏦", AccountBadges.limit("🏦🏦🏦🏦"))
        assertEquals("AB", AccountBadges.limit("AB"))
    }

    @Test
    fun `badge rules`() {
        val badge = AccountBadge("BÚ", 0)
        assertNull(AccountRules.validateBadge(badge))
        assertNull(AccountRules.validateBadge(badge.copy(text = "🏦🏦🏦")))
        for (wrong in listOf("", " ", " A", "ABCD")) {
            assertEquals(Violation.BADGE_TEXT_INVALID, AccountRules.validateBadge(badge.copy(text = wrong)))
        }
        assertEquals(Violation.COLOR_OUT_OF_RANGE, AccountRules.validateBadge(badge.copy(color = 6)))
        fun image(size: Int) = badge.copy(image = AccountImage(ByteArray(size)))
        assertNull(AccountRules.validateBadge(image(AccountRules.MAX_IMAGE_BYTES)))
        assertEquals(Violation.IMAGE_TOO_LARGE, AccountRules.validateBadge(image(AccountRules.MAX_IMAGE_BYTES + 1)))
        assertEquals(Violation.IMAGE_TOO_LARGE, AccountRules.validateBadge(image(0)))
    }
}
