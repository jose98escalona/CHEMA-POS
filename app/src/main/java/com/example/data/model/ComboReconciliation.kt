package com.example.data.model

import kotlin.math.round

/**
 * Redondea cantidades de combo conservando hasta 3 decimales (para pesos/fracciones como 0.300 kg o 0.250 kg)
 * y evitando ruido de punto flotante.
 */
fun roundComboQty(q: Double): Double = round(q.coerceAtLeast(0.0) * 1000.0) / 1000.0

/**
 * Normaliza los ítems de un combo filtrando cantidades <= 0, fusionando productos repetidos
 * por productId y sincronizando la descripción con el catálogo actual.
 */
fun normalizeComboItems(
    items: List<ComboItemRef>,
    productsById: Map<String, ProductEntity>
): List<ComboItemRef> {
    if (items.isEmpty()) return emptyList()
    val merged = linkedMapOf<String, ComboItemRef>()
    items.forEach { ref ->
        val prodId = ref.productId.trim()
        val cleanQty = roundComboQty(ref.quantity)
        if (prodId.isBlank() || cleanQty <= 0.0001) return@forEach
        val prod = productsById[prodId]
        val desc = prod?.description?.takeIf { it.isNotBlank() } ?: ref.description.trim()
        val prev = merged[prodId]
        if (prev == null) {
            merged[prodId] = ComboItemRef(
                productId = prodId,
                description = desc,
                quantity = cleanQty
            )
        } else {
            merged[prodId] = prev.copy(
                description = desc,
                quantity = roundComboQty(prev.quantity + cleanQty)
            )
        }
    }
    return merged.values.toList()
}

private data class ResolvedComboComponent(
    val product: ProductEntity,
    val lineDescription: String,
    val totalQuantity: Double
)

/**
 * Inserta `comboQuantity` unidades de un combo en la lista de ítems del carrito.
 * - Si el mismo combo ya está en el carrito (con sus líneas `[NombreCombo]`), acumula sus cantidades
 *   de forma limpia en lugar de duplicar filas desordenadamente.
 * - Calcula el precio proporcional de cada línea para que la suma exacta del combo coincida
 *   al centavo con `combo.comboPriceUsd * totalComboUnits`.
 */
fun mergeComboIntoCartItems(
    combo: ComboEntity,
    comboQuantity: Int,
    productsById: Map<String, ProductEntity>,
    existingItems: List<CartLineItem>
): List<CartLineItem> {
    val addCount = comboQuantity.coerceAtLeast(1)
    val comboTag = "[${combo.name}]"
    val normalizedRefs = normalizeComboItems(combo.items, productsById)
    val validRefs = normalizedRefs.mapNotNull { ref ->
        val p = productsById[ref.productId] ?: return@mapNotNull null
        ref to p
    }
    if (validRefs.isEmpty()) return existingItems

    val expectedDescs = validRefs.associate { (ref, p) ->
        ref.productId to "${p.description} $comboTag"
    }

    val existingComboLines = existingItems.filter { line ->
        val expected = expectedDescs[line.productId]
        expected != null && line.description == expected
    }
    val hasCompleteExistingCombo = existingComboLines.size == validRefs.size &&
        existingComboLines.map { it.productId }.toSet().size == validRefs.size

    val nonComboItems = if (hasCompleteExistingCombo) {
        existingItems.filterNot { line ->
            val expected = expectedDescs[line.productId]
            expected != null && line.description == expected
        }
    } else {
        existingItems
    }

    val existingQtyByProd = if (hasCompleteExistingCombo) {
        existingComboLines.associate { it.productId to it.quantity }
    } else {
        emptyMap()
    }

    val resolved = validRefs.map { (ref, p) ->
        val addedQty = ref.quantity * addCount
        val prevQty = existingQtyByProd[p.id] ?: 0.0
        val finalQty = roundComboQty(prevQty + addedQty)
        ResolvedComboComponent(
            product = p,
            lineDescription = expectedDescs.getValue(p.id),
            totalQuantity = finalQty
        )
    }

    // Estimar cuántas unidades totales del combo hay ahora para calcular el precio total exacto del combo
    val prevComboCountApprox = if (hasCompleteExistingCombo) {
        val firstRef = validRefs.first().first
        val prevFirstQty = existingQtyByProd[firstRef.productId] ?: 0.0
        if (firstRef.quantity > 0.0001) prevFirstQty / firstRef.quantity else 0.0
    } else 0.0
    val totalComboUnits = prevComboCountApprox + addCount.toDouble()
    val targetComboTotalUsd = roundUsd2(combo.comboPriceUsd.coerceAtLeast(0.0) * totalComboUnits)

    val normalSum = resolved.sumOf { it.product.salePriceUsd.coerceAtLeast(0.0) * it.totalQuantity }
    val weights = if (normalSum > 0.0001) {
        resolved.map { (it.product.salePriceUsd.coerceAtLeast(0.0) * it.totalQuantity) / normalSum }
    } else {
        resolved.map { 1.0 / resolved.size }
    }

    var allocatedUsd = 0.0
    val comboCartLines = resolved.mapIndexed { idx, comp ->
        val lineTotalUsd = if (idx == resolved.lastIndex) {
            roundUsd2((targetComboTotalUsd - allocatedUsd).coerceAtLeast(0.0))
        } else {
            val part = roundUsd2(targetComboTotalUsd * weights[idx])
            allocatedUsd = roundUsd2(allocatedUsd + part)
            part
        }
        val exactUnitUsd = if (comp.totalQuantity > 0.0001) {
            round((lineTotalUsd / comp.totalQuantity) * 10000.0) / 10000.0
        } else 0.0
        CartLineItem(
            productId = comp.product.id,
            barcode = comp.product.barcode,
            description = comp.lineDescription,
            quantity = comp.totalQuantity,
            retailMode = false,
            soldByWeight = comp.product.soldByWeight,
            unitPriceUsd = exactUnitUsd,
            totalUsd = lineTotalUsd,
            unitCostUsd = comp.product.unitCostUsd
        )
    }

    return nonComboItems + comboCartLines
}

/**
 * Agrupa y suma las cantidades exactas a descontar (o revertir) del inventario por productId
 * para cualquier lista de ítems de carrito o factura (incluyendo productos sueltos y combos).
 */
fun computeCartStockDeltas(items: List<CartLineItem>): Map<String, Double> {
    if (items.isEmpty()) return emptyMap()
    val totals = linkedMapOf<String, Double>()
    items.forEach { line ->
        val prodId = line.productId.trim()
        if (prodId.isNotBlank() && line.quantity > 0.0001) {
            val next = (totals[prodId] ?: 0.0) + line.quantity
            totals[prodId] = roundComboQty(next)
        }
    }
    return totals
}
