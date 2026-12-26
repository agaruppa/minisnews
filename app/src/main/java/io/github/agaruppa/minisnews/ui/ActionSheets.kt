package io.github.agaruppa.minisnews.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import io.github.agaruppa.minisnews.ui.theme.Dimensions

/** Пункт современной нижней шторки действий (в стиле Minis Launcher / Material 3). */
data class SheetAction(
    val title: String,
    val icon: ImageVector,
    val subtitle: String? = null,
    val destructive: Boolean = false,
    val enabled: Boolean = true,
    val onClick: () -> Unit,
)

/**
 * Современная нижняя шторка действий: скругление 24 dp, системный drag handle,
 * крупный жирный заголовок и чистые строки с иконками (≥ 52 dp).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MinisActionSheet(
    actions: List<SheetAction>,
    onDismiss: () -> Unit,
    title: String? = null,
    subtitle: String? = null,
) {
    val scheme = MaterialTheme.colorScheme
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(
            topStart = Dimensions.CornerExtraLarge,
            topEnd = Dimensions.CornerExtraLarge,
        ),
        containerColor = scheme.surfaceContainerLow,
        dragHandle = { BottomSheetDefaults.DragHandle() },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(
                    start = Dimensions.SheetPad,
                    end = Dimensions.SheetPad,
                    bottom = Dimensions.ScreenWide,
                ),
            verticalArrangement = Arrangement.spacedBy(Dimensions.GapHalf),
        ) {
            if (!title.isNullOrBlank() || !subtitle.isNullOrBlank()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = Dimensions.GapHalf, vertical = Dimensions.GapHalf),
                ) {
                    if (!title.isNullOrBlank()) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                            color = scheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (!subtitle.isNullOrBlank()) {
                        Spacer(Modifier.height(Dimensions.GapTiny))
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodyMedium,
                            color = scheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Spacer(Modifier.height(Dimensions.GapHalf))
            }

            for (action in actions) {
                val fg = if (action.destructive) scheme.error else scheme.onSurface
                val iconBg = if (action.destructive) scheme.errorContainer.copy(alpha = 0.55f) else scheme.surfaceVariant
                val iconFg = if (action.destructive) scheme.error else scheme.onSurface
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .alpha(if (action.enabled) 1f else 0.45f)
                        .clip(MaterialTheme.shapes.large)
                        .clickable(
                            enabled = action.enabled,
                            role = Role.Button,
                            onClick = {
                                onDismiss()
                                action.onClick()
                            },
                        )
                        .heightIn(min = Dimensions.RowMin)
                        .padding(horizontal = Dimensions.GapHalf, vertical = Dimensions.CardPadding),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Surface(
                        shape = CircleShape,
                        color = iconBg,
                        modifier = Modifier.size(Dimensions.IconBadge),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = action.icon,
                                contentDescription = null,
                                tint = iconFg,
                                modifier = Modifier.size(Dimensions.FloatingBarIcon),
                            )
                        }
                    }
                    Spacer(Modifier.width(Dimensions.Screen))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = action.title,
                            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                            color = fg,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (!action.subtitle.isNullOrBlank()) {
                            Text(
                                text = action.subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = scheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Современная шторка одиночного выбора в стиле Minis Launcher (`PickerOptionRow`):
 * жирный заголовок, чистые строки и чёткая галочка у выбранного варианта.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MinisChoiceSheet(
    title: String,
    options: List<Pair<String, Boolean>>,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit,
    subtitle: String? = null,
) {
    val scheme = MaterialTheme.colorScheme
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(
            topStart = Dimensions.CornerExtraLarge,
            topEnd = Dimensions.CornerExtraLarge,
        ),
        containerColor = scheme.surfaceContainerLow,
        dragHandle = { BottomSheetDefaults.DragHandle() },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(
                    start = Dimensions.SheetPad,
                    end = Dimensions.SheetPad,
                    bottom = Dimensions.ScreenWide,
                ),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                color = scheme.onSurface,
                modifier = Modifier.padding(horizontal = Dimensions.GapHalf),
            )
            if (!subtitle.isNullOrBlank()) {
                Spacer(Modifier.height(Dimensions.GapHalf))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = Dimensions.GapHalf),
                )
            }
            Spacer(Modifier.height(Dimensions.CardPadding))
            options.forEachIndexed { index, (label, selected) ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(MaterialTheme.shapes.medium)
                        .clickable(role = Role.RadioButton) {
                            onDismiss()
                            onSelect(index)
                        }
                        .heightIn(min = Dimensions.Touch)
                        .padding(horizontal = Dimensions.GapHalf, vertical = Dimensions.CardPadding),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.bodyLarge.copy(
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        ),
                        color = if (selected) scheme.onSurface else scheme.onSurface.copy(alpha = 0.85f),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = Dimensions.CardPadding),
                    )
                    if (selected) {
                        Icon(
                            imageVector = Icons.Default.Check,
                            contentDescription = "Выбрано",
                            tint = scheme.primary,
                            modifier = Modifier.size(Dimensions.FloatingBarIcon),
                        )
                    }
                }
            }
        }
    }
}

/**
 * Современная нижняя шторка ввода текста (замена старых `AlertDialog` с `OutlinedTextField`).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MinisInputSheet(
    title: String,
    label: String,
    initial: String,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
    subtitle: String? = null,
    password: Boolean = false,
    allowBlank: Boolean = false,
    enabled: Boolean = true,
    destructiveLabel: String? = null,
    onDestructive: (() -> Unit)? = null,
) {
    var value by remember { mutableStateOf(initial) }
    val scheme = MaterialTheme.colorScheme
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(
            topStart = Dimensions.CornerExtraLarge,
            topEnd = Dimensions.CornerExtraLarge,
        ),
        containerColor = scheme.surfaceContainerLow,
        dragHandle = { BottomSheetDefaults.DragHandle() },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .navigationBarsPadding()
                .padding(
                    start = Dimensions.SheetPad,
                    end = Dimensions.SheetPad,
                    bottom = Dimensions.ScreenWide,
                ),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                color = scheme.onSurface,
            )
            if (!subtitle.isNullOrBlank()) {
                Spacer(Modifier.height(Dimensions.GapHalf))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = scheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(Dimensions.Screen))
            OutlinedTextField(
                value = value,
                onValueChange = { value = it },
                label = { Text(label) },
                singleLine = true,
                shape = MaterialTheme.shapes.large,
                visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(Dimensions.Screen))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Dimensions.Gap),
            ) {
                FilledTonalButton(
                    onClick = onDismiss,
                    shape = CircleShape,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = Dimensions.Touch),
                ) {
                    Text("Отмена")
                }
                Button(
                    onClick = { onConfirm(value) },
                    enabled = enabled && (allowBlank || value.isNotBlank()),
                    shape = CircleShape,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = Dimensions.Touch),
                ) {
                    Text(confirmLabel)
                }
            }
            if (destructiveLabel != null && onDestructive != null) {
                Spacer(Modifier.height(Dimensions.GapHalf))
                TextButton(
                    onClick = {
                        onDismiss()
                        onDestructive()
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = Dimensions.Touch),
                ) {
                    Text(destructiveLabel, color = scheme.error)
                }
            }
        }
    }
}

/**
 * Современная нижняя шторка подтверждения (замена устаревших `AlertDialog`).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MinisConfirmSheet(
    title: String,
    message: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    destructive: Boolean = false,
) {
    val scheme = MaterialTheme.colorScheme
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(
            topStart = Dimensions.CornerExtraLarge,
            topEnd = Dimensions.CornerExtraLarge,
        ),
        containerColor = scheme.surfaceContainerLow,
        dragHandle = { BottomSheetDefaults.DragHandle() },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(
                    start = Dimensions.SheetPad,
                    end = Dimensions.SheetPad,
                    bottom = Dimensions.ScreenWide,
                ),
        ) {
            if (destructive) {
                Surface(
                    shape = CircleShape,
                    color = scheme.errorContainer.copy(alpha = 0.65f),
                    modifier = Modifier.size(Dimensions.IconBadge),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Default.Warning,
                            contentDescription = null,
                            tint = scheme.error,
                            modifier = Modifier.size(Dimensions.FloatingBarIcon),
                        )
                    }
                }
                Spacer(Modifier.height(Dimensions.CardPadding))
            }
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                color = scheme.onSurface,
            )
            Spacer(Modifier.height(Dimensions.Gap))
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(Dimensions.ScreenWide))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Dimensions.Gap),
            ) {
                FilledTonalButton(
                    onClick = onDismiss,
                    shape = CircleShape,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = Dimensions.Touch),
                ) {
                    Text("Отмена")
                }
                Button(
                    onClick = {
                        onDismiss()
                        onConfirm()
                    },
                    shape = CircleShape,
                    colors = if (destructive) {
                        ButtonDefaults.buttonColors(
                            containerColor = scheme.error,
                            contentColor = scheme.onError,
                        )
                    } else {
                        ButtonDefaults.buttonColors()
                    },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = Dimensions.Touch),
                ) {
                    Text(confirmLabel)
                }
            }
        }
    }
}
