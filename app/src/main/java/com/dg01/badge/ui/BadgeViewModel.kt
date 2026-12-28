package com.dg01.badge.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.dg01.badge.ble.Dg01BleManager
import com.dg01.badge.ble.PreflightMode
import com.dg01.badge.ble.ScannedBadge
import com.dg01.badge.ble.UploadOptions
import com.dg01.badge.ble.UploadProtocol
import com.dg01.badge.imaging.AnimationProcessor
import com.dg01.badge.imaging.BadgeEncodingFormat
import com.dg01.badge.imaging.BadgeImageProcessor
import com.dg01.badge.imaging.CyberAnimStyle
import com.dg01.badge.imaging.ImageScaleMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class StudioSourceMode(val label: String) {
    NAME_BADGE("Name Badge"),
    ANIMATION("Animation"),
    PHOTO("Photo"),
    SOLID("Solid Test"),
    RAW_BIN("Raw .bin")
}

enum class AnimationInputKind(val label: String) {
    CYBER_LOOP("Cyber Loop"),
    GIF_OR_VIDEO("GIF / Video")
}

data class StudioUiState(
    val sourceMode: StudioSourceMode = StudioSourceMode.NAME_BADGE,
    val badgeTitle: String = "DG01",
    val badgeSubtitle: String = "@cyberbadge",
    val accentColorInt: Int = AndroidColor.rgb(56, 189, 248),
    val solidColorInt: Int = AndroidColor.rgb(255, 0, 0),
    val scaleMode: ImageScaleMode = ImageScaleMode.CENTER_CROP,
    val zoom: Float = 1f,
    val offsetX: Float = 0f,
    val offsetY: Float = 0f,
    val circularMask: Boolean = true,
    val encodingFormat: BadgeEncodingFormat = BadgeEncodingFormat.RU50_ETC2,
    val previewBitmap: Bitmap? = null,
    val animInputKind: AnimationInputKind = AnimationInputKind.CYBER_LOOP,
    val cyberAnimStyle: CyberAnimStyle = CyberAnimStyle.NEON_RING,
    val animFrames: List<Bitmap> = emptyList(),
    val animFps: Int = 8,
    val animMaxDurationSec: Float = 3f,
    val animSourceLabel: String? = null,
    val rawBinBytes: ByteArray? = null,
    val rawBinName: String? = null,
    val isEncoding: Boolean = false,
    val lastEncodedSize: Int? = null,
    val lastEncodeMs: Long? = null,
    val lastEncodeSummary: String? = null,
    val uploadOptions: UploadOptions = UploadOptions()
)

class BadgeViewModel(application: Application) : AndroidViewModel(application) {

    val ble = Dg01BleManager(application.applicationContext)

    private val _studio = MutableStateFlow(StudioUiState())
    val studio: StateFlow<StudioUiState> = _studio.asStateFlow()

    private var pickedPhotoBitmap: Bitmap? = null
    private var pickedAnimUri: Uri? = null

    init {
        regeneratePreview()
        // Automatically align target dimensions and BG02 JPEG profile when device reports dial info
        viewModelScope.launch {
            ble.deviceInfo.collect { info ->
                val dial = info.dialInfo
                val isBg02 = info.firmware.equals("V35922", ignoreCase = true) ||
                    info.hardware?.contains("V1.5", ignoreCase = true) == true ||
                    (dial != null && dial.width == 240 && dial.height == 240)

                if (dial != null && dial.width > 0 && dial.height > 0) {
                    val cur = _studio.value
                    val dimsChanged = cur.uploadOptions.width != dial.width || cur.uploadOptions.height != dial.height
                    val needsBg02Switch = isBg02 &&
                        cur.sourceMode != StudioSourceMode.RAW_BIN &&
                        cur.sourceMode != StudioSourceMode.ANIMATION &&
                        cur.uploadOptions.protocol != UploadProtocol.BG02_JPEG
                    if (dimsChanged || needsBg02Switch) {
                        _studio.update {
                            it.copy(
                                encodingFormat = if (needsBg02Switch) BadgeEncodingFormat.BG02_JPEG else it.encodingFormat,
                                uploadOptions = it.uploadOptions.copy(
                                    width = dial.width,
                                    height = dial.height,
                                    protocol = if (needsBg02Switch) UploadProtocol.BG02_JPEG else it.uploadOptions.protocol,
                                    preflight = if (needsBg02Switch) PreflightMode.NONE else it.uploadOptions.preflight
                                )
                            )
                        }
                        if (dimsChanged) regeneratePreview()
                    }
                }
            }
        }
    }

    // --- BLE Shortcuts ---
    fun startScan() = ble.startScan()
    fun stopScan() = ble.stopScan()
    fun connect(badge: ScannedBadge) = ble.connect(badge)
    fun disconnect() = ble.disconnect()
    fun refreshDeviceInfo() = ble.refreshDeviceInfo()
    fun syncTime() = ble.syncTime()
    fun findBadge() = ble.findBadge()
    fun readDialDimensions() = ble.readDialDimensions()
    fun queryInfoKeys() = ble.queryInfoKeys()
    fun pollStatus(file34: Boolean) = ble.pollStatus(file34)
    fun clearLogs() = ble.clearLogs()
    fun cancelUpload() = ble.cancelUpload()

    // --- Studio State Updates ---

    fun setSourceMode(mode: StudioSourceMode) {
        _studio.update {
            val nextProtocol = when (mode) {
                StudioSourceMode.ANIMATION -> UploadProtocol.BG02_AVI
                else -> if (it.uploadOptions.protocol == UploadProtocol.BG02_AVI) {
                    if (it.encodingFormat == BadgeEncodingFormat.BG02_JPEG) UploadProtocol.BG02_JPEG else UploadProtocol.DIAL_31
                } else {
                    it.uploadOptions.protocol
                }
            }
            it.copy(
                sourceMode = mode,
                encodingFormat = if (mode == StudioSourceMode.RAW_BIN) {
                    BadgeEncodingFormat.RAW_BIN
                } else if (it.encodingFormat == BadgeEncodingFormat.RAW_BIN) {
                    BadgeEncodingFormat.BG02_JPEG
                } else {
                    it.encodingFormat
                },
                uploadOptions = it.uploadOptions.copy(protocol = nextProtocol)
            )
        }
        regeneratePreview()
    }

    fun setAnimationInputKind(kind: AnimationInputKind) {
        _studio.update { it.copy(animInputKind = kind) }
        regeneratePreview()
    }

    fun setCyberAnimStyle(style: CyberAnimStyle) {
        _studio.update { it.copy(cyberAnimStyle = style, animInputKind = AnimationInputKind.CYBER_LOOP) }
        regeneratePreview()
    }

    fun setAnimFps(fps: Int) {
        _studio.update { it.copy(animFps = fps.coerceIn(2, 15)) }
        if (_studio.value.animInputKind == AnimationInputKind.GIF_OR_VIDEO && pickedAnimUri != null) {
            reloadPickedAnimation()
        }
    }

    fun setAnimDuration(sec: Float) {
        _studio.update { it.copy(animMaxDurationSec = sec.coerceIn(1f, 6f)) }
        if (_studio.value.animInputKind == AnimationInputKind.GIF_OR_VIDEO && pickedAnimUri != null) {
            reloadPickedAnimation()
        }
    }

    fun onAnimationMediaSelected(uri: Uri) {
        pickedAnimUri = uri
        _studio.update {
            it.copy(
                sourceMode = StudioSourceMode.ANIMATION,
                animInputKind = AnimationInputKind.GIF_OR_VIDEO,
                animSourceLabel = uri.lastPathSegment ?: "media",
                uploadOptions = it.uploadOptions.copy(protocol = UploadProtocol.BG02_AVI)
            )
        }
        reloadPickedAnimation()
    }

    private fun reloadPickedAnimation() {
        val uri = pickedAnimUri ?: return
        val state = _studio.value
        val w = state.uploadOptions.width.coerceIn(64, 512)
        val h = state.uploadOptions.height.coerceIn(64, 512)
        viewModelScope.launch(Dispatchers.IO) {
            _studio.update { it.copy(isEncoding = true) }
            val frames = AnimationProcessor.extractFramesFromUri(
                context = getApplication(),
                uri = uri,
                targetWidth = w,
                targetHeight = h,
                fps = state.animFps,
                maxDurationSec = state.animMaxDurationSec,
                scaleMode = state.scaleMode
            )
            _studio.update {
                it.copy(
                    isEncoding = false,
                    animFrames = frames,
                    previewBitmap = frames.firstOrNull() ?: it.previewBitmap
                )
            }
        }
    }

    fun updateNameBadge(title: String? = null, subtitle: String? = null, accentColor: Int? = null) {
        _studio.update {
            it.copy(
                badgeTitle = title ?: it.badgeTitle,
                badgeSubtitle = subtitle ?: it.badgeSubtitle,
                accentColorInt = accentColor ?: it.accentColorInt
            )
        }
        regeneratePreview()
    }

    fun updateSolidColor(colorInt: Int) {
        _studio.update { it.copy(solidColorInt = colorInt) }
        regeneratePreview()
    }

    fun updatePhotoTransform(
        scaleMode: ImageScaleMode? = null,
        zoom: Float? = null,
        offsetX: Float? = null,
        offsetY: Float? = null,
        circularMask: Boolean? = null
    ) {
        _studio.update {
            it.copy(
                scaleMode = scaleMode ?: it.scaleMode,
                zoom = zoom ?: it.zoom,
                offsetX = offsetX ?: it.offsetX,
                offsetY = offsetY ?: it.offsetY,
                circularMask = circularMask ?: it.circularMask
            )
        }
        regeneratePreview()
    }

    fun setEncodingFormat(format: BadgeEncodingFormat) {
        _studio.update {
            it.copy(
                encodingFormat = format,
                uploadOptions = if (format == BadgeEncodingFormat.BG02_JPEG) {
                    it.uploadOptions.copy(protocol = UploadProtocol.BG02_JPEG, preflight = PreflightMode.NONE)
                } else if (it.uploadOptions.protocol == UploadProtocol.BG02_JPEG) {
                    it.uploadOptions.copy(protocol = UploadProtocol.DIAL_31)
                } else {
                    it.uploadOptions
                }
            )
        }
    }

    fun updateUploadOptions(transform: (UploadOptions) -> UploadOptions) {
        _studio.update { it.copy(uploadOptions = transform(it.uploadOptions)) }
    }

    fun onPhotoSelected(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            val bmp = BadgeImageProcessor.loadBitmapFromUri(getApplication(), uri)
            if (bmp != null) {
                pickedPhotoBitmap = bmp
                _studio.update {
                    it.copy(
                        sourceMode = StudioSourceMode.PHOTO,
                        zoom = 1f,
                        offsetX = 0f,
                        offsetY = 0f
                    )
                }
                regeneratePreview()
            }
        }
    }

    fun onRawBinSelected(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            val bytes = BadgeImageProcessor.readRawBytesFromUri(getApplication(), uri)
            if (bytes != null) {
                _studio.update {
                    it.copy(
                        sourceMode = StudioSourceMode.RAW_BIN,
                        encodingFormat = BadgeEncodingFormat.RAW_BIN,
                        rawBinBytes = bytes,
                        rawBinName = uri.lastPathSegment ?: "custom.bin",
                        lastEncodedSize = bytes.size
                    )
                }
            }
        }
    }

    fun regeneratePreview() {
        val state = _studio.value
        val w = state.uploadOptions.width.coerceIn(64, 512)
        val h = state.uploadOptions.height.coerceIn(64, 512)
        viewModelScope.launch(Dispatchers.Default) {
            val bmp = when (state.sourceMode) {
                StudioSourceMode.NAME_BADGE -> BadgeImageProcessor.generateCyberNameBadge(
                    title = state.badgeTitle,
                    subtitle = state.badgeSubtitle,
                    accentColor = state.accentColorInt,
                    width = w,
                    height = h
                )
                StudioSourceMode.ANIMATION -> {
                    if (state.animInputKind == AnimationInputKind.CYBER_LOOP || pickedAnimUri == null) {
                        val frames = AnimationProcessor.generateCyberAnimationFrames(
                            title = state.badgeTitle,
                            subtitle = state.badgeSubtitle,
                            animStyle = state.cyberAnimStyle,
                            accentColor = state.accentColorInt,
                            width = w,
                            height = h,
                            frameCount = 16
                        )
                        _studio.update { it.copy(animFrames = frames, previewBitmap = frames.firstOrNull()) }
                        return@launch
                    } else {
                        state.animFrames.firstOrNull()
                    }
                }
                StudioSourceMode.PHOTO -> {
                    val src = pickedPhotoBitmap
                    if (src != null) {
                        BadgeImageProcessor.renderToBadgeCanvas(
                            source = src,
                            targetWidth = w,
                            targetHeight = h,
                            scaleMode = state.scaleMode,
                            zoom = state.zoom,
                            offsetXFraction = state.offsetX,
                            offsetYFraction = state.offsetY,
                            circularMask = state.circularMask
                        )
                    } else {
                        BadgeImageProcessor.generateCyberNameBadge(
                            title = "PICK PHOTO",
                            subtitle = "${w}×${h} IPS",
                            accentColor = state.accentColorInt,
                            width = w,
                            height = h
                        )
                    }
                }
                StudioSourceMode.SOLID -> BadgeImageProcessor.generateSolidBitmap(
                    color = state.solidColorInt,
                    width = w,
                    height = h
                )
                StudioSourceMode.RAW_BIN -> BadgeImageProcessor.generateCyberNameBadge(
                    title = "RAW BIN",
                    subtitle = state.rawBinBytes?.let { "${it.size} bytes" } ?: "Select .bin",
                    accentColor = AndroidColor.rgb(167, 139, 250),
                    width = w,
                    height = h
                )
            }
            _studio.update { it.copy(previewBitmap = bmp) }
        }
    }

    fun encodeAndUpload() {
        val state = _studio.value
        viewModelScope.launch {
            _studio.update { it.copy(isEncoding = true) }
            val start = System.currentTimeMillis()
            var summary: String? = null
            var effectiveOptions = state.uploadOptions

            val payload: ByteArray? = withContext(Dispatchers.Default) {
                when {
                    state.sourceMode == StudioSourceMode.ANIMATION -> {
                        val frames = state.animFrames
                        if (frames.isEmpty()) return@withContext null
                        val freeBytes = ble.deviceInfo.value.freeStorageBytes
                        val budget = if (freeBytes != null && freeBytes > 24_000L) {
                            (freeBytes - 16_384L).coerceAtMost(450_000L).toInt()
                        } else {
                            320_000
                        }
                        val encoded = AnimationProcessor.encodeFramesToBg02Avi(
                            frames = frames,
                            fps = state.animFps,
                            maxTotalBytes = budget
                        )
                        summary = "${encoded.frameCount} frames @ ${encoded.fps} FPS (Q${encoded.jpegQuality})"
                        effectiveOptions = state.uploadOptions.copy(protocol = UploadProtocol.BG02_AVI)
                        encoded.wirePayload
                    }
                    state.sourceMode == StudioSourceMode.RAW_BIN || state.encodingFormat == BadgeEncodingFormat.RAW_BIN -> {
                        state.rawBinBytes
                    }
                    else -> {
                        val bmp = state.previewBitmap ?: return@withContext null
                        BadgeImageProcessor.encodeBitmap(bmp, state.encodingFormat)
                    }
                }
            }
            val elapsed = System.currentTimeMillis() - start
            _studio.update {
                it.copy(
                    isEncoding = false,
                    lastEncodedSize = payload?.size,
                    lastEncodeMs = elapsed,
                    lastEncodeSummary = summary
                )
            }
            if (payload != null && payload.isNotEmpty()) {
                ble.uploadPayload(payload, effectiveOptions)
            }
        }
    }

    fun probeDialStart() {
        val state = _studio.value
        val estSize = state.lastEncodedSize ?: (state.uploadOptions.width * state.uploadOptions.height * 2)
        ble.probeDialStart(estSize, state.uploadOptions)
    }

    override fun onCleared() {
        super.onCleared()
        ble.stopScan()
        ble.disconnect()
    }
}
