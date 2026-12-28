package com.copydeep.deepkey.ime.chinese

import com.copydeep.deepkey.core.model.PinyinTapHint

import com.copydeep.deepkey.ime.chinese.PinyinCorrectionPlanner.Placement
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class PinyinCorrectionPlannerTest {

    @Test
    fun validFullPinyinNeverTriggersCorrection() {
        val valid = listOf(
            "nihao",
            "zhongguo",
            "xianzai",
            "women",
            "zhege",
            "fennu",
            "anna",
            "xinnian",
            "qvzi",
            "nve",
            "lue",
        )
        for (input in valid) {
            assertNull("expected no correction for valid pinyin: $input", PinyinCorrectionPlanner.plan(input))
        }
    }

    @Test
    fun analyzePartitionsValidChineseInputsFromNonPinyinBuffersCleanly() {
        val valid = PinyinSyllableAnalyzer.analyze("henda", fuzzyPinyin = true)
        assertEquals(true, valid.isValidChineseInput)
        assertEquals(2, valid.canonicalSyllableCount)
        assertEquals(false, MixedEnglishCatalog.isPrefixEligible("henda".length, valid))

        val fuzzyOnly = PinyinSyllableAnalyzer.analyze("dinzhe", fuzzyPinyin = true)
        assertEquals(true, fuzzyOnly.isValidChineseInput)
        assertEquals(Int.MAX_VALUE, fuzzyOnly.canonicalSyllableCount)
        val fuzzyOff = PinyinSyllableAnalyzer.analyze("dinzhe", fuzzyPinyin = false)
        assertEquals(false, fuzzyOff.isValidChineseInput)

        val fuzzyPhrase = PinyinSyllableAnalyzer.analyze("lenfeng", fuzzyPinyin = true)
        assertEquals(true, fuzzyPhrase.isValidPinyin)
        assertEquals(Int.MAX_VALUE, fuzzyPhrase.canonicalSyllableCount)
        assertEquals(false, PinyinSyllableAnalyzer.analyze("lenfeng", fuzzyPinyin = false).isValidPinyin)

        val abbrev = PinyinSyllableAnalyzer.analyze("wsmn", fuzzyPinyin = true)
        assertEquals(true, abbrev.isValidChineseInput)
        assertEquals(true, abbrev.isPureConsonantAbbrev)
        assertEquals(false, MixedEnglishCatalog.isPrefixEligible("wsmn".length, abbrev))

        val wech = PinyinSyllableAnalyzer.analyze("wech", fuzzyPinyin = true)
        assertEquals(false, wech.isValidPinyin)
        assertEquals(true, wech.hasVowel)
        assertEquals(true, MixedEnglishCatalog.isPrefixEligible("wech".length, wech))

        val dead = PinyinSyllableAnalyzer.analyze("gith", fuzzyPinyin = true)
        assertEquals(false, dead.isValidChineseInput)
        assertEquals(true, MixedEnglishCatalog.isPrefixEligible("gith".length, dead))
    }

    @Test
    fun fuzzyPinyinValidSpellingsRespectFuzzyFlag() {
        val fuzzyValid = listOf("suang", "din", "tin", "len", "zuang")
        for (input in fuzzyValid) {
            assertNull(
                "expected no correction with fuzzyPinyin=true for $input",
                PinyinCorrectionPlanner.plan(input, fuzzyPinyin = true),
            )
        }
    }

    @Test
    fun inProgressTrailingPrefixesNeverTriggerCorrection() {
        val inProgress = listOf(
            "zhon",
            "wuson",
            "nihaom",
            "xianz",
            "woshir",
            "shuan",
            "zhonggu",
            "beijinh",
        )
        for (input in inProgress) {
            assertNull("expected no correction for in-progress prefix: $input", PinyinCorrectionPlanner.plan(input))
        }
    }

    @Test
    fun pureInitialAbbreviationsNeverTriggerCorrection() {
        val abbrevs = listOf("nh", "zs", "wsm", "bzd", "shj", "zhr", "zhg", "xhs", "wsmn")
        for (input in abbrevs) {
            assertNull("expected no correction for pure abbrev: $input", PinyinCorrectionPlanner.plan(input))
        }
    }

    @Test
    fun strongAdjacentKeyDeadStringsPromoteCorrectedQueryToTop() {
        val cases = listOf(
            "nihso" to "nihao",
            "wusonh" to "wusong",
            "jintisn" to "jintian",
            "zhrge" to "zhege",
            "wpmen" to "women",
            "shrnme" to "shenme",
            "zrnme" to "zenme",
            "keui" to "keyi",
            "buhaoyisj" to "buhaoyisi",
            "meiyiu" to "meiyou",
        )
        for ((raw, expected) in cases) {
            val plan = PinyinCorrectionPlanner.plan(raw)
            assertNotNull("expected correction for strong dead string: $raw", plan)
            assertEquals("wrong correction for $raw", expected, plan!!.correctedQuery)
            assertEquals("expected TOP placement for $raw", Placement.TOP, plan.placement)
            assertArrayEquals(intArrayOf(), plan.deletedRawIndices)
            assertEquals(1, plan.editCount)
        }
    }

    @Test
    fun illegalDoubleTapDeduplicatesAndMapsPrefixConsumedToRaw() {
        val cases = listOf(
            Triple("niihao", "nihao", 2),
            Triple("zhonggguo", "zhongguo", 6),
            Triple("wussong", "wusong", 3),
            Triple("nihhao", "nihao", 3),
            Triple("jinttian", "jintian", 4),
            Triple("shhihou", "shihou", 2),
        )
        for ((raw, expected, expectedDeleteIdx) in cases) {
            val plan = PinyinCorrectionPlanner.plan(raw)
            assertNotNull("expected dedup correction for $raw", plan)
            assertEquals(expected, plan!!.correctedQuery)
            assertEquals(Placement.TOP, plan.placement)
            assertArrayEquals(intArrayOf(expectedDeleteIdx), plan.deletedRawIndices)
            assertEquals(raw.length, plan.mapConsumedToRaw(expected.length, raw.length))
        }

        // Prefix mapping: "niihao" (delete idx 2) -> picking "ni" (2) consumes "nii" (3), leaving "hao".
        val niihao = PinyinCorrectionPlanner.plan("niihao")!!
        assertEquals(3, niihao.mapConsumedToRaw(2, 6))

        // Prefix mapping: "nihhao" (delete idx 3) -> picking "ni" (2) consumes "ni" (2), leaving "hhao".
        val nihhao = PinyinCorrectionPlanner.plan("nihhao")!!
        assertEquals(2, nihhao.mapConsumedToRaw(2, 6))
    }

    @Test
    fun weakSandwichedAbbrevRequiresStrongSpatialBiasAndUsesSecondSlot() {
        // Without tap hint: xianzsi (xian + z + si) must NOT trigger.
        assertNull(PinyinCorrectionPlanner.plan("xianzsi"))

        // Low edge bias (below 0.50f): must NOT trigger.
        val lowBiasHints = hintsFor("xianzsi", overrideIndex = 5, secondary = 'a', edgeBias = 0.40f)
        assertNull(PinyinCorrectionPlanner.plan("xianzsi", lowBiasHints))

        // High edge bias toward wrong neighbor ('d'): must NOT trigger.
        val wrongNeighborHints = hintsFor("xianzsi", overrideIndex = 5, secondary = 'd', edgeBias = 0.80f)
        assertNull(PinyinCorrectionPlanner.plan("xianzsi", wrongNeighborHints))

        // High edge bias toward 'a': triggers xianzai at SECOND slot.
        val goodHints = hintsFor("xianzsi", overrideIndex = 5, secondary = 'a', edgeBias = 0.65f)
        val plan = PinyinCorrectionPlanner.plan("xianzsi", goodHints)
        assertNotNull(plan)
        assertEquals("xianzai", plan!!.correctedQuery)
        assertEquals(Placement.SECOND, plan.placement)

        // Same for shihpu -> shihou when 'p' leaned toward 'o'.
        assertNull(PinyinCorrectionPlanner.plan("shihpu"))
        val shihpuHints = hintsFor("shihpu", overrideIndex = 4, secondary = 'o', edgeBias = 0.72f)
        val shihpuPlan = PinyinCorrectionPlanner.plan("shihpu", shihpuHints)
        assertNotNull(shihpuPlan)
        assertEquals("shihou", shihpuPlan!!.correctedQuery)
        assertEquals(Placement.SECOND, shihpuPlan.placement)

        // Same for nijao -> nihao when 'j' leaned toward 'h'.
        assertNull(PinyinCorrectionPlanner.plan("nijao"))
        val nijaoHints = hintsFor("nijao", overrideIndex = 2, secondary = 'h', edgeBias = 0.60f)
        val nijaoPlan = PinyinCorrectionPlanner.plan("nijao", nijaoHints)
        assertNotNull(nijaoPlan)
        assertEquals("nihao", nijaoPlan!!.correctedQuery)
        assertEquals(Placement.SECOND, nijaoPlan.placement)
    }

    @Test
    fun spatialTapHintBreaksTiesAmongMultipleStrongCorrections() {
        // "zhrme": 'r' can become 'e' ("zheme") or 't' (invalid), while "wpmen" -> "women".
        // For "nihso", 's'->'a' gives "nihao"; for "keui", 'u'->'y' gives "keyi".
        // For "tgr": not pure abbrev? Wait: use "zhrbu" where 'r'->'e' ("zhebu") vs 'r'->'u'? No:
        // "dhrge": 'd'->'z'? No, 'r'->'e' ("dhege" invalid).
        // "zhsge": 's' neighbors are 'a' ("zhage") and 'e' ("zhege")!
        val towardA = hintsFor("zhsge", overrideIndex = 2, secondary = 'a', edgeBias = 0.75f)
        val towardE = hintsFor("zhsge", overrideIndex = 2, secondary = 'e', edgeBias = 0.75f)
        assertEquals("zhage", PinyinCorrectionPlanner.plan("zhsge", towardA)!!.correctedQuery)
        assertEquals("zhege", PinyinCorrectionPlanner.plan("zhsge", towardE)!!.correctedQuery)
    }

    @Test
    fun trailingInProgressPrefixKeepsStrongCorrectionSteadyWithoutPromotingWeakStrings() {
        // Strong typo followed by a trailing in-progress prefix stays corrected.
        val nihsom = PinyinCorrectionPlanner.plan("nihsom")
        assertNotNull(nihsom)
        assertEquals("nihaom", nihsom!!.correctedQuery)
        assertEquals(Placement.TOP, nihsom.placement)
        assertEquals(5, nihsom.fullPrefixLength)
        assertEquals(1, nihsom.editCount)

        val wusonhzhon = PinyinCorrectionPlanner.plan("wusonhzhon")
        assertNotNull(wusonhzhon)
        assertEquals("wusongzhon", wusonhzhon!!.correctedQuery)
        assertEquals(6, wusonhzhon.fullPrefixLength)

        val niihaom = PinyinCorrectionPlanner.plan("niihaom")
        assertNotNull(niihaom)
        assertEquals("nihaom", niihaom!!.correctedQuery)
        assertArrayEquals(intArrayOf(2), niihaom.deletedRawIndices)
        assertEquals(5, niihaom.fullPrefixLength)

        // Weak sandwiched abbrev + trailing prefix ("xianzsim") MUST NOT silently promote to strong.
        assertNull(PinyinCorrectionPlanner.plan("xianzsim"))
    }

    @Test
    fun longSentenceLocalizedTwoEditRecoversSeparatedTyposAndPreservesTrailingPrefix() {
        val cases = listOf(
            "wpmenjintisn" to "womenjintian",
            "nihsozhrge" to "nihaozhege",
            "wusonhzhrge" to "wusongzhege",
            "wpmenkeui" to "womenkeyi",
        )
        for ((raw, expected) in cases) {
            val plan = PinyinCorrectionPlanner.plan(raw)
            assertNotNull("expected localized 2-edit correction for $raw", plan)
            assertEquals("wrong 2-edit correction for $raw", expected, plan!!.correctedQuery)
            assertEquals(Placement.TOP, plan.placement)
            assertEquals(2, plan.editCount)
            assertEquals(expected.length, plan.fullPrefixLength)
        }

        // Mixed dedup + substitution ("niihaozhrge" -> "nihaozhege").
        val mixed = PinyinCorrectionPlanner.plan("niihaozhrge")
        assertNotNull(mixed)
        assertEquals("nihaozhege", mixed!!.correctedQuery)
        assertEquals(2, mixed.editCount)
        assertArrayEquals(intArrayOf(2), mixed.deletedRawIndices)

        // Two dedups ("niihaozhonggguo" -> "nihaozhongguo") with exact prefix mapping.
        val doubleDedup = PinyinCorrectionPlanner.plan("niihaozhonggguo")
        assertNotNull(doubleDedup)
        assertEquals("nihaozhongguo", doubleDedup!!.correctedQuery)
        assertEquals(2, doubleDedup.editCount)
        assertEquals(2, doubleDedup.deletedRawIndices.size)
        assertEquals(2, doubleDedup.deletedRawIndices[0])
        assertEquals(true, doubleDedup.deletedRawIndices[1] in 11..12)
        assertEquals(3, doubleDedup.mapConsumedToRaw(2, 15))   // "ni" -> "nii"
        assertEquals(6, doubleDedup.mapConsumedToRaw(5, 15))   // "nihao" -> "niihao"
        assertEquals(15, doubleDedup.mapConsumedToRaw(13, 15)) // full

        // 2-edit + unedited trailing prefix ("wpmenjintisnd" -> "womenjintiand").
        val withTail = PinyinCorrectionPlanner.plan("wpmenjintisnd")
        assertNotNull(withTail)
        assertEquals("womenjintiand", withTail!!.correctedQuery)
        assertEquals(2, withTail.editCount)
        assertEquals(12, withTail.fullPrefixLength)
    }

    @Test
    fun denseSameSyllableDoubleTyposAndLongPureAbbrevsStayRejected() {
        val rejected = listOf(
            "zhrgr",   // short + gap < 3
            "nujso",   // same-syllable double typo
            "wudinh",  // same-syllable double typo
            "zrgl",    // pure initial abbrev
            "rgzn",    // pure initial abbrev
            "wsmn",    // pure initial abbrev
        )
        for (input in rejected) {
            assertNull("expected no correction for $input", PinyinCorrectionPlanner.plan(input))
        }
    }

    @Test
    fun shortMixedAbbreviationsDoNotHijackSpaceWithoutSpatialBias() {
        val mixedAbbrevs = listOf(
            "msde", // 没事的 (must not become made/妈的)
            "bsde", // 不是的
            "lsde", // 老师的
            "gsde", // 公司的
            "dsde", // 都是的
            "msle", // 没事了 (must not become male/骂了)
            "ksle", // 开始了
            "grde", // 个人的
            "wsge", // 我是个
            "wsme", // 为什么额
        )
        for (input in mixedAbbrevs) {
            assertNull("expected no correction without tap bias for mixed abbrev: $input", PinyinCorrectionPlanner.plan(input))
        }

        // With strong spatial bias, 4-char typo `wpde -> wode` still offers Slot 1 suggestion.
        val wpdeHints = hintsFor("wpde", overrideIndex = 1, secondary = 'o', edgeBias = 0.72f)
        val wpde = PinyinCorrectionPlanner.plan("wpde", wpdeHints)
        assertNotNull(wpde)
        assertEquals("wode", wpde!!.correctedQuery)
        assertEquals(Placement.SECOND, wpde.placement)

        // Single-syllable 4-char typos (`tisn -> tian`, `disn -> dian`) still promote to TOP without bias.
        for ((raw, expected) in listOf("tisn" to "tian", "disn" to "dian")) {
            val plan = PinyinCorrectionPlanner.plan(raw)
            assertNotNull("expected TOP correction for single-syllable typo $raw", plan)
            assertEquals(expected, plan!!.correctedQuery)
            assertEquals(Placement.TOP, plan.placement)
        }

        // Single-syllable vowel-bearing typos (previously swallowed by isPureAbbrev allowing a/e/o)
        // must promote cleanly to TOP.
        val vowelSingleSyllableTypos = listOf(
            "zhso" to "zhao",
            "chso" to "chao",
            "shso" to "shao",
            "hso" to "hao",
            "bso" to "bao",
            "dso" to "dao",
            "gso" to "gao",
            "zhomg" to "zhong",
            "zhobg" to "zhong",
            "zhonh" to "zhong",
            "domg" to "dong",
            "komg" to "kong",
            "somg" to "song",
            "femg" to "feng",
            "febg" to "feng",
            "bemg" to "beng",
            "pemg" to "peng",
        )
        for ((raw, expected) in vowelSingleSyllableTypos) {
            val plan = PinyinCorrectionPlanner.plan(raw)
            assertNotNull("expected TOP correction for single-syllable vowel typo: $raw", plan)
            assertEquals("wrong correction for $raw", expected, plan!!.correctedQuery)
            assertEquals("expected TOP placement for $raw", Placement.TOP, plan.placement)
        }

        // 3-char zero-initial abbreviations must not hijack Space into 2-syllable splits without bias.
        for (abbrev in listOf("ahd", "per", "aks")) {
            assertNull("expected no unbiased 2-syllable correction for 3-char abbrev: $abbrev", PinyinCorrectionPlanner.plan(abbrev))
        }
    }

    @Test
    fun singleEditRespectsFuzzyPinyinForUneditedSyllables() {
        val fuzzyOnlyCases = listOf(
            "tinjisn" to "tinjian",
            "dinhso" to "dinhao",
            "dinzhr" to "dinzhe",
            "lenfsng" to "lenfang",
        )
        for ((raw, expected) in fuzzyOnlyCases) {
            val plan = PinyinCorrectionPlanner.plan(raw, fuzzyPinyin = true)
            assertNotNull("expected fuzzy-aware 1-edit for $raw", plan)
            assertEquals(expected, plan!!.correctedQuery)
            assertEquals(Placement.TOP, plan.placement)
            assertEquals(1, plan.editCount)

            // With fuzzyPinyin=false, the unedited fuzzy syllable is invalid so 1-edit cannot emit it.
            val exactPlan = PinyinCorrectionPlanner.plan(raw, fuzzyPinyin = false)
            assertEquals(
                "expected no 1-edit fuzzy target with fuzzyPinyin=false for $raw",
                false,
                exactPlan?.correctedQuery == expected,
            )
        }
        // Length < MIN_TWO_EDIT_LENGTH (6 chars) with no non-fuzzy prefix parse returns null when fuzzyPinyin=false.
        assertNull(PinyinCorrectionPlanner.plan("dinzhr", fuzzyPinyin = false))
    }

    @Test
    fun legalCrossSyllableDuplicatesDoNotTriggerTwoEditAndHighBiasPreservesZeroEditInvariant() {
        // Two legal `nn` boundaries (`fennu` + `fennu`) + 1 weak break (`xianzsi`) must stay null.
        assertNull(PinyinCorrectionPlanner.plan("fennufennuxianzsi"))

        // Even with maximum edgeBias=1.0f on a valid syllable (`men`), 2-edit DP must keep
        // valid syllables intact and only repair the two genuinely broken syllables.
        val hints = "wpmenjintisn".mapIndexed { idx, ch ->
            when (idx) {
                2 -> PinyinTapHint(primaryChar = ch, secondaryChar = 'n', edgeBias = 1.0f)
                else -> PinyinTapHint(primaryChar = ch)
            }
        }
        val plan = PinyinCorrectionPlanner.plan("wpmenjintisn", tapHints = hints)
        assertNotNull(plan)
        assertEquals("womenjintian", plan!!.correctedQuery)
        assertEquals(2, plan.editCount)
    }

    @Test
    fun lengthAndCharacterBoundsAreGuarded() {
        assertNull(PinyinCorrectionPlanner.plan(""))
        assertNull(PinyinCorrectionPlanner.plan("a"))
        assertNull(PinyinCorrectionPlanner.plan("hs"))
        assertNull(PinyinCorrectionPlanner.plan("a".repeat(33)))
        assertNull(PinyinCorrectionPlanner.plan("ni1so"))
        assertNull(PinyinCorrectionPlanner.plan("Nihso"))
    }

    private fun hintsFor(
        raw: String,
        overrideIndex: Int,
        secondary: Char,
        edgeBias: Float,
    ): List<PinyinTapHint> = raw.mapIndexed { idx, ch ->
        if (idx == overrideIndex) {
            PinyinTapHint(primaryChar = ch, secondaryChar = secondary, edgeBias = edgeBias)
        } else {
            PinyinTapHint(primaryChar = ch)
        }
    }
}
