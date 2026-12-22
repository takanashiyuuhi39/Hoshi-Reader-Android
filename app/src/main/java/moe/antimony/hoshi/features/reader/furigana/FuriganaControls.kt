package moe.antimony.hoshi.features.reader.furigana

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import moe.antimony.hoshi.LocalHoshiUiDependencies
import moe.antimony.hoshi.R
import moe.antimony.hoshi.features.settings.SettingsActionRow
import moe.antimony.hoshi.features.settings.SettingsMenuRow
import moe.antimony.hoshi.ui.HoshiAlertDialog as AlertDialog
import moe.antimony.hoshi.ui.asString

@Composable
internal fun FuriganaControls(forceKuromoji: Boolean, onForce: (Boolean) -> Unit) {
    val repository = LocalHoshiUiDependencies.current.sudachi
    val dictionary by repository.manager.state.collectAsStateWithLifecycle()
    val operation by repository.operation.collectAsStateWithLifecycle()
    var show by rememberSaveable { mutableStateOf(false) }
    val select = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) repository.importFile(uri)
    }
    val installed = when (dictionary.edition) {
        SudachiEdition.Core -> stringResource(R.string.sudachi_core)
        SudachiEdition.Small -> stringResource(R.string.sudachi_small)
        null -> stringResource(if (dictionary.fingerprint != null) R.string.sudachi_local else R.string.sudachi_unavailable)
    }
    val engine = if (forceKuromoji || dictionary.fingerprint == null) stringResource(R.string.sudachi_builtin) else installed
    SettingsActionRow(
        label = stringResource(R.string.sudachi_manage),
        supportingContent = { Text(engine) },
        onClick = { show = true },
    )
    if (!show) return
    AlertDialog(
        onDismissRequest = { show = false },
        title = { Text(stringResource(R.string.sudachi_manage)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                SettingsMenuRow(
                    label = stringResource(R.string.sudachi_mode),
                    value = stringResource(if (forceKuromoji) R.string.sudachi_force else R.string.sudachi_auto),
                    options = listOf(false, true),
                    isSelected = { it == forceKuromoji },
                    itemLabel = { stringResource(if (it) R.string.sudachi_force else R.string.sudachi_auto) },
                ) { onForce(it) }
                Text(stringResource(R.string.sudachi_status, installed))
                if (operation.busy) {
                    Text(operation.percent?.let { stringResource(R.string.sudachi_progress, it) }
                        ?: stringResource(R.string.sudachi_busy))
                } else {
                    operation.error?.let { Text(it.asString()) }
                    TextButton(onClick = { repository.download(SudachiEdition.Core) }) {
                        Text(stringResource(R.string.sudachi_get_core))
                    }
                    TextButton(onClick = { repository.download(SudachiEdition.Small) }) {
                        Text(stringResource(R.string.sudachi_get_small))
                    }
                    TextButton(onClick = { select.launch(arrayOf("*/*")) }) {
                        Text(stringResource(R.string.sudachi_import))
                    }
                    if (dictionary.installed) {
                        TextButton(onClick = repository::delete) { Text(stringResource(R.string.sudachi_delete)) }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { show = false }) { Text(stringResource(R.string.action_close)) } },
    )
}
