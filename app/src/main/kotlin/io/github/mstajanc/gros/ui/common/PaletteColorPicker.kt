package io.github.mstajanc.gros.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.mstajanc.gros.R
import io.github.mstajanc.gros.domain.rules.CategoryRules
import io.github.mstajanc.gros.ui.theme.GrosShapes
import io.github.mstajanc.gros.ui.theme.GrosTheme

/** Výber farby kategórie alebo štítka účtu zo 6 farieb palety; [sample] sú písmená na ukážke. */
@Composable
fun PaletteColorPicker(selected: Int, sample: String, onSelect: (Int) -> Unit) {
    val names = listOf(
        R.string.color_green,
        R.string.color_purple,
        R.string.color_orange,
        R.string.color_blue,
        R.string.color_pink,
        R.string.color_grey,
    )
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        repeat(CategoryRules.COLOR_COUNT) { index ->
            val color = GrosTheme.colors.category(index)
            val isSelected = index == selected
            val description = stringResource(names[index])
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(GrosShapes.cardSmall)
                    .background(color.container)
                    .then(if (isSelected) Modifier.border(2.dp, color.content, GrosShapes.cardSmall) else Modifier)
                    .selectable(selected = isSelected, role = Role.RadioButton) { onSelect(index) }
                    .semantics { contentDescription = description },
                contentAlignment = Alignment.Center,
            ) {
                if (isSelected) {
                    GrosIcon(R.drawable.ic_check, null, tint = color.content)
                } else {
                    val style = MaterialTheme.typography.titleMedium
                    Text(
                        sample,
                        style = style,
                        color = color.content,
                        maxLines = 1,
                        softWrap = false,
                        autoSize = TextAutoSize.StepBased(minFontSize = style.fontSize * 0.4f, maxFontSize = style.fontSize),
                    )
                }
            }
        }
    }
}
