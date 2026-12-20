package com.zez.manager.music;

import com.zez.manager.music.model.MusicTrack;
import com.zez.manager.music.util.MusicRecommendationEngine;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.*;

/**
 * Unit tests for YMusicV4 parity helpers (thumbnail normalization, duplicate song filtering,
 * search result ranking, and track equality).
 */
public class YMusicEngineTest {

    @Test
    public void thumbnailNormalization_fixesProtocolRelativeAndHttpUrls() {
        assertEquals(
                "https://i.ytimg.com/vi/dQw4w9WgXcQ/hqdefault.jpg",
                MusicTrack.normalizeThumbUrl("//i.ytimg.com/vi/dQw4w9WgXcQ/hqdefault.jpg", "dQw4w9WgXcQ")
        );
        assertEquals(
                "https://lh3.googleusercontent.com/abc=w480-h480",
                MusicTrack.normalizeThumbUrl("http://lh3.googleusercontent.com/abc=w480-h480", "dQw4w9WgXcQ")
        );
        assertEquals(
                "https://i.ytimg.com/vi/abc12345678/hqdefault.jpg",
                MusicTrack.normalizeThumbUrl("", "abc12345678")
        );
    }

    @Test
    public void recommendationDeduplication_collapsesAlternateVersions() {
        MusicTrack original = new MusicTrack("id1", "Kesariya (Official Video)", "Arijit Singh", "4:28", "", "100M");
        MusicTrack lyricDup = new MusicTrack("id2", "Kesariya (Official Audio Lyrics)", "Sony Music", "4:25", "", "20M");
        MusicTrack different = new MusicTrack("id3", "Tum Hi Ho", "Arijit Singh", "4:22", "", "200M");

        List<MusicTrack> deduped = MusicRecommendationEngine.deduplicateBySongTitle(
                Arrays.asList(original, lyricDup, different));
        assertEquals(2, deduped.size());
        assertEquals("id1", deduped.get(0).getId());
        assertEquals("id3", deduped.get(1).getId());
    }

    @Test
    public void searchRanking_prefersOfficialOverUnsolicitedCover() {
        MusicTrack cover = new MusicTrack("c1", "Apna Bana Le Cover by Someone", "RandomChannel", "2:10", "", "5K");
        MusicTrack official = new MusicTrack("o1", "Apna Bana Le (Official Audio)", "Arijit Singh - Topic", "4:21", "", "50M");

        List<MusicTrack> ranked = MusicRecommendationEngine.rankSearchResults(
                "Apna Bana Le", Arrays.asList(cover, official));
        assertEquals(2, ranked.size());
        assertEquals("o1", ranked.get(0).getId());
    }

    @Test
    public void curatedSingleFilter_rejectsLivestreamsAndCountdowns() {
        MusicTrack liveStream = new MusicTrack("l1", "Spotify Hits Music 2026", "Soft Feelings", "", "", "790 watching");
        MusicTrack countdown = new MusicTrack("c1", "Top 100 Most Popular Songs", "Chart Channel", "10:19", "", "34K views");
        MusicTrack single = new MusicTrack("s1", "Taki Taki (Official Music Video)", "DJ Snake", "3:52", "", "2.8B views");

        assertFalse(MusicRecommendationEngine.isCuratedSingleTrack(liveStream));
        assertFalse(MusicRecommendationEngine.isCuratedSingleTrack(countdown));
        assertTrue(MusicRecommendationEngine.isCuratedSingleTrack(single));
    }
}
