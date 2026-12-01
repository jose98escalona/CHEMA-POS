package com.example.util

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import androidx.core.content.FileProvider
import com.example.data.model.BusinessProfileEntity
import com.example.data.model.CustomerEntity
import com.example.data.model.LineCreditStatus
import com.example.data.model.PayableCategory
import com.example.data.model.PaymentMethodType
import com.example.data.model.PosTransactionEntity
import com.example.data.model.SupplierPaymentEntity
import com.example.data.model.TransactionType
import com.example.data.model.computeInvoiceItemBalances
import com.example.data.model.effectiveCustomerPendingDebtUsd
import com.example.data.model.roundBs
import com.example.data.model.roundUsd2
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object ShareHelper {

    fun shareFile(context: Context, file: File, mimeType: String, title: String) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, title))
    }

    fun formatWhatsAppPhone(rawPhone: String?): String? {
        if (rawPhone.isNullOrBlank()) return null
        val trimmed = rawPhone.trim()
        val hasPlus = trimmed.startsWith("+")
        var digits = trimmed.filter { it.isDigit() }
        if (digits.isBlank()) return null
        if (!hasPlus && digits.startsWith("00")) {
            digits = digits.drop(2)
        }
        while (digits.startsWith("0")) {
            digits = digits.drop(1)
        }
        if (digits.startsWith("580") && digits.length == 13) {
            digits = "58" + digits.drop(3)
        }
        if (digits.length == 10 && (!hasPlus || digits.startsWith("4") || digits.startsWith("2"))) {
            digits = "58$digits"
        }
        return digits.takeIf { it.length >= 10 }
    }

    fun hasValidWhatsAppPhone(rawPhone: String?): Boolean = formatWhatsAppPhone(rawPhone) != null

    fun shareWhatsAppText(context: Context, text: String, phone: String? = null) {
        val cleanPhone = formatWhatsAppPhone(phone)
        if (!cleanPhone.isNullOrBlank()) {
            val waIntent = Intent(
                Intent.ACTION_VIEW,
                Uri.parse("https://wa.me/$cleanPhone?text=${Uri.encode(text)}")
            )
            runCatching { context.startActivity(waIntent); return }
        }
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        context.startActivity(Intent.createChooser(sendIntent, "Compartir por WhatsApp"))
    }

    fun buildWhatsAppReceipt(business: BusinessProfileEntity, tx: PosTransactionEntity): String {
        val df = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault())
        return buildString {
            appendLine("*${business.name}* (${business.rif})")
            appendLine("Comprobante *#${tx.controlNumber}${tx.suffix}*")
            appendLine("Fecha: ${df.format(Date(tx.createdAtMillis))}")
            appendLine("Vendedor: ${tx.employeeName}")
            if (tx.customerName.isNotBlank()) appendLine("Cliente: ${tx.customerName}")
            appendLine("Tasa BCV: ${String.format(Locale.US, "%.2f", tx.bcvRate)} Bs/$")
            appendLine("------------------------")
            tx.items.forEach { item ->
                val q = if (item.soldByWeight) "${String.format(Locale.US, "%.3f", item.quantity)} kg" else "${item.quantity}"
                appendLine("• ${item.description} ($q) -> $${String.format(Locale.US, "%.2f", item.totalUsd)}")
            }
            if (tx.deliveryEnabled && tx.deliveryFeeUsd > 0) {
                appendLine("• Delivery: $${String.format(Locale.US, "%.2f", tx.deliveryFeeUsd)}")
            }
            if (tx.advanceAmountBs > 0) {
                appendLine("• Avance (${tx.advanceAmountBs.toLong()} Bs +10%): ${tx.advanceTotalBs.toLong()} Bs")
            }
            appendLine("------------------------")
            if (tx.discountUsd > 0.005) {
                appendLine("Subtotal: $${String.format(Locale.US, "%.2f", tx.subtotalUsd)}")
                val reasonPart = if (tx.discountReason.isNotBlank()) " (${tx.discountReason})" else ""
                val authPart = if (tx.discountAuthorizedByName.isNotBlank()) " [Aut: ${tx.discountAuthorizedByName}]" else ""
                appendLine("Descuento$reasonPart: -$${String.format(Locale.US, "%.2f", tx.discountUsd)}$authPart")
            }
            appendLine("*TOTAL: $${String.format(Locale.US, "%.2f", tx.totalUsd)} / ${tx.totalBs} Bs*")
            if (tx.payments.isNotEmpty()) {
                val pTxt = tx.payments.joinToString(", ") {
                    val b = if (it.bank.isNotBlank()) " [${it.bank}]" else ""
                    val r = if (it.reference.isNotBlank()) " #${it.reference}" else ""
                    "${PaymentMethodType.fromRaw(it.method).label}$b: ${String.format(Locale.US, "%.2f", it.amountOriginal)} ${it.currency}$r"
                }
                appendLine("Pagos: $pTxt")
            }
            if (tx.creditRemainingUsd > 0.005) {
                appendLine("Saldo Pendiente: $${String.format(Locale.US, "%.2f", tx.creditRemainingUsd)}")
            }
            if ((tx.txType == TransactionType.CREDIT_PAYMENT.name || com.example.data.model.isManualCreditTransaction(tx)) && tx.notes.isNotBlank()) {
                val cleanNote = if (com.example.data.model.isManualCreditTransaction(tx)) {
                    tx.notes.substringBefore(" | [").trim()
                } else tx.notes
                if (cleanNote.isNotBlank()) appendLine("Detalle: $cleanNote")
            }
        }
    }

    fun buildSupplierPaymentWhatsApp(
        business: BusinessProfileEntity,
        payment: SupplierPaymentEntity,
        payableCategory: PayableCategory = PayableCategory.SUPPLIER
    ): String {
        val df = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault())
        return buildString {
            appendLine("*${payableCategory.receiptTitleUpper}*")
            appendLine("${business.name} (${business.rif})")
            appendLine("${payableCategory.partyLabel}: *${payment.supplierName}*")
            appendLine("Fecha: ${df.format(Date(payment.paymentDateMillis))}")
            appendLine("Método: ${payment.paymentMethod}${if (payment.bank.isNotBlank()) " (${payment.bank})" else ""}")
            if (payment.reference.isNotBlank()) appendLine("Referencia: *#${payment.reference}*")
            if (payment.recipientName.isNotBlank() || payment.recipientPhone.isNotBlank()) {
                appendLine("Titular: ${payment.recipientName} ${payment.recipientDocId} ${payment.recipientPhone}".trim())
            }
            appendLine("Monto Pagado: *$${String.format(Locale.US, "%.2f", payment.totalPaidUsd)} / ${payment.totalPaidBs} Bs*")
            if (payment.earlyDiscountUsd > 0.005) {
                appendLine("Descuento pronto pago: -$${String.format(Locale.US, "%.2f", payment.earlyDiscountUsd)}")
            }
            if (payment.notes.isNotBlank()) {
                appendLine("Observaciones: ${payment.notes}")
            }
            appendLine("------------------------")
            payment.allocations.forEach { a ->
                val state = if (a.settled) "LIQUIDADA" else "Resta $${String.format(Locale.US, "%.2f", a.newRemainingUsd)}"
                appendLine("• ${payableCategory.itemLabel} #${a.invoiceNumber}: Pagado $${String.format(Locale.US, "%.2f", a.amountAppliedUsd)} -> $state")
            }
        }
    }

    fun buildCustomerAccountStatement(
        business: BusinessProfileEntity,
        customer: CustomerEntity,
        bcvRate: Double,
        pendingTxs: List<PosTransactionEntity>
    ): String {
        val df = SimpleDateFormat("dd/MM/yyyy", Locale.getDefault())
        val openSorted = pendingTxs
            .filter { !it.creditPaid && it.creditRemainingUsd > 0.005 }
            .sortedBy { it.createdAtMillis }
        val totalDebtUsd = if (openSorted.isNotEmpty()) {
            roundUsd2(openSorted.sumOf { it.creditRemainingUsd })
        } else {
            effectiveCustomerPendingDebtUsd(customer, pendingTxs)
        }
        val debtBs = roundBs(totalDebtUsd, bcvRate)
        fun fmtStmtQty(q: Double, byWeight: Boolean): String =
            if (byWeight) "${String.format(Locale.US, "%.3f", q)} kg"
            else if (q % 1.0 == 0.0) q.toLong().toString()
            else String.format(Locale.US, "%.2f", q)

        return buildString {
            appendLine("*ESTADO DE CUENTA - ${business.name}*")
            appendLine("Cliente: ${customer.name} (${customer.docId})")
            appendLine("Tasa BCV vigente: ${String.format(Locale.US, "%.2f", bcvRate)} Bs/$")
            appendLine("*Deuda Total Acumulada: $${String.format(Locale.US, "%.2f", totalDebtUsd)} ($debtBs Bs)*")
            if (openSorted.isNotEmpty()) {
                appendLine("Facturas pendientes: ${openSorted.size}")
            }
            appendLine("------------------------")
            if (openSorted.isEmpty()) {
                appendLine("• Saldo pendiente consolidado: $${String.format(Locale.US, "%.2f", totalDebtUsd)} ($debtBs Bs)")
            } else {
                openSorted.forEach { tx ->
                    val txRemBs = roundBs(tx.creditRemainingUsd, bcvRate)
                    val alreadyPaid = roundUsd2((tx.totalUsd - tx.creditRemainingUsd).coerceAtLeast(0.0))
                    if (alreadyPaid > 0.005) {
                        appendLine(
                            "*#${tx.controlNumber}${tx.suffix}* (${df.format(Date(tx.createdAtMillis))}) • Total: $${String.format(Locale.US, "%.2f", tx.totalUsd)} | Abonado: $${String.format(Locale.US, "%.2f", alreadyPaid)} | *Pendiente: $${String.format(Locale.US, "%.2f", tx.creditRemainingUsd)} ($txRemBs Bs)*"
                        )
                    } else {
                        appendLine(
                            "*#${tx.controlNumber}${tx.suffix}* (${df.format(Date(tx.createdAtMillis))}) • *Pendiente: $${String.format(Locale.US, "%.2f", tx.creditRemainingUsd)} ($txRemBs Bs)*"
                        )
                    }
                    if (com.example.data.model.isManualCreditTransaction(tx)) {
                        val concept = tx.notes.substringBefore(" | [").trim().ifBlank { "Crédito manual" }
                        appendLine("  • Concepto: $concept")
                    } else {
                        val balances = computeInvoiceItemBalances(tx)
                        balances.forEach { bal ->
                            val qtyStr = fmtStmtQty(bal.originalQty, bal.soldByWeight)
                            when (bal.status) {
                                LineCreditStatus.COVERED -> {
                                    appendLine("  ✓ $qtyStr x ${bal.description} — Cubierto ($${String.format(Locale.US, "%.2f", bal.originalNetUsd)})")
                                }
                                LineCreditStatus.PARTIAL -> {
                                    val remQtyStr = fmtStmtQty(bal.remainingQty, bal.soldByWeight)
                                    val remBs = roundBs(bal.remainingUsd, bcvRate)
                                    appendLine(
                                        "  ◐ $qtyStr x ${bal.description} — Abonado $${String.format(Locale.US, "%.2f", bal.coveredBeforeUsd)} | Resta $remQtyStr ($${String.format(Locale.US, "%.2f", bal.remainingUsd)} / $remBs Bs)"
                                    )
                                }
                                LineCreditStatus.PENDING -> {
                                    val remBs = roundBs(bal.remainingUsd, bcvRate)
                                    appendLine(
                                        "  • $qtyStr x ${bal.description}: $${String.format(Locale.US, "%.2f", bal.remainingUsd)} ($remBs Bs)"
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }.trimEnd()
    }

    fun compressLogoBase64(context: Context, uri: Uri): String? = runCatching {
        context.contentResolver.openInputStream(uri)?.use { input ->
            val original = BitmapFactory.decodeStream(input) ?: return null
            val scaled = scaleBitmap(original, 220)
            val baos = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.JPEG, 78, baos)
            Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)
        }
    }.getOrNull()

    fun saveCompressedSupportPhoto(context: Context, uri: Uri): String? = runCatching {
        val dir = File(context.filesDir, "closing_supports").apply { mkdirs() }
        val dest = File(dir, "sup_${System.currentTimeMillis()}.jpg")
        context.contentResolver.openInputStream(uri)?.use { input ->
            val original = BitmapFactory.decodeStream(input) ?: return null
            val scaled = scaleBitmap(original, 1080)
            FileOutputStream(dest).use { out ->
                scaled.compress(Bitmap.CompressFormat.JPEG, 76, out)
            }
        }
        dest.absolutePath
    }.getOrNull()

    fun createCameraPhotoFile(context: Context): Pair<File, Uri> {
        val dir = File(context.filesDir, "closing_supports").apply { mkdirs() }
        val file = File(dir, "cam_${System.currentTimeMillis()}.jpg")
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        return file to uri
    }

    fun savePayableAttachmentFromUri(
        context: Context,
        uri: Uri,
        forcedMimeType: String? = null
    ): Pair<String, String>? = runCatching {
        val resolvedMime = (forcedMimeType ?: context.contentResolver.getType(uri)).orEmpty()
        val isPdf = resolvedMime.contains("pdf", ignoreCase = true) ||
            uri.toString().lowercase(Locale.US).endsWith(".pdf")
        val dir = File(context.filesDir, "payable_attachments").apply { mkdirs() }
        if (isPdf) {
            val dest = File(dir, "cxp_${System.currentTimeMillis()}.pdf")
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(dest).use { output -> input.copyTo(output) }
            } ?: return null
            dest.absolutePath to "application/pdf"
        } else {
            val dest = File(dir, "cxp_${System.currentTimeMillis()}.jpg")
            context.contentResolver.openInputStream(uri)?.use { input ->
                val original = BitmapFactory.decodeStream(input) ?: return null
                val scaled = scaleBitmap(original, 1440)
                FileOutputStream(dest).use { out ->
                    scaled.compress(Bitmap.CompressFormat.JPEG, 82, out)
                }
            } ?: return null
            dest.absolutePath to "image/jpeg"
        }
    }.getOrNull()

    fun openLocalFile(context: Context, path: String, mimeType: String) {
        val file = File(path)
        if (!file.exists()) return
        val effectiveMime = mimeType.ifBlank {
            if (path.endsWith(".pdf", ignoreCase = true)) "application/pdf" else "image/jpeg"
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val viewIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, effectiveMime)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        runCatching {
            context.startActivity(viewIntent)
        }.onFailure {
            shareFile(context, file, effectiveMime, "Comprobante Adjunto")
        }
    }

    private fun scaleBitmap(src: Bitmap, maxDim: Int): Bitmap {
        val w = src.width
        val h = src.height
        if (w <= maxDim && h <= maxDim) return src
        val ratio = maxDim.toFloat() / maxOf(w, h).toFloat()
        return Bitmap.createScaledBitmap(src, (w * ratio).toInt().coerceAtLeast(1), (h * ratio).toInt().coerceAtLeast(1), true)
    }
}
