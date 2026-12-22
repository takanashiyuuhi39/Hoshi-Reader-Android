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
private fun ScopePicker(bookId: String?, local: Boolean, change: (Boolean) -> Unit) {
    if (bookId == null) {
        Text(stringResource(R.string.furigana_global))
        return
    }
    Row(Modifier.fillMaxWidth()) {
        for (book in listOf(true, false)) {
            Row(
                Modifier.weight(1f).selectable(local == book) { change(book) }.padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                RadioButton(selected = local == book, onClick = null)
                Text(stringResource(if (book) R.string.furigana_this_book else R.string.furigana_global))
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
    defaultLocal: Boolean = bookId != null,
    dismiss: () -> Unit,
) {
    val dependencies = LocalHoshiUiDependencies.current
    val repository = dependencies.furiganaOverrides
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var surface by rememberSaveable { mutableStateOf(selected) }
    var reading by rememberSaveable { mutableStateOf(editing?.reading.orEmpty()) }
    var local by rememberSaveable { mutableStateOf(defaultLocal) }
    var manual by rememberSaveable { mutableStateOf(editing != null) }
    var loading by remember { mutableStateOf(!manual && selected.isNotBlank()) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<UiText?>(null) }
    val sudachi = if (forceKuromoji) null else dependencies.sudachi.manager
    val hash = sudachi?.state?.collectAsStateWithLifecycle()?.value?.fingerprint
    LaunchedEffect(surface, local, manual, hash) {
        if (manual || surface.isBlank()) {
            loading = false
            if (!manual) reading = ""
            return@LaunchedEffect
        }
        val text = surface
        val target = if (local) bookId else null
        loading = true
        try {
            val suggested = withContext(Dispatchers.Default) {
                val rules = FuriganaOverrideMatcher(repository.snapshot(), target)
                rules.exact(text)?.reading ?: AutoFuriganaEngine.create(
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
                ScopePicker(bookId, local) { if (!saving) local = it }
                error?.let { Text(it.asString(), color = MaterialTheme.colorScheme.error) }
            }
        },
        saving = saving,
        canSave = surface.isNotBlank() && valid && !loading,
        onSave = {
            saving = true
            scope.launch {
                try {
                    repository.save(surface, kana, if (local) bookId else null, editing?.id)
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
    var local by rememberSaveable { mutableStateOf(bookId != null) }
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
    val filtered = remember(rules, local, query, bookId) {
        val target = if (local) bookId else null
        rules.filter { it.bookId == target && (it.surface.contains(query) || it.reading.contains(query.hiragana())) }
            .sortedByDescending { it.updatedAt }
    }
    HoshiAlertDialog(
        onDismissRequest = { if (!busy) show = false },
        title = { Text(stringResource(R.string.furigana_manage, count)) },
        text = {
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 480.dp)) {
                item {
                    ScopePicker(bookId, local) { local = it }
                    OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true,
                        label = { Text(stringResource(R.string.furigana_search)) })
                    Row {
                        TextButton(enabled = !busy, onClick = { editor = "" }) { Text(stringResource(R.string.furigana_add)) }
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
        FuriganaOverrideEditor(bookId, forceKuromoji, rule?.surface.orEmpty(), rule, local) { editor = null }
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
