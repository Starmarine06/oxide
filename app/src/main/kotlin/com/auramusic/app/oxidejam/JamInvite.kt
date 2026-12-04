package com.auramusic.app.oxidejam

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter

/**
 * The web page that opens the app, or offers it. The code goes after the #,
 * which browsers don't send to the server.
 */
private const val PAGE = "https://starmarine06.github.io/oxide/jam/"
private const val APP_LINK = "oxide://join/"

fun webInvite(link: String) = PAGE + "#" + link.removePrefix(APP_LINK)

/** The app link inside an invite page address, if that is what this is. */
fun appLinkFromInvite(url: String): String? =
    url.takeIf { it.startsWith(PAGE) && '#' in it }?.let { APP_LINK + it.substringAfter('#') }

@Composable
fun QrCode(text: String) {
    val image = remember(text) {
        val bits = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0)
        val pixels = IntArray(bits.width * bits.height) {
            if (bits[it % bits.width, it / bits.width]) android.graphics.Color.BLACK else android.graphics.Color.WHITE
        }
        Bitmap.createBitmap(pixels, bits.width, bits.height, Bitmap.Config.ARGB_8888).asImageBitmap()
    }
    Image(
        bitmap = image,
        contentDescription = null,
        // Sharp squares, however large it is drawn.
        filterQuality = FilterQuality.None,
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(Color.White)
            .padding(4.dp)
            .size(180.dp),
    )
}
