package com.nuvio.app.features.player

import com.nuvio.app.core.storage.DesktopStorage
import com.nuvio.app.core.storage.ProfileScopedKey
import com.nuvio.app.core.sync.decodeSyncBoolean
import com.nuvio.app.core.sync.decodeSyncFloat
import com.nuvio.app.core.sync.decodeSyncInt
import com.nuvio.app.core.sync.decodeSyncString
import com.nuvio.app.core.sync.decodeSyncStringSet
import com.nuvio.app.core.sync.encodeSyncBoolean
import com.nuvio.app.core.sync.encodeSyncFloat
import com.nuvio.app.core.sync.encodeSyncInt
import com.nuvio.app.core.sync.encodeSyncString
import com.nuvio.app.core.sync.encodeSyncStringSet
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

internal actual object PlayerSettingsStorage {
    private const val stillWatchingEnabledKey = "still_watching_enabled"
    private const val stillWatchingEpisodeThresholdKey = "still_watching_episode_threshold"
    private const val nightModeKey = "audio_night_mode"
    private const val assSubtitleStyleKey = "ass_subtitle_style"
    private const val preferencesName = "nuvio_player_settings"
    private const val autoSwitchPlaybackEngineOnErrorKey = "auto_switch_playback_engine_on_error"
    private const val autoFallbackToNextSourceKey = "auto_fallback_to_next_source"
    private const val showDetailedLoadingStatusKey = "show_detailed_loading_status"
    private const val showPauseOverlayKey = "show_pause_overlay"
    private const val exoChaptersEnabledKey = "exo_chapters_enabled"
    private const val skipFillerEpisodesKey = "skip_filler_episodes"
    private const val dataSaverEnabledKey = "data_saver_enabled"
    private const val defaultServerKeyKey = "default_server_key"
    private const val rememberAudioDelayKey = "remember_audio_delay"
    private const val persistAudioAmplificationKey = "persist_audio_amplification"
    private const val audioDownmixKey = "audio_downmix"
    private const val audioChannelsKey = "audio_channels"
    private const val audioMaintainVolumeKey = "audio_maintain_volume"
    private const val audioCenterMixLevelKey = "audio_center_mix_level"
    private const val exoNativeMemoryEnabledKey = "exo_native_memory_enabled"
    private const val vodCacheEnabledKey = "vod_cache_enabled"
    private const val vodCacheSizeModeKey = "vod_cache_size_mode"
    private const val vodCacheSizeMbKey = "vod_cache_size_mb"
    private const val bufferEngineEnabledKey = "buffer_engine_enabled"
    private const val minBufferMsKey = "min_buffer_ms"
    private const val maxBufferMsKey = "max_buffer_ms"
    private const val bufferForPlaybackMsKey = "buffer_for_playback_ms"
    private const val bufferForPlaybackAfterRebufferMsKey = "buffer_for_playback_after_rebuffer_ms"
    private const val backBufferDurationMsKey = "back_buffer_duration_ms"
    private const val targetBufferSizeMbKey = "target_buffer_size_mb"
    private const val libassRenderScaleKey = "libass_render_scale"
    private const val pendingExternalPlaybackKey = "pending_external_playback"
    private const val playbackBrightnessKey = "playback_brightness"
    private const val useLegacyPlayerLayoutKey = "use_legacy_player_layout"
    private const val playerTitleAtTopKey = "player_title_at_top"
    private const val subtitleOverrideEmbeddedStylesKey = "subtitle_override_embedded_styles"
    private const val seekForwardSecondsKey = "seek_forward_seconds"
    private const val theIntroDbApiKeyKey = "the_intro_db_api_key"
    private const val autoSkipMovieCreditsKey = "auto_skip_movie_credits"
    private const val autoSkipPostCreditsKey = "auto_skip_post_credits"
    private const val audioDelayMsKey = "audio_delay_ms"
    private const val audioAmplificationDbKey = "audio_amplification_db"
    private const val videoEnhancementKey = "video_enhancement"
    private const val enhancementResolutionKey = "enhancement_resolution"
    private const val preloadNextEpisodeKey = "preload_next_episode"
    private const val preferSameServerKey = "prefer_same_server"
    private const val showLoadingOverlayKey = "show_loading_overlay"
    private const val showPlayerLoadingStatusKey = "show_player_loading_status"
    private const val pauseOverlayEnabledKey = "pause_overlay_enabled"
    private const val showParentalGuideKey = "show_parental_guide"
    private const val resizeModeKey = "resize_mode"
    private const val holdToSpeedEnabledKey = "hold_to_speed_enabled"
    private const val holdToSpeedValueKey = "hold_to_speed_value"
    private const val touchGesturesEnabledKey = "touch_gestures_enabled"
    private const val externalPlayerEnabledKey = "external_player_enabled"
    private const val externalPlayerForwardSubtitlesKey = "external_player_forward_subtitles"
    private const val externalPlayerSendSkipSegmentsKey = "external_player_send_skip_segments"
    private const val externalPlayerIdKey = "external_player_id"
    private const val preferredAudioLanguageKey = "preferred_audio_language"
    private const val secondaryPreferredAudioLanguageKey = "secondary_preferred_audio_language"
    private const val preferredSubtitleLanguageKey = "preferred_subtitle_language"
    private const val secondaryPreferredSubtitleLanguageKey = "secondary_preferred_subtitle_language"
    private const val subtitleTextColorKey = "subtitle_text_color"
    private const val subtitleBackgroundColorKey = "subtitle_background_color"
    private const val subtitleOutlineColorKey = "subtitle_outline_color"
    private const val subtitleOutlineEnabledKey = "subtitle_outline_enabled"
    private const val subtitleOutlineWidthKey = "subtitle_outline_width"
    private const val subtitleBoldKey = "subtitle_bold"
    private const val subtitleFontFamilyKey = "subtitle_font_family"
    private const val subtitleFontSizeSpKey = "subtitle_font_size_sp"
    private const val subtitleBottomOffsetKey = "subtitle_bottom_offset"
    private const val subtitleStripSdhKey = "subtitle_strip_sdh"
    private const val subtitleUseForcedSubtitlesKey = "subtitle_use_forced_subtitles"
    private const val subtitleShowOnlyPreferredLanguagesKey = "subtitle_show_only_preferred_languages"
    private const val addonSubtitleStartupModeKey = "addon_subtitle_startup_mode"
    private const val streamReuseLastLinkEnabledKey = "stream_reuse_last_link_enabled"
    private const val streamReuseLastLinkCacheHoursKey = "stream_reuse_last_link_cache_hours"
    private const val androidPlaybackEngineKey = "android_playback_engine"
    private const val androidLibmpvVideoOutputKey = "android_libmpv_video_output"
    private const val androidLibmpvHardwareDecodingEnabledKey = "android_libmpv_hardware_decoding_enabled"
    private const val androidLibmpvYuv420pEnabledKey = "android_libmpv_yuv420p_enabled"
    private const val decoderPriorityKey = "decoder_priority"
    private const val mapDV7ToHevcKey = "map_dv7_to_hevc"
    private const val tunnelingEnabledKey = "tunneling_enabled"
    private const val streamAutoPlayModeKey = "stream_auto_play_mode"
    private const val streamAutoPlaySourceKey = "stream_auto_play_source"
    private const val streamAutoPlaySelectedAddonsKey = "stream_auto_play_selected_addons"
    private const val streamAutoPlaySelectedPluginsKey = "stream_auto_play_selected_plugins"
    private const val streamAutoPlayRegexKey = "stream_auto_play_regex"
    private const val streamAutoPlayTimeoutSecondsKey = "stream_auto_play_timeout_seconds"
    private const val skipIntroEnabledKey = "skip_intro_enabled"
    private const val autoSkipSegmentTypesKey = "auto_skip_segment_types"
    private const val animeSkipEnabledKey = "animeskip_enabled"
    private const val animeSkipClientIdKey = "animeskip_client_id"
    private const val introDbApiKeyKey = "introdb_api_key"
    private const val introSubmitEnabledKey = "intro_submit_enabled"
    private const val streamAutoPlayNextEpisodeEnabledKey = "stream_auto_play_next_episode_enabled"
    private const val streamAutoPlayNextEpisodeFallbackEnabledKey = "stream_auto_play_next_episode_fallback_enabled"
    private const val streamAutoPlayPreferBingeGroupKey = "stream_auto_play_prefer_binge_group"
    private const val streamAutoPlayReuseBingeGroupKey = "stream_auto_play_reuse_binge_group"
    private const val nextEpisodeThresholdModeKey = "next_episode_threshold_mode"
    private const val nextEpisodeThresholdPercentKey = "next_episode_threshold_percent_v2"
    private const val nextEpisodeThresholdMinutesBeforeEndKey = "next_episode_threshold_minutes_before_end_v2"
    private const val useLibassKey = "use_libass"
    private const val iosVideoOutputPresetKey = "ios_video_output_preset"
    private const val iosToneMappingModeKey = "ios_tone_mapping_mode"
    private const val iosTargetPrimariesKey = "ios_target_primaries"
    private const val iosTargetTransferKey = "ios_target_transfer"
    private const val iosHardwareDecoderModeKey = "ios_hardware_decoder_mode"
    private const val iosAudioOutputModeKey = "ios_audio_output_mode"
    private const val iosExtendedDynamicRangeEnabledKey = "ios_extended_dynamic_range_enabled"
    private const val iosTargetColorspaceHintEnabledKey = "ios_target_colorspace_hint_enabled"
    private const val iosHdrComputePeakEnabledKey = "ios_hdr_compute_peak_enabled"
    private const val iosDebandEnabledKey = "ios_deband_enabled"
    private const val iosInterpolationEnabledKey = "ios_interpolation_enabled"
    private const val iosBrightnessKey = "ios_brightness"
    private const val iosContrastKey = "ios_contrast"
    private const val iosSaturationKey = "ios_saturation"
    private const val iosGammaKey = "ios_gamma"
    private const val nvidiaRtxSuperResolutionEnabledKey = "nvidia_rtx_super_resolution_enabled"
    private val syncKeys = listOf(
        autoSwitchPlaybackEngineOnErrorKey,
        autoFallbackToNextSourceKey,
        showDetailedLoadingStatusKey,
        showPauseOverlayKey,
        exoChaptersEnabledKey,
        skipFillerEpisodesKey,
        dataSaverEnabledKey,
        defaultServerKeyKey,
        rememberAudioDelayKey,
        persistAudioAmplificationKey,
        audioDownmixKey,
        audioChannelsKey,
        audioMaintainVolumeKey,
        audioCenterMixLevelKey,
        subtitleOverrideEmbeddedStylesKey,
        theIntroDbApiKeyKey,
        audioDelayMsKey,
        audioAmplificationDbKey,
        videoEnhancementKey,
        enhancementResolutionKey,
        preloadNextEpisodeKey,
        preferSameServerKey,
        showLoadingOverlayKey,
        showPlayerLoadingStatusKey,
        pauseOverlayEnabledKey,
        showParentalGuideKey,
        resizeModeKey,
        holdToSpeedEnabledKey,
        holdToSpeedValueKey,
        nvidiaRtxSuperResolutionEnabledKey,
        touchGesturesEnabledKey,
        externalPlayerEnabledKey,
        externalPlayerForwardSubtitlesKey,
        externalPlayerSendSkipSegmentsKey,
        externalPlayerIdKey,
        preferredAudioLanguageKey,
        secondaryPreferredAudioLanguageKey,
        preferredSubtitleLanguageKey,
        secondaryPreferredSubtitleLanguageKey,
        subtitleTextColorKey,
        subtitleBackgroundColorKey,
        subtitleOutlineColorKey,
        subtitleOutlineEnabledKey,
        subtitleOutlineWidthKey,
        subtitleBoldKey,
        subtitleFontFamilyKey,
        subtitleFontSizeSpKey,
        subtitleBottomOffsetKey,
        subtitleStripSdhKey,
        subtitleUseForcedSubtitlesKey,
        subtitleShowOnlyPreferredLanguagesKey,
        addonSubtitleStartupModeKey,
        streamReuseLastLinkEnabledKey,
        streamReuseLastLinkCacheHoursKey,
        androidPlaybackEngineKey,
        androidLibmpvVideoOutputKey,
        androidLibmpvHardwareDecodingEnabledKey,
        androidLibmpvYuv420pEnabledKey,
        decoderPriorityKey,
        mapDV7ToHevcKey,
        tunnelingEnabledKey,
        streamAutoPlayModeKey,
        streamAutoPlaySourceKey,
        streamAutoPlaySelectedAddonsKey,
        streamAutoPlaySelectedPluginsKey,
        streamAutoPlayRegexKey,
        streamAutoPlayTimeoutSecondsKey,
        skipIntroEnabledKey,
        autoSkipSegmentTypesKey,
        autoSkipMovieCreditsKey,
        autoSkipPostCreditsKey,
        animeSkipEnabledKey,
        animeSkipClientIdKey,
        streamAutoPlayNextEpisodeEnabledKey,
        streamAutoPlayNextEpisodeFallbackEnabledKey,
        streamAutoPlayPreferBingeGroupKey,
        streamAutoPlayReuseBingeGroupKey,
        nextEpisodeThresholdModeKey,
        nextEpisodeThresholdPercentKey,
        nextEpisodeThresholdMinutesBeforeEndKey,
        useLibassKey,
        libassRenderScaleKey,
        iosVideoOutputPresetKey,
        iosToneMappingModeKey,
        iosTargetPrimariesKey,
        iosTargetTransferKey,
        iosHardwareDecoderModeKey,
        iosAudioOutputModeKey,
        iosExtendedDynamicRangeEnabledKey,
        iosTargetColorspaceHintEnabledKey,
        iosHdrComputePeakEnabledKey,
        iosDebandEnabledKey,
        iosInterpolationEnabledKey,
        iosBrightnessKey,
        iosContrastKey,
        iosSaturationKey,
        iosGammaKey,
    )
    private val store = DesktopStorage.store("nuvio_player_settings")

    actual fun loadPendingExternalPlayback(): String? = store.getString(pendingExternalPlaybackKey)
    actual fun savePendingExternalPlayback(value: String?) = store.putString(pendingExternalPlaybackKey, value)
    actual fun loadPlaybackBrightness(): Float? = loadFloat(playbackBrightnessKey)
    actual fun savePlaybackBrightness(level: Float) = saveFloat(playbackBrightnessKey, level)
    actual fun loadUseLegacyPlayerLayout(): Boolean? = loadBoolean(useLegacyPlayerLayoutKey)
    actual fun saveUseLegacyPlayerLayout(enabled: Boolean) = saveBoolean(useLegacyPlayerLayoutKey, enabled)
    actual fun loadPlayerTitleAtTop(): Boolean? = loadBoolean(playerTitleAtTopKey)
    actual fun savePlayerTitleAtTop(enabled: Boolean) = saveBoolean(playerTitleAtTopKey, enabled)
    actual fun loadSubtitleOverrideEmbeddedStyles(): Boolean? = loadBoolean(subtitleOverrideEmbeddedStylesKey)
    actual fun saveSubtitleOverrideEmbeddedStyles(enabled: Boolean) = saveBoolean(subtitleOverrideEmbeddedStylesKey, enabled)
    actual fun loadSeekForwardSeconds(): Int? = loadInt(seekForwardSecondsKey)
    actual fun saveSeekForwardSeconds(seconds: Int) = saveInt(seekForwardSecondsKey, seconds)
    actual fun loadTheIntroDbApiKey(): String? = loadString(theIntroDbApiKeyKey)
    actual fun saveTheIntroDbApiKey(apiKey: String) = saveString(theIntroDbApiKeyKey, apiKey)
    actual fun loadAutoSkipMovieCredits(): Boolean? = loadBoolean(autoSkipMovieCreditsKey)
    actual fun saveAutoSkipMovieCredits(enabled: Boolean) = saveBoolean(autoSkipMovieCreditsKey, enabled)
    actual fun loadAutoSkipPostCredits(): Boolean? = loadBoolean(autoSkipPostCreditsKey)
    actual fun saveAutoSkipPostCredits(enabled: Boolean) = saveBoolean(autoSkipPostCreditsKey, enabled)
    actual fun loadAudioDelayMs(): Int? = loadInt(audioDelayMsKey)
    actual fun saveAudioDelayMs(value: Int) {
        saveInt(audioDelayMsKey, value)
    }

    actual fun loadAudioAmplificationDb(): Float? = loadFloat(audioAmplificationDbKey)
    actual fun saveAudioAmplificationDb(value: Float) {
        saveFloat(audioAmplificationDbKey, value)
    }

    actual fun loadVideoEnhancement(): String? = loadString(videoEnhancementKey)
    actual fun saveVideoEnhancement(value: String) {
        saveString(videoEnhancementKey, value)
    }

    actual fun loadEnhancementResolution(): String? = loadString(enhancementResolutionKey)
    actual fun saveEnhancementResolution(value: String) {
        saveString(enhancementResolutionKey, value)
    }

    actual fun loadPreloadNextEpisode(): Boolean? = loadBoolean(preloadNextEpisodeKey)
    actual fun savePreloadNextEpisode(value: Boolean) = saveBoolean(preloadNextEpisodeKey, value)

    actual fun loadPreferSameServer(): Boolean? = loadBoolean(preferSameServerKey)
    actual fun savePreferSameServer(value: Boolean) = saveBoolean(preferSameServerKey, value)

    actual fun loadShowLoadingOverlay(): Boolean? = loadBoolean(showLoadingOverlayKey)
    actual fun saveShowLoadingOverlay(enabled: Boolean) = saveBoolean(showLoadingOverlayKey, enabled)
    actual fun loadShowPlayerLoadingStatus(): Boolean? = loadBoolean(showPlayerLoadingStatusKey)
    actual fun saveShowPlayerLoadingStatus(enabled: Boolean) = saveBoolean(showPlayerLoadingStatusKey, enabled)
    actual fun loadPauseOverlayEnabled(): Boolean? = loadBoolean(pauseOverlayEnabledKey)
    actual fun savePauseOverlayEnabled(enabled: Boolean) = saveBoolean(pauseOverlayEnabledKey, enabled)
    actual fun loadShowParentalGuide(): Boolean? = loadBoolean(showParentalGuideKey)
    actual fun saveShowParentalGuide(enabled: Boolean) = saveBoolean(showParentalGuideKey, enabled)
    actual fun loadResizeMode(): String? = loadString(resizeModeKey)
    actual fun saveResizeMode(mode: String) = saveString(resizeModeKey, mode)
    actual fun loadHoldToSpeedEnabled(): Boolean? = loadBoolean(holdToSpeedEnabledKey)
    actual fun saveHoldToSpeedEnabled(enabled: Boolean) = saveBoolean(holdToSpeedEnabledKey, enabled)
    actual fun loadHoldToSpeedValue(): Float? = loadFloat(holdToSpeedValueKey)
    actual fun saveHoldToSpeedValue(speed: Float) = saveFloat(holdToSpeedValueKey, speed)
    actual fun loadTouchGesturesEnabled(): Boolean? = loadBoolean(touchGesturesEnabledKey)
    actual fun saveTouchGesturesEnabled(enabled: Boolean) = saveBoolean(touchGesturesEnabledKey, enabled)
    actual fun loadExternalPlayerEnabled(): Boolean? = loadBoolean(externalPlayerEnabledKey)
    actual fun saveExternalPlayerEnabled(enabled: Boolean) = saveBoolean(externalPlayerEnabledKey, enabled)
    actual fun loadExternalPlayerForwardSubtitles(): Boolean? = loadBoolean(externalPlayerForwardSubtitlesKey)
    actual fun saveExternalPlayerForwardSubtitles(enabled: Boolean) = saveBoolean(externalPlayerForwardSubtitlesKey, enabled)
    actual fun loadExternalPlayerSendSkipSegments(): Boolean? = loadBoolean(externalPlayerSendSkipSegmentsKey)
    actual fun saveExternalPlayerSendSkipSegments(enabled: Boolean) =
        saveBoolean(externalPlayerSendSkipSegmentsKey, enabled)
    actual fun loadExternalPlayerId(): String? = loadString(externalPlayerIdKey)
    actual fun saveExternalPlayerId(playerId: String?) = saveOptionalString(externalPlayerIdKey, playerId)
    actual fun loadPreferredAudioLanguage(): String? = loadString(preferredAudioLanguageKey)
    actual fun savePreferredAudioLanguage(language: String) = saveString(preferredAudioLanguageKey, language)
    actual fun loadSecondaryPreferredAudioLanguage(): String? = loadString(secondaryPreferredAudioLanguageKey)
    actual fun saveSecondaryPreferredAudioLanguage(language: String?) = saveOptionalString(secondaryPreferredAudioLanguageKey, language)
    actual fun loadPreferredSubtitleLanguage(): String? = loadString(preferredSubtitleLanguageKey)
    actual fun savePreferredSubtitleLanguage(language: String) = saveString(preferredSubtitleLanguageKey, language)
    actual fun loadSecondaryPreferredSubtitleLanguage(): String? = loadString(secondaryPreferredSubtitleLanguageKey)
    actual fun saveSecondaryPreferredSubtitleLanguage(language: String?) = saveOptionalString(secondaryPreferredSubtitleLanguageKey, language)
    actual fun loadSubtitleTextColor(): String? = loadString(subtitleTextColorKey)
    actual fun saveSubtitleTextColor(colorHex: String) = saveString(subtitleTextColorKey, colorHex)
    actual fun loadSubtitleBackgroundColor(): String? = loadString(subtitleBackgroundColorKey)
    actual fun saveSubtitleBackgroundColor(colorHex: String) = saveString(subtitleBackgroundColorKey, colorHex)
    actual fun loadSubtitleOutlineColor(): String? = loadString(subtitleOutlineColorKey)
    actual fun saveSubtitleOutlineColor(colorHex: String) = saveString(subtitleOutlineColorKey, colorHex)
    actual fun loadSubtitleOutlineEnabled(): Boolean? = loadBoolean(subtitleOutlineEnabledKey)
    actual fun saveSubtitleOutlineEnabled(enabled: Boolean) = saveBoolean(subtitleOutlineEnabledKey, enabled)
    actual fun loadSubtitleOutlineWidth(): Int? = loadInt(subtitleOutlineWidthKey)
    actual fun saveSubtitleOutlineWidth(width: Int) = saveInt(subtitleOutlineWidthKey, width)
    actual fun loadSubtitleBold(): Boolean? = loadBoolean(subtitleBoldKey)
    actual fun saveSubtitleBold(enabled: Boolean) = saveBoolean(subtitleBoldKey, enabled)
    actual fun loadSubtitleFontFamily(): String? = loadString(subtitleFontFamilyKey)

    actual fun saveSubtitleFontFamily(family: String) {
        saveString(subtitleFontFamilyKey, family)
    }

    actual fun loadSubtitleFontSizeSp(): Int? = loadInt(subtitleFontSizeSpKey)
    actual fun saveSubtitleFontSizeSp(fontSizeSp: Int) = saveInt(subtitleFontSizeSpKey, fontSizeSp)
    actual fun loadSubtitleBottomOffset(): Int? = loadInt(subtitleBottomOffsetKey)
    actual fun saveSubtitleBottomOffset(bottomOffset: Int) = saveInt(subtitleBottomOffsetKey, bottomOffset)
    actual fun loadSubtitleStripSdh(): Boolean? = loadBoolean(subtitleStripSdhKey)
    actual fun saveSubtitleStripSdh(enabled: Boolean) = saveBoolean(subtitleStripSdhKey, enabled)
    actual fun loadSubtitleUseForcedSubtitles(): Boolean? = loadBoolean(subtitleUseForcedSubtitlesKey)
    actual fun saveSubtitleUseForcedSubtitles(enabled: Boolean) = saveBoolean(subtitleUseForcedSubtitlesKey, enabled)
    actual fun loadSubtitleShowOnlyPreferredLanguages(): Boolean? = loadBoolean(subtitleShowOnlyPreferredLanguagesKey)
    actual fun saveSubtitleShowOnlyPreferredLanguages(enabled: Boolean) = saveBoolean(subtitleShowOnlyPreferredLanguagesKey, enabled)
    fun loadAddonSubtitleStartupMode(): String? = loadString(addonSubtitleStartupModeKey)
    fun saveAddonSubtitleStartupMode(mode: String) = saveString(addonSubtitleStartupModeKey, mode)
    actual fun loadStreamReuseLastLinkEnabled(): Boolean? = loadBoolean(streamReuseLastLinkEnabledKey)
    actual fun saveStreamReuseLastLinkEnabled(enabled: Boolean) = saveBoolean(streamReuseLastLinkEnabledKey, enabled)
    actual fun loadStreamReuseLastLinkCacheHours(): Int? = loadInt(streamReuseLastLinkCacheHoursKey)
    actual fun saveStreamReuseLastLinkCacheHours(hours: Int) = saveInt(streamReuseLastLinkCacheHoursKey, hours)
    actual fun loadAndroidPlaybackEngine(): String? = loadString(androidPlaybackEngineKey)
    actual fun saveAndroidPlaybackEngine(engine: String) = saveString(androidPlaybackEngineKey, engine)
    actual fun loadAndroidLibmpvVideoOutput(): String? = loadString(androidLibmpvVideoOutputKey)
    actual fun saveAndroidLibmpvVideoOutput(output: String) = saveString(androidLibmpvVideoOutputKey, output)
    actual fun loadAndroidLibmpvHardwareDecodingEnabled(): Boolean? = loadBoolean(androidLibmpvHardwareDecodingEnabledKey)
    actual fun saveAndroidLibmpvHardwareDecodingEnabled(enabled: Boolean) =
        saveBoolean(androidLibmpvHardwareDecodingEnabledKey, enabled)
    actual fun loadAndroidLibmpvYuv420pEnabled(): Boolean? = loadBoolean(androidLibmpvYuv420pEnabledKey)
    actual fun saveAndroidLibmpvYuv420pEnabled(enabled: Boolean) = saveBoolean(androidLibmpvYuv420pEnabledKey, enabled)
    actual fun loadDecoderPriority(): Int? = loadInt(decoderPriorityKey)
    actual fun saveDecoderPriority(priority: Int) = saveInt(decoderPriorityKey, priority)
    actual fun loadMapDV7ToHevc(): Boolean? = loadBoolean(mapDV7ToHevcKey)
    actual fun saveMapDV7ToHevc(enabled: Boolean) = saveBoolean(mapDV7ToHevcKey, enabled)
    actual fun loadTunnelingEnabled(): Boolean? = loadBoolean(tunnelingEnabledKey)
    actual fun saveTunnelingEnabled(enabled: Boolean) = saveBoolean(tunnelingEnabledKey, enabled)
    actual fun loadStreamAutoPlayMode(): String? = loadString(streamAutoPlayModeKey)
    actual fun saveStreamAutoPlayMode(mode: String) = saveString(streamAutoPlayModeKey, mode)
    actual fun loadStreamAutoPlaySource(): String? = loadString(streamAutoPlaySourceKey)
    actual fun saveStreamAutoPlaySource(source: String) = saveString(streamAutoPlaySourceKey, source)
    actual fun loadStreamAutoPlaySelectedAddons(): Set<String>? = loadStringSet(streamAutoPlaySelectedAddonsKey)
    actual fun saveStreamAutoPlaySelectedAddons(addons: Set<String>) = saveStringSet(streamAutoPlaySelectedAddonsKey, addons)
    actual fun loadStreamAutoPlaySelectedPlugins(): Set<String>? = loadStringSet(streamAutoPlaySelectedPluginsKey)
    actual fun saveStreamAutoPlaySelectedPlugins(plugins: Set<String>) = saveStringSet(streamAutoPlaySelectedPluginsKey, plugins)
    actual fun loadStreamAutoPlayRegex(): String? = loadString(streamAutoPlayRegexKey)
    actual fun saveStreamAutoPlayRegex(regex: String) = saveString(streamAutoPlayRegexKey, regex)
    actual fun loadStreamAutoPlayTimeoutSeconds(): Int? = loadInt(streamAutoPlayTimeoutSecondsKey)
    actual fun saveStreamAutoPlayTimeoutSeconds(seconds: Int) = saveInt(streamAutoPlayTimeoutSecondsKey, seconds)
    actual fun loadSkipIntroEnabled(): Boolean? = loadBoolean(skipIntroEnabledKey)
    actual fun saveSkipIntroEnabled(enabled: Boolean) = saveBoolean(skipIntroEnabledKey, enabled)
    actual fun loadAutoSkipSegmentTypes(): Set<String>? = loadStringSet(autoSkipSegmentTypesKey)
    actual fun saveAutoSkipSegmentTypes(segmentTypes: Set<String>) = saveStringSet(autoSkipSegmentTypesKey, segmentTypes)
    actual fun loadAnimeSkipEnabled(): Boolean? = loadBoolean(animeSkipEnabledKey)
    actual fun saveAnimeSkipEnabled(enabled: Boolean) = saveBoolean(animeSkipEnabledKey, enabled)
    actual fun loadAnimeSkipClientId(): String? = loadString(animeSkipClientIdKey)
    actual fun saveAnimeSkipClientId(clientId: String) = saveString(animeSkipClientIdKey, clientId)
    actual fun loadIntroDbApiKey(): String? = loadString(introDbApiKeyKey)
    actual fun saveIntroDbApiKey(apiKey: String) = saveString(introDbApiKeyKey, apiKey)
    actual fun loadIntroSubmitEnabled(): Boolean? = loadBoolean(introSubmitEnabledKey)
    actual fun saveIntroSubmitEnabled(enabled: Boolean) = saveBoolean(introSubmitEnabledKey, enabled)
    actual fun loadStreamAutoPlayNextEpisodeEnabled(): Boolean? = loadBoolean(streamAutoPlayNextEpisodeEnabledKey)
    actual fun saveStreamAutoPlayNextEpisodeEnabled(enabled: Boolean) = saveBoolean(streamAutoPlayNextEpisodeEnabledKey, enabled)
    actual fun loadStreamAutoPlayNextEpisodeFallbackEnabled(): Boolean? =
        loadBoolean(streamAutoPlayNextEpisodeFallbackEnabledKey)
    actual fun saveStreamAutoPlayNextEpisodeFallbackEnabled(enabled: Boolean) =
        saveBoolean(streamAutoPlayNextEpisodeFallbackEnabledKey, enabled)
    actual fun loadStreamAutoPlayPreferBingeGroup(): Boolean? = loadBoolean(streamAutoPlayPreferBingeGroupKey)
    actual fun saveStreamAutoPlayPreferBingeGroup(enabled: Boolean) = saveBoolean(streamAutoPlayPreferBingeGroupKey, enabled)
    actual fun loadStreamAutoPlayReuseBingeGroup(): Boolean? = loadBoolean(streamAutoPlayReuseBingeGroupKey)
    actual fun saveStreamAutoPlayReuseBingeGroup(enabled: Boolean) = saveBoolean(streamAutoPlayReuseBingeGroupKey, enabled)
    actual fun loadNextEpisodeThresholdMode(): String? = loadString(nextEpisodeThresholdModeKey)
    actual fun saveNextEpisodeThresholdMode(mode: String) = saveString(nextEpisodeThresholdModeKey, mode)
    actual fun loadNextEpisodeThresholdPercent(): Float? = loadFloat(nextEpisodeThresholdPercentKey)
    actual fun saveNextEpisodeThresholdPercent(percent: Float) = saveFloat(nextEpisodeThresholdPercentKey, percent)
    actual fun loadNextEpisodeThresholdMinutesBeforeEnd(): Float? = loadFloat(nextEpisodeThresholdMinutesBeforeEndKey)
    actual fun saveNextEpisodeThresholdMinutesBeforeEnd(minutes: Float) = saveFloat(nextEpisodeThresholdMinutesBeforeEndKey, minutes)
    actual fun loadAutoSwitchPlaybackEngineOnError(): Boolean? = loadBoolean(autoSwitchPlaybackEngineOnErrorKey)
    actual fun saveAutoSwitchPlaybackEngineOnError(value: Boolean) = saveBoolean(autoSwitchPlaybackEngineOnErrorKey, value)
    actual fun loadAutoFallbackToNextSource(): Boolean? = loadBoolean(autoFallbackToNextSourceKey)
    actual fun saveAutoFallbackToNextSource(value: Boolean) = saveBoolean(autoFallbackToNextSourceKey, value)
    actual fun loadShowDetailedLoadingStatus(): Boolean? = loadBoolean(showDetailedLoadingStatusKey)
    actual fun saveShowDetailedLoadingStatus(value: Boolean) = saveBoolean(showDetailedLoadingStatusKey, value)
    actual fun loadShowPauseOverlay(): Boolean? = loadBoolean(showPauseOverlayKey)
    actual fun saveShowPauseOverlay(value: Boolean) = saveBoolean(showPauseOverlayKey, value)
    actual fun loadExoChaptersEnabled(): Boolean? = loadBoolean(exoChaptersEnabledKey)
    actual fun saveExoChaptersEnabled(value: Boolean) = saveBoolean(exoChaptersEnabledKey, value)
    actual fun loadSkipFillerEpisodes(): Boolean? = loadBoolean(skipFillerEpisodesKey)
    actual fun saveSkipFillerEpisodes(value: Boolean) = saveBoolean(skipFillerEpisodesKey, value)
    actual fun loadDataSaverEnabled(): Boolean? = loadBoolean(dataSaverEnabledKey)
    actual fun saveDataSaverEnabled(value: Boolean) = saveBoolean(dataSaverEnabledKey, value)
    actual fun loadDefaultServerKey(): String? = loadString(defaultServerKeyKey)
    actual fun saveDefaultServerKey(value: String) = saveString(defaultServerKeyKey, value)
    actual fun loadRememberAudioDelay(): Boolean? = loadBoolean(rememberAudioDelayKey)
    actual fun saveRememberAudioDelay(value: Boolean) = saveBoolean(rememberAudioDelayKey, value)
    actual fun loadPersistAudioAmplification(): Boolean? = loadBoolean(persistAudioAmplificationKey)
    actual fun savePersistAudioAmplification(value: Boolean) = saveBoolean(persistAudioAmplificationKey, value)
    actual fun loadAudioDownmix(): Boolean? = loadBoolean(audioDownmixKey)
    actual fun saveAudioDownmix(value: Boolean) = saveBoolean(audioDownmixKey, value)
    actual fun loadAudioChannels(): String? = loadString(audioChannelsKey)
    actual fun saveAudioChannels(value: String) = saveString(audioChannelsKey, value)
    actual fun loadAudioMaintainVolume(): Boolean? = loadBoolean(audioMaintainVolumeKey)
    actual fun saveAudioMaintainVolume(value: Boolean) = saveBoolean(audioMaintainVolumeKey, value)
    actual fun loadAudioCenterMixLevel(): Float? = loadFloat(audioCenterMixLevelKey)
    actual fun saveAudioCenterMixLevel(value: Float) = saveFloat(audioCenterMixLevelKey, value)
    actual fun loadExoNativeMemoryEnabled(): Boolean? = loadBoolean(exoNativeMemoryEnabledKey)
    actual fun saveExoNativeMemoryEnabled(enabled: Boolean) = saveBoolean(exoNativeMemoryEnabledKey, enabled)
    actual fun loadVodCacheEnabled(): Boolean? = loadBoolean(vodCacheEnabledKey)
    actual fun saveVodCacheEnabled(enabled: Boolean) = saveBoolean(vodCacheEnabledKey, enabled)
    actual fun loadVodCacheSizeMode(): String? = loadString(vodCacheSizeModeKey)
    actual fun saveVodCacheSizeMode(mode: String) = saveString(vodCacheSizeModeKey, mode)
    actual fun loadVodCacheSizeMb(): Int? = loadInt(vodCacheSizeMbKey)
    actual fun saveVodCacheSizeMb(sizeMb: Int) = saveInt(vodCacheSizeMbKey, sizeMb)
    actual fun loadBufferEngineEnabled(): Boolean? = loadBoolean(bufferEngineEnabledKey)
    actual fun saveBufferEngineEnabled(enabled: Boolean) = saveBoolean(bufferEngineEnabledKey, enabled)
    actual fun loadMinBufferMs(): Int? = loadInt(minBufferMsKey)
    actual fun saveMinBufferMs(value: Int) = saveInt(minBufferMsKey, value)
    actual fun loadMaxBufferMs(): Int? = loadInt(maxBufferMsKey)
    actual fun saveMaxBufferMs(value: Int) = saveInt(maxBufferMsKey, value)
    actual fun loadBufferForPlaybackMs(): Int? = loadInt(bufferForPlaybackMsKey)
    actual fun saveBufferForPlaybackMs(value: Int) = saveInt(bufferForPlaybackMsKey, value)
    actual fun loadBufferForPlaybackAfterRebufferMs(): Int? = loadInt(bufferForPlaybackAfterRebufferMsKey)
    actual fun saveBufferForPlaybackAfterRebufferMs(value: Int) = saveInt(bufferForPlaybackAfterRebufferMsKey, value)
    actual fun loadBackBufferDurationMs(): Int? = loadInt(backBufferDurationMsKey)
    actual fun saveBackBufferDurationMs(value: Int) = saveInt(backBufferDurationMsKey, value)
    actual fun loadTargetBufferSizeMb(): Int? = loadInt(targetBufferSizeMbKey)
    actual fun saveTargetBufferSizeMb(value: Int) = saveInt(targetBufferSizeMbKey, value)
    actual fun loadLibassRenderScale(): String? = loadString(libassRenderScaleKey)
    actual fun saveLibassRenderScale(scale: String) = saveString(libassRenderScaleKey, scale)
    actual fun loadStillWatchingEnabled(): Boolean? = loadBoolean(stillWatchingEnabledKey)
    actual fun saveStillWatchingEnabled(value: Boolean) = saveBoolean(stillWatchingEnabledKey, value)
    actual fun loadStillWatchingEpisodeThreshold(): Int? = loadInt(stillWatchingEpisodeThresholdKey)
    actual fun saveStillWatchingEpisodeThreshold(value: Int) = saveInt(stillWatchingEpisodeThresholdKey, value)
    actual fun loadNightMode(): String? = loadString(nightModeKey)
    actual fun saveNightMode(value: String) = saveString(nightModeKey, value)
    actual fun loadAssSubtitleStyle(): String? = loadString(assSubtitleStyleKey)
    actual fun saveAssSubtitleStyle(value: String) = saveString(assSubtitleStyleKey, value)
    actual fun loadAudioDelayForDevice(key: String): Int? = loadInt("audio_device_delay:$key")
    actual fun saveAudioDelayForDevice(key: String, value: Int) = saveInt("audio_device_delay:$key", value)
    actual fun loadUseLibass(): Boolean? = loadBoolean(useLibassKey)
    actual fun saveUseLibass(enabled: Boolean) = saveBoolean(useLibassKey, enabled)
    actual fun loadIosVideoOutputPreset(): String? = loadString(iosVideoOutputPresetKey)
    actual fun saveIosVideoOutputPreset(preset: String) = saveString(iosVideoOutputPresetKey, preset)
    actual fun loadIosToneMappingMode(): String? = loadString(iosToneMappingModeKey)
    actual fun saveIosToneMappingMode(mode: String) = saveString(iosToneMappingModeKey, mode)
    actual fun loadIosTargetPrimaries(): String? = loadString(iosTargetPrimariesKey)
    actual fun saveIosTargetPrimaries(primaries: String) = saveString(iosTargetPrimariesKey, primaries)
    actual fun loadIosTargetTransfer(): String? = loadString(iosTargetTransferKey)
    actual fun saveIosTargetTransfer(transfer: String) = saveString(iosTargetTransferKey, transfer)
    actual fun loadIosHardwareDecoderMode(): String? = loadString(iosHardwareDecoderModeKey)
    actual fun saveIosHardwareDecoderMode(mode: String) = saveString(iosHardwareDecoderModeKey, mode)
    actual fun loadIosAudioOutputMode(): String? = loadString(iosAudioOutputModeKey)
    actual fun saveIosAudioOutputMode(mode: String) = saveString(iosAudioOutputModeKey, mode)
    actual fun loadIosExtendedDynamicRangeEnabled(): Boolean? = loadBoolean(iosExtendedDynamicRangeEnabledKey)
    actual fun saveIosExtendedDynamicRangeEnabled(enabled: Boolean) = saveBoolean(iosExtendedDynamicRangeEnabledKey, enabled)
    actual fun loadIosTargetColorspaceHintEnabled(): Boolean? = loadBoolean(iosTargetColorspaceHintEnabledKey)
    actual fun saveIosTargetColorspaceHintEnabled(enabled: Boolean) = saveBoolean(iosTargetColorspaceHintEnabledKey, enabled)
    actual fun loadIosHdrComputePeakEnabled(): Boolean? = loadBoolean(iosHdrComputePeakEnabledKey)
    actual fun saveIosHdrComputePeakEnabled(enabled: Boolean) = saveBoolean(iosHdrComputePeakEnabledKey, enabled)
    actual fun loadIosDebandEnabled(): Boolean? = loadBoolean(iosDebandEnabledKey)
    actual fun saveIosDebandEnabled(enabled: Boolean) = saveBoolean(iosDebandEnabledKey, enabled)
    actual fun loadIosInterpolationEnabled(): Boolean? = loadBoolean(iosInterpolationEnabledKey)
    actual fun saveIosInterpolationEnabled(enabled: Boolean) = saveBoolean(iosInterpolationEnabledKey, enabled)
    actual fun loadIosBrightness(): Int? = loadInt(iosBrightnessKey)
    actual fun saveIosBrightness(value: Int) = saveInt(iosBrightnessKey, value)
    actual fun loadIosContrast(): Int? = loadInt(iosContrastKey)
    actual fun saveIosContrast(value: Int) = saveInt(iosContrastKey, value)
    actual fun loadIosSaturation(): Int? = loadInt(iosSaturationKey)
    actual fun saveIosSaturation(value: Int) = saveInt(iosSaturationKey, value)
    actual fun loadIosGamma(): Int? = loadInt(iosGammaKey)
    actual fun saveIosGamma(value: Int) = saveInt(iosGammaKey, value)

    actual fun loadNvidiaRtxSuperResolutionEnabled(): Boolean? = loadBoolean(nvidiaRtxSuperResolutionEnabledKey)
    actual fun saveNvidiaRtxSuperResolutionEnabled(enabled: Boolean) = saveBoolean(nvidiaRtxSuperResolutionEnabledKey, enabled)

    private fun scoped(key: String): String = ProfileScopedKey.of(key)
    private fun loadString(key: String): String? = store.getString(scoped(key))
    private fun saveString(key: String, value: String) = store.putString(scoped(key), value)
    private fun saveOptionalString(key: String, value: String?) = store.putString(scoped(key), value?.takeIf { it.isNotBlank() })
    private fun loadBoolean(key: String): Boolean? = store.getBoolean(scoped(key))
    private fun saveBoolean(key: String, value: Boolean) = store.putBoolean(scoped(key), value)
    private fun loadInt(key: String): Int? = store.getInt(scoped(key))
    private fun saveInt(key: String, value: Int) = store.putInt(scoped(key), value)
    private fun loadFloat(key: String): Float? = store.getFloat(scoped(key))
    private fun saveFloat(key: String, value: Float) = store.putFloat(scoped(key), value)
    private fun loadStringSet(key: String): Set<String>? = store.getStringSet(scoped(key))
    private fun saveStringSet(key: String, values: Set<String>) = store.putStringSet(scoped(key), values)

    actual fun exportToSyncPayload(): JsonObject = buildJsonObject {
        loadAutoSwitchPlaybackEngineOnError()?.let { put(autoSwitchPlaybackEngineOnErrorKey, encodeSyncBoolean(it)) }
        loadAutoFallbackToNextSource()?.let { put(autoFallbackToNextSourceKey, encodeSyncBoolean(it)) }
        loadShowDetailedLoadingStatus()?.let { put(showDetailedLoadingStatusKey, encodeSyncBoolean(it)) }
        loadShowPauseOverlay()?.let { put(showPauseOverlayKey, encodeSyncBoolean(it)) }
        loadExoChaptersEnabled()?.let { put(exoChaptersEnabledKey, encodeSyncBoolean(it)) }
        loadSkipFillerEpisodes()?.let { put(skipFillerEpisodesKey, encodeSyncBoolean(it)) }
        loadDataSaverEnabled()?.let { put(dataSaverEnabledKey, encodeSyncBoolean(it)) }
        loadDefaultServerKey()?.let { put(defaultServerKeyKey, encodeSyncString(it)) }
        loadRememberAudioDelay()?.let { put(rememberAudioDelayKey, encodeSyncBoolean(it)) }
        loadPersistAudioAmplification()?.let { put(persistAudioAmplificationKey, encodeSyncBoolean(it)) }
        loadAudioDownmix()?.let { put(audioDownmixKey, encodeSyncBoolean(it)) }
        loadAudioChannels()?.let { put(audioChannelsKey, encodeSyncString(it)) }
        loadAudioMaintainVolume()?.let { put(audioMaintainVolumeKey, encodeSyncBoolean(it)) }
        loadAudioCenterMixLevel()?.let { put(audioCenterMixLevelKey, encodeSyncFloat(it)) }
        loadSubtitleOverrideEmbeddedStyles()?.let { put(subtitleOverrideEmbeddedStylesKey, encodeSyncBoolean(it)) }
        loadTheIntroDbApiKey()?.let { put(theIntroDbApiKeyKey, encodeSyncString(it)) }
        loadAudioDelayMs()?.let { put(audioDelayMsKey, encodeSyncInt(it)) }
        loadAudioAmplificationDb()?.let { put(audioAmplificationDbKey, encodeSyncFloat(it)) }
        loadVideoEnhancement()?.let { put(videoEnhancementKey, encodeSyncString(it)) }
        loadEnhancementResolution()?.let { put(enhancementResolutionKey, encodeSyncString(it)) }
        loadPreloadNextEpisode()?.let { put(preloadNextEpisodeKey, encodeSyncBoolean(it)) }
        loadPreferSameServer()?.let { put(preferSameServerKey, encodeSyncBoolean(it)) }
        loadShowLoadingOverlay()?.let { put(showLoadingOverlayKey, encodeSyncBoolean(it)) }
        loadShowPlayerLoadingStatus()?.let { put(showPlayerLoadingStatusKey, encodeSyncBoolean(it)) }
        loadPauseOverlayEnabled()?.let { put(pauseOverlayEnabledKey, encodeSyncBoolean(it)) }
        loadShowParentalGuide()?.let { put(showParentalGuideKey, encodeSyncBoolean(it)) }
        loadResizeMode()?.let { put(resizeModeKey, encodeSyncString(it)) }
        loadHoldToSpeedEnabled()?.let { put(holdToSpeedEnabledKey, encodeSyncBoolean(it)) }
        loadHoldToSpeedValue()?.let { put(holdToSpeedValueKey, encodeSyncFloat(it)) }
        loadTouchGesturesEnabled()?.let { put(touchGesturesEnabledKey, encodeSyncBoolean(it)) }
        loadExternalPlayerEnabled()?.let { put(externalPlayerEnabledKey, encodeSyncBoolean(it)) }
        loadExternalPlayerForwardSubtitles()?.let { put(externalPlayerForwardSubtitlesKey, encodeSyncBoolean(it)) }
        loadExternalPlayerSendSkipSegments()?.let { put(externalPlayerSendSkipSegmentsKey, encodeSyncBoolean(it)) }
        loadExternalPlayerId()?.let { put(externalPlayerIdKey, encodeSyncString(it)) }
        loadPreferredAudioLanguage()?.let { put(preferredAudioLanguageKey, encodeSyncString(it)) }
        loadSecondaryPreferredAudioLanguage()?.let { put(secondaryPreferredAudioLanguageKey, encodeSyncString(it)) }
        loadPreferredSubtitleLanguage()?.let { put(preferredSubtitleLanguageKey, encodeSyncString(it)) }
        loadSecondaryPreferredSubtitleLanguage()?.let { put(secondaryPreferredSubtitleLanguageKey, encodeSyncString(it)) }
        loadSubtitleTextColor()?.let { put(subtitleTextColorKey, encodeSyncString(it)) }
        loadSubtitleBackgroundColor()?.let { put(subtitleBackgroundColorKey, encodeSyncString(it)) }
        loadSubtitleOutlineColor()?.let { put(subtitleOutlineColorKey, encodeSyncString(it)) }
        loadSubtitleOutlineEnabled()?.let { put(subtitleOutlineEnabledKey, encodeSyncBoolean(it)) }
        loadSubtitleOutlineWidth()?.let { put(subtitleOutlineWidthKey, encodeSyncInt(it)) }
        loadSubtitleBold()?.let { put(subtitleBoldKey, encodeSyncBoolean(it)) }
        loadSubtitleFontFamily()?.let { put(subtitleFontFamilyKey, encodeSyncString(it)) }
        loadSubtitleFontSizeSp()?.let { put(subtitleFontSizeSpKey, encodeSyncInt(it)) }
        loadSubtitleBottomOffset()?.let { put(subtitleBottomOffsetKey, encodeSyncInt(it)) }
        loadSubtitleStripSdh()?.let { put(subtitleStripSdhKey, encodeSyncBoolean(it)) }
        loadSubtitleUseForcedSubtitles()?.let { put(subtitleUseForcedSubtitlesKey, encodeSyncBoolean(it)) }
        loadSubtitleShowOnlyPreferredLanguages()?.let { put(subtitleShowOnlyPreferredLanguagesKey, encodeSyncBoolean(it)) }
        loadAddonSubtitleStartupMode()?.let { put(addonSubtitleStartupModeKey, encodeSyncString(it)) }
        loadStreamReuseLastLinkEnabled()?.let { put(streamReuseLastLinkEnabledKey, encodeSyncBoolean(it)) }
        loadStreamReuseLastLinkCacheHours()?.let { put(streamReuseLastLinkCacheHoursKey, encodeSyncInt(it)) }
        loadAndroidPlaybackEngine()?.let { put(androidPlaybackEngineKey, encodeSyncString(it)) }
        loadAndroidLibmpvVideoOutput()?.let { put(androidLibmpvVideoOutputKey, encodeSyncString(it)) }
        loadAndroidLibmpvHardwareDecodingEnabled()?.let {
            put(androidLibmpvHardwareDecodingEnabledKey, encodeSyncBoolean(it))
        }
        loadAndroidLibmpvYuv420pEnabled()?.let { put(androidLibmpvYuv420pEnabledKey, encodeSyncBoolean(it)) }
        loadDecoderPriority()?.let { put(decoderPriorityKey, encodeSyncInt(it)) }
        loadMapDV7ToHevc()?.let { put(mapDV7ToHevcKey, encodeSyncBoolean(it)) }
        loadTunnelingEnabled()?.let { put(tunnelingEnabledKey, encodeSyncBoolean(it)) }
        loadStreamAutoPlayMode()?.let { put(streamAutoPlayModeKey, encodeSyncString(it)) }
        loadStreamAutoPlaySource()?.let { put(streamAutoPlaySourceKey, encodeSyncString(it)) }
        loadStreamAutoPlaySelectedAddons()?.let { put(streamAutoPlaySelectedAddonsKey, encodeSyncStringSet(it)) }
        loadStreamAutoPlaySelectedPlugins()?.let { put(streamAutoPlaySelectedPluginsKey, encodeSyncStringSet(it)) }
        loadStreamAutoPlayRegex()?.let { put(streamAutoPlayRegexKey, encodeSyncString(it)) }
        loadStreamAutoPlayTimeoutSeconds()?.let { put(streamAutoPlayTimeoutSecondsKey, encodeSyncInt(it)) }
        loadSkipIntroEnabled()?.let { put(skipIntroEnabledKey, encodeSyncBoolean(it)) }
        loadAutoSkipMovieCredits()?.let { put(autoSkipMovieCreditsKey, encodeSyncBoolean(it)) }
        loadAutoSkipPostCredits()?.let { put(autoSkipPostCreditsKey, encodeSyncBoolean(it)) }
        loadAutoSkipSegmentTypes()?.let { put(autoSkipSegmentTypesKey, encodeSyncStringSet(it)) }
        loadAnimeSkipEnabled()?.let { put(animeSkipEnabledKey, encodeSyncBoolean(it)) }
        loadAnimeSkipClientId()?.let { put(animeSkipClientIdKey, encodeSyncString(it)) }
        loadStreamAutoPlayNextEpisodeEnabled()?.let { put(streamAutoPlayNextEpisodeEnabledKey, encodeSyncBoolean(it)) }
        loadStreamAutoPlayNextEpisodeFallbackEnabled()?.let {
            put(streamAutoPlayNextEpisodeFallbackEnabledKey, encodeSyncBoolean(it))
        }
        loadStreamAutoPlayPreferBingeGroup()?.let { put(streamAutoPlayPreferBingeGroupKey, encodeSyncBoolean(it)) }
        loadStreamAutoPlayReuseBingeGroup()?.let { put(streamAutoPlayReuseBingeGroupKey, encodeSyncBoolean(it)) }
        loadNextEpisodeThresholdMode()?.let { put(nextEpisodeThresholdModeKey, encodeSyncString(it)) }
        loadNextEpisodeThresholdPercent()?.let { put(nextEpisodeThresholdPercentKey, encodeSyncFloat(it)) }
        loadNextEpisodeThresholdMinutesBeforeEnd()?.let { put(nextEpisodeThresholdMinutesBeforeEndKey, encodeSyncFloat(it)) }
        loadUseLibass()?.let { put(useLibassKey, encodeSyncBoolean(it)) }
        loadLibassRenderScale()?.let { put(libassRenderScaleKey, encodeSyncString(it)) }
        loadIosVideoOutputPreset()?.let { put(iosVideoOutputPresetKey, encodeSyncString(it)) }
        loadIosToneMappingMode()?.let { put(iosToneMappingModeKey, encodeSyncString(it)) }
        loadIosTargetPrimaries()?.let { put(iosTargetPrimariesKey, encodeSyncString(it)) }
        loadIosTargetTransfer()?.let { put(iosTargetTransferKey, encodeSyncString(it)) }
        loadIosHardwareDecoderMode()?.let { put(iosHardwareDecoderModeKey, encodeSyncString(it)) }
        loadIosAudioOutputMode()?.let { put(iosAudioOutputModeKey, encodeSyncString(it)) }
        loadIosExtendedDynamicRangeEnabled()?.let { put(iosExtendedDynamicRangeEnabledKey, encodeSyncBoolean(it)) }
        loadIosTargetColorspaceHintEnabled()?.let { put(iosTargetColorspaceHintEnabledKey, encodeSyncBoolean(it)) }
        loadIosHdrComputePeakEnabled()?.let { put(iosHdrComputePeakEnabledKey, encodeSyncBoolean(it)) }
        loadIosDebandEnabled()?.let { put(iosDebandEnabledKey, encodeSyncBoolean(it)) }
        loadIosInterpolationEnabled()?.let { put(iosInterpolationEnabledKey, encodeSyncBoolean(it)) }
        loadIosBrightness()?.let { put(iosBrightnessKey, encodeSyncInt(it)) }
        loadIosContrast()?.let { put(iosContrastKey, encodeSyncInt(it)) }
        loadIosSaturation()?.let { put(iosSaturationKey, encodeSyncInt(it)) }
        loadIosGamma()?.let { put(iosGammaKey, encodeSyncInt(it)) }
        loadNvidiaRtxSuperResolutionEnabled()?.let { put(nvidiaRtxSuperResolutionEnabledKey, encodeSyncBoolean(it)) }
    }

    actual fun replaceFromSyncPayload(payload: JsonObject) {
        store.removeAll(syncKeys.map(::scoped))
        payload.decodeSyncBoolean(autoSwitchPlaybackEngineOnErrorKey)?.let(::saveAutoSwitchPlaybackEngineOnError)
        payload.decodeSyncBoolean(autoFallbackToNextSourceKey)?.let(::saveAutoFallbackToNextSource)
        payload.decodeSyncBoolean(showDetailedLoadingStatusKey)?.let(::saveShowDetailedLoadingStatus)
        payload.decodeSyncBoolean(showPauseOverlayKey)?.let(::saveShowPauseOverlay)
        payload.decodeSyncBoolean(exoChaptersEnabledKey)?.let(::saveExoChaptersEnabled)
        payload.decodeSyncBoolean(skipFillerEpisodesKey)?.let(::saveSkipFillerEpisodes)
        payload.decodeSyncBoolean(dataSaverEnabledKey)?.let(::saveDataSaverEnabled)
        payload.decodeSyncString(defaultServerKeyKey)?.let(::saveDefaultServerKey)
        payload.decodeSyncBoolean(rememberAudioDelayKey)?.let(::saveRememberAudioDelay)
        payload.decodeSyncBoolean(persistAudioAmplificationKey)?.let(::savePersistAudioAmplification)
        payload.decodeSyncBoolean(audioDownmixKey)?.let(::saveAudioDownmix)
        payload.decodeSyncString(audioChannelsKey)?.let(::saveAudioChannels)
        payload.decodeSyncBoolean(audioMaintainVolumeKey)?.let(::saveAudioMaintainVolume)
        payload.decodeSyncFloat(audioCenterMixLevelKey)?.let(::saveAudioCenterMixLevel)
        payload.decodeSyncBoolean(subtitleOverrideEmbeddedStylesKey)?.let(::saveSubtitleOverrideEmbeddedStyles)
        payload.decodeSyncString(theIntroDbApiKeyKey)?.let(::saveTheIntroDbApiKey)
        payload.decodeSyncInt(audioDelayMsKey)?.let(::saveAudioDelayMs)
        payload.decodeSyncFloat(audioAmplificationDbKey)?.let(::saveAudioAmplificationDb)
        payload.decodeSyncString(videoEnhancementKey)?.let(::saveVideoEnhancement)
        payload.decodeSyncString(enhancementResolutionKey)?.let(::saveEnhancementResolution)
        payload.decodeSyncBoolean(preloadNextEpisodeKey)?.let(::savePreloadNextEpisode)
        payload.decodeSyncBoolean(preferSameServerKey)?.let(::savePreferSameServer)
        payload.decodeSyncBoolean(showLoadingOverlayKey)?.let(::saveShowLoadingOverlay)
        payload.decodeSyncBoolean(showPlayerLoadingStatusKey)?.let(::saveShowPlayerLoadingStatus)
        payload.decodeSyncBoolean(pauseOverlayEnabledKey)?.let(::savePauseOverlayEnabled)
        payload.decodeSyncBoolean(showParentalGuideKey)?.let(::saveShowParentalGuide)
        payload.decodeSyncString(resizeModeKey)?.let(::saveResizeMode)
        payload.decodeSyncBoolean(holdToSpeedEnabledKey)?.let(::saveHoldToSpeedEnabled)
        payload.decodeSyncFloat(holdToSpeedValueKey)?.let(::saveHoldToSpeedValue)
        payload.decodeSyncBoolean(touchGesturesEnabledKey)?.let(::saveTouchGesturesEnabled)
        payload.decodeSyncBoolean(externalPlayerEnabledKey)?.let(::saveExternalPlayerEnabled)
        payload.decodeSyncBoolean(externalPlayerForwardSubtitlesKey)?.let(::saveExternalPlayerForwardSubtitles)
        payload.decodeSyncBoolean(externalPlayerSendSkipSegmentsKey)?.let(::saveExternalPlayerSendSkipSegments)
        payload.decodeSyncString(externalPlayerIdKey)?.let(::saveExternalPlayerId)
        payload.decodeSyncString(preferredAudioLanguageKey)?.let(::savePreferredAudioLanguage)
        payload.decodeSyncString(secondaryPreferredAudioLanguageKey)?.let(::saveSecondaryPreferredAudioLanguage)
        payload.decodeSyncString(preferredSubtitleLanguageKey)?.let(::savePreferredSubtitleLanguage)
        payload.decodeSyncString(secondaryPreferredSubtitleLanguageKey)?.let(::saveSecondaryPreferredSubtitleLanguage)
        payload.decodeSyncString(subtitleTextColorKey)?.let(::saveSubtitleTextColor)
        payload.decodeSyncString(subtitleBackgroundColorKey)?.let(::saveSubtitleBackgroundColor)
        payload.decodeSyncString(subtitleOutlineColorKey)?.let(::saveSubtitleOutlineColor)
        payload.decodeSyncBoolean(subtitleOutlineEnabledKey)?.let(::saveSubtitleOutlineEnabled)
        payload.decodeSyncInt(subtitleOutlineWidthKey)?.let(::saveSubtitleOutlineWidth)
        payload.decodeSyncBoolean(subtitleBoldKey)?.let(::saveSubtitleBold)
        payload.decodeSyncString(subtitleFontFamilyKey)?.let(::saveSubtitleFontFamily)
        payload.decodeSyncInt(subtitleFontSizeSpKey)?.let(::saveSubtitleFontSizeSp)
        payload.decodeSyncInt(subtitleBottomOffsetKey)?.let(::saveSubtitleBottomOffset)
        payload.decodeSyncBoolean(subtitleStripSdhKey)?.let(::saveSubtitleStripSdh)
        payload.decodeSyncBoolean(subtitleUseForcedSubtitlesKey)?.let(::saveSubtitleUseForcedSubtitles)
        payload.decodeSyncBoolean(subtitleShowOnlyPreferredLanguagesKey)?.let(::saveSubtitleShowOnlyPreferredLanguages)
        payload.decodeSyncString(addonSubtitleStartupModeKey)?.let(::saveAddonSubtitleStartupMode)
        payload.decodeSyncBoolean(streamReuseLastLinkEnabledKey)?.let(::saveStreamReuseLastLinkEnabled)
        payload.decodeSyncInt(streamReuseLastLinkCacheHoursKey)?.let(::saveStreamReuseLastLinkCacheHours)
        payload.decodeSyncString(androidPlaybackEngineKey)?.let(::saveAndroidPlaybackEngine)
        payload.decodeSyncString(androidLibmpvVideoOutputKey)?.let(::saveAndroidLibmpvVideoOutput)
        payload.decodeSyncBoolean(androidLibmpvHardwareDecodingEnabledKey)
            ?.let(::saveAndroidLibmpvHardwareDecodingEnabled)
        payload.decodeSyncBoolean(androidLibmpvYuv420pEnabledKey)?.let(::saveAndroidLibmpvYuv420pEnabled)
        payload.decodeSyncInt(decoderPriorityKey)?.let(::saveDecoderPriority)
        payload.decodeSyncBoolean(mapDV7ToHevcKey)?.let(::saveMapDV7ToHevc)
        payload.decodeSyncBoolean(tunnelingEnabledKey)?.let(::saveTunnelingEnabled)
        payload.decodeSyncString(streamAutoPlayModeKey)?.let(::saveStreamAutoPlayMode)
        payload.decodeSyncString(streamAutoPlaySourceKey)?.let(::saveStreamAutoPlaySource)
        payload.decodeSyncStringSet(streamAutoPlaySelectedAddonsKey)?.let(::saveStreamAutoPlaySelectedAddons)
        payload.decodeSyncStringSet(streamAutoPlaySelectedPluginsKey)?.let(::saveStreamAutoPlaySelectedPlugins)
        payload.decodeSyncString(streamAutoPlayRegexKey)?.let(::saveStreamAutoPlayRegex)
        payload.decodeSyncInt(streamAutoPlayTimeoutSecondsKey)?.let(::saveStreamAutoPlayTimeoutSeconds)
        payload.decodeSyncBoolean(skipIntroEnabledKey)?.let(::saveSkipIntroEnabled)
        payload.decodeSyncBoolean(autoSkipMovieCreditsKey)?.let(::saveAutoSkipMovieCredits)
        payload.decodeSyncBoolean(autoSkipPostCreditsKey)?.let(::saveAutoSkipPostCredits)
        payload.decodeSyncStringSet(autoSkipSegmentTypesKey)?.let(::saveAutoSkipSegmentTypes)
        payload.decodeSyncBoolean(animeSkipEnabledKey)?.let(::saveAnimeSkipEnabled)
        payload.decodeSyncString(animeSkipClientIdKey)?.let(::saveAnimeSkipClientId)
        payload.decodeSyncString(introDbApiKeyKey)?.let(::saveIntroDbApiKey)
        payload.decodeSyncBoolean(introSubmitEnabledKey)?.let(::saveIntroSubmitEnabled)
        payload.decodeSyncBoolean(streamAutoPlayNextEpisodeEnabledKey)?.let(::saveStreamAutoPlayNextEpisodeEnabled)
        payload.decodeSyncBoolean(streamAutoPlayNextEpisodeFallbackEnabledKey)
            ?.let(::saveStreamAutoPlayNextEpisodeFallbackEnabled)
        payload.decodeSyncBoolean(streamAutoPlayPreferBingeGroupKey)?.let(::saveStreamAutoPlayPreferBingeGroup)
        payload.decodeSyncBoolean(streamAutoPlayReuseBingeGroupKey)?.let(::saveStreamAutoPlayReuseBingeGroup)
        payload.decodeSyncString(nextEpisodeThresholdModeKey)?.let(::saveNextEpisodeThresholdMode)
        payload.decodeSyncFloat(nextEpisodeThresholdPercentKey)?.let(::saveNextEpisodeThresholdPercent)
        payload.decodeSyncFloat(nextEpisodeThresholdMinutesBeforeEndKey)?.let(::saveNextEpisodeThresholdMinutesBeforeEnd)
        payload.decodeSyncBoolean(useLibassKey)?.let(::saveUseLibass)
        payload.decodeSyncString(libassRenderScaleKey)?.let(::saveLibassRenderScale)
        payload.decodeSyncString(iosVideoOutputPresetKey)?.let(::saveIosVideoOutputPreset)
        payload.decodeSyncString(iosToneMappingModeKey)?.let(::saveIosToneMappingMode)
        payload.decodeSyncString(iosTargetPrimariesKey)?.let(::saveIosTargetPrimaries)
        payload.decodeSyncString(iosTargetTransferKey)?.let(::saveIosTargetTransfer)
        payload.decodeSyncString(iosHardwareDecoderModeKey)?.let(::saveIosHardwareDecoderMode)
        payload.decodeSyncString(iosAudioOutputModeKey)?.let(::saveIosAudioOutputMode)
        payload.decodeSyncBoolean(iosExtendedDynamicRangeEnabledKey)?.let(::saveIosExtendedDynamicRangeEnabled)
        payload.decodeSyncBoolean(iosTargetColorspaceHintEnabledKey)?.let(::saveIosTargetColorspaceHintEnabled)
        payload.decodeSyncBoolean(iosHdrComputePeakEnabledKey)?.let(::saveIosHdrComputePeakEnabled)
        payload.decodeSyncBoolean(iosDebandEnabledKey)?.let(::saveIosDebandEnabled)
        payload.decodeSyncBoolean(iosInterpolationEnabledKey)?.let(::saveIosInterpolationEnabled)
        payload.decodeSyncInt(iosBrightnessKey)?.let(::saveIosBrightness)
        payload.decodeSyncInt(iosContrastKey)?.let(::saveIosContrast)
        payload.decodeSyncInt(iosSaturationKey)?.let(::saveIosSaturation)
        payload.decodeSyncInt(iosGammaKey)?.let(::saveIosGamma)
        payload.decodeSyncBoolean(nvidiaRtxSuperResolutionEnabledKey)?.let(::saveNvidiaRtxSuperResolutionEnabled)
    }
}
