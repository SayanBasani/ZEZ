package com.zez.app.games;

import org.junit.Test;

import static org.junit.Assert.*;

public class GameAudioManagerTest {

    @Test
    public void defaults_matchRequirements() {
        assertTrue(GameAudioManager.DEFAULT_SOUND_ENABLED);
        assertTrue(GameAudioManager.DEFAULT_HAPTICS_ENABLED);
    }

    @Test
    public void shouldPlaySfx_respectsMuteLoadReleaseAndRinger() {
        assertTrue(GameAudioManager.shouldPlaySfx(true, true, false, false));
        assertFalse(GameAudioManager.shouldPlaySfx(false, true, false, false));
        assertFalse(GameAudioManager.shouldPlaySfx(true, false, false, false));
        assertFalse(GameAudioManager.shouldPlaySfx(true, true, true, false));
        assertFalse(GameAudioManager.shouldPlaySfx(true, true, false, true));
    }
}
