package com.zez.manager.music;

import com.zez.manager.music.model.MusicTrack;
import com.zez.manager.music.util.MusicRecommendationEngine;
import com.zez.manager.music.util.YouTubeApiHelper;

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

    @Test
    public void autoVideoSelection_prefersFastMuxedStreamAndRespectsExplicitQuality() {
        YouTubeApiHelper.VideoStreamOption adaptive720 = new YouTubeApiHelper.VideoStreamOption(
                "720p", 720, "https://example.com/720", 136, false, "video/mp4", 10_000_000L, YouTubeApiHelper.UA_VISIONOS);
        YouTubeApiHelper.VideoStreamOption adaptive480 = new YouTubeApiHelper.VideoStreamOption(
                "480p", 480, "https://example.com/480", 135, false, "video/mp4", 6_000_000L, YouTubeApiHelper.UA_VISIONOS);
        YouTubeApiHelper.VideoStreamOption muxed360 = new YouTubeApiHelper.VideoStreamOption(
                "360p", 360, "https://example.com/360", 18, true, "video/mp4", 4_000_000L, YouTubeApiHelper.UA_VISIONOS);

        List<YouTubeApiHelper.VideoStreamOption> options = Arrays.asList(adaptive720, adaptive480, muxed360);
        YouTubeApiHelper.VideoStreamOption autoPick = YouTubeApiHelper.selectPreferredVideoOption(options, "Auto");
        assertNotNull(autoPick);
        assertEquals("360p", autoPick.qualityLabel);
        assertTrue(autoPick.hasAudio);

        YouTubeApiHelper.VideoStreamOption explicitPick = YouTubeApiHelper.selectPreferredVideoOption(options, "720p");
        assertNotNull(explicitPick);
        assertEquals("720p", explicitPick.qualityLabel);
    }

    @Test
    public void streamUserAgentResolution_matchesClientParameterInUrl() {
        assertEquals(YouTubeApiHelper.UA_VISIONOS,
                YouTubeApiHelper.resolveClientUserAgentFromUrl("https://rr1---sn.googlevideo.com/videoplayback?itag=140&c=VISIONOS"));
        assertEquals(YouTubeApiHelper.UA_IOS,
                YouTubeApiHelper.resolveClientUserAgentFromUrl("https://rr1---sn.googlevideo.com/videoplayback?itag=140&c%3DIOS"));
        assertEquals(YouTubeApiHelper.UA_ANDROID_VR,
                YouTubeApiHelper.resolveClientUserAgentFromUrl("https://rr1---sn.googlevideo.com/videoplayback?itag=140&c=ANDROID_VR"));
    }

    @Test
    public void fullscreenOrientationSelection_handlesLandscapePortraitAndFallback() {
        assertTrue(com.zez.manager.music.player.NativeVideoPlayerController.shouldStartFullscreenInLandscape(1920, 1080));
        assertTrue(com.zez.manager.music.player.NativeVideoPlayerController.shouldStartFullscreenInLandscape(1080, 1080));
        assertFalse(com.zez.manager.music.player.NativeVideoPlayerController.shouldStartFullscreenInLandscape(1080, 1920));
        assertTrue(com.zez.manager.music.player.NativeVideoPlayerController.shouldStartFullscreenInLandscape(0, 0));
    }
}
