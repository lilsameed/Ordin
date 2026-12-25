package com.example.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas as AndroidCanvas
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.AppRadius
import com.example.ui.theme.AppTheme
import com.example.ui.theme.CropCanvasBg
import com.example.ui.theme.CropCanvasContent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private const val MIN_ZOOM = 1f
private const val MAX_ZOOM = 4f
private const val OUTPUT_SIZE_PX = 512
private const val MAX_DECODE_DIM = 1600

/**
 * Pure helper that clamps pan offsets so the zoomed bitmap always covers the circular crop frame.
 */
internal fun clampCropOffset(
    offset: Offset,
    imageWidth: Float,
    imageHeight: Float,
    cropDiameter: Float,
    scale: Float
): Offset {
    if (imageWidth <= 0f || imageHeight <= 0f || cropDiameter <= 0f) return Offset.Zero
    val baseScale = max(cropDiameter / imageWidth, cropDiameter / imageHeight)
    val drawnWidth = imageWidth * baseScale * scale
    val drawnHeight = imageHeight * baseScale * scale
    val maxPanX = max(0f, (drawnWidth - cropDiameter) / 2f)
    val maxPanY = max(0f, (drawnHeight - cropDiameter) / 2f)
    return Offset(
        x = offset.x.coerceIn(-maxPanX, maxPanX),
        y = offset.y.coerceIn(-maxPanY, maxPanY)
    )
}

/**
 * Full-screen interactive crop screen rendered inside a Scaffold (not a Dialog)
 * so system bar insets always keep the Cancel and Save photo buttons fully visible.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfilePhotoCropDialog(
    sourceUri: Uri,
    onCancel: () -> Unit,
    onCropped: (Uri) -> Unit
) {
    BackHandler(enabled = true) { onCancel() }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val colors = AppTheme.colors

    var sourceBitmap by remember(sourceUri) { mutableStateOf<Bitmap?>(null) }
    var loadError by remember(sourceUri) { mutableStateOf<String?>(null) }
    var isSaving by remember { mutableStateOf(false) }

    var scale by remember(sourceUri) { mutableFloatStateOf(1f) }
    var offset by remember(sourceUri) { mutableStateOf(Offset.Zero) }
    var viewportSize by remember { mutableStateOf(IntSize.Zero) }

    LaunchedEffect(sourceUri) {
        loadError = null
        val decoded = withContext(Dispatchers.IO) {
            decodeOrientedBitmap(context, sourceUri, MAX_DECODE_DIM)
        }
        if (decoded == null) {
            loadError = "Could not load this image. Please choose a different photo."
        } else {
            sourceBitmap = decoded
        }
    }

    DisposableEffect(sourceBitmap) {
        val current = sourceBitmap
        onDispose {
            if (current != null && !current.isRecycled) {
                current.recycle()
            }
        }
    }

    val cropDiameterPx = remember(viewportSize) {
        val minDim = min(viewportSize.width, viewportSize.height).toFloat()
        if (minDim > 0f) minDim * 0.80f else 0f
    }

    fun updateScaleAndClamp(newScale: Float) {
        val bmp = sourceBitmap ?: return
        val clampedScale = newScale.coerceIn(MIN_ZOOM, MAX_ZOOM)
        scale = clampedScale
        offset = clampCropOffset(
            offset = offset,
            imageWidth = bmp.width.toFloat(),
            imageHeight = bmp.height.toFloat(),
            cropDiameter = cropDiameterPx,
            scale = clampedScale
        )
    }

    fun commitCrop() {
        val bmp = sourceBitmap ?: return
        if (cropDiameterPx <= 0f || isSaving) return
        isSaving = true
        scope.launch {
            val outUri = withContext(Dispatchers.IO) {
                saveCroppedSquareJpeg(
                    context = context,
                    bitmap = bmp,
                    cropDiameterPx = cropDiameterPx,
                    scale = scale,
                    offset = offset,
                    outputSizePx = OUTPUT_SIZE_PX
                )
            }
            isSaving = false
            if (outUri != null) {
                onCropped(outUri)
            } else {
                loadError = "Could not save the cropped photo. Please try again."
            }
        }
    }

    Scaffold(
        containerColor = colors.bg,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "Adjust photo",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = colors.text
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onCancel,
                        enabled = !isSaving,
                        modifier = Modifier.testTag("photo_crop_cancel_button")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = "Cancel photo edit",
                            tint = colors.text,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                },
                actions = {
                    TextButton(
                        onClick = {
                            scale = 1f
                            offset = Offset.Zero
                        },
                        enabled = !isSaving && sourceBitmap != null && (scale != 1f || offset != Offset.Zero),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("photo_crop_reset_button")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Reset")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = colors.bg)
            )
        },
        bottomBar = {
            Surface(
                color = colors.bg,
                tonalElevation = 0.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "Pinch to zoom or drag to reposition",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.muted
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        IconButton(
                            onClick = { updateScaleAndClamp(scale - 0.25f) },
                            enabled = sourceBitmap != null && !isSaving && scale > MIN_ZOOM,
                            modifier = Modifier.testTag("photo_crop_zoom_out_button")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Remove,
                                contentDescription = "Zoom out",
                                tint = colors.text,
                                modifier = Modifier.size(22.dp)
                            )
                        }

                        Slider(
                            value = scale,
                            onValueChange = { updateScaleAndClamp(it) },
                            valueRange = MIN_ZOOM..MAX_ZOOM,
                            enabled = sourceBitmap != null && !isSaving,
                            colors = SliderDefaults.colors(
                                thumbColor = colors.primary,
                                activeTrackColor = colors.primary,
                                inactiveTrackColor = colors.line
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("photo_crop_zoom_slider")
                        )

                        IconButton(
                            onClick = { updateScaleAndClamp(scale + 0.25f) },
                            enabled = sourceBitmap != null && !isSaving && scale < MAX_ZOOM,
                            modifier = Modifier.testTag("photo_crop_zoom_in_button")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Add,
                                contentDescription = "Zoom in",
                                tint = colors.text,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = onCancel,
                            enabled = !isSaving,
                            shape = RoundedCornerShape(AppRadius.input),
                            border = BorderStroke(1.dp, colors.outlineBorder),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 50.dp)
                        ) {
                            Text("Cancel", color = colors.text)
                        }

                        Button(
                            onClick = ::commitCrop,
                            enabled = sourceBitmap != null && !isSaving && loadError == null,
                            shape = RoundedCornerShape(AppRadius.input),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = colors.primary,
                                contentColor = colors.onPrimary,
                                disabledContainerColor = colors.surface2,
                                disabledContentColor = colors.disabled
                            ),
                            modifier = Modifier
                                .weight(1.4f)
                                .heightIn(min = 50.dp)
                                .testTag("photo_crop_save_button")
                        ) {
                            if (isSaving) {
                                CircularProgressIndicator(
                                    color = colors.onPrimary,
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Saving...", fontSize = 14.sp)
                            } else {
                                Text("Save photo", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }
        },
        modifier = Modifier
            .fillMaxSize()
            .testTag("photo_crop_dialog")
    ) { paddingValues ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .background(CropCanvasBg)
                .clipToBounds()
                .onSizeChanged { viewportSize = it }
                .pointerInput(sourceBitmap, cropDiameterPx) {
                    val bmp = sourceBitmap ?: return@pointerInput
                    detectTransformGestures { _, pan, zoom, _ ->
                        val nextScale = (scale * zoom).coerceIn(MIN_ZOOM, MAX_ZOOM)
                        val nextOffset = clampCropOffset(
                            offset = offset + pan,
                            imageWidth = bmp.width.toFloat(),
                            imageHeight = bmp.height.toFloat(),
                            cropDiameter = cropDiameterPx,
                            scale = nextScale
                        )
                        scale = nextScale
                        offset = nextOffset
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            val bmp = sourceBitmap
            val imageBitmap = remember(bmp) { bmp?.asImageBitmap() }

            when {
                loadError != null -> {
                    Text(
                        text = loadError!!,
                        style = MaterialTheme.typography.bodyMedium,
                        color = CropCanvasContent,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(24.dp)
                    )
                }
                imageBitmap == null || bmp == null -> {
                    CircularProgressIndicator(
                        color = CropCanvasContent,
                        strokeWidth = 2.5.dp
                    )
                }
                else -> {
                    val scrimColor = CropCanvasBg.copy(alpha = 0.62f)
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val diameter = min(size.width, size.height) * 0.80f
                        val baseScale = max(
                            diameter / bmp.width.toFloat(),
                            diameter / bmp.height.toFloat()
                        )
                        val drawnW = bmp.width * baseScale * scale
                        val drawnH = bmp.height * baseScale * scale
                        val topLeftX = (size.width - drawnW) / 2f + offset.x
                        val topLeftY = (size.height - drawnH) / 2f + offset.y

                        drawImage(
                            image = imageBitmap,
                            dstOffset = IntOffset(topLeftX.roundToInt(), topLeftY.roundToInt()),
                            dstSize = IntSize(drawnW.roundToInt(), drawnH.roundToInt())
                        )

                        val ovalLeft = (size.width - diameter) / 2f
                        val ovalTop = (size.height - diameter) / 2f
                        val overlayPath = Path().apply {
                            fillType = PathFillType.EvenOdd
                            addRect(Rect(0f, 0f, size.width, size.height))
                            addOval(
                                Rect(
                                    offset = Offset(ovalLeft, ovalTop),
                                    size = Size(diameter, diameter)
                                )
                            )
                        }
                        drawPath(path = overlayPath, color = scrimColor)

                        drawCircle(
                            color = CropCanvasContent.copy(alpha = 0.9f),
                            radius = diameter / 2f,
                            center = Offset(size.width / 2f, size.height / 2f),
                            style = Stroke(width = 2.dp.toPx())
                        )
                    }
                }
            }
        }
    }
}

private fun decodeOrientedBitmap(
    context: Context,
    uri: Uri,
    maxDimension: Int
): Bitmap? {
    return try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val source = ImageDecoder.createSource(context.contentResolver, uri)
            ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val longest = max(info.size.width, info.size.height)
                if (longest > maxDimension) {
                    val ratio = maxDimension.toFloat() / longest.toFloat()
                    decoder.setTargetSize(
                        max(1, (info.size.width * ratio).roundToInt()),
                        max(1, (info.size.height * ratio).roundToInt())
                    )
                }
            }
        } else {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, bounds)
            }
            var sampleSize = 1
            while (max(bounds.outWidth, bounds.outHeight) / sampleSize > maxDimension) {
                sampleSize *= 2
            }
            val options = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val decoded = context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, options)
            } ?: return null

            val orientation = context.contentResolver.openInputStream(uri)?.use { stream ->
                ExifInterface(stream).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )
            } ?: ExifInterface.ORIENTATION_NORMAL
            applyExifOrientation(decoded, orientation)
        }
    } catch (_: Exception) {
        null
    }
}

private fun applyExifOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
    val matrix = Matrix()
    when (orientation) {
        ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
        ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
        ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
        ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
        else -> return bitmap
    }
    return try {
        val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        if (rotated != bitmap) bitmap.recycle()
        rotated
    } catch (_: Exception) {
        bitmap
    }
}

private fun saveCroppedSquareJpeg(
    context: Context,
    bitmap: Bitmap,
    cropDiameterPx: Float,
    scale: Float,
    offset: Offset,
    outputSizePx: Int
): Uri? {
    return try {
        val bmpW = bitmap.width.toFloat()
        val bmpH = bitmap.height.toFloat()
        val baseScale = max(cropDiameterPx / bmpW, cropDiameterPx / bmpH)
        val totalScale = baseScale * scale

        val drawnW = bmpW * totalScale
        val drawnH = bmpH * totalScale

        val imgLeftInFrame = -drawnW / 2f + offset.x
        val imgTopInFrame = -drawnH / 2f + offset.y
        val frameLeft = -cropDiameterPx / 2f
        val frameTop = -cropDiameterPx / 2f

        val srcLeft = ((frameLeft - imgLeftInFrame) / totalScale).coerceIn(0f, bmpW)
        val srcTop = ((frameTop - imgTopInFrame) / totalScale).coerceIn(0f, bmpH)
        val srcSize = (cropDiameterPx / totalScale)
        val srcRight = (srcLeft + srcSize).coerceIn(srcLeft + 1f, bmpW)
        val srcBottom = (srcTop + srcSize).coerceIn(srcTop + 1f, bmpH)

        val output = Bitmap.createBitmap(outputSizePx, outputSizePx, Bitmap.Config.ARGB_8888)
        val canvas = AndroidCanvas(output)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val srcRect = android.graphics.Rect(
            srcLeft.roundToInt(),
            srcTop.roundToInt(),
            srcRight.roundToInt(),
            srcBottom.roundToInt()
        )
        val dstRect = RectF(0f, 0f, outputSizePx.toFloat(), outputSizePx.toFloat())
        canvas.drawBitmap(bitmap, srcRect, dstRect, paint)

        val tempFile = File(context.cacheDir, "cropped_avatar_${System.currentTimeMillis()}.jpg")
        FileOutputStream(tempFile).use { stream ->
            output.compress(Bitmap.CompressFormat.JPEG, 92, stream)
        }
        output.recycle()
        Uri.fromFile(tempFile)
    } catch (_: Exception) {
        null
    }
}
