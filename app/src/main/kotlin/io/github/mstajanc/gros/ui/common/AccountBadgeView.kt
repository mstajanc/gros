package io.github.mstajanc.gros.ui.common

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mstajanc.gros.domain.model.Account
import io.github.mstajanc.gros.domain.model.AccountBadge
import io.github.mstajanc.gros.ui.theme.GrosTheme
import kotlin.math.abs

private const val NBSP = '\u00A0'

/**
 * Štítok účtu: vlastný obrázok, inak 1 – 3 znaky na farbe účtu. Pre TalkBack je skrytý, lebo názov
 * účtu je vždy vedľa neho. Obrázok má biely podklad, aby bolo tmavé logo vidieť aj v tmavej téme.
 */
@Composable
fun AccountBadgeView(badge: AccountBadge, modifier: Modifier = Modifier, size: Dp = 40.dp) {
    val shape = RoundedCornerShape(size * 0.3f)
    val bitmap = remember(badge.image) { badge.image?.let(AccountImages::decode)?.asImageBitmap() }
    val box = modifier.size(size).clearAndSetSemantics {}
    if (bitmap != null) {
        Box(box.outlined(MaterialTheme.colorScheme.outline, shape).clip(shape).background(Color.White)) {
            // Štvorcové logo vyplní celý štítok; podlhovasté dostane okraj, aby sa nedotýkalo hrán.
            val edge = if (abs(bitmap.width - bitmap.height) * 10 > bitmap.width) size * 0.08f else 0.dp
            Image(bitmap, contentDescription = null, modifier = Modifier.fillMaxSize().padding(edge), contentScale = ContentScale.Fit)
        }
    } else {
        val color = GrosTheme.colors.category(badge.color)
        // Veľkosť písma sa riadi štítkom, nie nastavením písma: štítok je obrázok, názov účtu je vedľa.
        val fontSize = with(LocalDensity.current) { (size * 0.4f).toSp() }
        Box(box.background(color.container, shape).padding(horizontal = 2.dp), contentAlignment = Alignment.Center) {
            Text(
                badge.text,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold, lineHeight = TextUnit.Unspecified),
                color = color.content,
                maxLines = 1,
                softWrap = false,
                autoSize = TextAutoSize.StepBased(minFontSize = fontSize * 0.5f, maxFontSize = fontSize),
            )
        }
    }
}

/** Časť riadka [AccountLine]: obyčajný text alebo malý štítok účtu. */
sealed interface LinePart {
    data class Plain(val text: String) : LinePart

    /** [spoken] je text pre TalkBack; prázdny, ak názov účtu nasleduje hneď za štítkom. */
    data class Badge(val badge: AccountBadge, val spoken: String = "") : LinePart
}

/** „[BÚ] Bežný účet“; pri prevode „[BÚ] → [SP] Sporenie“, teda odkiaľ kam. */
fun accountParts(account: Account?, toAccount: Account? = null): List<LinePart> = when {
    account == null -> emptyList()
    toAccount == null -> listOf(LinePart.Badge(account.badge), LinePart.Plain(NBSP + account.name))
    else -> listOf(
        LinePart.Badge(account.badge, spoken = account.name),
        LinePart.Plain("$NBSP→$NBSP"),
        LinePart.Badge(toAccount.badge),
        LinePart.Plain(NBSP + toAccount.name),
    )
}

/** Text s malými štítkami účtov priamo v riadku; zalamuje sa ako obyčajný text. */
@Composable
fun AccountLine(
    parts: List<LinePart>,
    style: TextStyle,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.onSurface,
    textAlign: TextAlign? = null,
    maxLines: Int = Int.MAX_VALUE,
) {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val badgeStyle = style.copy(fontSize = style.fontSize * 0.8f, fontWeight = FontWeight.SemiBold, lineHeight = TextUnit.Unspecified)
    val inline = HashMap<String, InlineTextContent>()
    val text = buildAnnotatedString {
        parts.forEachIndexed { index, part ->
            when (part) {
                is LinePart.Plain -> append(part.text)
                is LinePart.Badge -> {
                    val id = index.toString()
                    val width = with(density) {
                        (measurer.measure(part.badge.text, badgeStyle, maxLines = 1).size.width + 8.dp.toPx()).toSp()
                    }
                    inline[id] = InlineTextContent(
                        Placeholder(width, (style.lineHeight.value * 0.9f).sp, PlaceholderVerticalAlign.TextCenter),
                    ) { InlineBadge(part.badge, badgeStyle) }
                    appendInlineContent(id)
                }
            }
        }
    }
    val spoken = parts.joinToString("") {
        when (it) {
            is LinePart.Plain -> it.text
            is LinePart.Badge -> it.spoken
        }
    }.replace(Regex("[ $NBSP]+"), " ").trim()
    Text(
        text,
        modifier = modifier.clearAndSetSemantics { this.text = AnnotatedString(spoken) },
        style = style,
        color = color,
        textAlign = textAlign,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        inlineContent = inline,
    )
}

@Composable
private fun InlineBadge(badge: AccountBadge, style: TextStyle) {
    val color = GrosTheme.colors.category(badge.color)
    Box(Modifier.fillMaxSize().background(color.container, RoundedCornerShape(5.dp)), contentAlignment = Alignment.Center) {
        Text(badge.text, style = style, color = color.content, maxLines = 1, softWrap = false)
    }
}

/** Účty do výberu v spodnom paneli, každý so svojím štítkom. */
fun accountOptions(accounts: List<Account>): List<SheetOption<Long>> =
    accounts.map { SheetOption(it.id, it.name, badge = it.badge) }
