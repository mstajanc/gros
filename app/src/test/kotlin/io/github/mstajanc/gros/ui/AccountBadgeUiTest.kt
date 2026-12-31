package io.github.mstajanc.gros.ui

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.ImageDecoder
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.mstajanc.gros.data.settings.TextSize
import io.github.mstajanc.gros.domain.model.Account
import io.github.mstajanc.gros.domain.model.AccountBadge
import io.github.mstajanc.gros.domain.model.AccountImage
import io.github.mstajanc.gros.domain.model.AccountType
import io.github.mstajanc.gros.domain.rules.AccountRules
import io.github.mstajanc.gros.ui.common.AccountImages
import io.github.mstajanc.gros.ui.common.AccountLine
import io.github.mstajanc.gros.ui.common.AdaptiveGrid
import io.github.mstajanc.gros.ui.common.accountParts
import io.github.mstajanc.gros.ui.theme.GrosTheme
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

/** Štítok účtu v riadku, mriežka účtov na Prehľade a zmenšenie obrázka. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AccountBadgeUiTest {

    @get:Rule
    val compose = createComposeRule()

    private val bank = Account(1, "Bežný účet", AccountType.CHECKING, 0, badge = AccountBadge("BÚ", 0))
    private val savings = Account(2, "Sporenie", AccountType.SAVINGS, 0, badge = AccountBadge("SP", 1))

    @Test
    fun `screen reader hears account names instead of badges`() {
        compose.setContent {
            GrosTheme(dark = true, textSize = TextSize.STANDARD) {
                androidx.compose.foundation.layout.Column {
                    AccountLine(accountParts(bank), MaterialTheme.typography.bodySmall)
                    AccountLine(accountParts(bank, savings), MaterialTheme.typography.bodySmall)
                }
            }
        }
        compose.onNodeWithText("Bežný účet").assertExists()
        compose.onNodeWithText("Bežný účet → Sporenie").assertExists()
        compose.onNodeWithText("BÚ").assertDoesNotExist()
    }

    /** Vráti polohu tretej dlaždice, ak má každá aspoň [tile] a mriežka 320 dp. */
    private fun thirdTile(tile: Dp): Pair<Dp, Dp> {
        compose.setContent {
            Box(Modifier.width(320.dp)) {
                AdaptiveGrid {
                    repeat(3) { index ->
                        Box(Modifier.testTag("t$index")) { Box(Modifier.width(tile).height(50.dp)) }
                    }
                }
            }
        }
        return compose.onNodeWithTag("t2").getUnclippedBoundsInRoot().let { it.left to it.top }
    }

    @Test
    fun `grid has two columns when tiles fit`() = assertEquals(0.dp to 58.dp, thirdTile(150.dp))

    @Test
    fun `grid falls back to one column when a tile does not fit`() = assertEquals(0.dp to 116.dp, thirdTile(170.dp))

    private fun png(width: Int, height: Int): ByteArray {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }
        return ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
    }

    private fun shrink(bytes: ByteArray) = AccountImages.shrink(ImageDecoder.createSource(ByteBuffer.wrap(bytes)))

    @Test
    fun `large image is stored small and keeps its shape`() {
        val image = shrink(png(1_200, 600))
        assertTrue(image.bytes.size <= AccountRules.MAX_IMAGE_BYTES)
        val decoded = assertNotNull(AccountImages.decode(image))
        assertEquals(AccountImages.MAX_SIDE to AccountImages.MAX_SIDE / 2, decoded.width to decoded.height)
    }

    @Test
    fun `small image is not enlarged`() {
        val decoded = assertNotNull(AccountImages.decode(shrink(png(40, 40))))
        assertEquals(40 to 40, decoded.width to decoded.height)
    }

    @Test
    fun `unreadable or oversized image is refused`() {
        assertFailsWith<IOException> { shrink("toto nie je obrázok".encodeToByteArray()) }
        assertNull(AccountImages.decode(AccountImage(byteArrayOf(1, 2, 3))))
        assertNull(AccountImages.decode(AccountImage(png(AccountImages.MAX_SIDE + 1, 10))))
    }
}
