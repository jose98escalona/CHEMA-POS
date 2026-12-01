package com.example.data.model

import java.text.Normalizer
import java.util.Locale

data class ParsedCedulaLookupResult(
    val cedulaDigits: String,
    val nationality: String,
    val formattedDocId: String,
    val nombres: String,
    val primerApellido: String,
    val segundoApellido: String,
    val fullName: String
)

private val NON_ALNUM_REGEX = Regex("[^A-Z0-9]")
private val LEADING_VE_REGEX = Regex("^[VE]")
private val COMBINING_MARKS_REGEX = Regex("\\p{InCombiningDiacriticalMarks}+")
private val WHITESPACE_REGEX = Regex("\\s+")

/**
 * Normalizes a Venezuelan Cédula/RIF for duplicate lookup:
 * ignores prefixes V-, E-, hyphens, dots and spaces so "8046610" and "V-8.046.610" match.
 */
fun normalizeCedulaLookupKey(raw: String): String {
    val clean = raw.trim().uppercase(Locale.ROOT).replace(NON_ALNUM_REGEX, "")
    if (clean.isBlank()) return ""
    return clean.replace(LEADING_VE_REGEX, "")
}

/**
 * Extracts only the numeric digits from a Cédula input for clipboard lookup at sistemaspnp.com/cedula/.
 */
fun extractCedulaDigitsForLookup(raw: String): String =
    raw.filter { it.isDigit() }

/**
 * Finds an existing customer matching the given Cédula/RIF using normalized comparison.
 */
fun findMatchingCustomerByDocId(
    customers: List<CustomerEntity>,
    rawDocId: String,
    excludeCustomerId: String? = null,
    includeInactive: Boolean = false
): CustomerEntity? {
    val key = normalizeCedulaLookupKey(rawDocId)
    if (key.length < 4 || key == "SD") return null
    val pool = if (includeInactive) customers else customers.filter { it.active }
    return pool.firstOrNull { candidate ->
        candidate.id != excludeCustomerId &&
            normalizeCedulaLookupKey(candidate.docId) == key
    }
}

private enum class LookupFieldKind {
    CEDULA,
    NATIONALITY,
    NOMBRES,
    PRIMER_APELLIDO,
    SEGUNDO_APELLIDO,
    APELLIDOS,
    OTHER_BOUNDARY
}

private data class LabelMatch(
    val kind: LookupFieldKind,
    val startIndex: Int,
    val contentStartIndex: Int
)

private val LOOKUP_BOUNDARY_REGEX = Regex(
    pattern = "(?i)(?:^|[\\s\\n\\r|•;])(" +
        "Consultar\\s+(?:otra|nueva)\\s+c[eé]dula\\s*:?" +
        "|N[uú]mero\\s+de\\s+C[eé]dula\\s*:?" +
        "|Nro\\.?\\s*C[eé]dula\\s*:?" +
        "|C[eé]dula\\s*:" +
        "|C\\.?I\\.?\\s*:" +
        "|Nacionalidad\\s*:" +
        "|R\\.?I\\.?F\\.?\\s*:" +
        "|Primer\\s+Nombre\\s*/\\s*Nombres\\s*:" +
        "|Nombre\\s+del\\s+Centro\\s*:" +
        "|Nombres?\\s*:" +
        "|Primer\\s+Apellido\\s*:" +
        "|1er\\.?\\s+Apellido\\s*:" +
        "|Segundo\\s+Apellido\\s*:" +
        "|2do\\.?\\s+Apellido\\s*:" +
        "|Apellidos?\\s*:" +
        "|Datos\\s+CNE(?:\\s*:|\\b)" +
        "|Registro\\s+Electoral(?:\\s*:|\\b)" +
        "|Datos\\s+Electorales(?:\\s*:|\\b)" +
        "|Estado\\s*:" +
        "|Municipio\\s*:" +
        "|Parroquia\\s*:" +
        "|Centro(?:\\s+Electoral|\\s+de\\s+Votaci[oó]n)?\\s*:" +
        "|Direcci[oó]n(?:\\s+del\\s+Centro)?\\s*:" +
        "|Sexo\\s*:" +
        "|Fecha\\s+de\\s+Nacimiento\\s*:" +
        "|Objeci[oó]n\\s*:" +
        "|Fallecido\\s*:" +
        "|Nueva\\s+b[uú]squeda\\b" +
        "|Imprimir\\b" +
        ")"
)

private fun stripAccentsLower(input: String): String =
    Normalizer.normalize(input, Normalizer.Form.NFD)
        .replace(COMBINING_MARKS_REGEX, "")
        .lowercase(Locale.ROOT)

private fun classifyBoundaryLabel(rawLabel: String): LookupFieldKind {
    val norm = stripAccentsLower(rawLabel)
        .replace(":", "")
        .replace(WHITESPACE_REGEX, " ")
        .trim()
    return when {
        norm == "cedula" || norm == "c.i." || norm == "ci" || norm == "numero de cedula" || norm == "nro. cedula" || norm == "nro cedula" -> LookupFieldKind.CEDULA
        norm == "nacionalidad" -> LookupFieldKind.NATIONALITY
        norm == "nombres" || norm == "nombre" || norm == "primer nombre / nombres" -> LookupFieldKind.NOMBRES
        norm == "primer apellido" || norm == "1er apellido" || norm == "1er. apellido" -> LookupFieldKind.PRIMER_APELLIDO
        norm == "segundo apellido" || norm == "2do apellido" || norm == "2do. apellido" -> LookupFieldKind.SEGUNDO_APELLIDO
        norm == "apellidos" || norm == "apellido" -> LookupFieldKind.APELLIDOS
        else -> LookupFieldKind.OTHER_BOUNDARY
    }
}

private fun cleanLookupFieldValue(rawSlice: String): String {
    val firstNonBlankLine = rawSlice
        .replace('\u00A0', ' ')
        .split('\n')
        .map { line ->
            line.replace('\t', ' ')
                .replace(WHITESPACE_REGEX, " ")
                .trim()
                .trim('|', '•', ';', ':')
                .trim()
        }
        .firstOrNull { it.isNotBlank() }
        ?: return ""
    val lower = stripAccentsLower(firstNonBlankLine)
    if (lower.isBlank() ||
        lower == "-" ||
        lower == "--" ||
        lower == "---" ||
        lower == "n/a" ||
        lower == "na" ||
        lower == "null" ||
        lower == "ninguno" ||
        lower == "no posee" ||
        lower == "sin informacion"
    ) {
        return ""
    }
    return firstNonBlankLine
}

/**
 * Returns true if the given text looks like copy-pasted Venezuelan cédula lookup data
 * (e.g. from https://www.sistemaspnp.com/cedula/).
 */
fun looksLikeCedulaLookupPayload(raw: String): Boolean =
    parseVenezuelanCedulaLookupText(raw) != null

/**
 * Extracts Venezuelan customer identity data from copy-pasted lookup pages such as
 * https://www.sistemaspnp.com/cedula/ (including full-page Select All -> Copy dumps).
 */
fun parseVenezuelanCedulaLookupText(rawText: String): ParsedCedulaLookupResult? {
    if (rawText.isBlank()) return null
    val normalizedInput = rawText
        .replace("\r\n", "\n")
        .replace('\r', '\n')
        .replace('\u00A0', ' ')

    val boundaries = LOOKUP_BOUNDARY_REGEX.findAll(normalizedInput).map { match ->
        val labelGroup = match.groups[1]!!
        LabelMatch(
            kind = classifyBoundaryLabel(labelGroup.value),
            startIndex = labelGroup.range.first,
            contentStartIndex = labelGroup.range.last + 1
        )
    }.toList()

    if (boundaries.isEmpty()) return null

    var rawCedula = ""
    var rawNationality = ""
    var nombres = ""
    var primerApellido = ""
    var segundoApellido = ""
    var apellidosFallback = ""

    boundaries.forEachIndexed { idx, label ->
        val nextStart = boundaries.getOrNull(idx + 1)?.startIndex ?: normalizedInput.length
        if (nextStart <= label.contentStartIndex) return@forEachIndexed
        val value = cleanLookupFieldValue(normalizedInput.substring(label.contentStartIndex, nextStart))
        if (value.isBlank()) return@forEachIndexed
        when (label.kind) {
            LookupFieldKind.CEDULA -> if (rawCedula.isBlank()) rawCedula = value
            LookupFieldKind.NATIONALITY -> if (rawNationality.isBlank()) rawNationality = value
            LookupFieldKind.NOMBRES -> if (nombres.isBlank()) nombres = value
            LookupFieldKind.PRIMER_APELLIDO -> if (primerApellido.isBlank()) primerApellido = value
            LookupFieldKind.SEGUNDO_APELLIDO -> if (segundoApellido.isBlank()) segundoApellido = value
            LookupFieldKind.APELLIDOS -> if (apellidosFallback.isBlank()) apellidosFallback = value
            LookupFieldKind.OTHER_BOUNDARY -> Unit
        }
    }

    val cedulaDigits = extractCedulaDigitsForLookup(rawCedula)
    val upperNat = rawNationality.uppercase(Locale.ROOT)
    val upperCed = rawCedula.uppercase(Locale.ROOT)
    val prefix = when {
        upperCed.startsWith("E") || upperNat.startsWith("E") -> "E"
        upperCed.startsWith("P") -> "P"
        else -> "V"
    }
    val formattedDocId = if (cedulaDigits.isNotBlank()) "$prefix-$cedulaDigits" else ""

    val resolvedPrimer = primerApellido.ifBlank { apellidosFallback }
    val resolvedSegundo = if (primerApellido.isNotBlank()) segundoApellido else ""
    val fullName = listOf(nombres, resolvedPrimer, resolvedSegundo)
        .filter { it.isNotBlank() }
        .joinToString(" ")
        .replace(WHITESPACE_REGEX, " ")
        .trim()

    val hasValidCedulaAndName = cedulaDigits.length >= 4 && fullName.isNotBlank()
    val hasValidFullNameParts = nombres.isNotBlank() && (resolvedPrimer.isNotBlank() || resolvedSegundo.isNotBlank())
    if (!hasValidCedulaAndName && !hasValidFullNameParts) {
        return null
    }

    return ParsedCedulaLookupResult(
        cedulaDigits = cedulaDigits,
        nationality = prefix,
        formattedDocId = formattedDocId,
        nombres = nombres,
        primerApellido = resolvedPrimer,
        segundoApellido = resolvedSegundo,
        fullName = fullName
    )
}
