package org.qsc.wallet.ui.screens

import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.qsc.wallet.ui.WalletUiState
import org.qsc.wallet.ui.components.QscTopBar
import org.qsc.wallet.ui.i18n.str
import org.qsc.wallet.ui.theme.QscBackground
import org.qsc.wallet.ui.theme.QscMuted
import org.qsc.wallet.ui.theme.QscSurface
import org.qsc.wallet.ui.theme.QscText

@Composable
fun ReceiveScreen(state: WalletUiState, onBack: () -> Unit) {
    val entry = state.wallet ?: return
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val copiedText = str("Address copied")
    val shareTitle = str("Share address")
    var qrDone by remember(entry.address) { mutableStateOf(false) }
    val qr by produceState<android.graphics.Bitmap?>(initialValue = null, entry.address) {
        value = withContext(Dispatchers.Default) { renderQr(entry.address) }
        qrDone = true
    }

    Scaffold(
        containerColor = QscBackground,
        topBar = { QscTopBar(title = str("Receive QSC"), onBack = onBack) },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                str("Your address"),
                style = MaterialTheme.typography.titleMedium,
                color = QscMuted,
            )
            Spacer(Modifier.height(16.dp))
            Box(
                modifier = Modifier
                    .background(Color.White, RoundedCornerShape(18.dp))
                    .padding(16.dp),
            ) {
                val bitmap = qr
                when {
                    bitmap != null -> Image(
                        bitmap = bitmap.asImageBitmap(),
                        contentDescription = str("Address QR code"),
                        modifier = Modifier.size(240.dp),
                    )
                    qrDone -> Text(
                        str("QR code is not available. Copy the address instead."),
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.Black,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 60.dp),
                    )
                }
            }
            Spacer(Modifier.height(20.dp))
            Text(
                text = entry.address,
                style = MaterialTheme.typography.bodyMedium,
                color = QscText,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                str("%s account", entry.scheme.title),
                style = MaterialTheme.typography.labelSmall,
                color = QscMuted,
            )
            Spacer(Modifier.height(20.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = {
                        clipboard.setText(AnnotatedString(entry.address))
                        Toast.makeText(context, copiedText, Toast.LENGTH_SHORT).show()
                    },
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp),
                ) {
                    Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.size(8.dp))
                    Text(str("Copy"))
                }
                OutlinedButton(
                    onClick = {
                        val intent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, entry.address)
                        }
                        context.startActivity(Intent.createChooser(intent, shareTitle))
                    },
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp),
                ) {
                    Icon(Icons.Outlined.Share, contentDescription = null, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.size(8.dp))
                    Text(str("Share"))
                }
            }
            Spacer(Modifier.height(28.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(QscSurface, RoundedCornerShape(14.dp))
                    .padding(14.dp),
            ) {
                Text(
                    str("Only send QSC to this address. The address is a 64-byte hash of the post-quantum public key, with a QIP-55 display checksum."),
                    style = MaterialTheme.typography.bodyMedium,
                    color = QscMuted,
                )
            }
        }
    }
}

private fun renderQr(text: String): android.graphics.Bitmap? = try {
    val size = 720
    val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size)
    val bitmap = android.graphics.Bitmap.createBitmap(size, size, android.graphics.Bitmap.Config.ARGB_8888)
    for (x in 0 until size) {
        for (y in 0 until size) {
            bitmap.setPixel(
                x,
                y,
                if (matrix[x, y]) android.graphics.Color.BLACK else android.graphics.Color.WHITE,
            )
        }
    }
    bitmap
} catch (_: Exception) {
    null
}
