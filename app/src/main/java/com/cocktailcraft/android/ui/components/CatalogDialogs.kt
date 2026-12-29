package com.cocktailcraft.android.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.cocktailcraft.android.data.local.entity.IngredientEntity

@Composable
fun ManageCatalogDialog(
    ingredients: List<IngredientEntity>,
    usages: Map<Long, Int>,
    onDismiss: () -> Unit,
    onDelete: (IngredientEntity) -> Unit,
    onRename: (IngredientEntity, String) -> Unit,
) {
    var editingIngredient by remember { mutableStateOf<IngredientEntity?>(null) }
    var editName by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Manage Ingredient Catalog") },
        text = {
            Column {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 400.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(ingredients, key = { it.id }) { ingredient ->
                        val usageCount = usages[ingredient.id] ?: 0
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            if (editingIngredient?.id == ingredient.id) {
                                OutlinedTextField(
                                    value = editName,
                                    onValueChange = { editName = it },
                                    modifier = Modifier.weight(1f),
                                    singleLine = true,
                                    trailingIcon = {
                                        IconButton(
                                            onClick = {
                                                val trimmed = editName.trim()
                                                if (trimmed.isNotEmpty()) {
                                                    onRename(ingredient, trimmed)
                                                    editingIngredient = null
                                                }
                                            },
                                            enabled = editName.isNotBlank(),
                                        ) {
                                            Icon(Icons.Default.Check, contentDescription = "Save")
                                        }
                                    },
                                )
                            } else {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(ingredient.name, style = MaterialTheme.typography.bodyLarge)
                                    val usageLabel = when (usageCount) {
                                        0 -> "Unused"
                                        1 -> "Used in 1 item"
                                        else -> "Used in $usageCount items"
                                    }
                                    Text(
                                        text = usageLabel,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (usageCount > 0) {
                                            MaterialTheme.colorScheme.secondary
                                        } else {
                                            MaterialTheme.colorScheme.outline
                                        },
                                    )
                                }
                                Row {
                                    IconButton(
                                        onClick = {
                                            editingIngredient = ingredient
                                            editName = ingredient.name
                                        },
                                    ) {
                                        Icon(Icons.Default.Edit, contentDescription = "Rename")
                                    }
                                    IconButton(
                                        onClick = { onDelete(ingredient) },
                                        enabled = usageCount == 0,
                                    ) {
                                        Icon(
                                            Icons.Default.Delete,
                                            contentDescription = "Delete",
                                            tint = if (usageCount == 0) {
                                                MaterialTheme.colorScheme.error
                                            } else {
                                                MaterialTheme.colorScheme.outline
                                            },
                                        )
                                    }
                                }
                            }
                        }
                        HorizontalDivider()
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Done") }
        },
    )
}

@Composable
fun NewIngredientDialog(
    title: String = "New Ingredient",
    label: String = "Ingredient Name (e.g. Lime Juice)",
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
) {
    var name by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(label) },
                    singleLine = true,
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val trimmed = name.trim()
                    if (trimmed.isNotEmpty()) {
                        onSave(trimmed)
                    }
                },
                enabled = name.isNotBlank(),
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}
