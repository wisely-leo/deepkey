package com.copydeep.deepkey.ime.chinese

import com.copydeep.deepkey.core.model.CandidateSource
import com.copydeep.deepkey.core.model.PinyinTapHint
import com.copydeep.deepkey.core.model.ResolvedCandidate

/**
 * Pure query-result extraction, stray-English filtering, and 26-key shadow
 * correction merging for [RimeChineseEngine].
 *
 * Replaces the engine's four parallel raw arrays with strongly typed
 * [ResolvedCandidate] items so raw Rime, shadow-corrected, and future
 * mixed-English candidates flow through one unified pipeline.
 *
 * Scratch buffers ([nativeMenuSpans], [nativeMenuComments]) are owned here and
 * must only be accessed while the caller holds the scheduler's `nativeLock`.
 */
internal class RimeCandidatePipeline {

    data class QueryResult(
        val candidates: List<ResolvedCandidate>,
        val texts: List<String>,
        val firstComment: String?,
        val firstEnd: Int,
    )

    private val nativeMenuSpans = IntArray(MENU_LIMIT + 1)
    private val nativeMenuComments = arrayOfNulls<String>(MENU_COMMENT_LIMIT)

    fun computeCorrectionPlan(
        query: String,
        t9: Boolean,
        tapHints: List<PinyinTapHint>,
        correctionEnabled: Boolean,
        fuzzyEnabled: Boolean,
    ): PinyinCorrectionPlanner.Plan? =
        if (!t9 && correctionEnabled) {
            PinyinCorrectionPlanner.plan(
                raw = query,
                tapHints = tapHints,
                fuzzyPinyin = fuzzyEnabled,
            )
        } else {
            null
        }

    fun prepareSelectionMenuLocked(
        session: Long,
        bridge: RimeChineseEngine.NativeBridge,
        targetQuery: String,
        originalIndex: Int,
    ) {
        bridge.setInput(session, targetQuery)
        bridge.menu(session, (originalIndex + 1).coerceAtMost(MENU_LIMIT), nativeMenuSpans, null)
    }

    fun executeQueryLocked(
        session: Long,
        bridge: RimeChineseEngine.NativeBridge,
        query: String,
        t9: Boolean,
        reuseSession: Boolean,
        correctionPlan: PinyinCorrectionPlanner.Plan?,
        onSessionQueryUpdated: (String) -> Unit,
    ): QueryResult {
        val commentsArg = if (t9) nativeMenuComments else null
        if (!reuseSession) bridge.setInput(session, query)
        var texts = bridge.menu(session, MENU_LIMIT, nativeMenuSpans, commentsArg)
        if (reuseSession && texts.isNullOrEmpty()) {
            // Some sessions only answer after a fresh set_input; fall back
            // without losing the buffer.
            bridge.setInput(session, query)
            texts = bridge.menu(session, MENU_LIMIT, nativeMenuSpans, commentsArg)
        }
        onSessionQueryUpdated(query)
        val raw = texts ?: emptyArray()
        if (t9 && raw.size < nativeMenuComments.size) {
            nativeMenuComments.fill(null, raw.size, nativeMenuComments.size)
        }
        val start = nativeMenuSpans[0]
        val resolved = ArrayList<ResolvedCandidate>(raw.size)
        val displayTexts = ArrayList<String>(raw.size)
        var firstComment: String? = null
        var firstEnd = 0
        for (i in raw.indices) {
            if (resolved.size >= MENU_LIMIT) break
            val candidate = raw[i]
            if (!isEnglishCandidate(candidate)) {
                val endOffset = (nativeMenuSpans[i + 1] - start).coerceAtLeast(0)
                if (resolved.isEmpty() && t9) {
                    firstComment = if (i < nativeMenuComments.size) nativeMenuComments[i] else null
                    firstEnd = endOffset
                }
                resolved.add(
                    ResolvedCandidate(
                        text = candidate,
                        consumedRawLength = endOffset,
                        source = CandidateSource.RimeRaw(originalIndex = i),
                    ),
                )
                displayTexts.add(candidate)
            }
        }
        val rawResult = QueryResult(
            candidates = resolved,
            texts = displayTexts,
            firstComment = firstComment,
            firstEnd = firstEnd,
        )
        // Skip shadow setInput when reusing a confirmed-prefix session so
        // SetInput() never clears librime's confirmed prefix and breaks
        // multi-segment phrase learning.
        return if (correctionPlan != null && !reuseSession) {
            runShadowCorrectionLocked(
                session = session,
                bridge = bridge,
                rawQuery = query,
                rawResult = rawResult,
                plan = correctionPlan,
                onSessionQueryUpdated = onSessionQueryUpdated,
            )
        } else {
            rawResult
        }
    }

    /**
     * Runs a throwaway menu query for [query] and returns its candidate texts.
     * The caller holds the native lock and must restore the live input
     * afterwards so the cached menu of the live buffer stays selectable.
     */
    fun previewTextsLocked(
        session: Long,
        bridge: RimeChineseEngine.NativeBridge,
        query: String,
    ): List<String> {
        bridge.setInput(session, query)
        return bridge.menu(session, MENU_LIMIT, nativeMenuSpans, null)
            ?.filterNot { isEnglishCandidate(it) }
            ?.take(MENU_LIMIT)
            ?: emptyList()
    }

    private fun runShadowCorrectionLocked(
        session: Long,
        bridge: RimeChineseEngine.NativeBridge,
        rawQuery: String,
        rawResult: QueryResult,
        plan: PinyinCorrectionPlanner.Plan,
        onSessionQueryUpdated: (String) -> Unit,
    ): QueryResult {
        val tailLength = plan.correctedQuery.length - plan.fullPrefixLength
        val shadowQuery = if (tailLength >= 2) {
            plan.correctedQuery.substring(0, plan.fullPrefixLength)
        } else {
            plan.correctedQuery
        }
        bridge.setInput(session, shadowQuery)
        onSessionQueryUpdated(shadowQuery)
        val shadowRaw = bridge.menu(session, SHADOW_MENU_LIMIT, nativeMenuSpans, null) ?: return rawResult
        if (shadowRaw.isEmpty()) return rawResult

        val shadowStart = nativeMenuSpans[0]
        val maxShadows = when (plan.placement) {
            PinyinCorrectionPlanner.Placement.TOP -> MAX_TOP_CORRECTIONS
            PinyinCorrectionPlanner.Placement.SECOND -> MAX_SECOND_CORRECTIONS
        }
        val shadowCandidates = ArrayList<ResolvedCandidate>(maxShadows)
        val shadowSeen = HashSet<String>(maxShadows * 2)
        fun collectShadowMatches(minEnd: Int) {
            for (i in shadowRaw.indices) {
                if (shadowCandidates.size >= maxShadows) break
                val candidate = shadowRaw[i]
                if (isEnglishCandidate(candidate)) continue
                val endOffset = (nativeMenuSpans[i + 1] - shadowStart).coerceAtLeast(0)
                if (endOffset < minEnd) continue
                if (!shadowSeen.add(candidate)) continue
                shadowCandidates.add(
                    ResolvedCandidate(
                        text = candidate,
                        consumedRawLength = plan.mapConsumedToRaw(endOffset, rawQuery.length),
                        source = CandidateSource.RimeShadow(
                            originalIndex = i,
                            shadowQuery = shadowQuery,
                        ),
                    ),
                )
            }
        }
        collectShadowMatches(shadowQuery.length)
        if (shadowCandidates.size < maxShadows && plan.fullPrefixLength < shadowQuery.length) {
            collectShadowMatches(plan.fullPrefixLength)
        }
        if (shadowCandidates.isEmpty()) return rawResult

        val capacity = (rawResult.candidates.size + shadowCandidates.size).coerceAtMost(MENU_LIMIT)
        val mergedCandidates = ArrayList<ResolvedCandidate>(capacity)
        val mergedTexts = ArrayList<String>(capacity)
        val seen = HashSet<String>(capacity * 2)

        fun appendCandidate(item: ResolvedCandidate) {
            if (mergedCandidates.size >= capacity) return
            if (!seen.add(item.text)) return
            mergedCandidates.add(item)
            mergedTexts.add(item.text)
        }

        when (plan.placement) {
            PinyinCorrectionPlanner.Placement.TOP -> {
                for (s in shadowCandidates) appendCandidate(s)
                for (r in rawResult.candidates) appendCandidate(r)
            }
            PinyinCorrectionPlanner.Placement.SECOND -> {
                rawResult.candidates.firstOrNull()?.let(::appendCandidate)
                for (s in shadowCandidates) appendCandidate(s)
                for (i in 1 until rawResult.candidates.size) {
                    appendCandidate(rawResult.candidates[i])
                }
            }
        }

        return QueryResult(
            candidates = mergedCandidates,
            texts = mergedTexts,
            firstComment = null,
            firstEnd = 0,
        )
    }

    companion object {
        const val MENU_LIMIT = 100
        const val MENU_COMMENT_LIMIT = 8
        private const val SHADOW_MENU_LIMIT = 8
        private const val MAX_TOP_CORRECTIONS = 3
        private const val MAX_SECOND_CORRECTIONS = 1

        /**
         * Defensive filter keeping Chinese mode free of pure-English entries
         * (such as sample rows in upstream custom_phrase.txt).
         */
        fun isEnglishCandidate(text: String): Boolean {
            if (text.length < 3) return false
            if (!isAsciiLetter(text[0]) ||
                !isAsciiLetter(text[1]) ||
                !isAsciiLetter(text[2])
            ) {
                return false
            }
            return !containsHan(text)
        }

        private fun isAsciiLetter(character: Char): Boolean =
            character in 'a'..'z' || character in 'A'..'Z'

        private fun containsHan(text: String): Boolean {
            var index = 0
            while (index < text.length) {
                val codePoint = Character.codePointAt(text, index)
                if (Character.UnicodeScript.of(codePoint) == Character.UnicodeScript.HAN) {
                    return true
                }
                index += Character.charCount(codePoint)
            }
            return false
        }
    }
}
