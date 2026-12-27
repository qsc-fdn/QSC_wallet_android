package org.qsc.wallet.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import org.qsc.wallet.core.Bip39
import org.qsc.wallet.core.Bip39Derivation
import org.qsc.wallet.core.SignatureScheme
import org.qsc.wallet.ui.i18n.LocalTexts
import org.qsc.wallet.ui.i18n.str
import org.qsc.wallet.ui.theme.QscBackground
import org.qsc.wallet.ui.theme.QscError
import org.qsc.wallet.ui.theme.QscGold
import org.qsc.wallet.ui.theme.QscMuted
import org.qsc.wallet.ui.theme.QscOutline
import org.qsc.wallet.ui.theme.QscSuccess
import org.qsc.wallet.ui.theme.QscSurface
import org.qsc.wallet.ui.theme.QscSurfaceHigh
import org.qsc.wallet.ui.theme.QscText
import java.util.Locale

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun RestorePhraseDialog(
    onDismiss: () -> Unit,
    onRestore: (String, SignatureScheme, Long, String) -> Unit,
) {
    var words by remember { mutableStateOf(List(Bip39.WORD_COUNT) { "" }) }
    var active by remember { mutableStateOf(-1) }
    var focusedWord by remember { mutableStateOf(-1) }
    var focusTarget by remember { mutableStateOf<Int?>(null) }
    var focusPassphrase by remember { mutableStateOf(false) }
    var scheme by remember { mutableStateOf(SignatureScheme.ML_DSA_44) }
    var indexText by remember { mutableStateOf("0") }
    var passphrase by remember { mutableStateOf("") }
    val focusRequesters = remember { List(Bip39.WORD_COUNT) { FocusRequester() } }
    val passphraseFocus = remember { FocusRequester() }
    val passphraseBringIntoView = remember { BringIntoViewRequester() }
    val texts = LocalTexts.current

    LaunchedEffect(focusTarget, focusPassphrase) {
        if (focusPassphrase) {
            // Bring the field into view first. Do not change the effect key
            // before this suspends: a key change cancels the effect, so the
            // requestFocus below would never run.
            passphraseBringIntoView.bringIntoView()
            passphraseFocus.requestFocus()
            focusPassphrase = false
            return@LaunchedEffect
        }
        val target = focusTarget ?: return@LaunchedEffect
        focusRequesters[target].requestFocus()
        focusTarget = null
    }

    fun advance(from: Int) {
        if (from >= Bip39.WORD_COUNT - 1) {
            // After the last word, move to the passphrase field when all
            // 24 words are valid BIP39 words.
            if (words.all { Bip39.isWord(it) }) focusPassphrase = true
            return
        }
        val nextEmpty = (from + 1 until Bip39.WORD_COUNT).firstOrNull { words[it].isBlank() }
        val next = nextEmpty ?: ((from + 1) until Bip39.WORD_COUNT).firstOrNull()
        if (next != null) focusTarget = next
    }

    fun candidatesFor(text: String): List<String> =
        if (text.isBlank()) emptyList()
        else Bip39.wordlist().filter { it.startsWith(text) }.take(3)

    fun updateWord(position: Int, raw: String) {
        if (raw.any { it.isWhitespace() }) {
            val parts = raw.lowercase(Locale.ROOT)
                .split(Regex("\\s+"))
                .filter { it.isNotEmpty() }
            if (parts.size > 1) {
                val updated = words.toMutableList()
                var slot = position
                for (part in parts) {
                    if (slot >= Bip39.WORD_COUNT) break
                    updated[slot] = part.filter { it in 'a'..'z' }
                    slot++
                }
                words = updated
                active = slot.coerceAtMost(Bip39.WORD_COUNT - 1)
                advance(slot - 1)
                return
            }
        }
        val word = raw.lowercase(Locale.ROOT).filter { it in 'a'..'z' }.take(16)
        words = words.toMutableList().also { it[position] = word }
        active = position
        val matches = candidatesFor(word)
        if (word.isNotEmpty() && matches.size == 1) {
            words = words.toMutableList().also { it[position] = matches[0] }
            advance(position)
        }
    }

    fun commitWord(position: Int) {
        val word = words[position]
        val matches = candidatesFor(word)
        if (word.isNotEmpty() && matches.isNotEmpty() && (Bip39.isWord(word) || matches.size == 1)) {
            val chosen = if (Bip39.isWord(word)) word else matches[0]
            words = words.toMutableList().also { it[position] = chosen }
            advance(position)
        }
    }

    val filled = words.count { it.isNotBlank() }
    val firstInvalid = words.indexOfFirst { it.isNotBlank() && !Bip39.isWord(it) }
    val allValid = filled == Bip39.WORD_COUNT && firstInvalid < 0
    val checksumOk = remember(words) {
        if (!allValid) false
        else try {
            Bip39.mnemonicToEntropy(words.joinToString(" "))
            true
        } catch (_: IllegalArgumentException) {
            false
        }
    }
    val phraseReady = allValid && checksumOk
    val index = if (indexText.isBlank()) 0L else indexText.trim().toLongOrNull()
    val indexOk = index != null && index in 0..Bip39Derivation.MAX_INDEX
    val activeCandidates = if (active in words.indices) candidatesFor(words[active]) else emptyList()
    // Show the suggestion panel only while a word box has focus and its text
    // is not yet a complete BIP39 word. A complete word needs no suggestion,
    // and after the last word focus moves to the passphrase field, so the
    // panel closes and does not cover the form or the Restore button.
    val activeHasText = focusedWord == active && active in words.indices &&
        words[active].isNotBlank() && !Bip39.isWord(words[active])
    val statusText = when {
        firstInvalid >= 0 -> texts.get("Word %d is not in the BIP39 word list.", firstInvalid + 1)
        filled < Bip39.WORD_COUNT -> texts.get("%d of 24 words", filled)
        phraseReady -> texts.get("Phrase is valid.")
        else -> texts.get("The recovery phrase checksum is not valid.")
    }
    val statusColor = when {
        firstInvalid >= 0 -> QscError
        filled < Bip39.WORD_COUNT -> QscMuted
        phraseReady -> QscSuccess
        else -> QscError
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        Scaffold(
            containerColor = QscBackground,
            topBar = { QscTopBar(title = str("Restore from 24 words"), onBack = onDismiss) },
        ) { padding ->
            Column(
                Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .imePadding(),
            ) {
                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                ) {
                    Text(
                        str("Type each word or pick one of the three suggestions."),
                        style = MaterialTheme.typography.bodyMedium,
                        color = QscMuted,
                    )
                    Spacer(Modifier.height(10.dp))
                    for (row in 0 until 8) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            for (col in 0 until 3) {
                                val position = row * 3 + col
                                WordBox(
                                    number = position,
                                    word = words[position],
                                    active = active == position,
                                    onFocus = {
                                        active = position
                                        focusedWord = position
                                    },
                                    onBlur = { if (focusedWord == position) focusedWord = -1 },
                                    onChange = { updateWord(position, it) },
                                    onCommit = { commitWord(position) },
                                    focusRequester = focusRequesters[position],
                                    imeAction = if (position == Bip39.WORD_COUNT - 1) ImeAction.Done else ImeAction.Next,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(statusText, style = MaterialTheme.typography.bodyMedium, color = statusColor)
                    Spacer(Modifier.height(14.dp))
                    Text(str("Scheme"), style = MaterialTheme.typography.labelSmall, color = QscMuted)
                    SignatureScheme.entries.forEach { option ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { scheme = option }
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = scheme == option, onClick = { scheme = option })
                            Text(option.title, style = MaterialTheme.typography.bodyMedium, color = QscText)
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(
                        value = indexText,
                        onValueChange = { indexText = it.filter { c -> c.isDigit() }.take(10) },
                        label = { Text(str("Key index")) },
                        isError = !indexOk,
                        supportingText = if (!indexOk) {
                            { Text(str("Key index must be between 0 and 4294967295")) }
                        } else null,
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = passphrase,
                        onValueChange = { passphrase = it },
                        label = { Text(str("BIP39 passphrase (optional)")) },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("passphrase")
                            .bringIntoViewRequester(passphraseBringIntoView)
                            .focusRequester(passphraseFocus),
                    )
                }

                if (activeHasText) {
                    Column(
                        Modifier
                            .testTag("suggestions")
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(QscSurfaceHigh)
                            .padding(10.dp),
                    ) {
                        Text(str("Choose a word"), style = MaterialTheme.typography.labelSmall, color = QscMuted)
                        Spacer(Modifier.height(6.dp))
                        if (activeCandidates.isEmpty()) {
                            Text(str("No matching word."), style = MaterialTheme.typography.bodyMedium, color = QscError)
                        } else {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                activeCandidates.forEach { candidate ->
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(QscSurface)
                                            .border(1.dp, QscGold, RoundedCornerShape(8.dp))
                                            .clickable {
                                                words = words.toMutableList().also { it[active] = candidate }
                                                advance(active)
                                            }
                                            .padding(vertical = 10.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            candidate,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontFamily = FontFamily.Monospace,
                                            color = QscText,
                                            maxLines = 1,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                Button(
                    onClick = {
                        val chosen = index ?: 0L
                        onRestore(words.joinToString(" "), scheme, chosen, passphrase)
                    },
                    enabled = phraseReady && indexOk,
                    modifier = Modifier
                        .testTag("restore")
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                        .height(50.dp),
                ) { Text(str("Restore")) }
            }
        }
    }
}

@Composable
private fun WordBox(
    number: Int,
    word: String,
    active: Boolean,
    onFocus: () -> Unit,
    onBlur: () -> Unit,
    onChange: (String) -> Unit,
    onCommit: () -> Unit,
    focusRequester: FocusRequester,
    imeAction: ImeAction,
    modifier: Modifier = Modifier,
) {
    val inList = word.isNotBlank() && Bip39.isWord(word)
    val shape = RoundedCornerShape(8.dp)
    val borderColor = when {
        word.isNotBlank() && !inList -> QscError
        active -> QscGold
        inList -> QscSuccess
        else -> QscOutline
    }
    Row(
        modifier = modifier
            .height(46.dp)
            .clip(shape)
            .background(QscSurface)
            .border(if (active) 2.dp else 1.dp, borderColor, shape)
            .clickable { focusRequester.requestFocus() }
            .padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            "${number + 1}",
            style = MaterialTheme.typography.labelSmall,
            color = QscMuted,
            modifier = Modifier.width(18.dp),
        )
        BasicTextField(
            value = word,
            onValueChange = onChange,
            modifier = Modifier
                .weight(1f)
                .testTag("word-$number")
                .focusRequester(focusRequester)
                .onFocusChanged {
                    if (it.isFocused) onFocus() else onBlur()
                },
            singleLine = true,
            textStyle = TextStyle(
                color = QscText,
                fontSize = 13.sp,
                fontFamily = FontFamily.Monospace,
            ),
            cursorBrush = SolidColor(QscGold),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text, imeAction = imeAction),
            keyboardActions = KeyboardActions(onNext = { onCommit() }, onDone = { onCommit() }),
        )
    }
}
