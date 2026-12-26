package org.qsc.wallet.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import org.qsc.wallet.ui.i18n.str
import org.qsc.wallet.ui.theme.QscError
import org.qsc.wallet.ui.theme.QscMuted
import org.qsc.wallet.ui.theme.QscSurfaceHigh
import org.qsc.wallet.ui.theme.QscText
import java.util.Locale

/**
 * Shows a 24-word recovery phrase in two numbered columns.
 * When [verify] is true, the user must type three words of the phrase before the dialog closes.
 */
@Composable
fun RecoveryPhraseDialog(
    phrase: String,
    title: String,
    note: String,
    onDismiss: () -> Unit,
    verify: Boolean = false,
    onQuit: () -> Unit = onDismiss,
) {
    val words = phrase.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
    var checking by remember { mutableStateOf(false) }

    if (verify && checking) {
        PhraseCheckDialog(
            words = words,
            onBack = { checking = false },
            onQuit = onQuit,
            onPass = onDismiss,
        )
    } else {
        PhraseWordsDialog(
            words = words,
            title = title,
            note = note,
            verify = verify,
            onConfirm = { if (verify) checking = true else onDismiss() },
            onQuit = onQuit,
        )
    }
}

@Composable
private fun PhraseWordsDialog(
    words: List<String>,
    title: String,
    note: String,
    verify: Boolean,
    onConfirm: () -> Unit,
    onQuit: () -> Unit,
) {
    val half = (words.size + 1) / 2
    AlertDialog(
        onDismissRequest = { if (!verify) onQuit() },
        containerColor = QscSurfaceHigh,
        titleContentColor = QscText,
        textContentColor = QscText,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(note, style = MaterialTheme.typography.bodyMedium, color = QscMuted)
                Spacer(Modifier.height(12.dp))
                for (i in 0 until half) {
                    Row(Modifier.fillMaxWidth()) {
                        WordCell(i + 1, words.getOrNull(i), Modifier.weight(1f))
                        if (half + i < words.size) {
                            WordCell(half + i + 1, words.getOrNull(half + i), Modifier.weight(1f))
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(str(if (verify) "I wrote the words down" else "Done"))
            }
        },
        dismissButton = if (verify) {
            { TextButton(onClick = onQuit) { Text(str("Quit")) } }
        } else {
            null
        },
    )
}

@Composable
private fun PhraseCheckDialog(
    words: List<String>,
    onBack: () -> Unit,
    onQuit: () -> Unit,
    onPass: () -> Unit,
) {
    val positions = remember(words) {
        if (words.size < 3) words.indices.toList()
        else (words.indices).shuffled().take(3).sorted()
    }
    var answers by remember { mutableStateOf(List(positions.size) { "" }) }
    var error by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = {},
        containerColor = QscSurfaceHigh,
        titleContentColor = QscText,
        textContentColor = QscText,
        title = { Text(str("Check your recovery phrase")) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    str("Enter the words at these positions from your recovery phrase."),
                    style = MaterialTheme.typography.bodyMedium,
                    color = QscMuted,
                )
                positions.forEachIndexed { slot, index ->
                    OutlinedTextField(
                        value = answers[slot],
                        onValueChange = { value ->
                            answers = answers.toMutableList().also { it[slot] = value }
                            error = false
                        },
                        label = { Text(str("Word %d", index + 1)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (error) {
                    Text(
                        str("The words do not match. Check your paper and try again."),
                        style = MaterialTheme.typography.bodyMedium,
                        color = QscError,
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    TextButton(onClick = onBack) { Text(str("Show words again")) }
                    TextButton(onClick = onQuit) { Text(str("Quit")) }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val ok = positions.withIndex().all { (slot, index) ->
                        answers[slot].trim().lowercase(Locale.ROOT) == words[index]
                    }
                    if (ok) onPass() else error = true
                },
            ) { Text(str("Check")) }
        },
    )
}

@Composable
private fun WordCell(number: Int, word: String?, modifier: Modifier = Modifier) {
    Text(
        text = String.format("%2d. %s", number, word ?: ""),
        modifier = modifier.padding(vertical = 2.dp),
        style = MaterialTheme.typography.bodyMedium,
        fontFamily = FontFamily.Monospace,
        color = QscText,
    )
}
