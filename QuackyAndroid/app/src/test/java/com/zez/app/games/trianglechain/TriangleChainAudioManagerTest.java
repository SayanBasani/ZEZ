package com.zez.app.games.trianglechain;

import org.junit.Test;

import static org.junit.Assert.*;

public class TriangleChainAudioManagerTest {

    @Test
    public void defaults_matchRequirements() {
        assertTrue(TriangleChainAudioManager.DEFAULT_SOUND_ENABLED);
        assertTrue(TriangleChainAudioManager.DEFAULT_VOICE_ENABLED);
        assertFalse(TriangleChainAudioManager.DEFAULT_MUSIC_ENABLED);
    }

    @Test
    public void independentAudioPolicies_doNotCrossDisable() {
        // Music OFF does not disable SFX or Voice
        assertFalse(TriangleChainAudioManager.shouldPlayMusic(false, true, false, false));
        assertTrue(TriangleChainAudioManager.shouldPlaySfx(true, true, false, false));
        assertTrue(TriangleChainAudioManager.shouldSpeakVoice(true, true, false, false));

        // Voice OFF does not disable SFX
        assertFalse(TriangleChainAudioManager.shouldSpeakVoice(false, true, false, false));
        assertTrue(TriangleChainAudioManager.shouldPlaySfx(true, true, false, false));

        // Unloaded sample or TTS unavailable never attempts playback
        assertFalse(TriangleChainAudioManager.shouldPlaySfx(true, false, false, false));
        assertFalse(TriangleChainAudioManager.shouldSpeakVoice(true, false, false, false));
    }

    @Test
    public void lifecycleAndRingerSilent_blockAllPlayback() {
        assertFalse(TriangleChainAudioManager.shouldPlayMusic(true, false, false, false));
        assertFalse(TriangleChainAudioManager.shouldPlayMusic(true, true, true, false));
        assertFalse(TriangleChainAudioManager.shouldPlayMusic(true, true, false, true));

        assertFalse(TriangleChainAudioManager.shouldPlaySfx(true, true, true, false));
        assertFalse(TriangleChainAudioManager.shouldPlaySfx(true, true, false, true));

        assertFalse(TriangleChainAudioManager.shouldSpeakVoice(true, true, true, false));
        assertFalse(TriangleChainAudioManager.shouldSpeakVoice(true, true, false, true));
    }
}
