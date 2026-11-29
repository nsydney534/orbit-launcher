package dev.orbit.launcher.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.orbit.launcher.data.AppEntry

/** Ranks apps by how well their name matches: prefix, word prefix, initials, substring, package. */
fun rankApps(apps: List<AppEntry>, raw: String): List<AppEntry> {
    val q = raw.trim().lowercase()
    if (q.isEmpty()) return apps
    return apps.mapNotNull { a ->
        val label = a.label.lowercase()
        val words = label.split(' ', '-', '.', '_').filter { it.isNotEmpty() }
        val score = when {
            label.startsWith(q) -> 0
            words.any { it.startsWith(q) } -> 1
            words.joinToString("") { it.take(1) }.startsWith(q) -> 2
            label.contains(q) -> 3
            a.pkg.lowercase().contains(q) -> 4
            else -> -1
        }
        if (score < 0) null else score to a
    }.sortedWith(compareBy<Pair<Int, AppEntry>> { it.first }.thenBy { it.second.label.lowercase() })
        .map { it.second }
}

@Composable
fun SearchScreen(vm: LauncherViewModel) {
    val home by vm.home.collectAsState()
    val prefs by vm.prefs.collectAsState()
    val layout by vm.layout.collectAsState()
    val style = LocalTvStyle.current
    var query by remember { mutableStateOf(TextFieldValue(vm.searchSeed, TextRange(vm.searchSeed.length))) }
    val results = remember(query.text, home.visible) { rankApps(home.visible, query.text) }
    val cols = prefs.columns.coerceIn(4, 7)

    val voice = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val spoken = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        if (!spoken.isNullOrBlank()) query = TextFieldValue(spoken, TextRange(spoken.length))
    }

    TvDialog(onDismiss = { vm.closeScreen() }, fullScreen = true) {
        Column(
            Modifier
                .fillMaxSize()
                .background(Color(0xF00B0C0F))
                .padding(horizontal = 56.dp, vertical = 36.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    placeholder = { Text("Search apps") },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    shape = RoundedCornerShape(50),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = {
                        results.firstOrNull()?.let {
                            vm.closeScreen()
                            vm.launch(it)
                        }
                    }),
                    colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = style.accent, cursorColor = style.accent),
                    modifier = Modifier.weight(1f).initialFocus(),
                )
                Spacer(Modifier.width(16.dp))
                TvButton("🎤  Voice") {
                    val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                        .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                        .putExtra(RecognizerIntent.EXTRA_PROMPT, "Say an app name")
                    try {
                        voice.launch(intent)
                    } catch (e: ActivityNotFoundException) {
                        vm.toast("Voice input isn't available on this device")
                    }
                }
                Spacer(Modifier.width(12.dp))
                TvButton("Search everywhere") { vm.globalSearch(query.text) }
            }
            Spacer(Modifier.height(22.dp))
            Text(
                when {
                    query.text.isBlank() -> "All apps"
                    results.isEmpty() -> "No apps match “${query.text}”. Try Search everywhere."
                    else -> "${results.size} result${if (results.size == 1) "" else "s"}"
                },
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
                color = Color.White.copy(alpha = 0.85f),
            )
            LazyVerticalGrid(
                columns = GridCells.Fixed(cols),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = 16.dp, bottom = 40.dp, start = 4.dp, end = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(18.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                items(results, key = { it.key }) { app ->
                    AppTile(
                        app = app,
                        labels = prefs.labels,
                        locked = app.key in layout.locked,
                        onClick = {
                            vm.closeScreen()
                            vm.launch(app)
                        },
                        onLongClick = { vm.push(DialogState.AppMenu(app, Section.Search)) },
                    )
                }
            }
        }
    }
}
