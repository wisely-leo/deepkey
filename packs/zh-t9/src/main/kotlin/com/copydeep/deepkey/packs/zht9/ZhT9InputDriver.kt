package com.copydeep.deepkey.packs.zht9

import com.copydeep.deepkey.core.model.ComposingState
import com.copydeep.deepkey.core.model.KeyboardPackId
import com.copydeep.deepkey.core.spi.MainScheduler
import com.copydeep.deepkey.core.spi.PackCustomEvent
import com.copydeep.deepkey.core.spi.PackSurfaceState
import com.copydeep.deepkey.ime.chinese.BaseChineseInputDriver
import com.copydeep.deepkey.ime.chinese.ChineseDriverHost
import com.copydeep.deepkey.ime.chinese.T9PunctSet
import com.copydeep.deepkey.ime.chinese.T9PunctuationCycler

/**
 * Input driver for [ZhT9Pack]: extends [BaseChineseInputDriver] with T9
 * digit/flick token entry, pinyin selection/cycling, and pack-owned
 * [T9PunctuationCycler] tap-cycling & confirmation.
 */
class ZhT9InputDriver(
    private val host: Host,
) : BaseChineseInputDriver(host) {

    interface Host : ChineseDriverHost {
        val scheduler: MainScheduler
        val punctCycleTimeoutMs: Long
        fun setComposingText(text: String)
        fun finishComposing()
        fun clearComposing()
        fun onComposingSpanEnded()
        fun updatePackState(state: PackSurfaceState)
        fun setPackPunctuationStrip(candidates: List<String>?, statePayload: PackSurfaceState?)
        fun onPunctTimeoutConfirmed()
    }

    private var punctTimeout: Runnable? = null

    internal val punctCycler: T9PunctuationCycler = T9PunctuationCycler(
        host = object : T9PunctuationCycler.Host {
            override fun scheduleTimeout(delayMs: Long, action: () -> Unit) {
                cancelTimeout()
                val runnable = Runnable {
                    punctTimeout = null
                    action()
                    host.onPunctTimeoutConfirmed()
                }
                punctTimeout = runnable
                host.scheduler.postDelayed(runnable, delayMs)
            }

            override fun cancelTimeout() {
                punctTimeout?.let(host.scheduler::removeCallbacks)
                punctTimeout = null
            }

            override fun setComposingPunctuation(text: String) {
                host.setComposingText(text)
            }

            override fun commitReplacement(text: String) {
                host.onComposingSpanEnded()
                host.commit(text)
            }

            override fun finishComposingPunctuation() {
                host.onComposingSpanEnded()
                host.finishComposing()
            }

            override fun clearComposingPunctuation() {
                host.onComposingSpanEnded()
                host.clearComposing()
            }

            override fun onStateChanged(activeKeyId: String?, stripCandidates: List<String>?) {
                host.setPackPunctuationStrip(
                    candidates = stripCandidates,
                    statePayload = ZhT9SurfaceState.ActivePunctuationKey(activeKeyId),
                )
            }
        },
        timeoutMs = host.punctCycleTimeoutMs,
    )

    override val packId: KeyboardPackId = KeyboardPackId.ZH_T9

    override val isComposing: Boolean
        get() = super.isComposing || punctCycler.isActive

    override fun onConfirmAuxiliaryTransient(): Boolean = punctCycler.confirm()

    override fun onComposingStateChanged(state: ComposingState?) {
        host.updatePackState(
            ZhT9SurfaceState.PinyinOptions(
                options = state?.pinyinOptions.orEmpty(),
                selectedIndex = state?.selectedPinyinIndex ?: -1,
            ),
        )
    }

    override fun finishPackTransientBeforeInput() {
        host.exitKaomoji()
        punctCycler.confirm()
    }

    override fun handleDeleteBeforeChinese(isRepeat: Boolean): Boolean =
        punctCycler.backspace()

    override fun allowsSyllableBreak(): Boolean = false

    override fun onBeforeKaomojiOpen() {
        punctCycler.confirm()
    }

    override fun onAfterReset() {
        punctCycler.reset()
    }

    override fun handleCustomEvent(payload: PackCustomEvent): Boolean = when (payload) {
        is ZhT9Event.Token -> {
            finishPackTransientBeforeInput()
            val handled = host.chineseInput.inputT9Token(payload.token)
            if (handled) host.refreshSuggestions()
            handled
        }
        is ZhT9Event.PinyinSelected -> {
            val handled = host.chineseInput.selectPinyin(payload.index)
            if (handled) host.refreshSuggestions(refreshAutoCaps = false)
            handled
        }
        ZhT9Event.PinyinCycle -> {
            val handled = host.chineseInput.cyclePinyin()
            if (handled) host.refreshSuggestions(refreshAutoCaps = false)
            handled
        }
        is ZhT9Event.PunctuationTap -> {
            val set = T9PunctSet.forKeyId(payload.keyId)
            if (set == null) {
                false
            } else {
                val wasChineseComposing = host.chineseInput.isComposing
                host.exitKaomoji()
                host.chineseInput.commitPending()
                host.resetLearning()
                val eligible = host.canCompose()
                punctCycler.tap(set, allowComposing = eligible)
                if (!eligible || wasChineseComposing) {
                    host.refreshSuggestions()
                }
                true
            }
        }
        is ZhT9Event.PunctuationCandidateSelected -> {
            host.resetLearning()
            if (!punctCycler.selectCandidate(payload.text)) {
                host.commit(payload.text)
            }
            host.refreshSuggestions()
            true
        }
        ZhT9Event.PunctuationConfirm -> {
            val confirmed = punctCycler.confirm()
            if (confirmed) host.refreshSuggestions(refreshAutoCaps = false)
            confirmed
        }
        is ZhT9Event.PunctuationPanelExpandedChanged -> {
            punctCycler.setPanelExpanded(payload.expanded)
            true
        }
        else -> false
    }
}
