package com.vkoukoutsas.taskmonium.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.vkoukoutsas.taskmonium.core.model.Category
import com.vkoukoutsas.taskmonium.core.model.CategoryColors

/** The category's color as a small circle; outlined grey for "Uncategorized" ([colorArgb] = null). */
@Composable
fun CategoryDot(colorArgb: Long?, modifier: Modifier = Modifier, size: Dp = 12.dp) {
    val base = modifier.size(size)
    if (colorArgb == null) {
        Box(base.border(1.5.dp, MaterialTheme.colorScheme.outline, CircleShape))
    } else {
        Box(base.background(Color(colorArgb.toInt()), CircleShape))
    }
}

/** Maximum length of a category name (CAT-05). */
const val CATEGORY_NAME_MAX_LENGTH = 40

/**
 * Create or edit a category: name and color (CAT-05). [initial] = null creates a new one. [onSave] gets the trimmed,
 * non-blank name and the chosen color.
 */
@Composable
fun CategoryEditDialog(
    initial: Category?,
    onSave: (name: String, colorArgb: Long) -> Unit,
    onDismiss: () -> Unit,
    takenNames: Set<String> = emptySet(),
) {
    var name by rememberSaveable { mutableStateOf(initial?.name.orEmpty()) }
    var color by rememberSaveable { mutableLongStateOf(initial?.colorArgb ?: CategoryColors.palette.first()) }
    val trimmed = name.trim()
    val duplicate = trimmed.lowercase() in takenNames.map { it.lowercase() } &&
        !trimmed.equals(initial?.name, ignoreCase = true)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "New category" else "Edit category") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(CATEGORY_NAME_MAX_LENGTH) },
                    label = { Text("Name") },
                    singleLine = true,
                    isError = duplicate,
                    supportingText = { if (duplicate) Text("A category with this name exists") },
                    modifier = Modifier.fillMaxWidth(),
                )
                ColorChoices(selected = color, onSelect = { color = it })
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(trimmed, color) }, enabled = trimmed.isNotEmpty() && !duplicate) {
                Text("Save")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ColorChoices(selected: Long, onSelect: (Long) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        CategoryColors.palette.forEach { argb ->
            val isSelected = argb == selected
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(40.dp)
                    .background(Color(argb.toInt()), CircleShape)
                    .selectable(selected = isSelected, role = Role.RadioButton, onClick = { onSelect(argb) })
                    .semantics { contentDescription = categoryColorName(argb) },
            ) {
                if (isSelected) Icon(Icons.Filled.Check, contentDescription = null, tint = checkTintOn(argb))
            }
        }
    }
}

/** Spoken names for [CategoryColors.palette], in the same order (UX-09). */
private val PaletteNames = listOf(
    "Teal",
    "Blue",
    "Deep purple",
    "Pink",
    "Red",
    "Deep orange",
    "Amber",
    "Light green",
    "Green",
    "Brown",
    "Blue grey",
    "Purple",
)

/** The name TalkBack reads for a category color; a color outside the palette falls back to "Custom color". */
internal fun categoryColorName(argb: Long): String =
    PaletteNames.getOrNull(CategoryColors.palette.indexOf(argb)) ?: "Custom color"

/**
 * Black or white, whichever has the higher WCAG contrast on [argb], so the check mark stays visible on light
 * palette entries such as amber (UX-09).
 */
internal fun checkTintOn(argb: Long): Color =
    if (Color(argb.toInt()).luminance() > CHECK_LUMINANCE_THRESHOLD) Color.Black else Color.White

/** Relative luminance where black and white have equal contrast: sqrt(1.05 × 0.05) − 0.05. */
private const val CHECK_LUMINANCE_THRESHOLD = 0.179f

/**
 * Pick the category of one app (DET-03): every category, "Uncategorized", and "New category".
 * [selectedId] = null means the app is uncategorized.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CategoryPickerSheet(
    categories: List<Category>,
    selectedId: Long?,
    onSelect: (Long?) -> Unit,
    onCreateNew: () -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Text(
            "Category",
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
        )
        LazyColumn(Modifier.padding(bottom = 24.dp)) {
            items(categories, key = { it.id }) { category ->
                PickerRow(category.name, category.colorArgb, selected = category.id == selectedId) {
                    onSelect(category.id)
                }
            }
            item(key = "none") {
                PickerRow("Uncategorized", colorArgb = null, selected = selectedId == null) { onSelect(null) }
            }
            item(key = "new") {
                ListItem(
                    content = { Text("New category") },
                    leadingContent = { Icon(Icons.Filled.Add, contentDescription = null) },
                    modifier = Modifier.clickable(onClick = onCreateNew),
                )
            }
        }
    }
}

@Composable
private fun PickerRow(name: String, colorArgb: Long?, selected: Boolean, onClick: () -> Unit) {
    ListItem(
        content = { Text(name) },
        leadingContent = { CategoryDot(colorArgb, size = 16.dp) },
        trailingContent = { RadioButton(selected = selected, onClick = null) },
        modifier = Modifier.selectable(selected = selected, role = Role.RadioButton, onClick = onClick),
    )
}
