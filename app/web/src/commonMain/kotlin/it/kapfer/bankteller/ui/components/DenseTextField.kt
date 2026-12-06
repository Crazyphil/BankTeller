package it.kapfer.bankteller.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import it.kapfer.bankteller.ui.components.semantics.fieldName
import it.kapfer.bankteller.ui.theme.BankTellerShapes
import it.kapfer.bankteller.ui.theme.LocalBankTellerColors

/**
 * The SHARED dense single-line input tier (DESIGN-LANGUAGE §6.1.1 / §6.1.11,
 * transaction-sync ruling (b)): 36dp tall, `labelMedium` value/placeholder
 * typography, a 10dp/4dp content-padding inset, `BankTellerShapes.small`
 * corners, and the focused = `primary` / unfocused = theme `hairline` border
 * (1dp at rest, 2dp while focused). One definition site — hand-rolled
 * per-site dense fields are forbidden: inconsistent metrics across same-tier
 * inputs erode the filter deck's calm.
 *
 * The field is drawn with [BasicTextField] because this material3 line's
 * value-based `OutlinedTextField` exposes no contentPadding parameter; the
 * treatment is otherwise the outlined-field one. [label] feeds the
 * [fieldName] semantics primitive, so the editable node announces its name
 * even though the visible placeholder is not an associated M3 label
 * (WCAG 4.1.2 / 2.4.6).
 *
 * @param label the accessible name (also the field's visible label where the
 *   call site renders one); mandatory — a dense input never ships unnamed.
 * @param placeholder quiet `onSurfaceVariant` text shown while empty.
 * @param leadingIcon optional 16dp glyph at the leading edge (decorative).
 * @param trailingIcon optional trailing slot (e.g. a clear action).
 * @param isError flips the border to `error` regardless of focus.
 */
@Composable
fun DenseTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    leadingIcon: ImageVector? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    isError: Boolean = false,
    singleLine: Boolean = true,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    textStyle: TextStyle? = null,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val borderColor = when {
        isError -> MaterialTheme.colorScheme.error
        isFocused -> MaterialTheme.colorScheme.primary
        else -> LocalBankTellerColors.current.hairline
    }

    Box(
        modifier = modifier
            .height(36.dp)
            .background(MaterialTheme.colorScheme.surface, shape = BankTellerShapes.small)
            .border(
                width = if (isFocused) 2.dp else 1.dp,
                color = borderColor,
                shape = BankTellerShapes.small,
            )
            .fieldName(label)
            .padding(horizontal = 10.dp, vertical = 4.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (leadingIcon != null) {
                Icon(
                    imageVector = leadingIcon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp),
                )
            }

            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                textStyle = (textStyle ?: MaterialTheme.typography.labelMedium).copy(
                    color = MaterialTheme.colorScheme.onSurface,
                ),
                singleLine = singleLine,
                keyboardOptions = keyboardOptions,
                keyboardActions = keyboardActions,
                interactionSource = interactionSource,
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                modifier = Modifier.weight(1f),
                decorationBox = { innerTextField ->
                    Box(
                        modifier = Modifier.fillMaxWidth(),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        if (value.isEmpty() && placeholder != null) {
                            Text(
                                text = placeholder,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        innerTextField()
                    }
                },
            )

            trailingIcon?.invoke()
        }
    }
}