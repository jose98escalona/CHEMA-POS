package com.example.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.data.model.CustomerEntity
import com.example.data.model.ParsedCedulaLookupResult
import com.example.data.model.extractCedulaDigitsForLookup
import com.example.data.model.findMatchingCustomerByDocId
import com.example.data.model.looksLikeCedulaLookupPayload
import com.example.data.model.normalizeCedulaLookupKey
import com.example.data.model.parseVenezuelanCedulaLookupText
import kotlinx.coroutines.delay

private const val CEDULA_LOOKUP_URL = "https://www.sistemaspnp.com/cedula/"

private fun readClipboardPlainText(context: Context): String? = runCatching {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return@runCatching null
    val clip = cm.primaryClip ?: return@runCatching null
    if (clip.itemCount <= 0) return@runCatching null
    clip.getItemAt(0)?.coerceToText(context)?.toString()?.takeIf { it.isNotBlank() }
}.getOrNull()

private fun copyTextToClipboard(context: Context, label: String, text: String): Boolean = runCatching {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return@runCatching false
    cm.setPrimaryClip(ClipData.newPlainText(label, text))
    true
}.getOrDefault(false)

private fun openExternalCedulaLookup(context: Context): Boolean = runCatching {
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(CEDULA_LOOKUP_URL)).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    context.startActivity(intent)
    true
}.getOrDefault(false)

@Composable
fun CustomerEditorDialog(
    existing: CustomerEntity?,
    customers: List<CustomerEntity>,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onSelectExisting: ((CustomerEntity) -> Unit)? = null,
    onSave: (docId: String, name: String, phone: String, address: String, notes: String) -> Unit,
    onNotify: (String) -> Unit
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val windowInfo = LocalWindowInfo.current

    var docId by remember(existing?.id) { mutableStateOf(existing?.docId.orEmpty()) }
    var name by remember(existing?.id) { mutableStateOf(existing?.name.orEmpty()) }
    var phone by remember(existing?.id) { mutableStateOf(existing?.phone.orEmpty()) }
    var address by remember(existing?.id) { mutableStateOf(existing?.address.orEmpty()) }
    var notes by remember(existing?.id) { mutableStateOf(existing?.notes.orEmpty()) }

    var autoFillBanner by remember(existing?.id) { mutableStateOf<String?>(null) }
    var lastProcessedClipboard by remember(existing?.id) { mutableStateOf<String?>(null) }
    var resumeTick by remember { mutableIntStateOf(0) }

    val matchedExisting = remember(docId, customers, existing?.id) {
        if (existing != null) null
        else findMatchingCustomerByDocId(customers, docId)
    }

    fun applyParsedLookup(
        parsed: ParsedCedulaLookupResult,
        fromManualAction: Boolean,
        forceDocOverwrite: Boolean = false
    ) {
        val parsedDoc = parsed.formattedDocId
        if (parsedDoc.isNotBlank()) {
            val currentNorm = normalizeCedulaLookupKey(docId)
            val parsedNorm = normalizeCedulaLookupKey(parsedDoc)
            if (forceDocOverwrite || docId.isBlank() || currentNorm == parsedNorm || looksLikeCedulaLookupPayload(docId)) {
                docId = parsedDoc
            }
        }
        if (parsed.fullName.isNotBlank()) {
            name = parsed.fullName
        }
        autoFillBanner = if (parsed.fullName.isNotBlank()) {
            "Datos autocompletados: ${parsed.fullName}"
        } else {
            "Cédula extraída del portapapeles"
        }
        focusManager.clearFocus()
        if (fromManualAction) {
            onNotify("Datos del cliente completados")
        }
    }

    fun handleFieldInput(newValue: String, isDocField: Boolean = false, assignPlain: (String) -> Unit) {
        if (looksLikeCedulaLookupPayload(newValue)) {
            val parsed = parseVenezuelanCedulaLookupText(newValue)
            if (parsed != null) {
                lastProcessedClipboard = newValue
                applyParsedLookup(
                    parsed = parsed,
                    fromManualAction = true,
                    forceDocOverwrite = isDocField && docId.isBlank()
                )
                return
            }
        }
        assignPlain(newValue)
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                resumeTick++
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(resumeTick, windowInfo.isWindowFocused, existing?.id) {
        if (windowInfo.isWindowFocused && existing == null) {
            delay(150)
            val clipText = readClipboardPlainText(context)
            if (!clipText.isNullOrBlank() && clipText != lastProcessedClipboard) {
                val parsed = parseVenezuelanCedulaLookupText(clipText)
                if (parsed != null) {
                    lastProcessedClipboard = clipText
                    applyParsedLookup(parsed, fromManualAction = false)
                    onNotify("Datos completados automáticamente desde el portapapeles")
                }
            }
        }
    }

    ChemaModalDialog(
        onDismissRequest = onDismiss,
        fillMaxHeight = false,
        maxHeight = 640.dp
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (existing == null) "Nuevo Cliente" else "Editar Cliente",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f)
            )
            IconButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("close_customer_dialog_button")
            ) {
                Icon(Icons.Filled.Close, contentDescription = "Cerrar")
            }
        }

        Spacer(Modifier.height(6.dp))

        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState())
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = docId,
                    onValueChange = { newVal ->
                        handleFieldInput(newVal, isDocField = true) { docId = it }
                    },
                    label = { Text("Cédula o RIF *") },
                    placeholder = { Text("Ej. 8046610 o V-8046610") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("customer_doc_input")
                )

                if (existing == null && matchedExisting == null) {
                    FilledTonalButton(
                        onClick = {
                            val digits = extractCedulaDigitsForLookup(docId)
                            if (digits.isNotBlank()) {
                                copyTextToClipboard(context, "Cédula", digits)
                                lastProcessedClipboard = digits
                            }
                            val opened = openExternalCedulaLookup(context)
                            if (!opened) {
                                onNotify("No se encontró un navegador para abrir la consulta")
                            } else if (digits.isNotBlank()) {
                                onNotify("Cédula $digits copiada. Consulta y copia el resultado para autocompletar.")
                            } else {
                                onNotify("Abriendo consulta de cédula...")
                            }
                        },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                        modifier = Modifier
                            .defaultMinSize(minHeight = 52.dp)
                            .testTag("consult_cedula_button")
                    ) {
                        Icon(
                            Icons.Filled.Public,
                            contentDescription = "Consultar Cédula",
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(
                            text = "Consultar\nCédula",
                            fontSize = 11.sp,
                            lineHeight = 13.sp,
                            textAlign = TextAlign.Center,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            if (matchedExisting != null) {
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("duplicate_customer_banner")
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                Icons.Filled.HowToReg,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Cliente ya registrado: ${matchedExisting.name}",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer
                                )
                                val meta = listOfNotNull(
                                    matchedExisting.docId.takeIf { it.isNotBlank() },
                                    matchedExisting.phone.takeIf { it.isNotBlank() }?.let { "Tel: $it" }
                                ).joinToString(" • ")
                                if (meta.isNotBlank()) {
                                    Text(
                                        text = meta,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f)
                                    )
                                }
                            }
                        }
                        if (onSelectExisting != null) {
                            Button(
                                onClick = { onSelectExisting(matchedExisting) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("select_existing_customer_button")
                            ) {
                                Icon(
                                    Icons.Filled.CheckCircle,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text("Seleccionar este cliente")
                            }
                        }
                    }
                }
            } else if (existing == null) {
                OutlinedButton(
                    onClick = {
                        val clipText = readClipboardPlainText(context)
                        if (clipText.isNullOrBlank()) {
                            onNotify("El portapapeles está vacío. Copia el resultado de la consulta primero.")
                            return@OutlinedButton
                        }
                        val parsed = parseVenezuelanCedulaLookupText(clipText)
                        if (parsed == null) {
                            onNotify("No se detectaron datos de consulta de cédula en el portapapeles.")
                            return@OutlinedButton
                        }
                        lastProcessedClipboard = clipText
                        applyParsedLookup(parsed, fromManualAction = true)
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("paste_fill_cedula_button")
                ) {
                    Icon(
                        Icons.Filled.ContentPaste,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "Pegar y Rellenar Datos",
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            autoFillBanner?.let { bannerMsg ->
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            Icons.Filled.AutoAwesome,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = bannerMsg,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            OutlinedTextField(
                value = name,
                onValueChange = { newVal -> handleFieldInput(newVal) { name = it } },
                label = { Text("Nombre o Razón Social *") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("customer_name_input")
            )

            OutlinedTextField(
                value = phone,
                onValueChange = { newVal -> handleFieldInput(newVal) { phone = it } },
                label = { Text("Teléfono") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("customer_phone_input")
            )

            OutlinedTextField(
                value = address,
                onValueChange = { newVal -> handleFieldInput(newVal) { address = it } },
                label = { Text("Dirección") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("customer_address_input")
            )

            OutlinedTextField(
                value = notes,
                onValueChange = { newVal -> handleFieldInput(newVal) { notes = it } },
                label = { Text("Notas / Referencia (opcional)") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("customer_notes_input")
            )
        }

        HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
            ) {
                Text("Cancelar")
            }
            Button(
                enabled = matchedExisting == null,
                onClick = {
                    if (docId.isNotBlank() && name.isNotBlank()) {
                        onSave(docId, name, phone, address, notes)
                    } else {
                        onNotify("Cédula/RIF y Nombre son obligatorios")
                    }
                },
                modifier = Modifier
                    .defaultMinSize(minHeight = 48.dp)
                    .testTag("save_customer_button")
            ) {
                Text(confirmLabel)
            }
        }
    }
}
