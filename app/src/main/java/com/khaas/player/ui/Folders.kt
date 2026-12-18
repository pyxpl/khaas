package com.khaas.player.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable fun FoldersScreen(vm: PlayerVM) {
    val folders by vm.folders.collectAsState(initial = emptyList())
    val rules by vm.rules.collectAsState(initial = emptyList())
    val modes = remember(rules) { rules.associate { it.path to it.mode } }
    val visible = folders.sumOf { it.allowedN }
    val total = folders.sumOf { it.n }
    val dim = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f)

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Text("Folders", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 12.dp))
        Text("$visible of $total songs visible${if (vm.scanning) " · scanning…" else ""}", color = dim, modifier = Modifier.padding(top = 2.dp))
        Text("Only = read just this folder (and its subfolders).  Hide = skip it.  If any folder is set to Only, every other folder is hidden.",
            fontSize = 12.sp, color = dim, modifier = Modifier.padding(vertical = 6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 8.dp)) {
            Button({ vm.scan() }) { Text("Rescan") }
            if (rules.isNotEmpty()) OutlinedButton({ vm.clearRules() }) { Text("Clear all filters") }
        }
        Box(Modifier.weight(1f).fillMaxWidth().glass(RoundedCornerShape(24.dp))) {
            LazyColumn(Modifier.fillMaxSize().springBounce(), contentPadding = PaddingValues(top = 6.dp, bottom = 6.dp + lensInset())) {
                items(folders, key = { it.folder }) { f ->
                    val mode = modes[f.folder]
                    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp)) {
                        Text(f.folder.ifBlank { "(storage root)" }, fontWeight = FontWeight.Medium, maxLines = 2)
                        Text("${f.n} songs" + if (f.allowedN == 0) " · hidden" else "", fontSize = 12.sp, color = dim)
                        Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            GlassChip(selected = mode == null, onClick = { vm.setRule(f.folder, null) }, label = { Text("Auto") })
                            GlassChip(selected = mode == 0, onClick = { vm.setRule(f.folder, 0) }, label = { Text("Only") })
                            GlassChip(selected = mode == 1, onClick = { vm.setRule(f.folder, 1) }, label = { Text("Hide") })
                        }
                    }
                    HorizontalDivider(color = dim.copy(alpha = 0.12f))
                }
            }
        }
        Spacer(Modifier.height(6.dp))
    }
}
