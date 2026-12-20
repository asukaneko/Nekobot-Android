package app.lianxu.independent

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlin.math.sqrt

/**
 * Offline memory star-map model and deterministic geometry.
 * The cached book holds only memory ids, normalized positions, neighbour ids and page titles;
 * it never stores memory body text and never performs network work.
 */
internal const val STAR_MAP_MAX_STARS = 28
internal const val STAR_MAP_MIN_NEIGHBOR_SCORE = 0.55
internal const val STAR_MAP_MIN_BRIDGE_SCORE = 0.58
internal const val STAR_MAP_MAX_NEIGHBORS = 4
internal const val STAR_MAP_PROJECTION_DIMENSIONS = 64
internal const val STAR_MAP_MIN_SAFE_DISTANCE = 0.12f
internal const val STAR_MAP_X_MIN = 0.08f
internal const val STAR_MAP_X_MAX = 0.92f
internal const val STAR_MAP_Y_MIN = 0.06f
internal const val STAR_MAP_Y_MAX = 0.94f

internal data class StarMapBridge(
    val targetPageIndex: Int,
    val targetMemoryId: String,
    val targetTitle: String
)

internal data class StarMapStar(
    val memoryId: String,
    val x: Float,
    val y: Float,
    val neighborIds: List<String>,
    val z: Float = 0f,
    val bridge: StarMapBridge? = null
)

internal data class StarMapPage(
    val index: Int,
    val title: String,
    val stars: List<StarMapStar>
)

internal data class StarMapBook(
    val role: String,
    val pages: List<StarMapPage>
)

internal data class StarMapSignatureInfo(
    val modelStamp: String,
    val signature: String,
    val indexableCount: Int,
    val indexedCount: Int
)

internal data class StarMapUiState(
    val role: String = "",
    val loading: Boolean = false,
    val configured: Boolean = true,
    val book: StarMapBook? = null,
    val indexedCount: Int = 0,
    val indexableCount: Int = 0,
    val error: String = "",
    val epoch: Long = 0L
)

internal sealed interface StarMapLoadResult {
    val modelStamp: String
    val signature: String

    data class Ready(val book: StarMapBook, override val signature: String, override val modelStamp: String) : StarMapLoadResult
    data class Insufficient(val indexedCount: Int, val indexableCount: Int, override val signature: String, override val modelStamp: String) : StarMapLoadResult
    data object NotConfigured : StarMapLoadResult {
        override val modelStamp: String = ""
        override val signature: String = ""
    }
    data object Cancelled : StarMapLoadResult {
        override val modelStamp: String = ""
        override val signature: String = ""
    }
}

internal data class StarMapSignatureRow(
    val memoryId: String,
    val version: Int,
    val fingerprint: String,
    val core: Boolean,
    val category: MemoryCategory,
    val tags: List<String>
)

internal fun starMapSignature(rows: List<StarMapSignatureRow>): String =
    stableDigest(rows.sortedBy { it.memoryId }.joinToString("\n") { row ->
        "${row.memoryId}@${row.version}:${row.fingerprint}:${row.core}:${row.category.name}:${row.tags.sorted().joinToString(",")}"
    })

/** Lightweight node kept while building pages: metadata + 64-d projection only, never raw vectors. */
internal data class StarMapLightNode(
    val memory: StoredMemory,
    val dimensions: Int,
    val projected: FloatArray?
) {
    val id: String get() = memory.id
    val degenerate: Boolean get() = projected == null
}

private fun starMix(value: Int): Int {
    var x = value + 0x9e3779b9.toInt()
    x = (x xor (x ushr 16)) * 0x85ebca6b.toInt()
    x = (x xor (x ushr 13)) * 0xc2b2ae35.toInt()
    return x xor (x ushr 16)
}

internal fun starProjectionSlot(index: Int): Int = (starMix(index) and 0x7fffffff) % STAR_MAP_PROJECTION_DIMENSIONS

internal fun starProjectionSign(index: Int): Double = if ((starMix(index xor 0x5bd1e995) and 1) == 0) 1.0 else -1.0

/** Deterministic signed coordinate hash into 64 slots, then L2 normalisation. Null means degenerate/invalid. */
internal fun projectStarVector(raw: DoubleArray): FloatArray? {
    if (raw.isEmpty()) return null
    val accum = DoubleArray(STAR_MAP_PROJECTION_DIMENSIONS)
    for (index in raw.indices) {
        val value = raw[index]
        if (!value.isFinite()) return null
        if (value == 0.0) continue
        accum[starProjectionSlot(index)] += starProjectionSign(index) * value
    }
    var norm2 = 0.0
    for (value in accum) {
        if (!value.isFinite()) return null
        norm2 += value * value
    }
    if (!norm2.isFinite() || norm2 <= 0.0) return null
    val norm = sqrt(norm2)
    val out = FloatArray(STAR_MAP_PROJECTION_DIMENSIONS) { (accum[it] / norm).toFloat() }
    return out.takeIf { values -> values.all { it.isFinite() } }
}

internal fun starProjectionCosine(a: FloatArray?, b: FloatArray?): Double? {
    if (a == null || b == null || a.isEmpty() || a.size != b.size) return null
    var dot = 0.0
    var an = 0.0
    var bn = 0.0
    for (index in a.indices) {
        val x = a[index].toDouble()
        val y = b[index].toDouble()
        if (!x.isFinite() || !y.isFinite()) return null
        dot += x * y
        an += x * x
        bn += y * y
    }
    if (an <= 0.0 || bn <= 0.0 || !an.isFinite() || !bn.isFinite()) return null
    val denom = sqrt(an) * sqrt(bn)
    if (!denom.isFinite() || denom <= 0.0) return null
    return (dot / denom).takeIf { it.isFinite() }
}

private fun normalizedRaw(vector: DoubleArray): DoubleArray? {
    if (vector.isEmpty()) return null
    var norm2 = 0.0
    for (value in vector) {
        if (!value.isFinite()) return null
        norm2 += value * value
    }
    if (!norm2.isFinite() || norm2 <= 0.0) return null
    val norm = sqrt(norm2)
    if (!norm.isFinite() || norm <= 0.0) return null
    return DoubleArray(vector.size) { (vector[it] / norm).takeIf { value -> value.isFinite() } ?: return null }
}

private fun dot(a: DoubleArray, b: DoubleArray): Double {
    if (a.size != b.size) return Double.NaN
    var sum = 0.0
    for (i in a.indices) sum += a[i] * b[i]
    return sum
}

private fun projectionToDouble(values: FloatArray): DoubleArray = DoubleArray(values.size) { values[it].toDouble() }

private fun pickProjectionMin(nodes: List<StarMapLightNode>, reference: FloatArray): StarMapLightNode {
    var best = nodes.first()
    var bestCos = Double.POSITIVE_INFINITY
    for (node in nodes) {
        val score = starProjectionCosine(node.projected, reference) ?: continue
        if (score < bestCos) {
            bestCos = score
            best = node
        }
    }
    return best
}

/** Double-anchor deterministic ordering. Ties always fall back to memoryId ascending. */
private fun orderStarNodesForSplit(nodes: List<StarMapLightNode>): List<StarMapLightNode> {
    val sorted = nodes.sortedBy { it.id }
    val projected = sorted.filter { node -> node.projected?.any { value -> value != 0f } == true }
    if (projected.isEmpty()) return sorted
    val mean = DoubleArray(STAR_MAP_PROJECTION_DIMENSIONS)
    for (node in projected) {
        val vector = node.projected!!
        for (i in 0 until STAR_MAP_PROJECTION_DIMENSIONS) mean[i] += vector[i]
    }
    val meanNorm = sqrt(mean.sumOf { it * it })
    val anchorA = if (meanNorm > 1e-12 && meanNorm.isFinite()) {
        val reference = FloatArray(STAR_MAP_PROJECTION_DIMENSIONS) { (mean[it] / meanNorm).toFloat() }
        pickProjectionMin(projected, reference)
    } else {
        pickProjectionMin(projected, projected.first().projected!!)
    }
    val anchorB = pickProjectionMin(projected, anchorA.projected!!)
    val keys = sorted.associateWith { node ->
        val projectedNode = node.projected ?: return@associateWith Double.NEGATIVE_INFINITY
        val ca = starProjectionCosine(projectedNode, anchorA.projected) ?: Double.NEGATIVE_INFINITY
        val cb = starProjectionCosine(projectedNode, anchorB.projected) ?: Double.NEGATIVE_INFINITY
        if (ca == Double.NEGATIVE_INFINITY || cb == Double.NEGATIVE_INFINITY) Double.NEGATIVE_INFINITY else ca - cb
    }
    val firstKey = keys.getValue(sorted.first())
    if (sorted.all { keys.getValue(it) == firstKey }) return sorted
    return sorted.sortedWith(compareByDescending<StarMapLightNode> { keys.getValue(it) }.thenBy { it.id })
}

/** Deterministic balanced bisection: <=28 one page, otherwise leftPages=P/2 and rightPages=P-leftPages. */
internal fun paginateStarNodes(input: List<StarMapLightNode>, maxPerPage: Int = STAR_MAP_MAX_STARS): List<List<StarMapLightNode>> {
    if (input.isEmpty()) return emptyList()
    val sorted = input.sortedBy { it.id }
    if (sorted.size <= maxPerPage) return listOf(sorted)
    val pages = (sorted.size + maxPerPage - 1) / maxPerPage
    return splitStarNodes(sorted, pages, maxPerPage)
}

private fun splitStarNodes(nodes: List<StarMapLightNode>, pages: Int, maxPerPage: Int): List<List<StarMapLightNode>> {
    if (nodes.size <= maxPerPage || pages <= 1) return listOf(nodes.sortedBy { it.id })
    val leftPages = pages / 2
    val rightPages = pages - leftPages
    val ordered = orderStarNodesForSplit(nodes)
    val desired = ((nodes.size.toLong() * leftPages + pages / 2) / pages).toInt()
    val minLeft = maxOf(1, nodes.size - rightPages * maxPerPage)
    val maxLeft = minOf(nodes.size - 1, leftPages * maxPerPage)
    val leftCount = desired.coerceIn(minLeft, maxLeft)
    return splitStarNodes(ordered.take(leftCount), leftPages, maxPerPage) +
        splitStarNodes(ordered.drop(leftCount), rightPages, maxPerPage)
}

/** Offline title: per-memory dedup tags first, modern category fallback, old categories neutral fallback. */
internal fun starMapPageTitle(memories: List<StoredMemory>): String {
    val tags = memories.flatMap { memory ->
        memory.tags.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
    }
    if (tags.isNotEmpty()) {
        val counts = tags.groupingBy { it }.eachCount()
        return counts.entries.sortedWith(
            compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key }
        ).take(2).joinToString(" · ") { it.key }
    }
    val modern = memories.filter { it.category.modern }
        .groupingBy { it.category.label }.eachCount()
    if (modern.isNotEmpty()) {
        return modern.entries.sortedWith(
            compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key }
        ).first().key
    }
    return "往日回忆"
}

private fun chineseNumeral(value: Int): String {
    val digits = listOf("零", "一", "二", "三", "四", "五", "六", "七", "八", "九")
    if (value in 1..9) return digits[value]
    if (value == 10) return "十"
    if (value in 11..19) return "十" + digits[value - 10]
    if (value in 20..99) return digits[value / 10] + "十" + if (value % 10 == 0) "" else digits[value % 10]
    return value.toString()
}

internal fun disambiguateStarPageTitles(titles: List<String>): List<String> {
    val counts = titles.groupingBy { it }.eachCount()
    val seen = mutableMapOf<String, Int>()
    return titles.map { title ->
        if ((counts[title] ?: 0) > 1) {
            val number = (seen[title] ?: 0) + 1
            seen[title] = number
            "$title（${chineseNumeral(number)}）"
        } else title
    }
}

private data class RawAnchors(val a: DoubleArray, val b: DoubleArray, val c: DoubleArray?)

private fun rawAnchors(sortedNodes: List<StarMapLightNode>, units: Map<String, DoubleArray>): RawAnchors? {
    val available = sortedNodes.filter { it.id in units }
    if (available.size < 2) return null
    val dimension = available.first().let { units.getValue(it.id).size }
    if (available.any { units.getValue(it.id).size != dimension }) return null
    val mean = DoubleArray(dimension)
    for (node in available) {
        val unit = units.getValue(node.id)
        for (i in 0 until dimension) mean[i] += unit[i]
    }
    val meanNorm = sqrt(mean.sumOf { it * it })
    fun pickMin(reference: DoubleArray): DoubleArray {
        var best = units.getValue(available.first().id)
        var bestCos = Double.POSITIVE_INFINITY
        for (node in available) {
            val unit = units.getValue(node.id)
            val cosine = dot(unit, reference)
            if (cosine.isFinite() && cosine < bestCos) {
                bestCos = cosine
                best = unit
            }
        }
        return best
    }
    val a = if (meanNorm > 1e-12 && meanNorm.isFinite()) {
        pickMin(DoubleArray(dimension) { mean[it] / meanNorm })
    } else pickMin(units.getValue(available.first().id))
    val b = pickMin(a)
    val midpoint = DoubleArray(dimension) { a[it] + b[it] }
    val midNorm = sqrt(midpoint.sumOf { it * it })
    val c = if (midNorm > 1e-12 && midNorm.isFinite()) pickMin(DoubleArray(dimension) { midpoint[it] / midNorm }) else null
    return RawAnchors(a, b, c)
}

private data class StarPoint(var x: Float, var y: Float)

private fun starHashFloat(key: String): Float {
    val h = stringHash(key)
    return ((h and 0x7FFFFFFF) % 10000) / 10000f
}

private fun starDistanceSq(ax: Float, ay: Float, bx: Float, by: Float): Float {
    val dx = ax - bx
    val dy = ay - by
    return dx * dx + dy * dy
}

/**
 * Natural organic constellation placement with guaranteed minimum separation.
 * Starts from continuous semantic 2D targets (with deterministic golden-angle swirl for ties/fallback),
 * then applies deterministic pairwise soft repulsion + gentle centering so stars read like real
 * constellations rather than a rigid checkerboard grid while staying strictly above [STAR_MAP_MIN_SAFE_DISTANCE].
 */
internal fun assignStarPageCoordinates(
    nodes: List<StarMapLightNode>,
    rawVectors: Map<String, DoubleArray>
): Map<String, Pair<Float, Float>> {
    val sorted = nodes.sortedBy { it.id }
    if (sorted.isEmpty()) return emptyMap()
    val units = sorted.mapNotNull { node ->
        rawVectors[node.id]?.let { vector -> normalizedRaw(vector)?.let { node.id to it } }
    }.toMap()
    val anchors = rawAnchors(sorted, units)
    val xs = mutableMapOf<String, Double>()
    val ys = mutableMapOf<String, Double>()
    if (anchors != null) {
        for (node in sorted) {
            val unit = units[node.id] ?: continue
            val ca = dot(unit, anchors.a)
            val cb = dot(unit, anchors.b)
            if (ca.isFinite() && cb.isFinite()) xs[node.id] = ca - cb
            anchors.c?.let { c ->
                val cc = dot(unit, c)
                if (cc.isFinite()) ys[node.id] = cc
            }
        }
    }
    fun normalize(scores: Map<String, Double>, fallback: (Int, String) -> Float): Map<String, Float> {
        val values = scores.values.filter { it.isFinite() }
        val min = values.minOrNull()
        val max = values.maxOrNull()
        val range = if (min != null && max != null) max - min else 0.0
        val result = mutableMapOf<String, Float>()
        sorted.forEachIndexed { index, node ->
            val score = scores[node.id]
            result[node.id] = if (score != null && range > 1e-9 && range.isFinite()) {
                ((score - min!!) / range).toFloat().coerceIn(0f, 1f)
            } else fallback(index, node.id)
        }
        return result
    }
    // Golden-angle organic spiral fallback so degenerate/low-variance pages still look like constellations.
    val goldenAngle = 2.3999632f
    val fallbackPts = sorted.indices.map { i ->
        val r = 0.14f + 0.34f * sqrt((i + 0.6f) / sorted.size.toFloat())
        val a = i * goldenAngle + 0.55f
        (0.5f + kotlin.math.cos(a.toDouble()).toFloat() * r).coerceIn(0.06f, 0.94f) to
            (0.5f + kotlin.math.sin(a.toDouble()).toFloat() * r).coerceIn(0.06f, 0.94f)
    }
    val nx = normalize(xs) { index, _ -> fallbackPts[index].first }
    val ny = normalize(ys) { index, _ -> fallbackPts[index].second }

    val priority = sorted.sortedWith(
        compareByDescending<StarMapLightNode> { it.memory.core }.thenBy { it.id }
    )
    val marginXMin = STAR_MAP_X_MIN + 0.02f
    val marginXMax = STAR_MAP_X_MAX - 0.02f
    val marginYMin = STAR_MAP_Y_MIN + 0.02f
    val marginYMax = STAR_MAP_Y_MAX - 0.02f
    val pts = priority.mapIndexed { idx, node ->
        val baseX = marginXMin + nx.getValue(node.id).coerceIn(0f, 1f) * (marginXMax - marginXMin)
        val baseY = marginYMin + ny.getValue(node.id).coerceIn(0f, 1f) * (marginYMax - marginYMin)
        // Small deterministic organic nudge breaks collinear clusters before relaxation.
        val angle = starHashFloat("ang:${node.id}:$idx") * 6.2831853f
        val mag = 0.018f + 0.022f * starHashFloat("mag:${node.id}")
        StarPoint(
            (baseX + kotlin.math.cos(angle.toDouble()).toFloat() * mag).coerceIn(STAR_MAP_X_MIN, STAR_MAP_X_MAX),
            (baseY + kotlin.math.sin(angle.toDouble()).toFloat() * mag).coerceIn(STAR_MAP_Y_MIN, STAR_MAP_Y_MAX)
        )
    }

    // 72 deterministic iterations of smooth pairwise repulsion + gentle aesthetic centering.
    val desiredGap = 0.146f
    val desiredGapSq = desiredGap * desiredGap
    for (step in 0 until 72) {
        val pull = if (step < 40) 0.006f else 0.002f
        for (i in pts.indices) {
            // Subtle pull keeps stars away from hard rectangular edges unless pushed by density.
            pts[i].x += (0.5f - pts[i].x) * pull
            pts[i].y += (0.5f - pts[i].y) * pull
        }
        for (i in pts.indices) {
            for (j in i + 1 until pts.size) {
                var dx = pts[j].x - pts[i].x
                var dy = pts[j].y - pts[i].y
                var dSq = dx * dx + dy * dy
                if (dSq < desiredGapSq) {
                    if (dSq < 1e-8f) {
                        val a = ((i * 31 + j * 17) % 360) * 0.01745329f
                        dx = kotlin.math.cos(a.toDouble()).toFloat() * 0.002f
                        dy = kotlin.math.sin(a.toDouble()).toFloat() * 0.002f
                        dSq = dx * dx + dy * dy
                    }
                    val d = sqrt(dSq)
                    val push = (desiredGap - d) * 0.52f
                    val ux = dx / d
                    val uy = dy / d
                    pts[i].x -= ux * push
                    pts[i].y -= uy * push
                    pts[j].x += ux * push
                    pts[j].y += uy * push
                }
            }
        }
        for (p in pts) {
            p.x = p.x.coerceIn(STAR_MAP_X_MIN, STAR_MAP_X_MAX)
            p.y = p.y.coerceIn(STAR_MAP_Y_MIN, STAR_MAP_Y_MAX)
        }
    }

    // Hard guarantee pass: if any dense 28-star pair is still within safety margin, relocate the second
    // point to the open deterministic spot with maximum clearance from all other stars.
    val safeFloor = STAR_MAP_MIN_SAFE_DISTANCE + 0.005f
    val safeFloorSq = safeFloor * safeFloor
    repeat(3) {
        for (i in pts.indices) {
            var tooClose = false
            for (j in pts.indices) {
                if (i != j && starDistanceSq(pts[i].x, pts[i].y, pts[j].x, pts[j].y) <= safeFloorSq) {
                    tooClose = true
                    break
                }
            }
            if (tooClose) {
                var bestX = pts[i].x
                var bestY = pts[i].y
                var bestMinSq = -1f
                val gxSteps = 18
                val gySteps = 18
                for (gx in 0..gxSteps) {
                    val cx = STAR_MAP_X_MIN + (STAR_MAP_X_MAX - STAR_MAP_X_MIN) * (gx.toFloat() / gxSteps)
                    for (gy in 0..gySteps) {
                        val cy = STAR_MAP_Y_MIN + (STAR_MAP_Y_MAX - STAR_MAP_Y_MIN) * (gy.toFloat() / gySteps)
                        var minSq = Float.POSITIVE_INFINITY
                        for (k in pts.indices) {
                            if (k == i) continue
                            val dSq = starDistanceSq(cx, cy, pts[k].x, pts[k].y)
                            if (dSq < minSq) minSq = dSq
                        }
                        if (minSq > bestMinSq) {
                            bestMinSq = minSq
                            bestX = cx
                            bestY = cy
                        }
                    }
                }
                pts[i].x = bestX
                pts[i].y = bestY
            }
        }
    }

    val coordinates = mutableMapOf<String, Pair<Float, Float>>()
    priority.forEachIndexed { idx, node ->
        coordinates[node.id] = pts[idx].x.coerceIn(STAR_MAP_X_MIN, STAR_MAP_X_MAX) to
            pts[idx].y.coerceIn(STAR_MAP_Y_MIN, STAR_MAP_Y_MAX)
    }
    return coordinates
}

private fun stringHash(value: String): Int {
    var hash = 0x811c9dc5.toInt()
    for (char in value) {
        hash = hash xor char.code
        hash *= 0x01000193
    }
    return hash
}

/** Exact raw-vector cosine links inside one page: >= 0.55, at most 4, score desc + id asc. */
internal fun starMapNeighborIds(
    nodes: List<StarMapLightNode>,
    rawVectors: Map<String, DoubleArray>
): Map<String, List<String>> {
    val eligible = nodes.filter { it.projected != null }.sortedBy { it.id }
    val result = nodes.associate { it.id to emptyList<String>() }.toMutableMap()
    val withRaw = eligible.filter { it.id in rawVectors }
    if (withRaw.size >= 2) {
        val first = rawVectors.getValue(withRaw.first().id)
        val firstValid = MemoryVectorIndex.valid(first)
        val identicalDirection = firstValid && withRaw.drop(1).all { node ->
            val other = rawVectors.getValue(node.id)
            other.size == first.size && MemoryVectorIndex.valid(other) &&
                runCatching { MemoryVectorIndex.cosine(first, other) }.getOrNull()?.let { it >= 1.0 - 1e-12 } == true
        }
        // Constant identical vectors cannot distinguish neighbours; keep stars visible without inventing links.
        if (identicalDirection) return result
    }
    for (node in eligible) {
        val vector = rawVectors[node.id] ?: continue
        val links = mutableListOf<Pair<String, Double>>()
        for (other in eligible) {
            if (other.id == node.id) continue
            val otherVector = rawVectors[other.id] ?: continue
            val score = MemoryVectorIndex.safeScore(vector, otherVector) ?: continue
            if (score >= STAR_MAP_MIN_NEIGHBOR_SCORE) links += other.id to score
        }
        links.sortWith(compareByDescending<Pair<String, Double>> { it.second }.thenBy { it.first })
        result[node.id] = links.take(STAR_MAP_MAX_NEIGHBORS).map { it.first }
    }
    return result
}

/**
 * Cross-page semantic bridges computed offline from the already-projected 64-d vectors.
 * Bounded to nearby semantic sibling pages so complexity stays O(N) even for large libraries;
 * constant/degenerate directions never invent links.
 */
internal fun computeStarMapBridges(
    pageDrafts: List<List<StarMapLightNode>>,
    titles: List<String>
): Map<String, StarMapBridge> {
    if (pageDrafts.size < 2) return emptyMap()
    val allProjected = pageDrafts.flatten().filter { it.projected != null }
    if (allProjected.size >= 2) {
        val first = allProjected.first().projected
        val identical = allProjected.drop(1).all { other ->
            val score = starProjectionCosine(first, other.projected)
            score != null && score >= 1.0 - 1e-6
        }
        if (identical) return emptyMap()
    }
    val result = mutableMapOf<String, StarMapBridge>()
    for (pageIndex in pageDrafts.indices) {
        val fromPage = maxOf(0, pageIndex - 3)
        val toPage = minOf(pageDrafts.lastIndex, pageIndex + 3)
        for (node in pageDrafts[pageIndex]) {
            val proj = node.projected ?: continue
            var bestScore = STAR_MAP_MIN_BRIDGE_SCORE
            var bestDist = Int.MAX_VALUE
            var bestPage = -1
            var bestId = ""
            for (otherPage in fromPage..toPage) {
                if (otherPage == pageIndex) continue
                val dist = kotlin.math.abs(otherPage - pageIndex)
                for (other in pageDrafts[otherPage]) {
                    if (other.dimensions != node.dimensions) continue
                    val score = starProjectionCosine(proj, other.projected) ?: continue
                    val better = when {
                        score > bestScore + 1e-9 -> true
                        bestPage < 0 && score >= STAR_MAP_MIN_BRIDGE_SCORE -> true
                        bestPage >= 0 && kotlin.math.abs(score - bestScore) <= 1e-9 ->
                            dist < bestDist || (dist == bestDist && other.id < bestId)
                        else -> false
                    }
                    if (better) {
                        bestScore = score
                        bestDist = dist
                        bestPage = otherPage
                        bestId = other.id
                    }
                }
            }
            if (bestPage >= 0) {
                result[node.id] = StarMapBridge(bestPage, bestId, titles[bestPage])
            }
        }
    }
    return result
}

/**
 * Pure assembly stage shared by production (raw vectors fetched page-by-page) and JVM tests.
 * No network or disk work; the caller provides only page-local raw vectors on demand.
 */
internal suspend fun assembleStarMap(
    role: String,
    nodes: List<StarMapLightNode>,
    indexableCount: Int,
    signature: String,
    modelStamp: String,
    rawLoader: suspend (List<StarMapLightNode>) -> Map<String, DoubleArray>
): StarMapLoadResult {
    currentCoroutineContext().ensureActive()
    if (nodes.size < 3) return StarMapLoadResult.Insufficient(nodes.size, indexableCount, signature, modelStamp)
    val groups = nodes.groupBy { it.dimensions }.toList().sortedWith(
        compareByDescending<Pair<Int, List<StarMapLightNode>>> { it.second.size }.thenByDescending { it.first }
    )
    val pageDrafts = mutableListOf<List<StarMapLightNode>>()
    for ((_, group) in groups) {
        pageDrafts += paginateStarNodes(group.sortedBy { it.id })
    }
    val rawTitles = pageDrafts.map { pageNodes -> starMapPageTitle(pageNodes.map { it.memory }) }
    val titles = disambiguateStarPageTitles(rawTitles)
    val bridges = computeStarMapBridges(pageDrafts, titles)
    val pages = mutableListOf<StarMapPage>()
    for ((pageIndex, pageNodes) in pageDrafts.withIndex()) {
        currentCoroutineContext().ensureActive()
        val raw = rawLoader(pageNodes)
        val coordinates = assignStarPageCoordinates(pageNodes, raw)
        val neighbors = starMapNeighborIds(pageNodes, raw)
        val stars = pageNodes.sortedBy { it.id }.map { node ->
            val coordinate = coordinates.getValue(node.id)
            val rawZ = starHashFloat("z:${node.id}") * 2f - 1f
            val depthZ = if (node.memory.core) (rawZ * 0.55f + 0.30f).coerceIn(-1f, 1f) else rawZ.coerceIn(-1f, 1f)
            StarMapStar(
                memoryId = node.id,
                x = coordinate.first,
                y = coordinate.second,
                neighborIds = neighbors[node.id].orEmpty(),
                z = depthZ,
                bridge = bridges[node.id]
            )
        }
        pages += StarMapPage(pageIndex, titles[pageIndex], stars)
    }
    return StarMapLoadResult.Ready(StarMapBook(role, pages), signature, modelStamp)
}
