package app.lianxu.independent

/** Where the chat list should rest the first time a conversation page opens. */
internal sealed interface ChatEntryAnchor {
    /** Scroll to this message once. */
    data class Message(val messageId: Long) : ChatEntryAnchor
    /** Pin the newest bubble to the bottom edge. */
    data object Bottom : ChatEntryAnchor
}

/**
 * Pure entry decision, kept out of the composable so the "don't drag me back to old messages"
 * rule can be tested without a device.
 */
internal object ChatEntry {
    /**
     * A tapped notification always wins. Otherwise only an unread proactive message that came
     * **after** the user's own last line is worth anchoring: it is the newest stretch of the
     * conversation. Anything the user already answered is history, so the page stays at the bottom.
     * Among the qualifying rows the earliest one is shown first.
     */
    fun anchor(notificationTarget: Long?, lastSeen: Long?, unreadProactive: List<Long>, newestUserId: Long?): ChatEntryAnchor = when {
        notificationTarget != null -> ChatEntryAnchor.Message(notificationTarget)
        lastSeen != null -> ChatEntryAnchor.Bottom
        else -> unreadProactive.filter { it > (newestUserId ?: Long.MIN_VALUE) }.minOrNull()
            ?.let { ChatEntryAnchor.Message(it) } ?: ChatEntryAnchor.Bottom
    }
}

/** Distance and copy rules for the "back to the bottom" control. */
internal object ChatJumpBottom {
    /** Items between the last visible row and the end that still allow one smooth scroll. */
    const val NEAR_ITEMS = 10
    /** How far above the end a long history teleports before the final smooth scroll. */
    const val TELEPORT_BACKOFF = 8

    fun label(newCount: Int): String = if (newCount <= 1) "新消息" else "$newCount 条新消息"

    /** True when the end is so far away that animating the whole distance would feel sluggish. */
    fun needsTeleport(lastVisibleIndex: Int, lastIndex: Int): Boolean =
        lastIndex - lastVisibleIndex > NEAR_ITEMS

    fun teleportTarget(lastIndex: Int): Int = (lastIndex - TELEPORT_BACKOFF).coerceAtLeast(0)

    /**
     * Pixels still hidden below the viewport. Zero means the newest bubble is flush with the
     * bottom edge, so a one-pixel offset change never flashes the control.
     */
    fun distanceFromBottom(lastVisibleIndex: Int, lastIndex: Int, lastVisibleEnd: Float, viewportEnd: Float): Float {
        if (lastVisibleIndex < lastIndex) return Float.MAX_VALUE
        return (lastVisibleEnd - viewportEnd).coerceAtLeast(0f)
    }

    fun visible(distance: Float, thresholdPx: Float): Boolean = distance > thresholdPx
}

internal data class ChatJumpUnreadSnapshot(
    val baseline: Long?,
    val streamingNew: Int,
    val savedNew: Int,
    val newCount: Int,
    val seenDraftBubbles: Int,
    val draftFullySeen: Boolean,
    val exemptAssistantIds: Set<Long>,
)

internal data class ChatJumpUnreadState(
    val friendId: String? = null,
    val baseline: Long? = null,
    val draftTurn: String? = null,
    val draftAttempt: Int? = null,
    val draftBubbles: Int = 0,
    val seenDraftBubbles: Int = 0,
    val lastDraftTurn: String? = null,
    val lastDraftAttempt: Int? = null,
    val lastDraftFullySeen: Boolean = false,
    val exemptAssistantIds: Set<Long> = emptySet(),
    val seenRevealed: Map<Long, Int> = emptyMap(),
    val exemptDraftMatched: Boolean = false,
)

internal data class ChatJumpUnreadUpdate(val state: ChatJumpUnreadState, val snapshot: ChatJumpUnreadSnapshot)

/**
 * Pure in-memory unread/draft handoff policy. A streaming turn counts as one item regardless of
 * bubble count, stays silent while zero bubbles exist or the user is at the bottom, and hands
 * off to its saved row without a flicker. Fully watched drafts exempt only their own message id.
 *
 * Compose calls prepare() during composition and commits the result in SideEffect so a cancelled
 * or retried composition never mutates tracker state.
 */
internal class ChatJumpUnreadTracker(initial: ChatJumpUnreadState = ChatJumpUnreadState()) {
    private var state = initial

    fun prepare(
        friendId: String,
        messages: List<Message>,
        previewKey: Pair<String, Int>?,
        previewBubbles: Int,
        pacedShown: Int,
        atBottom: Boolean,
        revealedCount: (Long) -> Int = { 1 },
        watchedIds: Set<Long>? = null,
        messageById: Map<Long, Message>? = null,
        turnKey: (Long) -> Pair<String, Int>?,
    ): ChatJumpUnreadUpdate {
        var previousFriend = state.friendId
        var baseline = state.baseline
        var draftTurn = state.draftTurn
        var draftAttempt = state.draftAttempt
        var draftBubbles = state.draftBubbles
        var seenDraftBubbles = state.seenDraftBubbles
        var lastDraftTurn = state.lastDraftTurn
        var lastDraftAttempt = state.lastDraftAttempt
        var lastDraftFullySeen = state.lastDraftFullySeen
        var exemptDraftMatched = state.exemptDraftMatched
        val exemptAssistantIds = state.exemptAssistantIds.toMutableSet()
        val seenRevealed = state.seenRevealed.toMutableMap()

        val friendChanged = previousFriend != friendId
        if (friendChanged) {
            previousFriend = friendId
            baseline = null
            draftTurn = null
            draftAttempt = null
            draftBubbles = 0
            seenDraftBubbles = 0
            lastDraftTurn = null
            lastDraftAttempt = null
            lastDraftFullySeen = false
            exemptDraftMatched = false
            exemptAssistantIds.clear()
            seenRevealed.clear()
        }
        val latestVisibleIncoming = if (watchedIds != null) {
            var found: Long? = null
            for (message in messages.asReversed()) {
                if (!message.mine && revealedCount(message.id) > 0) {
                    found = message.id
                    break
                }
            }
            found
        } else {
            messages.asSequence()
                .filter { !it.mine && revealedCount(it.id) > 0 }
                .maxOfOrNull { it.id }
        }
        if (baseline == null && messages.isNotEmpty()) baseline = latestVisibleIncoming ?: 0L
        val firstObservation = friendChanged || state.baseline == null

        fun resolveMessages(ids: Set<Long>): Map<Long, Message> {
            if (ids.isEmpty()) return emptyMap()
            if (messageById != null) {
                return buildMap(ids.size) {
                    ids.forEach { id -> messageById[id]?.let { put(id, it) } }
                }
            }
            val pendingLookup = ids.toMutableSet()
            return buildMap(ids.size) {
                for (message in messages.asReversed()) {
                    if (pendingLookup.remove(message.id)) {
                        put(message.id, message)
                        if (pendingLookup.isEmpty()) break
                    }
                }
            }
        }

        if (firstObservation) {
            if (watchedIds != null) {
                resolveMessages(watchedIds).values.forEach { message ->
                    if (!message.mine) {
                        seenRevealed[message.id] = revealedCount(message.id).coerceAtLeast(0)
                    }
                }
            } else {
                messages.filter { !it.mine }.forEach { seenRevealed[it.id] = revealedCount(it.id).coerceAtLeast(0) }
            }
        }

        val previousDraft = draftTurn?.let { turn -> draftAttempt?.let { attempt -> turn to attempt } }
        if (previousDraft != previewKey) {
            if (previousDraft != null) {
                lastDraftTurn = previousDraft.first
                lastDraftAttempt = previousDraft.second
                lastDraftFullySeen = draftBubbles > 0 && seenDraftBubbles >= draftBubbles
                exemptDraftMatched = false
            }
            draftTurn = previewKey?.first
            draftAttempt = previewKey?.second
            draftBubbles = 0
            seenDraftBubbles = 0
        }
        val shownDraftCount = if (previewKey != null) minOf(pacedShown.coerceAtLeast(0), previewBubbles.coerceAtLeast(0)) else 0
        if (previewKey != null) {
            draftBubbles = previewBubbles.coerceAtLeast(0)
            if (atBottom) seenDraftBubbles = maxOf(seenDraftBubbles, shownDraftCount)
        }
        if (atBottom) baseline = maxOf(baseline ?: 0L, latestVisibleIncoming ?: 0L)

        if (atBottom) {
            if (watchedIds != null) {
                val watchedMessages = resolveMessages(watchedIds)
                watchedMessages.values.forEach { message ->
                    if (!message.mine) {
                        val shown = revealedCount(message.id).coerceAtLeast(0)
                        seenRevealed[message.id] = maxOf(seenRevealed[message.id] ?: 0, shown)
                    }
                }
                if (seenRevealed.isNotEmpty()) {
                    val currentBaseline = baseline ?: 0L
                    val aboveBaselineExisting = if (messageById == null) {
                        val needed = seenRevealed.keys.filterTo(mutableSetOf()) { it !in watchedIds && it > currentBaseline }
                        if (needed.isEmpty()) emptySet() else buildSet {
                            for (message in messages.asReversed()) {
                                if (message.id <= currentBaseline) break
                                if (message.id in needed) {
                                    add(message.id)
                                    if (size == needed.size) break
                                }
                            }
                        }
                    } else emptySet()
                    seenRevealed.keys.removeAll { id ->
                        if (id in watchedIds) {
                            val exists = if (messageById != null) id in messageById else id in watchedMessages
                            !exists
                        } else if (id <= currentBaseline) {
                            true
                        } else {
                            val exists = if (messageById != null) id in messageById else id in aboveBaselineExisting
                            !exists
                        }
                    }
                }
            } else {
                messages.filter { !it.mine }.forEach { message ->
                    val shown = revealedCount(message.id).coerceAtLeast(0)
                    if (shown > 0) seenRevealed[message.id] = maxOf(seenRevealed[message.id] ?: 0, shown)
                }
            }
        }

        val lastTurn = lastDraftTurn
        val lastAttempt = lastDraftAttempt
        if (lastDraftFullySeen && !exemptDraftMatched && lastTurn != null && lastAttempt != null) {
            val minId = baseline ?: 0L
            for (message in messages.asReversed()) {
                if (watchedIds != null && message.id < minId) break
                if (!message.mine && message.id !in exemptAssistantIds && turnKey(message.id) == (lastTurn to lastAttempt)) {
                    exemptAssistantIds += message.id
                    exemptDraftMatched = true
                    break
                }
            }
        }
        val streamingNew = if (previewKey != null && shownDraftCount > seenDraftBubbles) 1 else 0
        val savedNew = if (atBottom) 0 else if (watchedIds != null) {
            val currentBaseline = baseline ?: 0L
            var count = 0
            val checked = HashSet<Long>()
            fun consider(message: Message) {
                if (!checked.add(message.id)) return
                if (!message.mine && message.id !in exemptAssistantIds) {
                    val shown = revealedCount(message.id).coerceAtLeast(0)
                    val seen = seenRevealed[message.id] ?: if (message.id <= currentBaseline) Int.MAX_VALUE else 0
                    if (shown > seen) count++
                }
            }
            for (message in messages.asReversed()) {
                if (message.id <= currentBaseline) break
                consider(message)
            }
            val extraIds = buildSet {
                watchedIds.forEach { if (it !in checked) add(it) }
                seenRevealed.keys.forEach { if (it !in checked) add(it) }
            }
            if (extraIds.isNotEmpty()) {
                resolveMessages(extraIds).values.forEach { consider(it) }
            }
            count
        } else {
            messages.count { message ->
                !message.mine && message.id !in exemptAssistantIds &&
                    revealedCount(message.id) > (seenRevealed[message.id] ?: 0)
            }
        }
        val next = ChatJumpUnreadState(
            friendId = previousFriend,
            baseline = baseline,
            draftTurn = draftTurn,
            draftAttempt = draftAttempt,
            draftBubbles = draftBubbles,
            seenDraftBubbles = seenDraftBubbles,
            lastDraftTurn = lastDraftTurn,
            lastDraftAttempt = lastDraftAttempt,
            lastDraftFullySeen = lastDraftFullySeen,
            exemptAssistantIds = exemptAssistantIds.toSet(),
            seenRevealed = seenRevealed.toMap(),
            exemptDraftMatched = exemptDraftMatched,
        )
        val snapshot = ChatJumpUnreadSnapshot(
            baseline = baseline,
            streamingNew = streamingNew,
            savedNew = savedNew,
            newCount = streamingNew + savedNew,
            seenDraftBubbles = seenDraftBubbles,
            draftFullySeen = if (previewKey == null && lastTurn != null) lastDraftFullySeen else draftBubbles > 0 && seenDraftBubbles >= draftBubbles,
            exemptAssistantIds = exemptAssistantIds.toSet(),
        )
        return ChatJumpUnreadUpdate(next, snapshot)
    }

    fun commit(update: ChatJumpUnreadUpdate) {
        state = update.state
    }

    fun update(
        friendId: String,
        messages: List<Message>,
        previewKey: Pair<String, Int>?,
        previewBubbles: Int,
        pacedShown: Int,
        atBottom: Boolean,
        revealedCount: (Long) -> Int = { 1 },
        watchedIds: Set<Long>? = null,
        messageById: Map<Long, Message>? = null,
        turnKey: (Long) -> Pair<String, Int>?,
    ): ChatJumpUnreadSnapshot {
        val update = prepare(friendId, messages, previewKey, previewBubbles, pacedShown, atBottom, revealedCount, watchedIds, messageById, turnKey)
        commit(update)
        return update.snapshot
    }
}
