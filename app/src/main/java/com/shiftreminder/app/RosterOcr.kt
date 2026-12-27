package com.shiftreminder.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal suspend fun loadRosterImage(context: Context, uri: Uri): Bitmap =
    withContext(Dispatchers.IO) {
        fun open() = checkNotNull(context.contentResolver.openInputStream(uri))
        val options =
            BitmapFactory.Options().apply {
                inJustDecodeBounds = true
                inSampleSize = 1
            }
        open().use { BitmapFactory.decodeStream(it, null, options) }
        require(options.outWidth > 0 && options.outHeight > 0)
        options.inJustDecodeBounds = false
        while (
            maxOf(options.outWidth, options.outHeight) / options.inSampleSize > 4096 ||
                options.outWidth.toLong() * options.outHeight /
                    options.inSampleSize /
                    options.inSampleSize > 8_000_000
        ) options.inSampleSize *= 2
        val degrees =
            runCatching { open().use { ExifInterface(it).rotationDegrees } }.getOrDefault(0)
        val image = checkNotNull(open().use { BitmapFactory.decodeStream(it, null, options) })
        if (degrees == 0) image
        else
            Bitmap.createBitmap(
                image,
                0,
                0,
                image.width,
                image.height,
                Matrix().apply { postRotate(degrees.toFloat()) },
                true,
            )
    }

internal suspend fun recognizeRoster(image: Bitmap): ScanTable =
    withContext(Dispatchers.IO) {
        val reader = TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
        try {
            val frame = InputImage.fromBitmap(image, 0)
            val result = Tasks.await(reader.process(frame))
            val words =
                result.textBlocks.flatMap { block ->
                    block.lines.flatMap { line ->
                        line.elements.flatMap { element ->
                            val box = element.boundingBox
                            val symbols =
                                element.symbols.mapNotNull { part ->
                                    part.boundingBox?.let { r ->
                                        ScanWord(
                                            part.text,
                                            r.exactCenterX(),
                                            r.exactCenterY(),
                                            r.width().toFloat(),
                                            r.height().toFloat(),
                                        )
                                    }
                                }
                            // Preserve actual gaps between cells even when OCR combines a whole
                            // row.
                            if (
                                symbols.size > 1 &&
                                    symbols.zipWithNext().any { (a, b) ->
                                        b.left - a.right > minOf(a.h, b.h) * .42f
                                    }
                            ) {
                                val parts = mutableListOf<ScanWord>()
                                for (symbol in symbols) {
                                    val last = parts.lastOrNull()
                                    if (
                                        last == null ||
                                            symbol.left - last.right >
                                                minOf(last.h, symbol.h) * .42f
                                    )
                                        parts += symbol
                                    else
                                        parts[parts.lastIndex] =
                                            last.copy(
                                                text = last.text + symbol.text,
                                                x = (last.left + symbol.right) / 2,
                                                w = symbol.right - last.left,
                                            )
                                }
                                parts
                            } else if (box == null) emptyList()
                            else
                                listOf(
                                    ScanWord(
                                        element.text,
                                        box.exactCenterX(),
                                        box.exactCenterY(),
                                        box.width().toFloat(),
                                        box.height().toFloat(),
                                    )
                                )
                        }
                    }
                }
            parseRoster(words)
        } finally {
            reader.close()
        }
    }
