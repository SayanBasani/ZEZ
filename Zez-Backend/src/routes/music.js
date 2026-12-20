const express = require('express');
const router = express.Router();
const https = require('https');
const http = require('http');
const { Readable } = require('node:stream');

const isCfWorker = Boolean(globalThis.__CF_WORKER__);

let ytdlInstance = null;
function getYtdl() {
  if (isCfWorker) {
    throw new Error('ytdl-core unavailable in Cloudflare Worker runtime');
  }
  if (!ytdlInstance) {
    const { Ytdl, Client } = require('@distube/ytdl-core');
    ytdlInstance = new Ytdl({ clients: [Client.VisionOS, Client.Tv, Client.WebMusic] });
  }
  return ytdlInstance;
}

// In-memory cache for resolved track stream URLs (valid for 30 minutes, bounded to 200 entries)
const streamCache = new Map();
const MAX_STREAM_CACHE = 200;
const VIDEO_ID_RE = /^[A-Za-z0-9_-]{11}$/;

function isValidVideoId(id) {
  return typeof id === 'string' && VIDEO_ID_RE.test(id.trim());
}

function setStreamCache(videoId, data) {
  if (streamCache.size >= MAX_STREAM_CACHE) {
    const oldestKey = streamCache.keys().next().value;
    if (oldestKey !== undefined) streamCache.delete(oldestKey);
  }
  streamCache.set(videoId, { timestamp: Date.now(), data });
}

async function resolveViaInnerTube(videoId) {
  const attempts = [
    {
      name: 'VISIONOS',
      headers: {
        'Content-Type': 'application/json',
        'User-Agent': 'Mozilla/5.0 (Macintosh; Intel Mac OS X 15_7_3) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/26.0 Safari/605.1.15',
        'Origin': 'https://www.youtube.com',
        'X-YouTube-Client-Name': '101',
        'X-YouTube-Client-Version': '1.02'
      },
      client: {
        clientName: 'VISIONOS',
        clientVersion: '1.02',
        deviceMake: 'Apple',
        deviceModel: 'RealityDevice17,1',
        osName: 'visionOS',
        osVersion: '26.5.23O471',
        hl: 'en',
        gl: 'IN'
      }
    },
    {
      name: 'ANDROID_VR',
      headers: {
        'Content-Type': 'application/json',
        'User-Agent': 'com.google.android.apps.youtube.vr.oculus/1.71.26 (Linux; U; Android 12L; Quest 3 Build/SQ3A.220605.009.A1)',
        'X-YouTube-Client-Name': '28',
        'X-YouTube-Client-Version': '1.71.26'
      },
      client: {
        clientName: 'ANDROID_VR',
        clientVersion: '1.71.26',
        androidSdkVersion: 32,
        deviceMake: 'Oculus',
        deviceModel: 'Quest 3',
        osName: 'Android',
        osVersion: '12L',
        hl: 'en',
        gl: 'IN'
      }
    }
  ];

  let lastErr = null;
  for (const att of attempts) {
    try {
      const resp = await fetch('https://www.youtube.com/youtubei/v1/player?prettyPrint=false', {
        method: 'POST',
        headers: att.headers,
        body: JSON.stringify({
          videoId,
          context: { client: att.client },
          contentCheckOk: true,
          racyCheckOk: true
        })
      });
      if (!resp.ok) {
        lastErr = new Error(`${att.name} HTTP ${resp.status}`);
        continue;
      }
      const json = await resp.json();
      if (json.playabilityStatus?.status && json.playabilityStatus.status !== 'OK') {
        lastErr = new Error(json.playabilityStatus.reason || `${att.name} ${json.playabilityStatus.status}`);
        continue;
      }
      const allFormats = [
        ...(json.streamingData?.adaptiveFormats || []),
        ...(json.streamingData?.formats || [])
      ];
      const audioFormats = allFormats.filter(f => f.mimeType && f.mimeType.includes('audio/') && f.url);
      if (audioFormats.length === 0) {
        lastErr = new Error(`${att.name} returned no direct audio format`);
        continue;
      }
      audioFormats.sort((a, b) => (b.bitrate || 0) - (a.bitrate || 0));
      const m4aFormat = audioFormats.find(f => f.mimeType.includes('audio/mp4'));
      const best = m4aFormat || audioFormats[0];
      const rawMime = (best.mimeType || 'audio/mp4').split(';')[0].trim();
      return {
        videoId,
        title: json.videoDetails?.title || 'Unknown Track',
        author: json.videoDetails?.author || 'Unknown Artist',
        lengthSeconds: parseInt(json.videoDetails?.lengthSeconds || '0', 10) || 0,
        audioUrl: best.url,
        container: rawMime.includes('mp4') ? 'mp4' : (rawMime.includes('webm') ? 'webm' : 'mp4'),
        mimeType: rawMime,
        audioBitrate: Math.round((best.bitrate || 128000) / 1000),
        contentLength: best.contentLength || null
      };
    } catch (err) {
      lastErr = err;
    }
  }
  throw lastErr || new Error('Unable to resolve stream');
}

async function resolveAudioTrack(videoId) {
  const cached = streamCache.get(videoId);
  if (cached && (Date.now() - cached.timestamp < 30 * 60 * 1000) && cached.data?.audioUrl) {
    return cached.data;
  }

  // Try InnerTube ANDROID_VR first (works seamlessly on both Cloudflare Workers and Node)
  try {
    const data = await resolveViaInnerTube(videoId);
    streamCache.set(videoId, { timestamp: Date.now(), data });
    return data;
  } catch (innerErr) {
    if (isCfWorker) {
      throw innerErr;
    }
    console.warn(`[Music API] InnerTube fallback to ytdl for ${videoId}:`, innerErr.message);
  }

  const videoUrl = `https://www.youtube.com/watch?v=${videoId}`;
  const info = await getYtdl().getInfo(videoUrl);
  const audioFormats = info.formats.filter(f => f.hasAudio && !f.hasVideo && f.url);
  audioFormats.sort((a, b) => (b.audioBitrate || 0) - (a.audioBitrate || 0));

  if (audioFormats.length === 0) {
    throw new Error('No audio format found for this video');
  }

  const m4aFormat = audioFormats.find(f => f.container === 'mp4' || (f.mimeType && f.mimeType.includes('audio/mp4')));
  const bestAudio = m4aFormat || audioFormats[0];
  const data = {
    videoId,
    title: info.videoDetails.title,
    author: info.videoDetails.author?.name || info.videoDetails.ownerChannelName,
    lengthSeconds: parseInt(info.videoDetails.lengthSeconds, 10) || 0,
    audioUrl: bestAudio.url,
    container: bestAudio.container || 'mp4',
    mimeType: bestAudio.mimeType || 'audio/mp4',
    audioBitrate: bestAudio.audioBitrate,
    contentLength: bestAudio.contentLength
  };

  setStreamCache(videoId, data);
  return data;
}

async function proxyUpstreamAudio(upstreamUrl, req, res, fallbackMimeType) {
  const headers = {
    'User-Agent': 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36',
    'Accept': '*/*'
  };
  if (req.headers.range) {
    headers['Range'] = req.headers.range;
  }

  if (isCfWorker) {
    const upRes = await fetch(upstreamUrl, { headers });
    res.status(upRes.status || 200);
    const cr = upRes.headers.get('content-range');
    const cl = upRes.headers.get('content-length');
    const ct = upRes.headers.get('content-type') || fallbackMimeType;
    if (cr) res.setHeader('Content-Range', cr);
    if (cl) res.setHeader('Content-Length', cl);
    res.setHeader('Content-Type', ct);
    res.setHeader('Accept-Ranges', 'bytes');

    if (upRes.body && typeof Readable.fromWeb === 'function') {
      Readable.fromWeb(upRes.body).pipe(res);
    } else {
      const buf = Buffer.from(await upRes.arrayBuffer());
      res.send(buf);
    }
    return;
  }

  const client = upstreamUrl.startsWith('https') ? https : http;
  const proxyReq = client.get(upstreamUrl, { headers }, (streamRes) => {
    res.status(streamRes.statusCode || 200);
    if (streamRes.headers['content-range']) res.setHeader('Content-Range', streamRes.headers['content-range']);
    if (streamRes.headers['content-length']) res.setHeader('Content-Length', streamRes.headers['content-length']);
    res.setHeader('Content-Type', streamRes.headers['content-type'] || fallbackMimeType);
    res.setHeader('Accept-Ranges', 'bytes');
    streamRes.pipe(res);
  });

  proxyReq.on('error', (e) => {
    console.error('[Music Stream] Pipe error:', e);
    if (!res.headersSent) res.status(502).send('Upstream stream error');
  });

  req.on('close', () => {
    try { proxyReq.destroy(); } catch (ignored) {}
  });
}

/**
 * GET /api/music/resolve?videoId=...
 * Resolves direct audio stream URL and video info without requiring client-side cipher extraction.
 */
router.get('/resolve', async (req, res) => {
  const videoId = req.query.videoId || req.query.id;
  if (!isValidVideoId(videoId)) {
    return res.status(400).json({ success: false, error: 'Invalid or missing videoId parameter' });
  }

  try {
    const data = await resolveAudioTrack(videoId);
    res.json({ success: true, ...data });
  } catch (err) {
    console.error(`[Music API] Resolve error for ${videoId}:`, err.message);
    res.status(502).json({ success: false, error: err.message });
  }
});

/**
 * GET /api/music/stream?videoId=...
 * Streams audio bytes directly through backend so emulator/device with DNS issues streams reliably.
 */
router.get('/stream', async (req, res) => {
  const videoId = req.query.videoId || req.query.id;
  if (!isValidVideoId(videoId)) return res.status(400).send('Invalid or missing videoId');

  try {
    const data = await resolveAudioTrack(videoId);
    await proxyUpstreamAudio(data.audioUrl, req, res, data.mimeType || 'audio/mp4');
  } catch (err) {
    console.error(`[Music Stream] Error for ${videoId}:`, err.message);
    if (!res.headersSent) res.status(502).send(err.message);
  }
});

/**
 * GET /api/music/download?videoId=...&title=...
 * Pipes or redirects audio directly for clean download in DownloadManager or browser
 */
router.get('/download', async (req, res) => {
  const videoId = req.query.videoId || req.query.id;
  let customTitle = req.query.title || 'track';
  customTitle = customTitle.replace(/[\\/:*?"<>|]/g, '_').trim();

  if (!isValidVideoId(videoId)) {
    return res.status(400).send('Invalid or missing videoId');
  }

  try {
    const data = await resolveAudioTrack(videoId);
    const isM4A = data.container === 'mp4' || (data.mimeType && data.mimeType.includes('audio/mp4'));
    const extension = isM4A ? 'm4a' : (data.container || 'mp3');
    const filename = `${customTitle}.${extension}`;

    if (req.query.redirect === 'true') {
      return res.redirect(data.audioUrl);
    }

    res.setHeader('Content-Disposition', `attachment; filename="${encodeURIComponent(filename)}"; filename*=UTF-8''${encodeURIComponent(filename)}`);
    if (data.mimeType) res.setHeader('Content-Type', data.mimeType);
    if (data.contentLength) res.setHeader('Content-Length', data.contentLength);
    res.setHeader('Accept-Ranges', 'bytes');

    await proxyUpstreamAudio(data.audioUrl, req, res, data.mimeType || 'audio/mp4');
  } catch (err) {
    console.error(`[Music API] Download error for ${videoId}:`, err.message);
    if (!res.headersSent) res.status(502).send(`Failed to prepare download: ${err.message}`);
  }
});

module.exports = router;
