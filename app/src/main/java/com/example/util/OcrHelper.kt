package com.example.util

import android.content.Context
import android.net.Uri
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.io.File
import java.text.Normalizer
import java.util.Locale

data class PaymentScreenshotOcrResult(
    val reference: String = "",
    val detectedBank: String = "",
    val rawText: String = ""
)

object OcrHelper {

    private val labeledRefRegex = Regex(
        """(?i)\b(?:referencia|nro\.?\s*ref(?:erencia)?|ref\.?|operaci[oó]n|nro\.?\s*operaci[oó]n|comprobante|secuencia|confirmaci[oó]n|recibo|n[uú]mero\s*de\s*operaci[oó]n)\b\s*[:#\-]?\s*([A-Z0-9]{4,18})"""
    )
    private val numericTokenRegex = Regex("""\b(\d{6,14})\b""")
    private val phoneLikeRegex = Regex("""^(?:0?4(?:12|14|24|16|26)|584(?:12|14|24|16|26))\d{7}$""")

    private val bankPatterns: List<Pair<String, List<String>>> = listOf(
        "Banco de Venezuela" to listOf("banco de venezuela", "bdv", "0102"),
        "Banesco" to listOf("banesco", "0134"),
        "Mercantil" to listOf("mercantil", "0105"),
        "BBVA Provincial" to listOf("provincial", "bbva", "0108"),
        "Banplus" to listOf("banplus", "0174"),
        "BNC" to listOf("bnc", "nacional de credito", "0191"),
        "Bancamiga" to listOf("bancamiga", "0172"),
        "Banco del Tesoro" to listOf("tesoro", "0163"),
        "Bancaribe" to listOf("bancaribe", "0114"),
        "Banco Exterior" to listOf("exterior", "0115"),
        "Banco Bicentenario" to listOf("bicentenario", "0175"),
        "Banco Fondo Común (BFC)" to listOf("fondo comun", "bfc", "0151"),
        "Banco Plaza" to listOf("banco plaza", "0138"),
        "Venezolano de Crédito" to listOf("venezolano de credito", "0104"),
        "100% Banco" to listOf("100% banco", "100%banco", "0156")
    )

    suspend fun extractPaymentDetailsFromImage(
        context: Context,
        imagePath: String
    ): Result<PaymentScreenshotOcrResult> = withContext(Dispatchers.Default) {
        runCatching {
            val file = File(imagePath)
            require(file.exists()) { "No se encontró la imagen del comprobante." }
            val image = InputImage.fromFilePath(context, Uri.fromFile(file))
            val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            try {
                val visionText = recognizer.process(image).await()
                val raw = visionText.text.orEmpty()
                parseRawPaymentText(raw)
            } finally {
                recognizer.close()
            }
        }
    }

    fun parseRawPaymentText(rawText: String): PaymentScreenshotOcrResult {
        val lines = rawText.lines().map { it.trim() }.filter { it.isNotEmpty() }
        var foundRef = ""

        // 1. Prefer explicitly labeled reference across lines (or next line if label is alone)
        for (i in lines.indices) {
            val line = lines[i]
            val match = labeledRefRegex.find(line)
            if (match != null) {
                val candidate = match.groupValues[1].trim()
                if (!phoneLikeRegex.matches(candidate) && candidate.any { it.isDigit() }) {
                    foundRef = candidate
                    break
                }
            }
            val lower = normalizeAccents(line)
            if (lower.contains("referencia") || lower.contains("comprobante") || lower.contains("operacion")) {
                val nextLine = lines.getOrNull(i + 1).orEmpty()
                val nextNum = numericTokenRegex.find(nextLine)?.groupValues?.getOrNull(1).orEmpty()
                if (nextNum.isNotBlank() && !phoneLikeRegex.matches(nextNum)) {
                    foundRef = nextNum
                    break
                }
            }
        }

        // 2. Fallback: look for standalone 6-14 digit token not matching a phone/date/year
        if (foundRef.isBlank()) {
            val candidates = numericTokenRegex.findAll(rawText)
                .map { it.groupValues[1] }
                .filter { tok ->
                    !phoneLikeRegex.matches(tok) &&
                        !tok.startsWith("202") &&
                        tok.length in 6..14
                }
                .toList()
            if (candidates.isNotEmpty()) {
                foundRef = candidates.maxByOrNull { it.length } ?: candidates.first()
            }
        }

        val normalizedFull = normalizeAccents(rawText)
        val detectedBank = bankPatterns.firstOrNull { (_, keywords) ->
            keywords.any { kw -> normalizedFull.contains(kw) }
        }?.first.orEmpty()

        return PaymentScreenshotOcrResult(
            reference = foundRef,
            detectedBank = detectedBank,
            rawText = rawText
        )
    }

    private fun normalizeAccents(input: String): String {
        val nfd = Normalizer.normalize(input, Normalizer.Form.NFD)
        return nfd.replace("\\p{InCombiningDiacriticalMarks}+".toRegex(), "")
            .lowercase(Locale.getDefault())
    }
}
