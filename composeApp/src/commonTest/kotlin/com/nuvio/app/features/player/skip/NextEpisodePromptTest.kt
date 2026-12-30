package com.nuvio.app.features.player.skip

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Walks the player through position updates the way PlayerScreenRuntimeEffects does, applying each
 * decision, so the sequences behind the reported bug (dismiss, server list, seeking) are checked end
 * to end and not only one call at a time.
 */
class NextEpisodePromptTest {

    private class Player(
        var hasNextEpisode: Boolean = true,
        var nextEpisodeAired: Boolean = true,
        var autoPlayEnabled: Boolean = true,
    ) {
        var atTrigger = false
        var isEnded = false
        var isScrubbing = false
        var stillWatchingOpen = false
        var hold = NextEpisodeHold.NONE
        var cardVisible = false
        var automaticSearchRunning = false
        var autoPlayStarts = 0
        var automaticSearchCancels = 0

        /** One position update: what the LaunchedEffect does. */
        fun tick() {
            val decision = NextEpisodePrompt.decide(
                NextEpisodePromptInput(
                    hasNextEpisode = hasNextEpisode,
                    nextEpisodeAired = nextEpisodeAired,
                    autoPlayEnabled = autoPlayEnabled,
                    atTrigger = atTrigger,
                    isEnded = isEnded,
                    isScrubbing = isScrubbing,
                    stillWatchingPromptOpen = stillWatchingOpen,
                    hold = hold,
                    cardVisible = cardVisible,
                    automaticSearchRunning = automaticSearchRunning,
                ),
            )
            if (decision.cancelAutomaticSearch) {
                automaticSearchRunning = false
                automaticSearchCancels++
            }
            cardVisible = decision.cardVisible
            if (decision.startAutoPlay) {
                autoPlayStarts++
                automaticSearchRunning = true
            }
        }

        fun ticks(n: Int = 20) = repeat(n) { tick() }

        fun reachTrigger() { atTrigger = true; ticks() }
        fun seekBeforeTrigger() { atTrigger = false; isEnded = false; ticks() }

        /** The card's close button. */
        fun dismiss() {
            automaticSearchRunning = false
            hold = NextEpisodeHold.DISMISSED
            cardVisible = false
            ticks()
        }

        /** Autoplay found no server it could pick, so it opened the server list and hid the card. */
        fun autoPlayOpensServerList() {
            automaticSearchRunning = false
            hold = NextEpisodeHold.HANDED_OFF
            cardVisible = false
            ticks()
        }

        /** The player reports the end; the hold changes first, as its own effect does. */
        fun end() {
            atTrigger = true
            isEnded = true
            hold = NextEpisodePrompt.holdAfterEnded(hold)
            ticks()
        }

        fun newEpisode() {
            atTrigger = false
            isEnded = false
            hold = NextEpisodeHold.NONE
            cardVisible = false
            automaticSearchRunning = false
            ticks()
        }
    }

    @Test
    fun `before the trigger point nothing shows`() {
        val p = Player()
        p.ticks()
        assertFalse(p.cardVisible)
        assertEquals(0, p.autoPlayStarts)
    }

    @Test
    fun `reaching the trigger shows the card and starts autoplay once`() {
        val p = Player()
        p.reachTrigger()
        assertTrue(p.cardVisible)
        assertEquals(1, p.autoPlayStarts)
    }

    @Test
    fun `a dismissed card stays closed on every later position update`() {
        val p = Player()
        p.reachTrigger()
        p.dismiss()
        p.ticks(200)
        assertFalse(p.cardVisible)
        assertEquals(1, p.autoPlayStarts)
    }

    @Test
    fun `the reported bug - closing the server list doesn't reopen it`() {
        val p = Player()
        p.reachTrigger()
        p.autoPlayOpensServerList()
        p.ticks(200)
        assertFalse(p.cardVisible)
        assertEquals(1, p.autoPlayStarts)
    }

    @Test
    fun `after a dismiss the card and autoplay come back once the episode really ends`() {
        val p = Player()
        p.reachTrigger()
        p.dismiss()
        p.end()
        assertTrue(p.cardVisible)
        assertEquals(2, p.autoPlayStarts)
    }

    @Test
    fun `after the server list opened the end shows the card without autoplay`() {
        val p = Player()
        p.reachTrigger()
        p.autoPlayOpensServerList()
        p.end()
        assertTrue(p.cardVisible)
        assertEquals(1, p.autoPlayStarts)
        assertEquals(NextEpisodeHold.CARD_ONLY, p.hold)
    }

    @Test
    fun `closing the card after the end keeps it closed`() {
        val p = Player()
        p.end()
        assertEquals(1, p.autoPlayStarts)
        p.dismiss()
        p.ticks(200)
        assertFalse(p.cardVisible)
        assertEquals(1, p.autoPlayStarts)
    }

    @Test
    fun `seeking back after a dismiss doesn't bring the card back`() {
        val p = Player()
        p.reachTrigger()
        p.dismiss()
        p.seekBeforeTrigger()
        p.reachTrigger()
        assertFalse(p.cardVisible)
        assertEquals(1, p.autoPlayStarts)
    }

    @Test
    fun `seeking back without a dismiss hides the card, stops autoplay, and both return at the trigger`() {
        val p = Player()
        p.reachTrigger()
        p.seekBeforeTrigger()
        assertFalse(p.cardVisible)
        assertFalse(p.automaticSearchRunning)
        assertEquals(1, p.automaticSearchCancels)
        p.reachTrigger()
        assertTrue(p.cardVisible)
        assertEquals(2, p.autoPlayStarts)
    }

    @Test
    fun `seeking straight past the trigger shows the card`() {
        val p = Player()
        p.ticks()
        p.reachTrigger()
        assertTrue(p.cardVisible)
        assertEquals(1, p.autoPlayStarts)
    }

    @Test
    fun `while the timeline is dragged nothing changes`() {
        val p = Player()
        p.isScrubbing = true
        p.reachTrigger()
        assertFalse(p.cardVisible)
        assertEquals(0, p.autoPlayStarts)
        p.isScrubbing = false
        p.ticks()
        assertTrue(p.cardVisible)
        assertEquals(1, p.autoPlayStarts)
    }

    @Test
    fun `a search the user started is not stopped by seeking`() {
        val p = Player()
        // The user pressed Play next from the controls mid-episode: a manual search, not automatic.
        p.ticks()
        p.seekBeforeTrigger()
        assertEquals(0, p.automaticSearchCancels)
    }

    @Test
    fun `with autoplay off the card shows without autoplay, and a dismiss also holds until the end`() {
        val p = Player(autoPlayEnabled = false)
        p.reachTrigger()
        assertTrue(p.cardVisible)
        assertEquals(0, p.autoPlayStarts)
        p.dismiss()
        p.ticks(100)
        assertFalse(p.cardVisible)
        p.end()
        assertTrue(p.cardVisible)
        assertEquals(0, p.autoPlayStarts)
    }

    @Test
    fun `turning autoplay off stops a search autoplay started`() {
        val p = Player()
        p.reachTrigger()
        p.autoPlayEnabled = false
        p.tick()
        assertFalse(p.automaticSearchRunning)
        assertTrue(p.cardVisible)
    }

    @Test
    fun `an unaired next episode shows the card without autoplay`() {
        val p = Player(nextEpisodeAired = false)
        p.reachTrigger()
        assertTrue(p.cardVisible)
        assertEquals(0, p.autoPlayStarts)
    }

    @Test
    fun `no next episode shows nothing and stops an autoplay search`() {
        val p = Player()
        p.reachTrigger()
        p.hasNextEpisode = false
        p.tick()
        assertFalse(p.cardVisible)
        assertFalse(p.automaticSearchRunning)
        p.end()
        assertFalse(p.cardVisible)
    }

    @Test
    fun `an episode that only signals its end still shows the card`() {
        val p = Player()
        p.isEnded = true
        p.ticks()
        assertTrue(p.cardVisible)
        assertEquals(1, p.autoPlayStarts)
    }

    @Test
    fun `the still-watching prompt freezes the card`() {
        val p = Player()
        p.reachTrigger()
        p.stillWatchingOpen = true
        p.automaticSearchRunning = false
        p.seekBeforeTrigger()
        assertTrue(p.cardVisible)
        assertEquals(1, p.autoPlayStarts)
    }

    @Test
    fun `a new episode starts with a clean slate`() {
        val p = Player()
        p.reachTrigger()
        p.dismiss()
        p.newEpisode()
        p.reachTrigger()
        assertTrue(p.cardVisible)
        assertEquals(2, p.autoPlayStarts)
    }

    @Test
    fun `holdAfterEnded only lifts holds set before the end`() {
        assertEquals(NextEpisodeHold.NONE, NextEpisodePrompt.holdAfterEnded(NextEpisodeHold.NONE))
        assertEquals(NextEpisodeHold.NONE, NextEpisodePrompt.holdAfterEnded(NextEpisodeHold.DISMISSED))
        assertEquals(NextEpisodeHold.CARD_ONLY, NextEpisodePrompt.holdAfterEnded(NextEpisodeHold.HANDED_OFF))
        assertEquals(NextEpisodeHold.CARD_ONLY, NextEpisodePrompt.holdAfterEnded(NextEpisodeHold.CARD_ONLY))
    }
}
