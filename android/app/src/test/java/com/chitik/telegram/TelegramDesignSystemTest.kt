package com.chitik.telegram

import androidx.compose.ui.graphics.Color
import kotlin.math.pow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TelegramDesignSystemTest {
    @Test fun rowAndAvatarMaintainReadableDensity() {
        assertTrue(TelegramUiTokens.chatRowHeight.value >= TelegramUiTokens.avatar.value)
        assertTrue(TelegramUiTokens.dividerInset.value > TelegramUiTokens.avatar.value)
        assertTrue(TelegramUiTokens.iconTouchTarget.value >= 48f)
    }

    @Test fun chatListDividerMatchesTelegramDialogCellStart() {
        assertEquals(72f, TelegramUiTokens.chatListDividerInset.value)
        assertEquals(76f, TelegramUiTokens.dividerInset.value)
    }

    @Test fun messageBubbleHasDistinctTailCorner() {
        assertTrue(TelegramUiTokens.messageCorner.value == 17f)
        assertTrue(TelegramUiTokens.messageCorner.value > TelegramUiTokens.messageTailCorner.value)
        assertTrue(TelegramUiTokens.composerMinHeight.value == 44f)
        assertTrue(TelegramUiTokens.composerTextSize.value == 18f)
    }

    @Test fun mutedLightThemeTextMeetsAaForSmallText() {
        assertTrue(contrastRatio(TelegramUiTokens.lightMutedText, Color.White) >= 4.5)
        assertTrue(
            contrastRatio(TelegramUiTokens.lightMutedText, Color(0xFFF1F3F5)) >= 4.5
        )
    }

    private fun contrastRatio(foreground: Color, background: Color): Double {
        val foregroundLuminance = relativeLuminance(foreground)
        val backgroundLuminance = relativeLuminance(background)
        return (maxOf(foregroundLuminance, backgroundLuminance) + 0.05) /
            (minOf(foregroundLuminance, backgroundLuminance) + 0.05)
    }

    private fun relativeLuminance(color: Color): Double {
        fun linearize(channel: Float): Double {
            val value = channel.toDouble()
            return if (value <= 0.04045) value / 12.92 else
                ((value + 0.055) / 1.055).pow(2.4)
        }

        return 0.2126 * linearize(color.red) +
            0.7152 * linearize(color.green) +
            0.0722 * linearize(color.blue)
    }
}
