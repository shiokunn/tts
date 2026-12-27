package dev.irodori.tts.core

/**
 * Pure tag-editing model for the STEP2 editor.
 *
 * A document snapshot owns prose and anchored overlays. Editing prose rebases the
 * overlays atomically; serialization never rewrites the stored prose.
 *
 * The placement model keeps an optional [TagPlacement.parentId] and allows a tree of
 * spans, so future versions can support nested scoped tags without changing storage.
 * The v1 validator still rejects creating overlapping/nested ranges; legacy nested tags
 * already present in the body are kept verbatim in the body text (never converted).
 */
enum class PlacementKind { INLINE, SCOPE }

enum class PlacementStatus { ACTIVE, NEEDS_REVIEW }

data class TagPlacement(
    val id: Long,
    val kind: PlacementKind,
    /** INLINE: inner text, e.g. `pause`. SCOPE: tag name, e.g. `whisper`. */
    val payload: String,
    /** INLINE: insertion boundary offset. SCOPE: inclusive start character offset. */
    val start: Int,
    /** INLINE: same as [start]. SCOPE: exclusive end character offset. */
    val end: Int = start,
    /** Reserved for nested scope trees (future). */
    val parentId: Long? = null,
    val status: PlacementStatus = PlacementStatus.ACTIVE,
)

/** Tags that Irodori TTS actually interprets. Anything else stays untouched in the body. */
object TagSyntax {
    val scopedNames: Set<String> = setOf(
        "whisper", "emphasis", "soft", "fast", "slow", "stress", "forceful",
    )

    fun isSupportedScope(name: String): Boolean = name.lowercase() in scopedNames

    /** Free/bracket tag payload rules: non-empty, single line, no bracket characters. */
    fun normalizeInlinePayload(value: String): String? {
        val cleaned = value.trim().trim('[', ']', ' ', '\u3000')
        if (cleaned.isEmpty()) return null
        if (cleaned.any { it == '\n' || it == '\r' || it == '[' || it == ']' || it == '<' || it == '>' }) {
            return null
        }
        return cleaned
    }

    fun normalizeGlobalTag(value: String): String? = TagParser.normalizeGlobalTag(value)
}

data class TagDocument(
    val body: String = "",
    val globalTags: List<String> = emptyList(),
    val placements: List<TagPlacement> = emptyList(),
) {
    /** Body with inline and scoped tags serialized; the global prefix is not included. */
    fun composeBody(): String {
        if (placements.isEmpty()) return body
        val valid = placements.filter { placement ->
            body.isNotBlank() && placement.status == PlacementStatus.ACTIVE &&
                placement.start in 0..body.length && when (placement.kind) {
                PlacementKind.INLINE -> TagSyntax.normalizeInlinePayload(placement.payload) == placement.payload
                PlacementKind.SCOPE -> TagSyntax.isSupportedScope(placement.payload) &&
                    placement.end in 0..body.length && placement.start < placement.end
            }
        }
        val sb = StringBuilder(body.length + valid.size * 12)
        for (offset in 0..body.length) {
            valid.asSequence()
                .filter { it.kind == PlacementKind.SCOPE && it.end == offset }
                .sortedBy { it.id }
                .forEach { sb.append("</").append(it.payload).append('>') }
            valid.asSequence()
                .filter { it.kind == PlacementKind.INLINE && it.start == offset }
                .sortedBy { it.id }
                .forEach { sb.append('[').append(it.payload).append(']') }
            valid.asSequence()
                .filter { it.kind == PlacementKind.SCOPE && it.start == offset }
                .sortedBy { it.id }
                .forEach { sb.append('<').append(it.payload).append('>') }
            if (offset < body.length) sb.append(body[offset])
        }
        return sb.toString()
    }

    /** Final prompt sent to speech.cpp: global prefix + body with inline/scope tags. */
    fun composePrompt(): String = TagParser.composePrompt(composeBody(), globalTags)
}

data class TagEditState(
    val body: String = "",
    val globalTags: List<String> = emptyList(),
    val placements: List<TagPlacement> = emptyList(),
    val nextId: Long = 1L,
    val undoStack: List<TagDocument> = emptyList(),
    val redoStack: List<TagDocument> = emptyList(),
) {
    val document: TagDocument get() = TagDocument(body, globalTags, placements)

    val canUndo: Boolean get() = undoStack.isNotEmpty()
    val canRedo: Boolean get() = redoStack.isNotEmpty()

    private fun commit(transform: (TagDocument) -> TagDocument): TagEditState {
        val before = document
        val after = transform(before)
        if (after == before) return this
        return copy(
            body = after.body,
            globalTags = after.globalTags,
            placements = after.placements,
            undoStack = (undoStack + before).takeLast(MAX_UNDO),
            redoStack = emptyList(),
        )
    }

    fun editBody(text: String, replace: Boolean = false): TagEditState = commit { doc ->
        doc.copy(body = text, placements = if (replace) emptyList() else TagRebase.rebase(doc.body, text, doc.placements))
    }

    /**
     * Applies syntax extracted from the prose. With [mergeExisting], placements already
     * anchored in the editor are rebased onto the cleaned prose instead of discarded.
     */
    fun importBody(result: TagImportResult, mergeExisting: Boolean = false): TagEditState {
        var assigned = maxOf(nextId, (placements.maxOfOrNull { it.id } ?: 0L) + 1)
        val merged = commit { doc ->
            val existing = if (mergeExisting) {
                TagRebase.rebase(doc.body, result.body, doc.placements)
            } else {
                emptyList()
            }
            val existingScopes = existing.filter { it.kind == PlacementKind.SCOPE }
            val imported = result.placements.map { placement ->
                val id = assigned++
                val conflicts = placement.kind == PlacementKind.SCOPE && existingScopes.any { scope ->
                    scope.start < placement.end && placement.start < scope.end
                }
                placement.copy(
                    id = id,
                    status = if (conflicts) PlacementStatus.NEEDS_REVIEW else PlacementStatus.ACTIVE,
                )
            }
            doc.copy(body = result.body, placements = existing + imported)
        }
        return merged.copy(nextId = maxOf(merged.nextId, assigned))
    }

    fun addInline(payload: String, offset: Int): TagEditState {
        val normalized = TagSyntax.normalizeInlinePayload(payload) ?: return this
        val safe = offset.coerceIn(0, body.length)
        var id = nextId
        val next = commit { doc ->
            doc.copy(
                placements = doc.placements + TagPlacement(
                    id = id,
                    kind = PlacementKind.INLINE,
                    payload = normalized,
                    start = safe,
                    end = safe,
                ),
            )
        }
        if (next !== this) id += 1
        return next.copy(nextId = id)
    }

    /** Adds a scoped tag; returns null when the range is invalid or overlaps/nests an existing scope. */
    fun addScope(name: String, start: Int, end: Int): TagEditState? {
        val normalizedName = name.lowercase()
        if (!TagSyntax.isSupportedScope(normalizedName)) return null
        val s = start.coerceIn(0, body.length)
        val e = end.coerceIn(0, body.length)
        if (s >= e) return null
        if (findScopeConflict(s, e) != null) return null
        val id = nextId
        val next = commit { doc ->
            doc.copy(
                placements = doc.placements + TagPlacement(
                    id = id,
                    kind = PlacementKind.SCOPE,
                    payload = normalizedName,
                    start = s,
                    end = e,
                ),
            )
        }
        if (next === this) return null
        return next.copy(nextId = id + 1)
    }

    fun remove(id: Long): TagEditState = commit { doc ->
        doc.copy(placements = doc.placements.filterNot { it.id == id || it.parentId == id })
    }

    fun moveInline(id: Long, newStart: Int): TagEditState = commit { doc ->
        val safe = newStart.coerceIn(0, body.length)
        doc.copy(
            placements = doc.placements.map {
                if (it.id == id && it.kind == PlacementKind.INLINE && it.start != safe) {
                    it.copy(start = safe, end = safe, status = PlacementStatus.ACTIVE)
                } else {
                    it
                }
            },
        )
    }

    fun updateScope(id: Long, newStart: Int, newEnd: Int): TagEditState? {
        val s = newStart.coerceIn(0, body.length)
        val e = newEnd.coerceIn(0, body.length)
        if (s >= e) return null
        val target = placements.firstOrNull { it.id == id && it.kind == PlacementKind.SCOPE } ?: return null
        if (findScopeConflict(s, e, ignoreId = id) != null) return null
        val next = commit { doc ->
            doc.copy(
                placements = doc.placements.map {
                    if (it.id == target.id) {
                        it.copy(start = s, end = e, status = PlacementStatus.ACTIVE)
                    } else {
                        it
                    }
                },
            )
        }
        return next
    }

    fun toggleGlobal(payload: String): TagEditState {
        val normalized = TagSyntax.normalizeGlobalTag(payload) ?: return this
        return commit { doc ->
            doc.copy(
                globalTags = if (normalized in doc.globalTags) {
                    doc.globalTags - normalized
                } else {
                    doc.globalTags + normalized
                },
            )
        }
    }

    fun addGlobal(payload: String): TagEditState {
        val normalized = TagSyntax.normalizeGlobalTag(payload) ?: return this
        if (normalized in globalTags) return this
        return commit { doc -> doc.copy(globalTags = doc.globalTags + normalized) }
    }

    fun removeGlobal(payload: String): TagEditState = commit { doc ->
        doc.copy(globalTags = doc.globalTags - payload)
    }

    fun clearTagsKeepingBody(): TagEditState = commit { doc ->
        doc.copy(globalTags = emptyList(), placements = emptyList())
    }

    fun replaceAll(body: String, globalTags: List<String> = this.globalTags, placements: List<TagPlacement> = this.placements): TagEditState {
        val maxId = placements.maxOfOrNull { it.id } ?: 0L
        return copy(
            body = body,
            globalTags = globalTags,
            placements = placements,
            nextId = maxOf(nextId, maxId + 1),
        )
    }

    fun undo(): TagEditState {
        val previous = undoStack.lastOrNull() ?: return this
        return copy(
            body = previous.body,
            globalTags = previous.globalTags,
            placements = previous.placements,
            undoStack = undoStack.dropLast(1),
            redoStack = (redoStack + document).takeLast(MAX_UNDO),
        )
    }

    fun redo(): TagEditState {
        val next = redoStack.lastOrNull() ?: return this
        return copy(
            body = next.body,
            globalTags = next.globalTags,
            placements = next.placements,
            undoStack = (undoStack + document).takeLast(MAX_UNDO),
            redoStack = redoStack.dropLast(1),
        )
    }

    fun findScopeConflict(start: Int, end: Int, ignoreId: Long? = null): TagPlacement? =
        placements.firstOrNull {
            it.kind == PlacementKind.SCOPE && it.id != ignoreId &&
                it.start in 0..body.length && it.end in 0..body.length &&
                it.start < end && start < it.end
        }

    companion object {
        const val MAX_UNDO = 100

        fun fromDocument(doc: TagDocument): TagEditState {
            val maxId = doc.placements.maxOfOrNull { it.id } ?: 0L
            return TagEditState(
                body = doc.body,
                globalTags = doc.globalTags,
                placements = doc.placements,
                nextId = maxId + 1,
            )
        }
    }
}

data class TagImportResult(
    val body: String,
    val placements: List<TagPlacement>,
    /** True when unsupported/unclosed/nested tag syntax remains verbatim in [body]. */
    val hasLegacyUnsupportedTags: Boolean,
)

/**
 * Converts tag syntax pasted into STEP1 into placements anchored to the base prose.
 * Only the tag markers themselves are removed from the body; all prose characters,
 * spaces, newlines and punctuation are preserved byte-for-byte. Supported top-level
 * bracket tags and non-overlapping supported scoped tags are extracted; nested or
 * malformed tags stay untouched in the body and are reported as legacy.
 */
object TagImport {
    private val bracketRegex = Regex("\\[([^\\[\\]]+)]")
    private val scopeMarkerRegex = Regex("<(/?)([A-Za-z][A-Za-z0-9_-]*)>")

    private data class ScopeMarker(val closing: Boolean, val name: String, val start: Int, val end: Int)
    private data class ScopedPair(val open: ScopeMarker, val close: ScopeMarker)
    private data class RemovedRange(val start: Int, val end: Int)

    fun extract(raw: String): TagImportResult {
        val removed = mutableListOf<RemovedRange>()
        val extracted = mutableListOf<Pair<TagPlacement, Int>>() // placement in raw offsets -> payload kind
        var legacy = false

        // --- bracket tags ---
        bracketRegex.findAll(raw).forEach { match ->
            val payload = TagSyntax.normalizeInlinePayload(match.groupValues[1]) ?: run {
                legacy = true
                return@forEach
            }
            removed += RemovedRange(match.range.first, match.range.last + 1)
            extracted += TagPlacement(
                id = 0,
                kind = PlacementKind.INLINE,
                payload = payload,
                start = match.range.first,
            ) to PlacementKind.INLINE.ordinal
        }

        // --- scoped tags ---
        val markers = scopeMarkerRegex.findAll(raw).map { m ->
            ScopeMarker(
                closing = m.groupValues[1] == "/",
                name = m.groupValues[2],
                start = m.range.first,
                end = m.range.last + 1,
            )
        }.toList()
        val stack = ArrayDeque<ScopeMarker>()
        val pairs = mutableListOf<ScopedPair>()
        for (marker in markers) {
            val supported = TagSyntax.isSupportedScope(marker.name)
            if (!marker.closing) {
                stack.addLast(marker)
            } else {
                val index = stack.indexOfLast { it.name.equals(marker.name, ignoreCase = true) }
                if (index >= 0) {
                    val open = stack.removeAt(index)
                    // Anything still above the matched opener was not closed in order.
                    if (index < stack.size) {
                        legacy = true
                    }
                    if (supported) {
                        pairs += ScopedPair(open, marker)
                    } else {
                        legacy = true
                    }
                } else {
                    legacy = true
                }
            }
        }
        if (stack.isNotEmpty()) legacy = true

        // Reject overlapping scoped pairs (nested/crossing) from extraction; keep verbatim.
        val accepted = mutableListOf<ScopedPair>()
        for (pair in pairs.sortedBy { it.open.start }) {
            val overlaps = pairs.any { other ->
                other !== pair &&
                    (other.open.start < pair.close.end && pair.open.start < other.close.end) &&
                    !(other.open.start == pair.open.start && other.close.end == pair.close.end)
            }
            if (overlaps) {
                legacy = true
            } else {
                accepted += pair
            }
        }
        for (pair in accepted) {
            // Nested JS content between markers stays in the body; only markers are removed.
            removed += RemovedRange(pair.open.start, pair.open.end)
            removed += RemovedRange(pair.close.start, pair.close.end)
            // open marker start maps to boundary; close marker close-end maps to boundary.
            // Compute relative to removed marker ranges before this position.
            // We keep raw offsets for now and shift after sorting all removals.
            extracted += TagPlacement(
                id = 0,
                kind = PlacementKind.SCOPE,
                payload = pair.open.name.lowercase(),
                start = pair.open.start,
                end = pair.close.end,
            ) to PlacementKind.SCOPE.ordinal
        }

        // Check unsupported scoped-looking tags not part of accepted pairs (open/close unsupported).
        if (markers.any { !TagSyntax.isSupportedScope(it.name) }) legacy = true

        val sortedRemoved = removed.sortedBy { it.start }
        // Detect accidental overlaps in removal ranges (should not happen for accepted items).
        val merged = mutableListOf<RemovedRange>()
        for (r in sortedRemoved) {
            if (merged.isNotEmpty() && r.start < merged.last().end) {
                legacy = true
            } else {
                merged += r
            }
        }

        fun removedBefore(pos: Int): Int = merged.sumOf { r ->
            when {
                r.end <= pos -> r.end - r.start
                r.start < pos -> pos - r.start
                else -> 0
            }
        }

        val sb = StringBuilder(raw.length)
        var cursor = 0
        for (r in merged) {
            if (r.start > cursor) sb.append(raw, cursor, r.start)
            cursor = maxOf(cursor, r.end)
        }
        if (cursor < raw.length) sb.append(raw, cursor, raw.length)
        val body = sb.toString()

        val placements = extracted.mapIndexed { index, (placement, _) ->
            val newStart = placement.start - removedBefore(placement.start)
            val newEnd = if (placement.kind == PlacementKind.SCOPE) {
                placement.end - removedBefore(placement.end)
            } else {
                newStart
            }
            placement.copy(id = index + 1L, start = newStart, end = newEnd)
        }
        return TagImportResult(body = body, placements = placements, hasLegacyUnsupportedTags = legacy)
    }
}

/** Maps tag anchors across a STEP1 prose edit without silently dropping tags. */
object TagRebase {
    fun rebase(old: String, new: String, placements: List<TagPlacement>): List<TagPlacement> {
        if (old.isBlank() || new.isBlank()) return emptyList()
        if (old == new) return placements
        var prefix = 0
        val minLen = minOf(old.length, new.length)
        while (prefix < minLen && old[prefix] == new[prefix]) prefix++
        var suffix = 0
        while (suffix < minLen - prefix &&
            old[old.length - 1 - suffix] == new[new.length - 1 - suffix]
        ) {
            suffix++
        }
        val delta = new.length - old.length
        val oldChangeEnd = old.length - suffix
        val newChangeEnd = new.length - suffix

        if (prefix == 0 && suffix == 0) return emptyList()
        return placements.mapNotNull { p ->
            when {
                p.start >= oldChangeEnd -> p.copy(start = p.start + delta, end = p.end + delta)
                p.kind == PlacementKind.INLINE -> p.takeIf {
                    p.start < prefix || (p.start == prefix && newChangeEnd > prefix)
                }
                p.end <= prefix -> p
                p.start >= prefix && p.end <= oldChangeEnd -> {
                    if (newChangeEnd == prefix) null else p.copy(
                        start = prefix, end = newChangeEnd, status = PlacementStatus.NEEDS_REVIEW,
                    )
                }
                else -> p.copy(
                    start = if (p.start < prefix) p.start else newChangeEnd,
                    end = if (p.end > oldChangeEnd) p.end + delta else prefix,
                ).takeIf { it.start < it.end }
            }
        }
    }
}
