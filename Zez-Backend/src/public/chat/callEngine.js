/* Quacky Web Browser Audio & Video Call Engine (IMA-ADPCM 16kHz + JPEG frame relay matching Android CallMediaEngine) */
(function (root) {
  "use strict";

  const PKT_AUDIO = 0x01;
  const PKT_VIDEO = 0x02;
  const PKT_PING = 0x03;
  const PKT_PONG = 0x04;
  const PKT_CTRL = 0x05;

  const IMA_INDEX_TABLE = [-1, -1, -1, -1, 2, 4, 6, 8, -1, -1, -1, -1, 2, 4, 6, 8];
  const IMA_STEP_TABLE = [
    7, 8, 9, 10, 11, 12, 13, 14, 16, 17, 19, 21, 23, 25, 28, 31, 34, 37, 41, 45,
    50, 55, 60, 66, 73, 80, 88, 97, 107, 118, 130, 143, 157, 173, 190, 209, 230, 253, 279, 307,
    337, 371, 408, 449, 494, 544, 598, 658, 724, 796, 876, 963, 1060, 1166, 1282, 1411, 1552, 1707, 1878, 2066,
    2272, 2499, 2749, 3024, 3327, 3660, 4026, 4428, 4871, 5358, 5894, 6484, 7132, 7845, 8630, 9493, 10442, 11487, 12635, 13899,
    15289, 16818, 18500, 20350, 22385, 24623, 27086, 29794, 32767
  ];

  function encodeAdpcmFrame(pcm16) {
    let count = pcm16.length & ~1;
    if (count < 2) count = 2;
    const out = new Uint8Array(4 + (count >> 1));
    out[0] = 1; // 16kHz rate code
    let prev = pcm16[0] || 0;
    out[1] = prev & 0xff;
    out[2] = (prev >> 8) & 0xff;
    let index = 0;
    out[3] = 0;

    for (let i = 0; i < count; i++) {
      const sample = pcm16[i];
      const step = IMA_STEP_TABLE[index];
      let diff = sample - prev;
      let nibble = 0;
      if (diff < 0) {
        nibble = 8;
        diff = -diff;
      }
      let mask = 4;
      let tempStep = step;
      for (let b = 0; b < 3; b++) {
        if (diff >= tempStep) {
          nibble |= mask;
          diff -= tempStep;
        }
        tempStep >>= 1;
        mask >>= 1;
      }

      let vpdiff = step >> 3;
      if (nibble & 4) vpdiff += step;
      if (nibble & 2) vpdiff += step >> 1;
      if (nibble & 1) vpdiff += step >> 2;
      prev = (nibble & 8) ? (prev - vpdiff) : (prev + vpdiff);
      if (prev > 32767) prev = 32767;
      else if (prev < -32768) prev = -32768;

      index += IMA_INDEX_TABLE[nibble];
      if (index < 0) index = 0;
      else if (index > 88) index = 88;

      const outIdx = 4 + (i >> 1);
      if ((i & 1) === 0) out[outIdx] = nibble & 0x0f;
      else out[outIdx] |= (nibble & 0x0f) << 4;
    }
    return out;
  }

  function decodeAdpcmFrame(bytes, offset) {
    const start = offset || 0;
    const len = bytes.length - start;
    if (len < 5) return null;
    const rateCode = bytes[start];
    let prev = bytes[start + 1] | (bytes[start + 2] << 8);
    if (prev & 0x8000) prev -= 0x10000;
    let index = bytes[start + 3] & 0xff;
    if (index > 88) index = 88;

    const sampleCount = (len - 4) * 2;
    const rawSamples = new Int16Array(sampleCount);

    for (let i = 0; i < sampleCount; i++) {
      const bv = bytes[start + 4 + (i >> 1)] & 0xff;
      const nibble = (i & 1) === 0 ? (bv & 0x0f) : ((bv >> 4) & 0x0f);
      const step = IMA_STEP_TABLE[index];

      let vpdiff = step >> 3;
      if (nibble & 4) vpdiff += step;
      if (nibble & 2) vpdiff += step >> 1;
      if (nibble & 1) vpdiff += step >> 2;
      prev = (nibble & 8) ? (prev - vpdiff) : (prev + vpdiff);
      if (prev > 32767) prev = 32767;
      else if (prev < -32768) prev = -32768;

      index += IMA_INDEX_TABLE[nibble];
      if (index < 0) index = 0;
      else if (index > 88) index = 88;
      rawSamples[i] = prev;
    }

    if (rateCode === 0) {
      // Upsample 8kHz -> 16kHz
      const up = new Int16Array(sampleCount * 2);
      for (let i = 0; i < sampleCount; i++) {
        up[i * 2] = rawSamples[i];
        up[i * 2 + 1] = i + 1 < sampleCount ? ((rawSamples[i] + rawSamples[i + 1]) >> 1) : rawSamples[i];
      }
      return up;
    }
    return rawSamples;
  }

  function bytesToBase64(uint8) {
    let bin = "";
    for (let i = 0; i < uint8.length; i++) bin += String.fromCharCode(uint8[i]);
    return btoa(bin);
  }

  function base64ToBytes(b64) {
    const bin = atob(b64);
    const out = new Uint8Array(bin.length);
    for (let i = 0; i < bin.length; i++) out[i] = bin.charCodeAt(i);
    return out;
  }

  class QuackyWebCallSession {
    constructor(opts) {
      this.callId = opts.callId;
      this.userId = opts.userId;
      this.peerId = opts.peerId;
      this.isVideo = Boolean(opts.isVideo);
      this.onRemoteFrame = opts.onRemoteFrame || (() => {});
      this.onRemoteMediaState = opts.onRemoteMediaState || (() => {});
      this.onRemoteHangup = opts.onRemoteHangup || (() => {});

      this.stopped = false;
      this.muted = false;
      this.cameraOn = this.isVideo;
      this.ws = null;
      this.wsOpen = false;
      this.audioCtx = null;
      this.mediaStream = null;
      this.scriptNode = null;
      this.localVideoEl = opts.localVideoEl || null;
      this.videoTimer = null;
      this.httpPollTimer = null;
      this.statusPollTimer = null;
      this.afterAudioSeq = 0;
      this.nextPlayTime = 0;
      this.pcmBuffer = [];
      this.captureCanvas = document.createElement("canvas");
      this.captureCanvas.width = 320;
      this.captureCanvas.height = 240;
    }

    async start() {
      this.connectWebSocket();
      this.startFallbackLoops();
      await this.startLocalMedia();
    }

    connectWebSocket() {
      if (this.stopped) return;
      try {
        const proto = window.location.protocol === "https:" ? "wss:" : "ws:";
        const url = `${proto}//${window.location.host}/ws/call?callId=${encodeURIComponent(this.callId)}&userId=${encodeURIComponent(this.userId)}`;
        const ws = new WebSocket(url);
        ws.binaryType = "arraybuffer";
        this.ws = ws;
        ws.onopen = () => {
          this.wsOpen = true;
          this.sendControlState();
        };
        ws.onmessage = (ev) => {
          if (typeof ev.data === "string") return;
          const bytes = new Uint8Array(ev.data);
          if (bytes.length < 1) return;
          const pktType = bytes[0];
          if (pktType === PKT_AUDIO) {
            const pcm16 = decodeAdpcmFrame(bytes, 1);
            if (pcm16) this.playPcm16(pcm16);
          } else if (pktType === PKT_VIDEO) {
            const jpeg = bytes.subarray(1);
            const blob = new Blob([jpeg], { type: "image/jpeg" });
            const objUrl = URL.createObjectURL(blob);
            this.onRemoteFrame(objUrl, true);
          } else if (pktType === PKT_PING) {
            if (ws.readyState === WebSocket.OPEN) {
              ws.send(new Uint8Array([PKT_PONG]));
            }
          } else if (pktType === PKT_CTRL) {
            try {
              const json = JSON.parse(new TextDecoder().decode(bytes.subarray(1)));
              if (json.type === "ended" || json.type === "rejected" || json.type === "missed") {
                this.onRemoteHangup(json.type);
              } else if (json.type === "media_state") {
                this.onRemoteMediaState(Boolean(json.muted), json.cameraOn !== false);
              }
            } catch {}
          }
        };
        ws.onclose = () => {
          this.wsOpen = false;
          this.ws = null;
          if (!this.stopped) setTimeout(() => this.connectWebSocket(), 2000);
        };
      } catch {}
    }

    async startLocalMedia() {
      try {
        const AudioCtx = window.AudioContext || window.webkitAudioContext;
        if (AudioCtx) {
          this.audioCtx = new AudioCtx();
          if (this.audioCtx.state === "suspended") await this.audioCtx.resume().catch(() => {});
        }
        if (navigator.mediaDevices && navigator.mediaDevices.getUserMedia) {
          this.mediaStream = await navigator.mediaDevices.getUserMedia({
            audio: { echoCancellation: true, noiseSuppression: true, autoGainControl: true },
            video: this.isVideo ? { width: { ideal: 320 }, height: { ideal: 240 }, frameRate: { ideal: 15 } } : false,
          });
          if (this.audioCtx) {
            const src = this.audioCtx.createMediaStreamSource(this.mediaStream);
            const proc = this.audioCtx.createScriptProcessor(2048, 1, 1);
            this.scriptNode = proc;
            const inRate = this.audioCtx.sampleRate || 48000;
            proc.onaudioprocess = (ev) => {
              if (this.stopped || this.muted) return;
              const input = ev.inputBuffer.getChannelData(0);
              const ratio = inRate / 16000;
              const outLen = Math.floor(input.length / ratio);
              for (let i = 0; i < outLen; i++) {
                const s = Math.max(-1, Math.min(1, input[Math.floor(i * ratio)]));
                this.pcmBuffer.push(Math.round(s * 32767));
              }
              while (this.pcmBuffer.length >= 640) {
                const chunk = new Int16Array(this.pcmBuffer.splice(0, 640));
                const adpcm = encodeAdpcmFrame(chunk);
                if (this.ws && this.wsOpen && this.ws.readyState === WebSocket.OPEN) {
                  const pkt = new Uint8Array(1 + adpcm.length);
                  pkt[0] = PKT_AUDIO;
                  pkt.set(adpcm, 1);
                  this.ws.send(pkt);
                } else {
                  fetch("/api/call/audio", {
                    method: "POST",
                    credentials: "include",
                    headers: { "Content-Type": "application/json" },
                    body: JSON.stringify({ callId: this.callId, senderId: this.userId, chunkBase64: bytesToBase64(adpcm) }),
                  }).catch(() => {});
                }
              }
            };
            src.connect(proc);
            proc.connect(this.audioCtx.destination);
          }

          if (this.isVideo && this.localVideoEl) {
            this.localVideoEl.srcObject = this.mediaStream;
            this.localVideoEl.play().catch(() => {});
            this.startVideoCaptureLoop();
          }
        }
      } catch {}
    }

    startVideoCaptureLoop() {
      clearInterval(this.videoTimer);
      this.videoTimer = setInterval(() => {
        if (this.stopped || !this.isVideo || !this.cameraOn || !this.localVideoEl || this.localVideoEl.readyState < 2) return;
        const ctx = this.captureCanvas.getContext("2d");
        if (!ctx) return;
        ctx.drawImage(this.localVideoEl, 0, 0, 320, 240);
        this.captureCanvas.toBlob((blob) => {
          if (!blob || this.stopped) return;
          blob.arrayBuffer().then((buf) => {
            const jpeg = new Uint8Array(buf);
            if (this.ws && this.wsOpen && this.ws.readyState === WebSocket.OPEN) {
              const pkt = new Uint8Array(1 + jpeg.length);
              pkt[0] = PKT_VIDEO;
              pkt.set(jpeg, 1);
              this.ws.send(pkt);
            } else {
              fetch("/api/call/frame", {
                method: "POST",
                credentials: "include",
                headers: { "Content-Type": "application/json" },
                body: JSON.stringify({ callId: this.callId, senderId: this.userId, frameBase64: bytesToBase64(jpeg) }),
              }).catch(() => {});
            }
          });
        }, "image/jpeg", 0.55);
      }, 110);
    }

    startFallbackLoops() {
      this.httpPollTimer = setInterval(async () => {
        if (this.stopped || this.wsOpen || !this.peerId) return;
        try {
          const r = await fetch(`/api/call/audio?callId=${encodeURIComponent(this.callId)}&senderId=${encodeURIComponent(this.peerId)}&afterSeq=${this.afterAudioSeq}`, { credentials: "include" });
          if (r.ok) {
            const d = await r.json();
            if (typeof d.lastSeq === "number") this.afterAudioSeq = d.lastSeq;
            if (Array.isArray(d.chunks)) {
              for (const b64 of d.chunks) {
                const pcm16 = decodeAdpcmFrame(base64ToBytes(b64), 0);
                if (pcm16) this.playPcm16(pcm16);
              }
            }
          }
          if (this.isVideo) {
            const fr = await fetch(`/api/call/frame?callId=${encodeURIComponent(this.callId)}&senderId=${encodeURIComponent(this.peerId)}`, { credentials: "include" });
            if (fr.ok) {
              const fd = await fr.json();
              if (fd.hasFrame && fd.frame) {
                this.onRemoteFrame("data:image/jpeg;base64," + fd.frame, false);
              }
            }
          }
        } catch {}
      }, 120);

      this.statusPollTimer = setInterval(async () => {
        if (this.stopped) return;
        try {
          const r = await fetch(`/api/call/status?callId=${encodeURIComponent(this.callId)}`, { credentials: "include" });
          if (r.ok) {
            const d = await r.json();
            if (d.status === "ended" || d.status === "rejected" || d.status === "missed") {
              this.onRemoteHangup(d.status);
            }
          }
        } catch {}
      }, 2500);
    }

    playPcm16(pcm16) {
      if (!this.audioCtx || this.stopped) return;
      const buf = this.audioCtx.createBuffer(1, pcm16.length, 16000);
      const ch = buf.getChannelData(0);
      for (let i = 0; i < pcm16.length; i++) ch[i] = pcm16[i] / 32768;
      const src = this.audioCtx.createBufferSource();
      src.buffer = buf;
      src.connect(this.audioCtx.destination);
      const now = this.audioCtx.currentTime;
      if (this.nextPlayTime < now) this.nextPlayTime = now + 0.02;
      src.start(this.nextPlayTime);
      this.nextPlayTime += buf.duration;
    }

    setMuted(m) {
      this.muted = Boolean(m);
      this.sendControlState();
    }

    setCameraOn(c) {
      this.cameraOn = Boolean(c);
      this.sendControlState();
    }

    sendControlState() {
      if (this.ws && this.wsOpen && this.ws.readyState === WebSocket.OPEN) {
        const json = new TextEncoder().encode(JSON.stringify({
          type: "media_state",
          muted: this.muted,
          cameraOn: this.cameraOn,
        }));
        const pkt = new Uint8Array(1 + json.length);
        pkt[0] = PKT_CTRL;
        pkt.set(json, 1);
        this.ws.send(pkt);
      }
    }

    stop() {
      this.stopped = true;
      clearInterval(this.videoTimer);
      clearInterval(this.httpPollTimer);
      clearInterval(this.statusPollTimer);
      if (this.ws) { try { this.ws.close(); } catch {} this.ws = null; }
      if (this.scriptNode) { try { this.scriptNode.disconnect(); } catch {} this.scriptNode = null; }
      if (this.mediaStream) {
        for (const t of this.mediaStream.getTracks()) { try { t.stop(); } catch {} }
        this.mediaStream = null;
      }
      if (this.localVideoEl) this.localVideoEl.srcObject = null;
      if (this.audioCtx) { try { this.audioCtx.close(); } catch {} this.audioCtx = null; }
    }
  }

  const api = { QuackyWebCallSession, encodeAdpcmFrame, decodeAdpcmFrame };
  if (typeof module !== "undefined" && module.exports) {
    module.exports = api;
  } else {
    root.QuackyCallEngine = api;
  }
})(typeof globalThis !== "undefined" ? globalThis : this);
