package org.qsc.wallet

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.qsc.wallet.core.Bip39
import org.qsc.wallet.core.SignatureScheme
import org.qsc.wallet.ui.components.RestorePhraseDialog
import org.qsc.wallet.ui.i18n.EnglishTexts
import org.qsc.wallet.ui.i18n.LocalTexts
import org.qsc.wallet.ui.theme.QscTheme
import org.robolectric.annotation.Config

/**
 * UI test for the 24-word restore screen, run headless on the JVM with
 * Robolectric. Covers the defects seen on the phone: after the last word the
 * focus must move to the BIP39 passphrase field, the word suggestion panel
 * must not stay on screen, and Restore must deliver the full phrase.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class RestorePhraseDialogTest {
    @get:Rule
    val rule = createComposeRule()

    // BIP39 test vector: 256 bits of zero entropy.
    private val phrase: List<String> = List(23) { "abandon" } + "art"

    @Test
    fun lastWordMovesFocusToPassphraseHidesSuggestionsAndRestores() {
        var restoredPhrase: String? = null
        var restoredScheme: SignatureScheme? = null
        var restoredIndex: Long? = null
        var restoredPassphrase: String? = null
        rule.setContent {
            CompositionLocalProvider(LocalTexts provides EnglishTexts) {
                QscTheme {
                    RestorePhraseDialog(
                        onDismiss = {},
                        onRestore = { phrase, scheme, index, passphrase ->
                            restoredPhrase = phrase
                            restoredScheme = scheme
                            restoredIndex = index
                            restoredPassphrase = passphrase
                        },
                    )
                }
            }
        }
        assertTrue(Bip39.isWord(phrase.last()))

        // Enter words 1..23. Each complete word must move focus forward.
        for (i in 0 until 23) {
            rule.onNodeWithTag("word-$i").performClick()
            rule.waitForIdle()
            rule.onNodeWithTag("word-$i").performTextInput(phrase[i])
            rule.waitForIdle()
            rule.onNodeWithTag("suggestions").assertDoesNotExist()
        }

        // Word 24: "art" is a valid word and a prefix of other words.
        rule.onNodeWithTag("word-23").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("word-23").performTextInput(phrase[23])
        rule.waitForIdle()
        // A complete BIP39 word needs no suggestion panel.
        rule.onNodeWithTag("suggestions").assertDoesNotExist()

        // Confirm the last word (keyboard Done). Focus must leave the word
        // box for the passphrase field, and the panel must stay hidden.
        rule.onNodeWithTag("word-23").performImeAction()
        rule.waitForIdle()
        rule.onNodeWithTag("passphrase").assertIsFocused()
        rule.onNodeWithTag("suggestions").assertDoesNotExist()

        // The passphrase can be typed, and the panel still stays hidden.
        rule.onNodeWithTag("passphrase").performTextInput("secret")
        rule.waitForIdle()
        rule.onNodeWithTag("suggestions").assertDoesNotExist()

        // Restore is enabled and delivers the full phrase and passphrase.
        rule.onNodeWithTag("restore").assertIsEnabled().performClick()
        rule.waitForIdle()
        assertEquals(this.phrase.joinToString(" "), restoredPhrase)
        assertEquals("secret", restoredPassphrase)
        assertEquals(SignatureScheme.ML_DSA_44, restoredScheme)
        assertEquals(0L, restoredIndex)
    }
}
