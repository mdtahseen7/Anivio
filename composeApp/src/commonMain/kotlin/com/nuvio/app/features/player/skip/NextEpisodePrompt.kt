package com.nuvio.app.features.player.skip

/**
 * Why the next-episode card is being held back for the episode that is playing. It resets to [NONE]
 * whenever another episode starts.
 */
enum class NextEpisodeHold {
    /** Nothing held back: the card shows at the trigger point and autoplay may run. */
    NONE,

    /** The user closed the card. It stays closed, wherever they seek, until the video reaches its end. */
    DISMISSED,

    /**
     * Autoplay or a press of Play next has already acted for this episode: it opened the server list
     * because no server could be picked by itself, or it passed the picked server on (to the debrid
     * resolver, the P2P prompt or an external player) without the next episode starting here. The card
     * stays closed until the video reaches its end, and autoplay doesn't run again for this episode.
     */
    HANDED_OFF,

    /** The video ended after [HANDED_OFF]: the card shows again, without autoplay. */
    CARD_ONLY,
}

/** What the player knows when it decides about the next-episode card. */
data class NextEpisodePromptInput(
    /** There is a next episode to offer. */
    val hasNextEpisode: Boolean,
    /** The next episode has aired, so it can be played. */
    val nextEpisodeAired: Boolean,
    /** The "autoplay next episode" setting is on. */
    val autoPlayEnabled: Boolean,
    /** Playback is at or past the trigger point ([PlayerNextEpisodeRules.shouldShowNextEpisodeCard]). */
    val atTrigger: Boolean,
    /** The player reports that the video has ended. */
    val isEnded: Boolean,
    /** The user is dragging the timeline; the position is not settled yet. */
    val isScrubbing: Boolean,
    /** The "are you still watching?" prompt is on screen. */
    val stillWatchingPromptOpen: Boolean,
    val hold: NextEpisodeHold,
    val cardVisible: Boolean,
    /** A next-episode search started by autoplay (not by the user) is running or counting down. */
    val automaticSearchRunning: Boolean,
)

data class NextEpisodePromptDecision(
    val cardVisible: Boolean,
    /** Start autoplay (or the still-watching prompt) now. Only true when the card has just appeared. */
    val startAutoPlay: Boolean,
    /** Stop the search that autoplay started. A search the user started is never stopped here. */
    val cancelAutomaticSearch: Boolean,
)

/**
 * The rules for showing the next-episode card and starting autoplay, kept free of UI state so each
 * case can be tested:
 *
 * - The card shows once playback reaches the trigger point, or when the video ends. Autoplay starts
 *   once, at the moment the card appears, when autoplay is on and the next episode has aired.
 * - Closing the card holds it back ([NextEpisodeHold.DISMISSED]): seeking back or forward doesn't bring
 *   it back. When the video then reaches its end, the hold lifts ([holdAfterEnded]) and the card shows,
 *   with autoplay if it is on.
 * - Once autoplay or Play next has acted ([NextEpisodeHold.HANDED_OFF]: the server list opened, or a
 *   picked server was passed on without the episode changing), closing the list brings nothing back.
 *   At the end the card shows without autoplay, so nothing opens twice by itself.
 * - Seeking back before the trigger point hides the card and stops a search that autoplay started; the
 *   card and autoplay come back when the trigger point is reached again (unless the card was closed).
 * - Turning autoplay off stops a search that autoplay started.
 * - While the timeline is being dragged or the still-watching prompt is up, nothing changes.
 * - Without a next episode the card hides and an autoplay search stops.
 */
object NextEpisodePrompt {

    fun decide(input: NextEpisodePromptInput): NextEpisodePromptDecision = with(input) {
        if (!hasNextEpisode) {
            return NextEpisodePromptDecision(
                cardVisible = false,
                startAutoPlay = false,
                cancelAutomaticSearch = automaticSearchRunning,
            )
        }
        if (isScrubbing || stillWatchingPromptOpen) {
            return NextEpisodePromptDecision(
                cardVisible = cardVisible,
                startAutoPlay = false,
                cancelAutomaticSearch = false,
            )
        }

        val reached = atTrigger || isEnded
        val holdAllowsCard = hold == NextEpisodeHold.NONE || hold == NextEpisodeHold.CARD_ONLY
        val cardAllowed = reached && holdAllowsCard
        val autoPlayAllowed = hold == NextEpisodeHold.NONE && autoPlayEnabled && nextEpisodeAired

        if (!cardAllowed) {
            return NextEpisodePromptDecision(
                cardVisible = false,
                startAutoPlay = false,
                cancelAutomaticSearch = automaticSearchRunning,
            )
        }
        if (cardVisible) {
            return NextEpisodePromptDecision(
                cardVisible = true,
                startAutoPlay = false,
                cancelAutomaticSearch = automaticSearchRunning && !autoPlayEnabled,
            )
        }
        return NextEpisodePromptDecision(
            cardVisible = true,
            startAutoPlay = autoPlayAllowed && !automaticSearchRunning,
            cancelAutomaticSearch = automaticSearchRunning && !autoPlayEnabled,
        )
    }

    /** The hold once the video has played to its end. A hold set after the end stays as it is. */
    fun holdAfterEnded(hold: NextEpisodeHold): NextEpisodeHold = when (hold) {
        NextEpisodeHold.DISMISSED -> NextEpisodeHold.NONE
        NextEpisodeHold.HANDED_OFF -> NextEpisodeHold.CARD_ONLY
        NextEpisodeHold.NONE, NextEpisodeHold.CARD_ONLY -> hold
    }
}
