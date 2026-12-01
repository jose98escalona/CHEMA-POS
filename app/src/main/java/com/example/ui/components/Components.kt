package com.example.ui.components

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.ParcelFileDescriptor
import android.util.Base64
import android.view.ViewGroup
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ManageSearch
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.R
import com.example.data.local.ChemaPrefsState
import com.example.data.model.BusinessProfileEntity
import com.example.data.model.PaymentMethodType
import com.example.data.model.PaymentSplit
import com.example.data.model.PosTransactionEntity
import com.example.data.model.ProductEntity
import com.example.data.model.TransactionType
import com.example.data.model.isManualCreditTransaction
import com.example.data.model.roundBs
import com.example.data.model.roundUsd2
import com.example.data.service.BcvService
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.util.ExcelHelper
import com.example.util.PdfGenerator
import com.example.util.ShareHelper
import com.example.util.TicketPaperSize
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.common.InputImage
import java.io.File
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.roundToLong

data class ChemaSafeScreenBounds(
    val fullHeight: Dp = 0.dp,
    val safePadding: PaddingValues = PaddingValues(0.dp)
)

val LocalChemaSafeScreenBounds = compositionLocalOf { ChemaSafeScreenBounds() }

@Composable
fun ChemaModalDialog(
    onDismissRequest: () -> Unit,
    fillMaxHeight: Boolean = true,
    maxWidth: Dp = 640.dp,
    maxHeight: Dp = Dp.Unspecified,
    content: @Composable ColumnScope.() -> Unit
) {
    val layoutDir = LocalLayoutDirection.current
    val activityBounds = LocalChemaSafeScreenBounds.current
    val activitySafeTop = activityBounds.safePadding.calculateTopPadding()
    val activitySafeBottom = activityBounds.safePadding.calculateBottomPadding()
    val activitySafeStart = activityBounds.safePadding.calculateStartPadding(layoutDir)
    val activitySafeEnd = activityBounds.safePadding.calculateEndPadding(layoutDir)

    Dialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = true
        )
    ) {
        val dialogSafePadding = WindowInsets.safeDrawing.asPaddingValues()
        BoxWithConstraints(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            val dialogWindowHeight = this.maxHeight
            val hasActivityMeasure = activityBounds.fullHeight > 0.dp
            val bothExcludedByOs = hasActivityMeasure &&
                (activitySafeTop + activitySafeBottom) > 0.dp &&
                dialogWindowHeight <= (activityBounds.fullHeight - activitySafeTop - activitySafeBottom + 8.dp)
            val topExcludedByOs = hasActivityMeasure &&
                activitySafeTop > 0.dp &&
                dialogWindowHeight <= (activityBounds.fullHeight - activitySafeTop + 8.dp)

            val extraTop = if (bothExcludedByOs || topExcludedByOs) {
                dialogSafePadding.calculateTopPadding()
            } else {
                maxOf(dialogSafePadding.calculateTopPadding(), activitySafeTop)
            }
            val extraBottom = if (bothExcludedByOs) {
                dialogSafePadding.calculateBottomPadding()
            } else {
                maxOf(dialogSafePadding.calculateBottomPadding(), activitySafeBottom)
            }
            val extraStart = if (bothExcludedByOs) {
                dialogSafePadding.calculateStartPadding(layoutDir)
            } else {
                maxOf(dialogSafePadding.calculateStartPadding(layoutDir), activitySafeStart)
            }
            val extraEnd = if (bothExcludedByOs) {
                dialogSafePadding.calculateEndPadding(layoutDir)
            } else {
                maxOf(dialogSafePadding.calculateEndPadding(layoutDir), activitySafeEnd)
            }

            val availableHeight = (dialogWindowHeight - extraTop - extraBottom - 24.dp).coerceAtLeast(220.dp)
            val effectiveMaxHeight = if (maxHeight != Dp.Unspecified) {
                minOf(maxHeight, availableHeight)
            } else {
                availableHeight
            }

            Surface(
                modifier = Modifier
                    .padding(
                        start = extraStart + 12.dp,
                        top = extraTop + 12.dp,
                        end = extraEnd + 12.dp,
                        bottom = extraBottom + 12.dp
                    )
                    .fillMaxWidth()
                    .widthIn(max = maxWidth)
                    .then(
                        if (fillMaxHeight) {
                            Modifier.height(effectiveMaxHeight)
                        } else {
                            Modifier.heightIn(max = effectiveMaxHeight)
                        }
                    ),
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 4.dp
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(if (fillMaxHeight) Modifier.fillMaxHeight() else Modifier)
                        .padding(16.dp),
                    content = content
                )
            }
        }
    }
}

fun fmtUsd(value: Double): String = "$${String.format(Locale.US, "%.2f", value)}"
fun fmtBs(bs: Long): String = "$bs Bs"
fun fmtBsExact(bs: Double): String {
    val rounded = bs.roundToLong()
    return if (abs(bs - rounded.toDouble()) < 0.005) "$rounded Bs"
    else "${String.format(Locale.US, "%.2f", bs)} Bs"
}
fun fmtQty(q: Double, byWeight: Boolean): String =
    if (byWeight) "${String.format(Locale.US, "%.3f", q)} kg"
    else if (q % 1.0 == 0.0) q.toLong().toString()
    else String.format(Locale.US, "%.2f", q)

@Composable
fun ChemaTopHeader(
    business: BusinessProfileEntity?,
    prefs: ChemaPrefsState,
    isOnline: Boolean,
    isBcvSyncing: Boolean,
    onEditBcvClick: () -> Unit,
    onSyncBcvClick: () -> Unit,
    onOpenSalesSearchClick: () -> Unit,
    onOpenSettingsClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val logoBitmap = remember(business?.logoBase64) {
        business?.logoBase64?.let { b64 ->
            runCatching {
                val bytes = Base64.decode(b64, Base64.DEFAULT)
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
            }.getOrNull()
        }
    }

    Surface(
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 2.dp,
        shadowElevation = 2.dp,
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .statusBarsPadding()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (logoBitmap != null) {
                    Image(
                        bitmap = logoBitmap,
                        contentDescription = "Logo ${business?.name}",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(10.dp))
                    )
                } else {
                    Image(
                        painter = painterResource(id = R.drawable.ic_chema_logo),
                        contentDescription = "CHEMA POS Logo",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f), RoundedCornerShape(10.dp))
                    )
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = business?.name ?: "CHEMA POS",
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (business != null) "${business.rif} • ${business.businessType}" else "Configura tu comercio",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                FilledTonalButton(
                    onClick = onOpenSalesSearchClick,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    modifier = Modifier.testTag("open_sales_search_button")
                ) {
                    Icon(Icons.AutoMirrored.Filled.ManageSearch, contentDescription = "Buscar Ventas", modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Ventas", fontSize = 12.sp)
                }

                IconButton(
                    onClick = onOpenSettingsClick,
                    modifier = Modifier.testTag("open_settings_button")
                ) {
                    Icon(Icons.Outlined.Settings, contentDescription = "Ajustes y Empresas")
                }
            }

            // BCV Rate Strip
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = if (isOnline) Icons.Filled.CurrencyExchange else Icons.Filled.CloudOff,
                        contentDescription = null,
                        tint = if (isOnline) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(18.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "BCV: ${BcvService.formatRate(prefs.bcvRate)} Bs/$",
                                fontFamily = JetBrainsMonoFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            if (prefs.bcvManual) {
                                Badge(containerColor = MaterialTheme.colorScheme.secondaryContainer) {
                                    Text("Tasa Manual", color = MaterialTheme.colorScheme.onSecondaryContainer, fontSize = 10.sp)
                                }
                            } else if (!isOnline) {
                                Badge(containerColor = MaterialTheme.colorScheme.secondaryContainer) {
                                    Text("Offline • Última tasa BCV", color = MaterialTheme.colorScheme.onSecondaryContainer, fontSize = 10.sp)
                                }
                            }
                        }
                        Text(
                            text = "Última sinc. BCV: ${prefs.bcvUpdatedAtText}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(
                        onClick = onEditBcvClick,
                        modifier = Modifier.size(36.dp).testTag("edit_bcv_button")
                    ) {
                        Icon(Icons.Outlined.Edit, contentDescription = "Editar tasa manual", modifier = Modifier.size(18.dp))
                    }
                    if (isBcvSyncing) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    } else {
                        IconButton(
                            onClick = onSyncBcvClick,
                            modifier = Modifier.size(36.dp).testTag("sync_bcv_button")
                        ) {
                            Icon(Icons.Filled.Sync, contentDescription = "Sincronizar BCV", modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun BcvEditDialog(
    currentRate: Double,
    onDismiss: () -> Unit,
    onConfirm: (Double) -> Unit
) {
    var rateText by remember { mutableStateOf(BcvService.formatRate(currentRate)) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Editar Tasa BCV Manual") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Los precios en Bs se recalcularán automáticamente redondeados a enteros.",
                    style = MaterialTheme.typography.bodyMedium
                )
                OutlinedTextField(
                    value = rateText,
                    onValueChange = { rateText = it },
                    label = { Text("Tasa Bs por 1 USD") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("manual_bcv_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val parsed = rateText.replace(",", ".").toDoubleOrNull()
                    if (parsed != null && parsed > 0.0) {
                        onConfirm(parsed)
                        onDismiss()
                    }
                },
                modifier = Modifier.testTag("save_bcv_button")
            ) { Text("Aplicar Tasa") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancelar") }
        }
    )
}

@Composable
fun AdminPinDialog(
    actionTitle: String,
    verifyPin: (String) -> Boolean,
    onDismiss: () -> Unit,
    onAuthorized: () -> Unit,
    onAuthorizedPin: ((String) -> Unit)? = null
) {
    var pin by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Filled.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.secondary) },
        title = { Text("Autorización Administrador") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(actionTitle, style = MaterialTheme.typography.bodyMedium)
                OutlinedTextField(
                    value = pin,
                    onValueChange = { if (it.length <= 8) { pin = it; errorMsg = null } },
                    label = { Text("PIN de Administrador (4 dígitos)") },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    singleLine = true,
                    isError = errorMsg != null,
                    supportingText = errorMsg?.let { { Text(it) } },
                    modifier = Modifier.fillMaxWidth().testTag("admin_pin_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (verifyPin(pin)) {
                        onAuthorizedPin?.invoke(pin)
                        onAuthorized()
                    } else {
                        errorMsg = "PIN incorrecto o sin rol Administrador"
                    }
                },
                modifier = Modifier.testTag("confirm_admin_pin_button")
            ) { Text("Autorizar") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancelar") }
        }
    )
}

@androidx.annotation.OptIn(ExperimentalGetImage::class)
@Composable
fun BarcodeScannerDialog(
    title: String = "Escanear Código de Barras",
    onDismiss: () -> Unit,
    onBarcodeDetected: (String) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val haptic = LocalHapticFeedback.current
    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        )
    }
    var manualFallback by remember { mutableStateOf("") }
    var detectedOnce by remember { mutableStateOf(false) }

    val permLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted -> hasCameraPermission = granted }

    LaunchedEffect(Unit) {
        if (!hasCameraPermission) permLauncher.launch(Manifest.permission.CAMERA)
    }

    ChemaModalDialog(
        onDismissRequest = onDismiss,
        fillMaxHeight = true
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(title, style = MaterialTheme.typography.titleLarge)
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Filled.Close, contentDescription = "Cerrar escáner")
                    }
                }

                if (hasCameraPermission) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color.Black),
                        contentAlignment = Alignment.Center
                    ) {
                        val cameraExecutor = remember { Executors.newSingleThreadExecutor() }
                        val scanner = remember { BarcodeScanning.getClient() }
                        val previewView = remember {
                            PreviewView(context).apply {
                                layoutParams = ViewGroup.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT
                                )
                            }
                        }

                        DisposableEffect(lifecycleOwner) {
                            val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
                            cameraProviderFuture.addListener({
                                val cameraProvider = runCatching { cameraProviderFuture.get() }.getOrNull() ?: return@addListener
                                val preview = Preview.Builder().build().also {
                                    it.surfaceProvider = previewView.surfaceProvider
                                }
                                val analysis = ImageAnalysis.Builder()
                                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                                    .build()

                                analysis.setAnalyzer(cameraExecutor) { imageProxy ->
                                    val mediaImage = imageProxy.image
                                    if (mediaImage != null && !detectedOnce) {
                                        val inputImage = InputImage.fromMediaImage(
                                            mediaImage,
                                            imageProxy.imageInfo.rotationDegrees
                                        )
                                        scanner.process(inputImage)
                                            .addOnSuccessListener { barcodes ->
                                                val code = barcodes.firstOrNull()?.rawValue
                                                if (!code.isNullOrBlank() && !detectedOnce) {
                                                    detectedOnce = true
                                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                    runCatching {
                                                        val tone = ToneGenerator(AudioManager.STREAM_MUSIC, 80)
                                                        tone.startTone(ToneGenerator.TONE_PROP_BEEP, 160)
                                                    }
                                                    onBarcodeDetected(code)
                                                }
                                            }
                                            .addOnCompleteListener { imageProxy.close() }
                                    } else {
                                        imageProxy.close()
                                    }
                                }

                                runCatching {
                                    cameraProvider.unbindAll()
                                    cameraProvider.bindToLifecycle(
                                        lifecycleOwner,
                                        CameraSelector.DEFAULT_BACK_CAMERA,
                                        preview,
                                        analysis
                                    )
                                }
                            }, ContextCompat.getMainExecutor(context))

                            onDispose {
                                runCatching { ProcessCameraProvider.getInstance(context).get().unbindAll() }
                                runCatching { scanner.close() }
                                runCatching { cameraExecutor.shutdown() }
                            }
                        }

                        AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())

                        Box(
                            modifier = Modifier
                                .size(220.dp, 130.dp)
                                .border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(14.dp))
                        )
                    }
                } else {
                    Box(
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(Icons.Outlined.CameraAlt, contentDescription = null, modifier = Modifier.size(48.dp))
                            Text("Permiso de cámara requerido para escanear códigos.")
                            Button(onClick = { permLauncher.launch(Manifest.permission.CAMERA) }) {
                                Text("Permitir Cámara")
                            }
                        }
                    }
                }

                // Manual barcode entry option
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = manualFallback,
                        onValueChange = { manualFallback = it },
                        label = { Text("O escribir código manual") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = {
                            if (manualFallback.isNotBlank()) onBarcodeDetected(manualFallback.trim())
                        }
                    ) { Text("Usar") }
                }
            }
        }
}

@Composable
fun ReceiptPreviewDialog(
    business: BusinessProfileEntity,
    tx: PosTransactionEntity,
    onDismiss: () -> Unit,
    customerPhone: String? = null,
    canSaveCustomerPhone: Boolean = false,
    onSaveCustomerPhone: ((String) -> Unit)? = null
) {
    val context = LocalContext.current
    var selectedPaper by remember { mutableStateOf(TicketPaperSize.MM_80) }
    var showPhonePrompt by remember { mutableStateOf(false) }

    ChemaModalDialog(
        onDismissRequest = onDismiss,
        fillMaxHeight = false
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column {
                        Text(
                            "Comprobante #${tx.controlNumber}${tx.suffix}",
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(business.name, style = MaterialTheme.typography.bodySmall)
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Filled.Close, contentDescription = "Cerrar comprobante")
                    }
                }

                HorizontalDivider()
                Text("Vendedor: ${tx.employeeName}", style = MaterialTheme.typography.bodyMedium)
                if (tx.customerName.isNotBlank()) {
                    Text("Cliente: ${tx.customerName} (${tx.customerDocId})", style = MaterialTheme.typography.bodyMedium)
                }
                Text("Tasa BCV: ${BcvService.formatRate(tx.bcvRate)} Bs/$", style = MaterialTheme.typography.bodySmall)

                tx.items.forEach { item ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            "${fmtQty(item.quantity, item.soldByWeight)} x ${item.description}",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f)
                        )
                        Text(fmtUsd(item.totalUsd), fontFamily = JetBrainsMonoFamily, fontSize = 12.sp)
                    }
                }

                if (tx.deliveryEnabled && tx.deliveryFeeUsd > 0) {
                    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                        Text("Delivery (${tx.deliveryAddress})", style = MaterialTheme.typography.bodySmall)
                        Text(fmtUsd(tx.deliveryFeeUsd), fontFamily = JetBrainsMonoFamily, fontSize = 12.sp)
                    }
                }
                if (tx.advanceAmountBs > 0) {
                    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                        Text("Avance Efectivo (+10%)", style = MaterialTheme.typography.bodySmall)
                        Text("${tx.advanceTotalBs.toLong()} Bs", fontFamily = JetBrainsMonoFamily, fontSize = 12.sp)
                    }
                }

                HorizontalDivider()
                if (tx.discountUsd > 0.005) {
                    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                        Text("Subtotal:", style = MaterialTheme.typography.bodySmall)
                        Text(fmtUsd(tx.subtotalUsd), fontFamily = JetBrainsMonoFamily, fontSize = 12.sp)
                    }
                    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                        Text(
                            "Descuento" + (if (tx.discountReason.isNotBlank()) " (${tx.discountReason})" else ""),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            "-${fmtUsd(tx.discountUsd)}",
                            fontFamily = JetBrainsMonoFamily,
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.tertiary
                        )
                    }
                    if (tx.discountAuthorizedByName.isNotBlank()) {
                        Text(
                            "Autorizado por: ${tx.discountAuthorizedByName} (${tx.discountAuthorizedByRole})",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                    Text("TOTAL:", style = MaterialTheme.typography.titleMedium)
                    Column(horizontalAlignment = Alignment.End) {
                        Text(fmtUsd(tx.totalUsd), fontFamily = JetBrainsMonoFamily, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                        Text(fmtBs(tx.totalBs), fontFamily = JetBrainsMonoFamily, color = MaterialTheme.colorScheme.primary)
                    }
                }

                if (tx.payments.isNotEmpty()) {
                    Text("Pagos:", style = MaterialTheme.typography.labelMedium)
                    tx.payments.forEach { p ->
                        val label = PaymentMethodType.fromRaw(p.method).label
                        val bankTxt = if (p.bank.isNotBlank()) " (${p.bank})" else ""
                        val refTxt = if (p.reference.isNotBlank()) " Ref:${p.reference}" else ""
                        Text("• $label$bankTxt: ${String.format(Locale.US, "%.2f", p.amountOriginal)} ${p.currency}$refTxt", style = MaterialTheme.typography.bodySmall)
                    }
                }

                if (tx.creditRemainingUsd > 0.005) {
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            "Saldo enviado a Crédito: ${fmtUsd(tx.creditRemainingUsd)}",
                            modifier = Modifier.padding(10.dp),
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                }
                if ((tx.txType == TransactionType.CREDIT_PAYMENT.name || isManualCreditTransaction(tx)) && tx.notes.isNotBlank()) {
                    val displayNote = if (isManualCreditTransaction(tx)) {
                        "Concepto: ${tx.notes.substringBefore(" | [").trim()}"
                    } else {
                        tx.notes
                    }
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            displayNote,
                            modifier = Modifier.padding(10.dp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }

                Text("Formato PDF:", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TicketPaperSize.entries.forEach { size ->
                        FilterChip(
                            selected = selectedPaper == size,
                            onClick = { selectedPaper = size },
                            label = { Text(size.label, fontSize = 11.sp) }
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            val msg = ShareHelper.buildWhatsAppReceipt(business, tx)
                            if (ShareHelper.hasValidWhatsAppPhone(customerPhone)) {
                                ShareHelper.shareWhatsAppText(context, msg, customerPhone)
                            } else if (tx.customerId.isNotBlank() || tx.customerName.isNotBlank()) {
                                showPhonePrompt = true
                            } else {
                                ShareHelper.shareWhatsAppText(context, msg, null)
                            }
                        },
                        modifier = Modifier.weight(1f).testTag("receipt_whatsapp_button")
                    ) {
                        Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("WhatsApp")
                    }
                    Button(
                        onClick = {
                            val file = PdfGenerator.generateTransactionTicketPdf(context, business, tx, selectedPaper)
                            ShareHelper.shareFile(context, file, "application/pdf", "Ticket #${tx.controlNumber}${tx.suffix}")
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Filled.PictureAsPdf, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("PDF")
                    }
                }
            }
    }

    if (showPhonePrompt) {
        WhatsAppPhonePromptDialog(
            customerName = tx.customerName.ifBlank { "Cliente" },
            initialPhone = customerPhone.orEmpty(),
            canSaveToCustomer = canSaveCustomerPhone && onSaveCustomerPhone != null,
            onDismiss = { showPhonePrompt = false },
            onSendWithPhone = { enteredPhone, saveToCustomer ->
                showPhonePrompt = false
                if (saveToCustomer && canSaveCustomerPhone) {
                    onSaveCustomerPhone?.invoke(enteredPhone)
                }
                val msg = ShareHelper.buildWhatsAppReceipt(business, tx)
                ShareHelper.shareWhatsAppText(context, msg, enteredPhone)
            },
            onShareWithoutPhone = {
                showPhonePrompt = false
                val msg = ShareHelper.buildWhatsAppReceipt(business, tx)
                ShareHelper.shareWhatsAppText(context, msg, null)
            }
        )
    }
}

@Composable
fun WhatsAppPhonePromptDialog(
    customerName: String,
    initialPhone: String = "",
    canSaveToCustomer: Boolean,
    onDismiss: () -> Unit,
    onSendWithPhone: (phone: String, saveToCustomer: Boolean) -> Unit,
    onShareWithoutPhone: () -> Unit
) {
    var phoneInput by remember(initialPhone) { mutableStateOf(initialPhone) }
    var saveToCustomer by remember(canSaveToCustomer) { mutableStateOf(canSaveToCustomer) }
    val formattedPreview = remember(phoneInput) { ShareHelper.formatWhatsAppPhone(phoneInput) }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Filled.PhoneAndroid, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
        title = { Text("Enviar por WhatsApp") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "${customerName.ifBlank { "El cliente" }} no tiene un teléfono WhatsApp válido registrado. Ingrésalo para abrir el chat directo:",
                    style = MaterialTheme.typography.bodySmall
                )
                OutlinedTextField(
                    value = phoneInput,
                    onValueChange = { phoneInput = it },
                    label = { Text("Teléfono / WhatsApp") },
                    placeholder = { Text("Ej. 0414-1234567 o +58 414 1234567") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("whatsapp_prompt_phone_input")
                )
                if (formattedPreview != null) {
                    Text(
                        "Chat directo: +$formattedPreview",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                } else if (phoneInput.isNotBlank()) {
                    Text(
                        "Ingresa al menos 10 dígitos válidos (ej. 04141234567).",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                if (canSaveToCustomer) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { saveToCustomer = !saveToCustomer }
                    ) {
                        Checkbox(checked = saveToCustomer, onCheckedChange = { saveToCustomer = it })
                        Text("Guardar número en ficha del cliente", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        },
        confirmButton = {
            Button(
                enabled = formattedPreview != null,
                onClick = { onSendWithPhone(phoneInput.trim(), saveToCustomer) },
                modifier = Modifier.testTag("whatsapp_prompt_send_button")
            ) {
                Text("Abrir WhatsApp")
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = onShareWithoutPhone) { Text("Compartir igual") }
                TextButton(onClick = onDismiss) { Text("Cancelar") }
            }
        }
    )
}

@Composable
fun HorizontalBarChart(
    items: List<Pair<String, Double>>,
    valueFormatter: (Double) -> String,
    barColor: Color,
    modifier: Modifier = Modifier
) {
    if (items.isEmpty()) {
        Text("Sin datos suficientes en este período.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    val maxVal = items.maxOf { it.second }.coerceAtLeast(0.01)
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items.forEach { (label, value) ->
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                    Text(label, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    Text(valueFormatter(value), fontFamily = JetBrainsMonoFamily, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(10.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth((value / maxVal).toFloat().coerceIn(0.03f, 1f))
                            .fillMaxHeight()
                            .clip(CircleShape)
                            .background(barColor)
                    )
                }
            }
        }
    }
}

@Composable
fun DonutDistributionChart(
    slices: List<Pair<String, Double>>,
    valueFormatter: (Double) -> String,
    modifier: Modifier = Modifier
) {
    if (slices.isEmpty()) {
        Text("Sin movimientos registrados.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    val palette = listOf(
        Color(0xFF047857),
        Color(0xFF0284C7),
        Color(0xFFD97706),
        Color(0xFF7C3AED),
        Color(0xFFDC2626),
        Color(0xFF0D9488)
    )
    val total = slices.sumOf { it.second }.coerceAtLeast(0.01)

    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Canvas(modifier = Modifier.size(130.dp)) {
            var startAngle = -90f
            val strokeW = 24.dp.toPx()
            slices.forEachIndexed { idx, (_, value) ->
                val sweep = ((value / total) * 360.0).toFloat()
                drawArc(
                    color = palette[idx % palette.size],
                    startAngle = startAngle,
                    sweepAngle = sweep,
                    useCenter = false,
                    topLeft = Offset(strokeW / 2, strokeW / 2),
                    size = Size(size.width - strokeW, size.height - strokeW),
                    style = Stroke(width = strokeW, cap = StrokeCap.Butt)
                )
                startAngle += sweep
            }
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            slices.forEachIndexed { idx, (label, value) ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(palette[idx % palette.size])
                    )
                    Text(
                        text = label,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = valueFormatter(value),
                        fontFamily = JetBrainsMonoFamily,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CustomerPriceListPdfDialog(
    business: BusinessProfileEntity,
    bcvRate: Double,
    products: List<ProductEntity>,
    onDismiss: () -> Unit,
    onNotify: (String) -> Unit
) {
    val context = LocalContext.current
    var inStockOnly by remember(products) { mutableStateOf(products.any { it.stock > 0.0 }) }
    var includeBarcode by remember { mutableStateOf(true) }
    var selectedCategory by remember { mutableStateOf("") }

    val categories = remember(products) {
        products.map { it.category.trim() }.filter { it.isNotBlank() }.distinct().sorted()
    }

    val filteredProducts = remember(products, inStockOnly, selectedCategory) {
        products.filter { p ->
            val stockOk = !inStockOnly || p.stock > 0.0
            val catOk = selectedCategory.isBlank() || p.category.equals(selectedCategory, ignoreCase = true)
            stockOk && catOk
        }.sortedBy { it.description.lowercase(Locale.getDefault()) }
    }

    ChemaModalDialog(
        onDismissRequest = onDismiss,
        fillMaxHeight = false,
        maxHeight = 620.dp
    ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Filled.PictureAsPdf, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text("Lista de Precios (PDF y Excel)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Filled.Close, contentDescription = "Cerrar")
                    }
                }

                Spacer(Modifier.height(6.dp))

                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            "Genera un catálogo limpio en PDF (sin costos ni inventario) o en Excel (.xlsx) con Código, Producto, Categoría, Precio $, Precio Bs y Stock a tasa BCV vigente (${BcvService.formatRate(bcvRate)} Bs/$).",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(10.dp)
                        )
                    }

                    Text("Productos a incluir:", style = MaterialTheme.typography.labelLarge)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        FilterChip(
                            selected = inStockOnly,
                            onClick = { inStockOnly = true },
                            label = { Text("Solo con existencia (> 0)") },
                            leadingIcon = { Icon(Icons.Outlined.Inventory2, contentDescription = null, modifier = Modifier.size(16.dp)) }
                        )
                        FilterChip(
                            selected = !inStockOnly,
                            onClick = { inStockOnly = false },
                            label = { Text("Todo el catálogo (${products.size})") }
                        )
                    }

                    if (categories.isNotEmpty()) {
                        Text("Filtrar por categoría:", style = MaterialTheme.typography.labelLarge)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            FilterChip(
                                selected = selectedCategory.isBlank(),
                                onClick = { selectedCategory = "" },
                                label = { Text("Todas", fontSize = 11.sp) }
                            )
                            categories.forEach { cat ->
                                FilterChip(
                                    selected = selectedCategory.equals(cat, ignoreCase = true),
                                    onClick = {
                                        selectedCategory = if (selectedCategory.equals(cat, ignoreCase = true)) "" else cat
                                    },
                                    label = { Text(cat, fontSize = 11.sp) }
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth().clickable { includeBarcode = !includeBarcode },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Incluir columna Código / SKU", style = MaterialTheme.typography.bodyMedium)
                        Switch(checked = includeBarcode, onCheckedChange = { includeBarcode = it })
                    }

                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Productos listos para exportar:", style = MaterialTheme.typography.bodySmall)
                            Text(
                                "${filteredProducts.size}",
                                fontFamily = JetBrainsMonoFamily,
                                fontWeight = FontWeight.Bold,
                                color = if (filteredProducts.isEmpty()) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(
                            enabled = filteredProducts.isNotEmpty(),
                            onClick = {
                                val filterLabel = buildString {
                                    append(if (inStockOnly) "Disponibles" else "Catálogo completo")
                                    if (selectedCategory.isNotBlank()) append(" • $selectedCategory")
                                }
                                val file = ExcelHelper.exportPriceListXlsx(
                                    context = context,
                                    businessName = business.name,
                                    bcvRate = bcvRate,
                                    products = filteredProducts,
                                    includeBarcode = includeBarcode,
                                    filterLabel = filterLabel
                                )
                                ShareHelper.shareFile(
                                    context,
                                    file,
                                    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                                    "Lista de Precios Excel - ${business.name}"
                                )
                                onNotify("Lista de precios Excel generada (${filteredProducts.size} productos)")
                                onDismiss()
                            },
                            modifier = Modifier.weight(1f).testTag("generate_customer_price_list_xlsx_button")
                        ) {
                            Icon(Icons.Outlined.TableChart, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Excel (.xlsx)", fontSize = 12.sp)
                        }
                        Button(
                            enabled = filteredProducts.isNotEmpty(),
                            onClick = {
                                val filterLabel = buildString {
                                    append(if (inStockOnly) "Disponibles" else "Catálogo completo")
                                    if (selectedCategory.isNotBlank()) append(" • $selectedCategory")
                                }
                                val file = PdfGenerator.generateCustomerPriceListPdf(
                                    context = context,
                                    business = business,
                                    bcvRate = bcvRate,
                                    products = filteredProducts,
                                    includeBarcode = includeBarcode,
                                    filterLabel = filterLabel
                                )
                                ShareHelper.shareFile(context, file, "application/pdf", "Lista de Precios - ${business.name}")
                                onNotify("Lista de precios PDF generada (${filteredProducts.size} productos)")
                                onDismiss()
                            },
                            modifier = Modifier.weight(1f).testTag("generate_customer_price_list_pdf_button")
                        ) {
                            Icon(Icons.Filled.PictureAsPdf, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("PDF Clientes", fontSize = 12.sp)
                        }
                    }
                    TextButton(onClick = onDismiss, modifier = Modifier.align(Alignment.End)) {
                        Text("Cancelar")
                    }
                }
    }
}

@Composable
fun AttachmentPreviewDialog(
    path: String,
    mimeType: String,
    title: String = "Comprobante Adjunto",
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val file = remember(path) { File(path) }
    val exists = remember(path) { path.isNotBlank() && file.exists() }
    val isPdf = remember(path, mimeType) {
        mimeType.contains("pdf", ignoreCase = true) || path.endsWith(".pdf", ignoreCase = true)
    }
    var pageIndex by remember(path) { mutableIntStateOf(0) }
    var pageCount by remember(path) { mutableIntStateOf(0) }
    var renderedBitmap by remember(path) { mutableStateOf<Bitmap?>(null) }
    var loadError by remember(path) { mutableStateOf(false) }

    LaunchedEffect(path, isPdf, pageIndex) {
        if (!exists) {
            renderedBitmap = null
            loadError = true
            return@LaunchedEffect
        }
        loadError = false
        if (isPdf) {
            runCatching {
                ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                    PdfRenderer(pfd).use { renderer ->
                        pageCount = renderer.pageCount
                        if (renderer.pageCount > 0) {
                            val safeIdx = pageIndex.coerceIn(0, renderer.pageCount - 1)
                            renderer.openPage(safeIdx).use { page ->
                                val scale = 2
                                val w = (page.width * scale).coerceAtMost(1440)
                                val h = (page.height * scale).coerceAtMost(2048)
                                val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                                bmp.eraseColor(android.graphics.Color.WHITE)
                                page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                renderedBitmap = bmp
                            }
                        } else {
                            loadError = true
                        }
                    }
                }
            }.onFailure {
                loadError = true
            }
        } else {
            runCatching {
                renderedBitmap = BitmapFactory.decodeFile(file.absolutePath)
                if (renderedBitmap == null) loadError = true
            }.onFailure {
                loadError = true
            }
        }
    }

    ChemaModalDialog(
        onDismissRequest = onDismiss,
        fillMaxHeight = true
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(
                        if (isPdf) "Documento PDF${if (pageCount > 0) " • Página ${pageIndex + 1}/$pageCount" else ""}" else "Imagen adjunta",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Filled.Close, contentDescription = "Cerrar vista previa")
                }
            }
            Spacer(Modifier.height(8.dp))

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)),
                contentAlignment = Alignment.Center
            ) {
                val bmp = renderedBitmap
                when {
                    !exists || loadError -> {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.padding(16.dp)
                        ) {
                            Icon(Icons.Outlined.BrokenImage, contentDescription = null, modifier = Modifier.size(48.dp))
                            Text(
                                if (!exists) "Archivo no disponible en este dispositivo (los adjuntos se guardan localmente)."
                                else "No se pudo previsualizar el archivo en pantalla.",
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }
                    bmp != null -> {
                        Column(
                            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = title,
                                contentScale = ContentScale.FillWidth,
                                modifier = Modifier.fillMaxWidth().padding(4.dp)
                            )
                        }
                    }
                    else -> {
                        CircularProgressIndicator()
                    }
                }
            }

            if (isPdf && pageCount > 1) {
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        enabled = pageIndex > 0,
                        onClick = { pageIndex = (pageIndex - 1).coerceAtLeast(0) }
                    ) {
                        Icon(Icons.Filled.ChevronLeft, contentDescription = "Página anterior")
                    }
                    Text("Página ${pageIndex + 1} de $pageCount", style = MaterialTheme.typography.bodySmall)
                    IconButton(
                        enabled = pageIndex < pageCount - 1,
                        onClick = { pageIndex = (pageIndex + 1).coerceAtMost(pageCount - 1) }
                    ) {
                        Icon(Icons.Filled.ChevronRight, contentDescription = "Página siguiente")
                    }
                }
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = onDismiss) { Text("Cerrar") }
                if (exists) {
                    FilledTonalButton(onClick = {
                        ShareHelper.openLocalFile(context, path, mimeType)
                    }) {
                        Icon(Icons.Outlined.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Abrir Externo")
                    }
                    Button(onClick = {
                        ShareHelper.shareFile(
                            context,
                            file,
                            mimeType.ifBlank { if (isPdf) "application/pdf" else "image/jpeg" },
                            title
                        )
                    }) {
                        Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Compartir")
                    }
                }
            }
        }
    }
}

private class EditablePaymentDraft(
    val uid: Int,
    initialMethod: PaymentMethodType,
    initialBank: String,
    initialAmountTxt: String,
    initialRefTxt: String
) {
    var method by mutableStateOf(initialMethod)
    var bankTxt by mutableStateOf(initialBank)
    var amountTxt by mutableStateOf(initialAmountTxt)
    var refTxt by mutableStateOf(initialRefTxt)

    fun toPaymentSplit(): PaymentSplit {
        val parsedAmt = amountTxt.replace(",", ".").toDoubleOrNull()?.coerceAtLeast(0.0) ?: 0.0
        return PaymentSplit(
            method = method.name,
            bank = if (method.needsBank) bankTxt.trim() else "",
            reference = if (method.needsReference) refTxt.trim() else "",
            amountOriginal = parsedAmt,
            currency = method.currency
        )
    }
}

@Composable
fun EditTransactionPaymentsDialog(
    tx: PosTransactionEntity,
    posBanks: List<String>,
    pagoMovilBanks: List<String>,
    onDismiss: () -> Unit,
    onSave: (List<PaymentSplit>, String) -> Unit
) {
    var nextUid by remember(tx.id) { mutableIntStateOf(0) }
    val drafts = remember(tx.id) {
        mutableStateListOf<EditablePaymentDraft>().apply {
            val baseSplits = if (tx.payments.isNotEmpty()) {
                tx.payments
            } else {
                listOf(
                    PaymentSplit(
                        method = PaymentMethodType.CASH_USD.name,
                        amountOriginal = tx.totalUsd,
                        currency = "USD"
                    )
                )
            }
            baseSplits.forEach { split ->
                val m = PaymentMethodType.fromRaw(split.method)
                add(
                    EditablePaymentDraft(
                        uid = nextUid++,
                        initialMethod = m,
                        initialBank = split.bank,
                        initialAmountTxt = String.format(Locale.US, "%.2f", split.amountOriginal),
                        initialRefTxt = split.reference
                    )
                )
            }
        }
    }
    var reasonNote by remember(tx.id) { mutableStateOf("") }

    val txRate = tx.bcvRate.coerceAtLeast(0.01)
    var previewUsd = 0.0
    var previewBsExact = 0.0
    drafts.forEach { d ->
        val amt = d.amountTxt.replace(",", ".").toDoubleOrNull()?.coerceAtLeast(0.0) ?: 0.0
        if (d.method.currency == "BS") {
            previewBsExact += amt
            previewUsd += amt / txRate
        } else {
            previewUsd += amt
            previewBsExact += roundBs(amt, txRate).toDouble()
        }
    }
    previewUsd = roundUsd2(previewUsd)
    previewBsExact = roundUsd2(previewBsExact)

    ChemaModalDialog(
        onDismissRequest = onDismiss,
        fillMaxHeight = true
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    "Corregir Pagos #${tx.controlNumber}${tx.suffix}",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    "Fecha: ${tx.dateKey} • Prod/Op: ${fmtUsd(tx.totalUsd)} (${fmtBs(tx.totalBs)}) • BCV: ${String.format(Locale.US, "%.2f", tx.bcvRate)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(onClick = onDismiss) {
                Icon(Icons.Filled.Close, contentDescription = "Cerrar")
            }
        }
        Spacer(Modifier.height(6.dp))

        Surface(
            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Total Real Editado:", style = MaterialTheme.typography.labelLarge)
                Text(
                    "${fmtUsd(previewUsd)} (${fmtBsExact(previewBsExact)})",
                    fontFamily = JetBrainsMonoFamily,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
        Spacer(Modifier.height(8.dp))

        Column(
            modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            drafts.forEachIndexed { idx, draft ->
                key(draft.uid) {
                    val currentMethod = draft.method
                    val bankList = if (currentMethod == PaymentMethodType.PAGO_MOVIL) pagoMovilBanks else posBanks

                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    "Pago #${idx + 1}: ${currentMethod.label}",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                                if (drafts.size > 1) {
                                    IconButton(
                                        onClick = { drafts.removeAt(idx) },
                                        modifier = Modifier.size(30.dp)
                                    ) {
                                        Icon(Icons.Outlined.Delete, contentDescription = "Eliminar pago", tint = MaterialTheme.colorScheme.error)
                                    }
                                }
                            }

                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                items(PaymentMethodType.entries) { m ->
                                    FilterChip(
                                        selected = currentMethod == m,
                                        onClick = {
                                            val targetBanks = if (m == PaymentMethodType.PAGO_MOVIL) pagoMovilBanks else posBanks
                                            val nextBank = when {
                                                !m.needsBank -> ""
                                                draft.bankTxt.isNotBlank() && targetBanks.any { it.equals(draft.bankTxt.trim(), ignoreCase = true) } ->
                                                    targetBanks.first { it.equals(draft.bankTxt.trim(), ignoreCase = true) }
                                                else -> targetBanks.firstOrNull().orEmpty()
                                            }
                                            draft.method = m
                                            draft.bankTxt = nextBank
                                        },
                                        label = { Text(m.label, fontSize = 11.sp) }
                                    )
                                }
                            }

                            if (currentMethod.needsBank) {
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    items(bankList) { b ->
                                        FilterChip(
                                            selected = draft.bankTxt.equals(b, ignoreCase = true),
                                            onClick = { draft.bankTxt = b },
                                            label = { Text(b, fontSize = 11.sp) }
                                        )
                                    }
                                }
                                OutlinedTextField(
                                    value = draft.bankTxt,
                                    onValueChange = { draft.bankTxt = it },
                                    label = { Text(if (currentMethod == PaymentMethodType.POS_BS) "Banco Punto de Venta" else "Banco Pago Móvil") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }

                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = draft.amountTxt,
                                    onValueChange = { draft.amountTxt = it },
                                    label = { Text("Monto (${currentMethod.currency})") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                if (currentMethod.needsReference) {
                                    OutlinedTextField(
                                        value = draft.refTxt,
                                        onValueChange = { draft.refTxt = it },
                                        label = { Text("Referencia / Lote") },
                                        singleLine = true,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            OutlinedButton(
                onClick = {
                    drafts.add(
                        EditablePaymentDraft(
                            uid = nextUid++,
                            initialMethod = PaymentMethodType.POS_BS,
                            initialBank = posBanks.firstOrNull().orEmpty(),
                            initialAmountTxt = "0.00",
                            initialRefTxt = ""
                        )
                    )
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Agregar Método de Pago")
            }

            OutlinedTextField(
                value = reasonNote,
                onValueChange = { reasonNote = it },
                label = { Text("Motivo de corrección (auditoría, opcional)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }

        HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End)
        ) {
            TextButton(onClick = onDismiss) { Text("Cancelar") }
            Button(
                onClick = { onSave(drafts.map { it.toPaymentSplit() }, reasonNote) },
                modifier = Modifier.testTag("save_edited_payments_button")
            ) {
                Text("Guardar Cambios")
            }
        }
    }
}

