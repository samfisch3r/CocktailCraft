package com.cocktailcraft.android.ui.detail

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.cocktailcraft.android.data.local.entity.*
import java.text.SimpleDateFormat
import java.util.*

@Composable
fun RecipeDetailScreen(
    viewModel: RecipeDetailViewModel,
    onEditClick: (Long) -> Unit,
    onDeleteSuccess: () -> Unit,
    onBackClick: () -> Unit,
) {
    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose {
            view.keepScreenOn = false
        }
    }

    LifecycleResumeEffect(Unit) {
        viewModel.refreshTime()
        onPauseOrDispose {}
    }

    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    if (uiState.isLoading) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }

    val recipe = uiState.recipe ?: return

    var showRatingDialog by remember { mutableStateOf(value = false) }
    var showDeleteConfirmation by remember { mutableStateOf(value = false) }
    var showGlassInfo by remember { mutableStateOf(value = false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(recipe.name) },
                navigationIcon = {
                    IconButton(onClick = onBackClick) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { onEditClick(recipe.id) }) {
                        Icon(Icons.Default.Edit, contentDescription = "Edit Recipe")
                    }
                    IconButton(onClick = { showDeleteConfirmation = true }) {
                        Icon(Icons.Default.Delete, contentDescription = "Delete Recipe")
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item {
                if (recipe.imageUri != null) {
                    AsyncImage(
                        model = recipe.imageUri,
                        contentDescription = null,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(200.dp),
                        contentScale = ContentScale.Crop,
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                }
                Text(text = recipe.name, style = MaterialTheme.typography.headlineMedium)

                Text(
                    text = "Glass: ${recipe.glassType}",
                    style = MaterialTheme.typography.bodyLarge,
                    textDecoration = TextDecoration.Underline,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.clickable { showGlassInfo = true },
                )
            }

            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(text = "Ingredients", style = MaterialTheme.typography.titleMedium)
                        uiState.ingredients.forEach { ingredient ->
                            IngredientItem(
                                ingredient = ingredient,
                            ) { viewModel.loadMatchingBottles(ingredient.ingredientId, ingredient.ingredientName) }
                        }
                    }
                }
            }

            item {
                Text(text = "Instructions", style = MaterialTheme.typography.titleMedium)
                Text(text = recipe.instructions, style = MaterialTheme.typography.bodyLarge)
            }

            item {
                HorizontalDivider()
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(text = "Ratings", style = MaterialTheme.typography.titleMedium)
                    Button(onClick = { showRatingDialog = true }) {
                        Text("Add Rating")
                    }
                }
            }

            item {
                RatingsSection(
                    ratings = uiState.ratings,
                ) { viewModel.selectRating(it) }
            }
        }
    }

    if (showGlassInfo) {
        val glass = GlassType.fromString(recipe.glassType)
        GlassInfoDialog(
            glassType = glass,
        ) { showGlassInfo = false }
    }

    if (showRatingDialog) {
        AddRatingDialog(
            onDismiss = { showRatingDialog = false },
            onSave = { rating, notes ->
                viewModel.addRating(rating, notes)
                showRatingDialog = false
            },
        )
    }

    if (showDeleteConfirmation) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirmation = false },
            title = { Text("Delete Recipe?") },
            text = { Text("Are you sure you want to delete this recipe? This cannot be undone.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deleteRecipe(onDeleteSuccess)
                        showDeleteConfirmation = false
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirmation = false }) {
                    Text("Cancel")
                }
            },
        )
    }

    uiState.selectedRating?.let { rating ->
        RatingSnapshotDialog(
            rating = rating,
            ingredients = uiState.selectedRatingIngredients,
            onDismiss = { viewModel.selectRating(null) },
            onRestore = { viewModel.restoreRating(rating) },
            onUpdate = { newRating, newNotes ->
                viewModel.updateRating(rating, newRating, newNotes)
            },
            onDelete = {
                viewModel.deleteRating(rating)
            },
        )
    }

    if (uiState.matchingBottles.isNotEmpty() || (uiState.selectedIngredientName != null)) {
        MatchingBottlesDialog(
            ingredientName = uiState.selectedIngredientName ?: "",
            bottles = uiState.matchingBottles,
            onDismiss = { viewModel.clearMatchingBottles() },
        )
    }
}

@Composable
fun GlassInfoDialog(
    glassType: GlassType,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(glassType.displayName) },
        text = {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Icon(
                    painter = painterResource(glassType.iconRes),
                    contentDescription = null,
                    modifier = Modifier.size(120.dp),
                    tint = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = glassType.description,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Got it")
            }
        },
    )
}

@Composable
fun IngredientItem(
    ingredient: RecipeIngredient,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp)
            .clickable(onClick = onClick),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            val preferredBrand = ingredient.preferredBrand?.takeIf { it.isNotBlank() }
            val displayName = preferredBrand ?: ingredient.assignedBottleName ?: ingredient.ingredientName
            Text(
                text = displayName,
                style = if (ingredient.isAvailable) {
                    MaterialTheme.typography.bodyLarge
                } else {
                    MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.error)
                },
            )

            if (ingredient.isAvailable) {
                val subText = when {
                    ingredient.assignedBottleId != null -> "Specific brand selected"
                    preferredBrand != null -> "Preferred brand in stock"
                    else -> "Stocked: ${ingredient.bottleNames}"
                }
                Text(
                    text = subText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            } else {
                val errorText = when {
                    preferredBrand != null -> "Missing preferred brand: $preferredBrand"
                    ingredient.assignedBottleId != null -> "Missing specific brand: ${ingredient.assignedBottleName}"
                    else -> "Missing"
                }
                Text(
                    text = errorText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
        Text(
            text = if (ingredient.unit == IngredientUnit.TOP_UP) {
                ingredient.unit.displayName
            } else {
                "${ingredient.amount.formatAmount()} ${ingredient.unit.displayName}"
            },
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@Composable
fun MatchingBottlesDialog(
    ingredientName: String,
    bottles: List<BottleStockEntity>,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Inventory for $ingredientName") },
        text = {
            if (bottles.isEmpty()) {
                Text("No bottles of this type in your inventory.")
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 400.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    bottles.forEach { bottle ->
                        Card(modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text(text = bottle.name, style = MaterialTheme.typography.titleMedium)
                                if (!bottle.notes.isNullOrBlank()) {
                                    Text(text = bottle.notes, style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close")
            }
        },
    )
}

@Composable
fun RatingsSection(
    ratings: List<RecipeVersionHistoryEntity>,
    onRatingClick: (RecipeVersionHistoryEntity) -> Unit,
) {
    LazyRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(ratings, key = { it.id }) { rating ->
            RatingCard(rating, onClick = { onRatingClick(rating) })
        }
    }
}

@Composable
fun RatingCard(
    rating: RecipeVersionHistoryEntity,
    onClick: () -> Unit,
) {
    val date = remember(rating.timestamp) {
        SimpleDateFormat("MMM dd, yyyy", Locale.getDefault()).format(Date(rating.timestamp))
    }
    Card(
        modifier = Modifier
            .width(200.dp)
            .clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                Text(text = "#${rating.versionNumber}", fontWeight = FontWeight.Bold)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Star, contentDescription = null, modifier = Modifier.size(16.dp))
                    Text(text = rating.rating.toString())
                }
            }
            Text(text = date, style = MaterialTheme.typography.labelSmall)
            rating.tweakNotes?.let {
                Spacer(modifier = Modifier.height(4.dp))
                Text(text = it, style = MaterialTheme.typography.bodySmall, maxLines = 2)
            }
        }
    }
}

@Composable
fun StarRatingPicker(
    rating: Float,
    onRatingChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        (1..5).forEach { starIndex ->
            val isSelected = starIndex <= rating.toInt()
            IconButton(onClick = { onRatingChange(starIndex.toFloat()) }) {
                Icon(
                    imageVector = Icons.Default.Star,
                    contentDescription = "$starIndex stars",
                    tint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                    modifier = Modifier.size(32.dp),
                )
            }
        }
    }
}

@Composable
fun RatingSnapshotDialog(
    rating: RecipeVersionHistoryEntity,
    ingredients: List<IngredientSnapshot>,
    onDismiss: () -> Unit,
    onRestore: () -> Unit,
    onUpdate: (Float, String?) -> Unit,
    onDelete: () -> Unit,
) {
    var editableRating by remember(rating) { mutableFloatStateOf(rating.rating) }
    var editableNotes by remember(rating) { mutableStateOf(rating.tweakNotes ?: "") }
    var isEditing by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Rating #${rating.versionNumber}")
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { isEditing = !isEditing }) {
                        Icon(
                            imageVector = Icons.Default.Edit,
                            contentDescription = "Edit Rating",
                            tint = if (isEditing) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                    IconButton(onClick = onDelete) {
                        Icon(
                            imageVector = Icons.Default.Delete,
                            contentDescription = "Delete Rating",
                            tint = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 450.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (isEditing) {
                    Text("Change Rating Score:", style = MaterialTheme.typography.titleSmall)
                    StarRatingPicker(
                        rating = editableRating,
                        onRatingChange = { editableRating = it },
                    )
                    OutlinedTextField(
                        value = editableNotes,
                        onValueChange = { editableNotes = it },
                        label = { Text("Tweak Notes") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        (1..5).forEach { starIndex ->
                            Icon(
                                imageVector = Icons.Default.Star,
                                contentDescription = null,
                                tint = if (starIndex <= rating.rating.toInt()) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.outlineVariant
                                },
                                modifier = Modifier.size(24.dp),
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "${rating.rating.toInt()} Stars",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    if (!rating.tweakNotes.isNullOrBlank()) {
                        Text(
                            text = "Notes: ${rating.tweakNotes}",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }

                HorizontalDivider()
                Text(text = "Ingredients Spec", style = MaterialTheme.typography.titleSmall)
                ingredients.forEach {
                    val name = it.preferredBrand?.takeIf { brand -> brand.isNotBlank() }
                        ?: it.assignedBottleName
                        ?: it.ingredientName
                    val text = if (it.unit == IngredientUnit.TOP_UP) {
                        "• $name: ${it.unit.displayName}"
                    } else {
                        "• $name: ${it.amount.formatAmount()} ${it.unit.displayName}"
                    }
                    Text(text = text, style = MaterialTheme.typography.bodySmall)
                }
                HorizontalDivider()
                Text(text = "Instructions Spec", style = MaterialTheme.typography.titleSmall)
                Text(text = rating.instructions, style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (isEditing) {
                    Button(
                        onClick = {
                            onUpdate(editableRating, editableNotes.ifBlank { null })
                        },
                    ) {
                        Text("Save Rating")
                    }
                } else {
                    Button(onClick = onRestore) {
                        Text("Restore Spec")
                    }
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Close")
            }
        },
    )
}

@Composable
fun AddRatingDialog(
    onDismiss: () -> Unit,
    onSave: (Float, String) -> Unit,
) {
    var rating by remember { mutableFloatStateOf(4f) }
    var notes by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add Rating") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Select Rating:", style = MaterialTheme.typography.titleSmall)
                StarRatingPicker(
                    rating = rating,
                    onRatingChange = { rating = it },
                )
                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text("Tweak / Rating Notes") },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(onClick = { onSave(rating, notes) }) {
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
