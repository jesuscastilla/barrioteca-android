package com.lebeche.barrioteca.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.lebeche.barrioteca.data.CatalogBook
import com.lebeche.barrioteca.data.Member
import com.lebeche.barrioteca.data.RefreshSignal
import com.lebeche.barrioteca.data.SlmsApi
import com.lebeche.barrioteca.data.parseCatalog

@Composable
fun CatalogScreen(member: Member?) {
    var books by remember { mutableStateOf<List<CatalogBook>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var retryKey by remember { mutableIntStateOf(0) }
    var query by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf<CatalogBook?>(null) }
    var showUncatalogedDialog by remember { mutableStateOf(false) }

    LaunchedEffect(RefreshSignal.catalogVersion, retryKey) {
        loading = true
        error = null
        val res = SlmsApi.catalogList()
        if (res.success) {
            books = parseCatalog(res.list)
        } else {
            error = res.message ?: "No se pudo cargar el catálogo."
        }
        loading = false
    }

    val filtered = remember(query, books) {
        if (query.isBlank()) books else books.filter { b ->
            b.title.contains(query, ignoreCase = true) ||
                b.author.contains(query, ignoreCase = true) ||
                b.isbn.contains(query.trim()) ||
                b.itemCode.contains(query.trim())
        }
    }

    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Text(
            "Catálogo de la Biblioteca",
            style = MaterialTheme.typography.headlineMedium,
            fontStyle = FontStyle.Italic,
            fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.height(12.dp))

        val focusManager = LocalFocusManager.current
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            label = { Text("Busca por título, autora o ISBN") },
            singleLine = true,
            trailingIcon = {
                if (query.isNotEmpty()) {
                    IconButton(onClick = { query = "" }) {
                        Icon(Icons.Filled.Clear, contentDescription = "Limpiar búsqueda")
                    }
                }
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(6.dp))
        Text(
            "${filtered.size} de ${books.size}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(8.dp))

        when {
            loading -> Column(
                Modifier.fillMaxWidth().padding(vertical = 32.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) { CircularProgressIndicator() }
            error != null -> {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        error!!,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    OutlinedButton(onClick = { retryKey++ }) {
                        Text("Reintentar")
                    }
                }
            }
            filtered.isEmpty() -> {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        "El catálogo está vacío o no se ha encontrado el libro.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(16.dp))
                    if (member != null) {
                        OutlinedButton(
                            onClick = { showUncatalogedDialog = true },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Reportar libro sin catalogar")
                        }
                    }
                }
            }
            else -> LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 320.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                itemsIndexed(
                    items = filtered,
                    key = { index, book -> "${book.id}_${book.itemCode}_$index" }
                ) { _, book ->
                    BookRow(book) { selected = book }
                }
            }
        }
    }

    selected?.let { book ->
        BookDetailDialog(
            book = book,
            member = member,
            onDismiss = { selected = null }
        )
    }

    if (showUncatalogedDialog && member != null) {
        UncatalogedBookDialog(
            initialCode = query,
            memberName = member.name,
            onDismiss = { showUncatalogedDialog = false }
        )
    }
}

@Composable
private fun BookRow(book: CatalogBook, onClick: () -> Unit) {
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            if (book.image.isNotBlank()) {
                AsyncImage(
                    model = book.image,
                    contentDescription = book.title,
                    modifier = Modifier
                        .size(width = 56.dp, height = 80.dp)
                        .clip(RoundedCornerShape(6.dp))
                )
                Spacer(Modifier.size(12.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(
                    book.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    book.author,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    if (book.status == "disponible") "Disponible" else "Prestada",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = if (book.status == "disponible")
                        Color(0xFF2E7D32) // Verde oscuro
                    else MaterialTheme.colorScheme.error
                )
            }
        }
    }
}
