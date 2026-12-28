package com.copydeep.deepkey.ime.chinese

import com.copydeep.deepkey.core.model.CandidateSource
import com.copydeep.deepkey.core.model.PinyinTapHint
import com.copydeep.deepkey.core.model.ResolvedCandidate
import com.copydeep.deepkey.ime.prediction.Lexicon

/**
 * Unified query strategy resolution, Rime menu extraction, stray-English
 * filtering, shadow correction, and mixed-English merging for
 * [RimeChineseEngine].
 *
 * [resolveStrategy] classifies each QWERTY query once via
 * [PinyinSyllableAnalyzer.analyze] into either **Zone 1 (valid pinyin)** or
 * **Zone 2 (non-pinyin)** and emits exactly one [QueryStrategy], which
 * [executeQueryLocked] dispatches through a flat exhaustive `when`.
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
        val menuLimit: Int = MENU_LIMIT,
        val hasMoreCandidates: Boolean = false,
    )

    internal sealed interface QueryStrategy {
        data object RawOnly : QueryStrategy

        /** Overlay an exact mixed-English candidate on raw Rime results without mutating native state. */
        data class MixedExact(val match: MixedEnglishCatalog.Match) : QueryStrategy

        /**
         * Run a shadow Chinese correction query; when [englishFallback] is set
         * (Layer 2 yield to high-frequency Chinese typo or strong tap bias),
         * place English at Slot 1 (or restore to Slot 0 if shadow returned empty).
         */
        data class ShadowCorrection(
            val plan: PinyinCorrectionPlanner.Plan,
            val englishFallback: MixedEnglishCatalog.Match? = null,
        ) : QueryStrategy

        /**
         * Protect `completeChinesePrefix + strongLayer1EnglishSuffix (len >= 4)`:
         * promote the clean Chinese prefix candidate at [split] so selecting it
         * leaves the intact English suffix.
         */
        data class MixedPhraseSplit(val split: Int) : QueryStrategy

        /** Overlay a strict dead-string English prefix completion (yields to strong 2-char Chinese / cn_en hits). */
        data class MixedPrefix(val match: MixedEnglishCatalog.Match) : QueryStrategy
    }

    private val nativeMenuSpans = IntArray(MENU_LIMIT + 1)
    private val nativeMenuComments = arrayOfNulls<String>(MENU_COMMENT_LIMIT)

    fun resolveStrategy(
        query: String,
        t9: Boolean,
        tapHints: List<PinyinTapHint>,
        correctionEnabled: Boolean,
        fuzzyEnabled: Boolean,
        mixedEnglishEnabled: Boolean,
        fallbackEnglishLexicon: Lexicon? = null,
    ): QueryStrategy {
        if (t9 || query.isEmpty() || (!correctionEnabled && !mixedEnglishEnabled)) {
            return QueryStrategy.RawOnly
        }
        val analysis = PinyinSyllableAnalyzer.analyze(query, fuzzyPinyin = fuzzyEnabled)
        if (!analysis.isAsciiLowercase) return QueryStrategy.RawOnly

        val exact = if (mixedEnglishEnabled) {
            MixedEnglishCatalog.resolve(query, analysis, fallbackEnglishLexicon)
        } else {
            null
        }

        // Zone 1 — Valid Chinese full/fuzzy pinyin (or in-progress prefix):
        // Rime natively understands the entire input; never run typo correction,
        // mixed phrase split, or English prefix completion.
        if (analysis.isValidPinyin) {
            return if (exact != null) QueryStrategy.MixedExact(exact) else QueryStrategy.RawOnly
        }

        // Zone 2 — Non-pinyin buffer: single linear priority chain yielding
        // exactly one QueryStrategy.
        if (exact != null) {
            val yieldPlan = resolveLayer2YieldCorrection(
                query = query,
                match = exact,
                tapHints = tapHints,
                correctionEnabled = correctionEnabled,
                fuzzyEnabled = fuzzyEnabled,
                analysis = analysis,
            )
            return if (yieldPlan != null) {
                QueryStrategy.ShadowCorrection(
                    plan = yieldPlan,
                    englishFallback = exact.copy(placement = MixedEnglishCatalog.Placement.SECOND),
                )
            } else {
                QueryStrategy.MixedExact(exact)
            }
        }

        if (mixedEnglishEnabled) {
            val split = MixedEnglishCatalog.findMixedPhraseSplit(
                query = query,
                analysis = analysis,
                fuzzyPinyin = fuzzyEnabled,
            )
            if (split > 0) return QueryStrategy.MixedPhraseSplit(split)
        }

        if (correctionEnabled) {
            val plan = PinyinCorrectionPlanner.plan(
                raw = query,
                tapHints = tapHints,
                fuzzyPinyin = fuzzyEnabled,
                analysis = analysis,
            )
            if (plan != null) return QueryStrategy.ShadowCorrection(plan)
        }

        if (mixedEnglishEnabled) {
            val prefix = MixedEnglishCatalog.resolvePrefix(
                query = query,
                analysis = analysis,
                fallbackLexicon = fallbackEnglishLexicon,
            )
            if (prefix != null) return QueryStrategy.MixedPrefix(prefix)
        }

        return QueryStrategy.RawOnly
    }

    private fun resolveLayer2YieldCorrection(
        query: String,
        match: MixedEnglishCatalog.Match,
        tapHints: List<PinyinTapHint>,
        correctionEnabled: Boolean,
        fuzzyEnabled: Boolean,
        analysis: PinyinSyllableAnalyzer.Analysis,
    ): PinyinCorrectionPlanner.Plan? {
        if (!correctionEnabled || match.isCurated || match.placement != MixedEnglishCatalog.Placement.TOP) {
            return null
        }
        val inYieldWhitelist = query in MixedEnglishCatalog.CHINESE_TYPO_YIELD_WORDS
        if (!inYieldWhitelist && !hasStrongTapHint(tapHints)) return null
        return PinyinCorrectionPlanner.plan(
            raw = query,
            tapHints = tapHints,
            fuzzyPinyin = fuzzyEnabled,
            analysis = analysis,
        )?.takeIf { plan ->
            plan.placement == PinyinCorrectionPlanner.Placement.TOP &&
                plan.editCount == 1 &&
                plan.fullPrefixLength == plan.correctedQuery.length &&
                (inYieldWhitelist || plan.matchedStrongBias)
        }
    }

    private fun hasStrongTapHint(tapHints: List<PinyinTapHint>): Boolean {
        for (i in tapHints.indices) {
            val hint = tapHints[i]
            if (hint.secondaryChar != null &&
                hint.edgeBias >= PinyinCorrectionPlanner.STRONG_EDGE_BIAS_THRESHOLD
            ) {
                return true
            }
        }
        return false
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
        strategy: QueryStrategy,
        onSessionQueryUpdated: (String) -> Unit,
        menuLimit: Int = MENU_LIMIT,
    ): QueryResult {
        val effectiveLimit = menuLimit.coerceIn(1, MENU_LIMIT)
        val commentsArg = if (t9) nativeMenuComments else null
        if (!reuseSession) bridge.setInput(session, query)
        var texts = bridge.menu(session, effectiveLimit, nativeMenuSpans, commentsArg)
        if (reuseSession && texts.isNullOrEmpty()) {
            // Some sessions only answer after a fresh set_input; fall back
            // without losing the buffer.
            bridge.setInput(session, query)
            texts = bridge.menu(session, effectiveLimit, nativeMenuSpans, commentsArg)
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
            if (resolved.size >= effectiveLimit) break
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
            menuLimit = effectiveLimit,
            hasMoreCandidates = effectiveLimit < MENU_LIMIT && raw.size >= effectiveLimit,
        )
        return when (strategy) {
            QueryStrategy.RawOnly -> rawResult
            is QueryStrategy.MixedExact -> mergeMixedEnglish(query, rawResult, strategy.match)
            is QueryStrategy.ShadowCorrection -> {
                val corrected = runShadowCorrectionLocked(
                    session = session,
                    bridge = bridge,
                    rawQuery = query,
                    rawResult = rawResult,
                    plan = strategy.plan,
                    onSessionQueryUpdated = onSessionQueryUpdated,
                )
                val fallback = strategy.englishFallback ?: return corrected
                val effective = if (corrected === rawResult) {
                    fallback.copy(placement = MixedEnglishCatalog.Placement.TOP)
                } else {
                    fallback
                }
                mergeMixedEnglish(query, corrected, effective)
            }
            is QueryStrategy.MixedPhraseSplit -> promoteMixedPhrasePrefixLocked(
                session = session,
                bridge = bridge,
                rawQuery = query,
                rawResult = rawResult,
                split = strategy.split,
                onSessionQueryUpdated = onSessionQueryUpdated,
            )
            is QueryStrategy.MixedPrefix -> {
                val effective = if (hasStrongFullChineseForPrefix(query, rawResult)) {
                    strategy.match.copy(placement = MixedEnglishCatalog.Placement.SECOND)
                } else {
                    strategy.match
                }
                mergeMixedEnglish(query, rawResult, effective)
            }
        }
    }

    private fun hasStrongFullChineseForPrefix(query: String, rawResult: QueryResult): Boolean {
        val first = rawResult.candidates.firstOrNull() ?: return false
        if (first.consumedRawLength != query.length) return false
        return first.text.any(::isAsciiLetter) || (query.length <= 4 && first.text.length <= 2)
    }

    /**
     * When a mixed Chinese+English buffer splits cleanly at [split] (e.g.
     * `lianjie|wifi`, `wode|iphone`), first tries the zero-cost fast path of
     * promoting an existing [CandidateSource.RimeRaw] candidate consuming
     * exactly [split] bytes to Slot 0 (preserving confirmed-prefix reuse).
     *
     * If Rime's syllabifier swallowed the boundary across the split (e.g.
     * `wodeiphone` -> `wo + dei + phone` leaving no `consumed == 4` raw
     * candidate), falls back to a shadow query on `rawQuery.substring(0, split)`
     * so selecting Slot 0 (`我的`) cleanly consumes the Chinese prefix and leaves
     * the intact English suffix (`iphone` -> `iPhone`).
     */
    private fun promoteMixedPhrasePrefixLocked(
        session: Long,
        bridge: RimeChineseEngine.NativeBridge,
        rawQuery: String,
        rawResult: QueryResult,
        split: Int,
        onSessionQueryUpdated: (String) -> Unit,
    ): QueryResult {
        val candidates = rawResult.candidates
        if (candidates.isNotEmpty() && candidates[0].consumedRawLength == split) return rawResult
        var targetIndex = -1
        for (i in 1 until candidates.size) {
            val item = candidates[i]
            if (item.source is CandidateSource.RimeRaw && item.consumedRawLength == split) {
                targetIndex = i
                break
            }
        }
        if (targetIndex >= 0) {
            val promotedCandidates = ArrayList<ResolvedCandidate>(candidates.size)
            val promotedTexts = ArrayList<String>(candidates.size)
            promotedCandidates.add(candidates[targetIndex])
            promotedTexts.add(candidates[targetIndex].text)
            for (i in candidates.indices) {
                if (i == targetIndex) continue
                promotedCandidates.add(candidates[i])
                promotedTexts.add(candidates[i].text)
            }
            return QueryResult(
                candidates = promotedCandidates,
                texts = promotedTexts,
                firstComment = rawResult.firstComment,
                firstEnd = rawResult.firstEnd,
                menuLimit = rawResult.menuLimit,
                hasMoreCandidates = rawResult.hasMoreCandidates,
            )
        }
        val prefixQuery = rawQuery.substring(0, split)
        bridge.setInput(session, prefixQuery)
        onSessionQueryUpdated(prefixQuery)
        val shadowRaw = bridge.menu(session, SHADOW_MENU_LIMIT, nativeMenuSpans, null) ?: return rawResult
        if (shadowRaw.isEmpty()) return rawResult

        val shadowStart = nativeMenuSpans[0]
        val shadowCandidates = ArrayList<ResolvedCandidate>(MAX_TOP_CORRECTIONS)
        val shadowSeen = HashSet<String>(MAX_TOP_CORRECTIONS * 2)
        for (i in shadowRaw.indices) {
            if (shadowCandidates.size >= MAX_TOP_CORRECTIONS) break
            val candidate = shadowRaw[i]
            if (isEnglishCandidate(candidate)) continue
            val endOffset = (nativeMenuSpans[i + 1] - shadowStart).coerceAtLeast(0)
            if (endOffset != split) continue
            if (!shadowSeen.add(candidate)) continue
            shadowCandidates.add(
                ResolvedCandidate(
                    text = candidate,
                    consumedRawLength = split,
                    source = CandidateSource.RimeShadow(
                        originalIndex = i,
                        shadowQuery = prefixQuery,
                    ),
                ),
            )
        }
        if (shadowCandidates.isEmpty()) return rawResult

        val capacity = (candidates.size + shadowCandidates.size).coerceAtMost(MENU_LIMIT)
        val mergedCandidates = ArrayList<ResolvedCandidate>(capacity)
        val mergedTexts = ArrayList<String>(capacity)
        val seen = HashSet<String>(capacity * 2)
        fun append(item: ResolvedCandidate) {
            if (mergedCandidates.size >= capacity) return
            if (!seen.add(item.text)) return
            mergedCandidates.add(item)
            mergedTexts.add(item.text)
        }
        for (s in shadowCandidates) append(s)
        for (r in candidates) append(r)
        return QueryResult(
            candidates = mergedCandidates,
            texts = mergedTexts,
            firstComment = null,
            firstEnd = 0,
            menuLimit = rawResult.menuLimit,
            hasMoreCandidates = rawResult.hasMoreCandidates,
        )
    }

    /**
     * Pure-Kotlin candidate injection for a curated 26-key mixed-English word.
     * Never mutates the native Rime session, so confirmed-prefix reuse remains
     * intact (e.g. picking "我的" from "wodeiphone" then seeing "iPhone" next).
     */
    private fun mergeMixedEnglish(
        rawQuery: String,
        baseResult: QueryResult,
        match: MixedEnglishCatalog.Match,
    ): QueryResult {
        val englishItem = ResolvedCandidate(
            text = match.display,
            consumedRawLength = rawQuery.length,
            source = CandidateSource.MixedEnglish,
        )
        // Drop any stray pure-ASCII duplicate from upstream custom_phrase (e.g.
        // 2-letter "go") so the catalog's canonical form appears once at its
        // governed slot without displacing Slot 0 Chinese candidates.
        val filtered = ArrayList<ResolvedCandidate>(baseResult.candidates.size)
        for (item in baseResult.candidates) {
            if (item.text.equals(rawQuery, ignoreCase = true) ||
                item.text.equals(match.display, ignoreCase = true)
            ) {
                continue
            }
            filtered.add(item)
        }
        val capacity = (filtered.size + 1).coerceAtMost(MENU_LIMIT)
        val mergedCandidates = ArrayList<ResolvedCandidate>(capacity)
        val mergedTexts = ArrayList<String>(capacity)
        fun append(item: ResolvedCandidate) {
            if (mergedCandidates.size >= capacity) return
            mergedCandidates.add(item)
            mergedTexts.add(item.text)
        }
        when {
            filtered.isEmpty() || match.placement == MixedEnglishCatalog.Placement.TOP -> {
                append(englishItem)
                for (item in filtered) append(item)
            }
            else -> {
                append(filtered[0])
                append(englishItem)
                for (i in 1 until filtered.size) append(filtered[i])
            }
        }
        return QueryResult(
            candidates = mergedCandidates,
            texts = mergedTexts,
            firstComment = baseResult.firstComment,
            firstEnd = baseResult.firstEnd,
            menuLimit = baseResult.menuLimit,
            hasMoreCandidates = baseResult.hasMoreCandidates,
        )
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
            menuLimit = rawResult.menuLimit,
            hasMoreCandidates = rawResult.hasMoreCandidates,
        )
    }

    companion object {
        const val MENU_LIMIT = 100
        const val INITIAL_MENU_LIMIT = 24
        const val COMMIT_MENU_LIMIT = 16
        const val MENU_COMMENT_LIMIT = 2
        private const val SHADOW_MENU_LIMIT = 8
        private const val MAX_TOP_CORRECTIONS = 3
        private const val MAX_SECOND_CORRECTIONS = 1

        /**
         * Defensive filter keeping Chinese mode free of pure-English entries
         * (such as sample rows in upstream custom_phrase.txt).
         */
        fun isEnglishCandidate(text: String): Boolean {
            if (text.length == 2) {
                // Upstream custom_phrase.txt ships 2-letter `go\tgo`; filter it
                // here too so disabling mixed English leaves no English leak at Slot 0.
                return text.equals("go", ignoreCase = true)
            }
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
