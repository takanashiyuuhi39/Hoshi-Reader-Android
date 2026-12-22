package moe.antimony.hoshi.features.reader.furigana

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import moe.antimony.hoshi.LocalHoshiUiDependencies
import moe.antimony.hoshi.R
import moe.antimony.hoshi.features.settings.SettingsActionRow
import moe.antimony.hoshi.ui.HoshiAlertDialog
import moe.antimony.hoshi.ui.HoshiDestructiveDialog
import moe.antimony.hoshi.ui.HoshiEditDialog
import moe.antimony.hoshi.ui.UiText
import moe.antimony.hoshi.ui.asString
import moe.antimony.hoshi.ui.withErrorDetails

private fun Exception.overrideError() = UiText.Resource(R.string.furigana_override_error).withErrorDetails(this)

@Composable
private fun scopeName(scope: OverrideScope) = stringResource(when (scope) {
    OverrideScope.Occurrence -> R.string.furigana_occurrence
    OverrideScope.Book -> R.string.furigana_this_book
    OverrideScope.Global -> R.string.furigana_global
})

@Composable
private fun ScopePicker(
    bookId: String?, selected: OverrideScope, allowOccurrence: Boolean, change: (OverrideScope) -> Unit,
) {
    if (bookId == null) {
        Text(stringResource(R.string.furigana_global))
        return
    }
    Row(Modifier.fillMaxWidth()) {
        for (option in OverrideScope.entries) {
            if (option == OverrideScope.Occurrence && !allowOccurrence) continue
            Row(
                Modifier.weight(1f).selectable(selected == option) { change(option) }.padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                RadioButton(selected = selected == option, onClick = null)
                Text(scopeName(option))
            }
        }
    }
}

@Composable
internal fun FuriganaOverrideEditor(
    bookId: String?,
    forceKuromoji: Boolean,
    selected: String,
    editing: FuriganaOverrideRule? = null,
    anchor: FuriganaAnchor? = editing?.anchor,
    defaultScope: OverrideScope = when {
        anchor != null -> OverrideScope.Occurrence
        bookId != null -> OverrideScope.Book
        else -> OverrideScope.Global
    },
    dismiss: () -> Unit,
) {
    val dependencies = LocalHoshiUiDependencies.current
    val repository = dependencies.furiganaOverrides
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var surface by rememberSaveable { mutableStateOf(selected) }
    var reading by rememberSaveable { mutableStateOf(editing?.reading.orEmpty()) }
    var targetScope by rememberSaveable { mutableStateOf(defaultScope) }
    val position = anchor.takeIf { targetScope == OverrideScope.Occurrence }
    var manual by rememberSaveable { mutableStateOf(editing != null) }
    var loading by remember { mutableStateOf(!manual && selected.isNotBlank()) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<UiText?>(null) }
    val sudachi = if (forceKuromoji) null else dependencies.sudachi.manager
    val hash = sudachi?.state?.collectAsStateWithLifecycle()?.value?.fingerprint
    LaunchedEffect(surface, targetScope, manual, hash) {
        if (manual || surface.isBlank()) {
            loading = false
            if (!manual) reading = ""
            return@LaunchedEffect
        }
        val text = surface
        val target = bookId.takeUnless { targetScope == OverrideScope.Global }
        loading = true
        try {
            val suggested = withContext(Dispatchers.Default) {
                val rules = FuriganaOverrideMatcher(repository.snapshot(), target)
                rules.exact(text, position)?.reading ?: AutoFuriganaEngine.create(
                    dependencies.kuromoji, sudachi, hash, rules,
                ) { throw it }.suggest(text)
            }
            if (!manual && surface == text) reading = suggested
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            reading = ""
            error = failure.overrideError()
        } finally {
            loading = false
        }
    }
    val kana = reading.trim().hiragana()
    val valid = validOverrideReading(kana)
    HoshiEditDialog(
        onDismiss = dismiss,
        title = { Text(stringResource(R.string.furigana_correct)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(surface, { surface = it }, Modifier.fillMaxWidth(),
                    enabled = !saving, label = { Text(stringResource(R.string.furigana_surface)) })
                OutlinedTextField(reading, {
                    manual = true
                    reading = it
                }, Modifier.fillMaxWidth(),
                    enabled = !saving, isError = !valid, label = { Text(stringResource(R.string.furigana_reading)) })
                Text(when {
                    !valid -> stringResource(R.string.furigana_invalid)
                    loading -> stringResource(R.string.furigana_suggesting)
                    kana.isEmpty() -> stringResource(R.string.furigana_suppress)
                    else -> renderReading(surface, overrideSpans(surface, kana), preview = true)
                }, color = if (valid) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
                Text(stringResource(R.string.furigana_scope), style = MaterialTheme.typography.labelLarge)
                ScopePicker(bookId, targetScope, anchor != null) { if (!saving) targetScope = it }
                error?.let { Text(it.asString(), color = MaterialTheme.colorScheme.error) }
            }
        },
        saving = saving,
        canSave = surface.isNotBlank() && valid && !loading,
        onSave = {
            saving = true
            scope.launch {
                try {
                    repository.save(surface, kana, bookId.takeUnless { targetScope == OverrideScope.Global }, editing?.id, position)
                    Toast.makeText(context, R.string.furigana_saved, Toast.LENGTH_SHORT).show()
                    dismiss()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    error = failure.overrideError()
                } finally {
                    saving = false
                }
            }
        },
    )
}

@Composable
internal fun FuriganaOverrideControls(bookId: String?, forceKuromoji: Boolean) {
    val repository = LocalHoshiUiDependencies.current.furiganaOverrides
    val rules by repository.rules.collectAsStateWithLifecycle()
    val loadError by repository.loadError.collectAsStateWithLifecycle()
    var show by rememberSaveable { mutableStateOf(false) }
    val count = rules.count { it.bookId == null || it.bookId == bookId }
    SettingsActionRow(label = stringResource(R.string.furigana_manage, count), onClick = { show = true })
    if (!show) return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<UiText?>(null) }
    var targetScope by rememberSaveable {
        mutableStateOf(if (bookId == null) OverrideScope.Global else OverrideScope.Book)
    }
    var query by rememberSaveable { mutableStateOf("") }
    var editor by rememberSaveable { mutableStateOf<String?>(null) }
    var removal by remember { mutableStateOf<FuriganaOverrideRule?>(null) }
    LaunchedEffect(loadError) { loadError?.let { error = it.overrideError() } }

    fun perform(message: Int, action: suspend () -> Unit) {
        if (busy) return
        busy = true
        error = null
        scope.launch {
            try {
                action()
                Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                error = failure.overrideError()
            } finally {
                busy = false
            }
        }
    }

    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) perform(R.string.furigana_imported) {
            repository.importJson {
                require(uri.scheme == "content")
                requireNotNull(context.contentResolver.openInputStream(uri))
            }
        }
    }
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) perform(R.string.furigana_exported) {
            repository.exportJson {
                require(uri.scheme == "content")
                requireNotNull(context.contentResolver.openOutputStream(uri, "wt"))
            }
        }
    }
    val filtered = remember(rules, targetScope, query, bookId) {
        val target = bookId.takeUnless { targetScope == OverrideScope.Global }
        rules.filter {
            it.scope == targetScope && it.bookId == target &&
                (it.surface.contains(query) || it.reading.contains(query.hiragana()) || it.chapterPath?.contains(query) == true)
        }
            .sortedByDescending { it.updatedAt }
    }
    HoshiAlertDialog(
        onDismissRequest = { if (!busy) show = false },
        title = { Text(stringResource(R.string.furigana_manage, count)) },
        text = {
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 480.dp)) {
                item {
                    ScopePicker(bookId, targetScope, true) { targetScope = it }
                    OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true,
                        label = { Text(stringResource(R.string.furigana_search)) })
                    Row {
                        if (targetScope != OverrideScope.Occurrence) {
                            TextButton(enabled = !busy, onClick = { editor = "" }) { Text(stringResource(R.string.furigana_add)) }
                        }
                        TextButton(enabled = !busy, onClick = { importer.launch(arrayOf("*/*")) }) {
                            Text(stringResource(R.string.action_import))
                        }
                        TextButton(enabled = !busy, onClick = { exporter.launch("hoshi-furigana.json") }) {
                            Text(stringResource(R.string.action_export))
                        }
                    }
                    Text(stringResource(R.string.furigana_backup_note), style = MaterialTheme.typography.bodySmall)
                    error?.let { Text(it.asString(), color = MaterialTheme.colorScheme.error) }
                    if (filtered.isEmpty()) Text(stringResource(R.string.furigana_empty), Modifier.padding(vertical = 12.dp))
                }
                items(filtered, key = { it.id }) { rule ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f).clickable(enabled = !busy) { editor = rule.id }.padding(vertical = 8.dp)) {
                            val scopeLabel = rule.anchor?.let {
                                stringResource(R.string.furigana_anchor, it.chapterPath, it.textOffset)
                            } ?: scopeName(rule.scope)
                            Text(scopeLabel, style = MaterialTheme.typography.labelSmall)
                            Text(rule.surface, style = MaterialTheme.typography.titleMedium)
                            Text(rule.reading.ifEmpty { stringResource(R.string.furigana_suppress) })
                        }
                        TextButton(enabled = !busy, onClick = { removal = rule }) {
                            Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = !busy, onClick = { show = false }) { Text(stringResource(R.string.action_close)) }
        },
    )
    editor?.let { id ->
        val rule = rules.find { it.id == id }
        FuriganaOverrideEditor(bookId, forceKuromoji, rule?.surface.orEmpty(), rule, defaultScope = targetScope) { editor = null }
    }
    removal?.let { rule ->
        HoshiDestructiveDialog(
            title = stringResource(R.string.furigana_remove),
            message = rule.surface,
            onDismiss = { removal = null },
        ) {
            removal = null
            perform(R.string.furigana_removed) { repository.delete(rule.id) }
        }
    }
}
