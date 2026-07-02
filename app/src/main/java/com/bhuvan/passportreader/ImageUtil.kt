package com.bhuvan.passportreader

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import org.jnbis.WsqDecoder
import java.io.InputStream

object ImageUtil {

    fun decodeImage(mimeType: String, inputStream: InputStream?): Bitmap? {
        return if (mimeType.equals("image/jp2", ignoreCase = true)
            || mimeType.equals("image/jpeg2000", ignoreCase = true)
        ) {
            BitmapFactory.decodeStream(inputStream) // returns null on most devices; fallback handled by caller
        } else if (mimeType.equals("image/x-wsq", ignoreCase = true)) {
            val wsqDecoder = WsqDecoder()
            val bitmap = wsqDecoder.decode(inputStream)
            val byteData = bitmap.pixels
            val intData = IntArray(byteData.size)
            for (j in byteData.indices) {
                intData[j] = 0xFF000000.toInt() or
                        (byteData[j].toInt() and 0xFF shl 16) or
                        (byteData[j].toInt() and 0xFF shl 8) or
                        (byteData[j].toInt() and 0xFF)
            }
            Bitmap.createBitmap(
                intData,
                0,
                bitmap.width,
                bitmap.width,
                bitmap.height,
                Bitmap.Config.ARGB_8888
            )
        } else {
            BitmapFactory.decodeStream(inputStream)
        }
    }
}
