/* Quacky Web Browser Call Engine (True WebRTC Opus + Hardware VP8/H.264 with automatic legacy ADPCM/JPEG fallback) */
(function (root) {
  "use strict";

  const PKT_AUDIO = 0x01;
  const PKT_VIDEO = 0x02;
  const PKT_PING = 0x03;
  const PKT_PONG = 0x04;
  const PKT_CTRL = 0x05;

  const DEFAULT_STUN_SERVERS = [
    { urls: ["stun:stun.l.google.com:19302", "stun:stun1.l.google.com:19302"] },
    { urls: "stun:stun.cloudflare.com:3478" },
  ];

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

  function buildRtcIceServers(extraServers) {
    const merged = [];
    const seen = new Set();
    const pushList = (list) => {
      if (!Array.isArray(list)) return;
      for (const s of list) {
        if (!s || !s.urls) continue;
        const key = JSON.stringify(s.urls) + "|" + (s.username || "");
        if (seen.has(key)) continue;
        seen.add(key);
        merged.push(s);
      }
    };
    pushList(extraServers);
    pushList(DEFAULT_STUN_SERVERS);
    return merged;
  }

  class QuackyWebCallSession {
    constructor(opts) {
      this.callId = opts.callId;
      this.userId = opts.userId;
      this.peerId = opts.peerId;
      this.isCaller = opts.isCaller !== undefined ? Boolean(opts.isCaller) : true;
      this.isVideo = Boolean(opts.isVideo);
      this.initialIceServers = Array.isArray(opts.initialIceServers) ? opts.initialIceServers : [];

      this.localVideoEl = opts.localVideoEl || null;
      this.remoteVideoEl = opts.remoteVideoEl || null;
      this.remoteAudioEl = opts.remoteAudioEl || null;

      this.onRemoteStream = opts.onRemoteStream || (() => {});
      this.onRemoteFrame = opts.onRemoteFrame || (() => {});
      this.onRemoteMediaState = opts.onRemoteMediaState || (() => {});
      this.onNetworkStats = opts.onNetworkStats || (() => {});
      this.onTransportMode = opts.onTransportMode || (() => {});
      this.onRemoteHangup = opts.onRemoteHangup || (() => {});

      this.stopped = false;
      this.muted = false;
      this.cameraOn = this.isVideo;
      this.transportMode = "connecting"; // connecting | webrtc | legacy

      // WebRTC state
      this.pc = null;
      this.mediaStream = null;
      this.remoteStream = null;
      this.processedSignalIds = new Set();
      this.queuedPreReadySignals = [];
      this.signalChain = Promise.resolve();
      this.pendingRemoteIce = [];
      this.remoteDescSet = false;
      this.receivedRemoteWebRtcSignal = false;
      this.rtcConnected = false;
      this.iceRestartCount = 0;
      this.signalPollTimer = null;
      this.statsTimer = null;
      this.fallbackTimer = null;
      this.iceDisconnectTimer = null;
      this.statusPollTimer = null;

      // Legacy ADPCM/JPEG fallback state (for older APKs or blocked ICE)
      this.legacyStarted = false;
      this.ws = null;
      this.wsOpen = false;
      this.audioCtx = null;
      this.scriptNode = null;
      this.videoTimer = null;
      this.httpPollTimer = null;
      this.afterAudioSeq = 0;
      this.nextPlayTime = 0;
      this.pcmBuffer = [];
      this.captureCanvas = typeof document !== "undefined" ? document.createElement("canvas") : null;
      if (this.captureCanvas) {
        this.captureCanvas.width = 320;
        this.captureCanvas.height = 240;
      }
    }

    async start() {
      this.startStatusWatcher();

      if (typeof RTCPeerConnection === "undefined") {
        await this.activateLegacyFallback("WebRTC not supported in this browser");
        return;
      }

      const [iceCfg] = await Promise.all([
        this.fetchIceConfig(),
        this.acquireLocalMedia(),
      ]);
      if (this.stopped) return;

      try {
        this.setupPeerConnection(iceCfg);
        this.startSignalPolling();
        this.drainQueuedSignals();

        await this.sendSignal("webrtc_ready", {
          protocol: "webrtc-v1",
          isVideo: this.isVideo,
        });

        if (this.isCaller && this.pc) {
          await this.createAndSendOffer(false);
        }

        // If peer never sends any WebRTC signal (legacy pre-v1.0.86 client), degrade gracefully
        clearTimeout(this.fallbackTimer);
        this.fallbackTimer = setTimeout(() => {
          if (!this.stopped && !this.receivedRemoteWebRtcSignal && !this.rtcConnected && !this.legacyStarted) {
            this.activateLegacyFallback("Compatibility mode (legacy peer)");
          }
        }, 6500);
      } catch (err) {
        if (!this.stopped) {
          await this.activateLegacyFallback((err && err.message) || "WebRTC setup error");
        }
      }
    }

    async fetchIceConfig() {
      const fallback = {
        iceServers: buildRtcIceServers(this.initialIceServers),
        iceTransportPolicy: "all",
      };
      if (typeof fetch !== "function") return fallback;
      const controller = typeof AbortController !== "undefined" ? new AbortController() : null;
      const timer = controller ? setTimeout(() => controller.abort(), 2200) : null;
      try {
        const res = await fetch("/api/call/ice-config", {
          credentials: "include",
          signal: controller ? controller.signal : undefined,
        });
        if (!res.ok) return fallback;
        const data = await res.json();
        return {
          iceServers: buildRtcIceServers([...(data.iceServers || []), ...this.initialIceServers]),
          iceTransportPolicy: data.iceTransportPolicy === "relay" ? "relay" : "all",
        };
      } catch {
        return fallback;
      } finally {
        if (timer) clearTimeout(timer);
      }
    }

    async acquireLocalMedia() {
      if (this.mediaStream || !navigator.mediaDevices || !navigator.mediaDevices.getUserMedia) return;
      const audioConstraint = {
        echoCancellation: true,
        noiseSuppression: true,
        autoGainControl: true,
        channelCount: 1,
      };
      const videoConstraint = this.isVideo
        ? {
            width: { ideal: 1280, max: 1920 },
            height: { ideal: 720, max: 1080 },
            frameRate: { ideal: 30, max: 30 },
            facingMode: "user",
          }
        : false;

      try {
        this.mediaStream = await navigator.mediaDevices.getUserMedia({
          audio: audioConstraint,
          video: videoConstraint,
        });
      } catch {
        if (this.isVideo) {
          try {
            this.mediaStream = await navigator.mediaDevices.getUserMedia({
              audio: audioConstraint,
              video: { width: { ideal: 640 }, height: { ideal: 480 }, frameRate: { ideal: 24 } },
            });
          } catch {
            try {
              this.mediaStream = await navigator.mediaDevices.getUserMedia({
                audio: audioConstraint,
                video: false,
              });
            } catch {
              this.mediaStream = null;
            }
          }
        } else {
          this.mediaStream = null;
        }
      }

      if (this.mediaStream) {
        this.applyTrackMuteAndCamera();
        if (this.isVideo && this.localVideoEl) {
          this.localVideoEl.srcObject = this.mediaStream;
          this.localVideoEl.play().catch(() => {});
        }
      }
    }

    applyTrackMuteAndCamera() {
      if (!this.mediaStream) return;
      for (const t of this.mediaStream.getAudioTracks()) {
        t.enabled = !this.muted;
      }
      for (const t of this.mediaStream.getVideoTracks()) {
        t.enabled = Boolean(this.isVideo && this.cameraOn);
      }
    }

    setupPeerConnection(iceCfg) {
      const pc = new RTCPeerConnection({
        iceServers: iceCfg.iceServers,
        iceTransportPolicy: iceCfg.iceTransportPolicy || "all",
        iceCandidatePoolSize: 4,
        bundlePolicy: "max-bundle",
        rtcpMuxPolicy: "require",
      });
      this.pc = pc;
      this.remoteStream = new MediaStream();

      const audioTracks = this.mediaStream ? this.mediaStream.getAudioTracks() : [];
      const videoTracks = this.mediaStream ? this.mediaStream.getVideoTracks() : [];

      if (audioTracks.length > 0) {
        for (const t of audioTracks) pc.addTrack(t, this.mediaStream);
      } else {
        pc.addTransceiver("audio", { direction: "recvonly" });
      }

      if (this.isVideo) {
        if (videoTracks.length > 0) {
          for (const t of videoTracks) pc.addTrack(t, this.mediaStream);
        } else {
          pc.addTransceiver("video", { direction: "recvonly" });
        }
      }

      pc.ontrack = (ev) => {
        if (this.stopped) return;
        if (ev.track) {
          const already = this.remoteStream.getTracks().some((t) => t.id === ev.track.id);
          if (!already) this.remoteStream.addTrack(ev.track);
        }
        if (ev.streams && ev.streams[0]) {
          for (const t of ev.streams[0].getTracks()) {
            if (!this.remoteStream.getTracks().some((x) => x.id === t.id)) {
              this.remoteStream.addTrack(t);
            }
          }
        }
        this.attachRemoteStreamToElements();
      };

      pc.onicecandidate = (ev) => {
        if (this.stopped || !ev.candidate || !ev.candidate.candidate) return;
        this.sendSignal("ice-candidate", {
          candidate: ev.candidate.candidate,
          sdpMid: ev.candidate.sdpMid,
          sdpMLineIndex: ev.candidate.sdpMLineIndex,
        }).catch(() => {});
      };

      pc.oniceconnectionstatechange = () => this.evaluateConnectionState();
      pc.onconnectionstatechange = () => this.evaluateConnectionState();
    }

    attachRemoteStreamToElements() {
      if (!this.remoteStream) return;
      if (this.isVideo && this.remoteVideoEl) {
        if (this.remoteVideoEl.srcObject !== this.remoteStream) {
          this.remoteVideoEl.srcObject = this.remoteStream;
        }
        this.remoteVideoEl.muted = false;
        this.remoteVideoEl.play().catch(() => {});
      } else if (this.remoteAudioEl) {
        if (this.remoteAudioEl.srcObject !== this.remoteStream) {
          this.remoteAudioEl.srcObject = this.remoteStream;
        }
        this.remoteAudioEl.muted = false;
        this.remoteAudioEl.play().catch(() => {});
      }
      this.onRemoteStream(this.remoteStream);
    }

    evaluateConnectionState() {
      if (this.stopped || !this.pc) return;
      const iceState = this.pc.iceConnectionState;
      const connState = this.pc.connectionState;

      if (iceState === "connected" || iceState === "completed" || connState === "connected") {
        clearTimeout(this.fallbackTimer);
        clearTimeout(this.iceDisconnectTimer);
        if (!this.rtcConnected) {
          this.rtcConnected = true;
          this.iceRestartCount = 0;
          this.transportMode = "webrtc";
          this.onTransportMode("webrtc");
          this.startStatsMonitor();
        }
        return;
      }

      if (iceState === "disconnected" && this.rtcConnected) {
        clearTimeout(this.iceDisconnectTimer);
        this.iceDisconnectTimer = setTimeout(() => {
          if (this.stopped || !this.pc) return;
          if (this.pc.iceConnectionState === "disconnected") {
            if (this.isCaller && this.iceRestartCount < 2) {
              this.iceRestartCount += 1;
              this.createAndSendOffer(true).catch(() => {});
            }
          }
        }, 3800);
        return;
      }

      if (iceState === "failed" || connState === "failed") {
        clearTimeout(this.iceDisconnectTimer);
        if (this.isCaller && this.iceRestartCount < 2) {
          this.iceRestartCount += 1;
          this.createAndSendOffer(true).catch(() => {});
        } else if (!this.legacyStarted) {
          this.activateLegacyFallback("TURN/ICE relay unavailable");
        }
      }
    }

    async createAndSendOffer(iceRestart) {
      if (this.stopped || !this.pc) return;
      if (iceRestart && typeof this.pc.restartIce === "function") {
        this.pc.restartIce();
      }
      const offer = await this.pc.createOffer({
        offerToReceiveAudio: true,
        offerToReceiveVideo: this.isVideo,
        iceRestart: Boolean(iceRestart),
      });
      if (this.stopped || !this.pc) return;
      await this.pc.setLocalDescription(offer);
      await this.sendSignal("offer", {
        type: offer.type,
        sdp: offer.sdp,
        isVideo: this.isVideo,
      });
    }

    async sendSignal(signalType, payload) {
      if (this.stopped || !this.callId || !this.peerId) return;
      await fetch("/api/call/signal", {
        method: "POST",
        credentials: "include",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({
          callId: this.callId,
          senderId: this.userId,
          targetId: this.peerId,
          signalType,
          payload: payload || {},
        }),
      });
    }

    handleIncomingSignal(sig) {
      if (this.stopped || !sig) return;
      const sigCallId = sig.callId || (sig.payload && sig.payload.callId);
      if (sigCallId && String(sigCallId) !== String(this.callId)) return;

      if (sig.id !== undefined && sig.id !== null) {
        const key = String(sig.id);
        if (this.processedSignalIds.has(key)) return;
        this.processedSignalIds.add(key);
      }

      if (!this.pc) {
        this.queuedPreReadySignals.push(sig);
        return;
      }

      this.signalChain = this.signalChain
        .then(() => this.processSignal(sig))
        .catch(() => {});
    }

    drainQueuedSignals() {
      if (!this.pc || this.queuedPreReadySignals.length === 0) return;
      const batch = this.queuedPreReadySignals.splice(0, this.queuedPreReadySignals.length);
      for (const s of batch) {
        this.signalChain = this.signalChain
          .then(() => this.processSignal(s))
          .catch(() => {});
      }
    }

    async processSignal(sig) {
      if (this.stopped || !this.pc || !sig) return;
      const type = String(sig.signalType || "").toLowerCase();
      const payload = sig.payload || {};

      if (type === "webrtc_ready" || type === "offer" || type === "answer" || type === "ice-candidate" || type === "ice-batch") {
        this.receivedRemoteWebRtcSignal = true;
        clearTimeout(this.fallbackTimer);
      }

      if (type === "webrtc_ready") {
        if (this.isCaller && !this.rtcConnected && this.pc.signalingState === "have-local-offer" && this.pc.localDescription) {
          await this.sendSignal("offer", {
            type: this.pc.localDescription.type,
            sdp: this.pc.localDescription.sdp,
            isVideo: this.isVideo,
          }).catch(() => {});
        }
        return;
      }

      if (type === "media-state") {
        this.onRemoteMediaState(Boolean(payload.muted), payload.cameraOn !== false);
        return;
      }

      if (type === "offer" && payload.sdp) {
        if (this.pc.signalingState === "have-local-offer") {
          if (this.isCaller) return;
          await this.pc.setLocalDescription({ type: "rollback" }).catch(() => {});
        }
        await this.pc.setRemoteDescription(new RTCSessionDescription({ type: "offer", sdp: payload.sdp }));
        this.remoteDescSet = true;
        await this.flushPendingIce();

        const answer = await this.pc.createAnswer();
        await this.pc.setLocalDescription(answer);
        await this.sendSignal("answer", {
          type: answer.type,
          sdp: answer.sdp,
        });
        return;
      }

      if (type === "answer" && payload.sdp) {
        if (this.pc.signalingState !== "have-local-offer") return;
        await this.pc.setRemoteDescription(new RTCSessionDescription({ type: "answer", sdp: payload.sdp }));
        this.remoteDescSet = true;
        await this.flushPendingIce();
        return;
      }

      if (type === "ice-candidate" && payload.candidate) {
        const candInit = {
          candidate: payload.candidate,
          sdpMid: payload.sdpMid !== undefined ? payload.sdpMid : null,
          sdpMLineIndex: typeof payload.sdpMLineIndex === "number" ? payload.sdpMLineIndex : 0,
        };
        if (!this.remoteDescSet) {
          this.pendingRemoteIce.push(candInit);
        } else {
          await this.pc.addIceCandidate(new RTCIceCandidate(candInit)).catch(() => {});
        }
        return;
      }

      if (type === "ice-batch" && Array.isArray(payload.candidates)) {
        for (const c of payload.candidates) {
          if (!c || !c.candidate) continue;
          const candInit = {
            candidate: c.candidate,
            sdpMid: c.sdpMid !== undefined ? c.sdpMid : null,
            sdpMLineIndex: typeof c.sdpMLineIndex === "number" ? c.sdpMLineIndex : 0,
          };
          if (!this.remoteDescSet) this.pendingRemoteIce.push(candInit);
          else await this.pc.addIceCandidate(new RTCIceCandidate(candInit)).catch(() => {});
        }
      }
    }

    async flushPendingIce() {
      if (!this.pc || !this.remoteDescSet || this.pendingRemoteIce.length === 0) return;
      const queued = this.pendingRemoteIce.splice(0, this.pendingRemoteIce.length);
      for (const c of queued) {
        await this.pc.addIceCandidate(new RTCIceCandidate(c)).catch(() => {});
      }
    }

    startSignalPolling() {
      clearInterval(this.signalPollTimer);
      const pollOnce = async () => {
        if (this.stopped || !this.callId) return;
        try {
          const res = await fetch(`/api/call/signals?callId=${encodeURIComponent(this.callId)}`, {
            credentials: "include",
          });
          if (!res.ok) return;
          const data = await res.json();
          if (Array.isArray(data.signals)) {
            for (const sig of data.signals) {
              this.handleIncomingSignal(sig);
            }
          }
        } catch {}
      };
      pollOnce();
      let tick = 0;
      this.signalPollTimer = setInterval(() => {
        if (this.stopped) return;
        tick += 1;
        if (!this.rtcConnected || tick % 5 === 0) {
          pollOnce();
        }
      }, 700);
    }

    startStatsMonitor() {
      clearInterval(this.statsTimer);
      this.statsTimer = setInterval(async () => {
        if (this.stopped || !this.pc || typeof this.pc.getStats !== "function") return;
        try {
          const report = await this.pc.getStats();
          let rttMs = null;
          let fps = null;
          let width = null;
          let height = null;
          let candidateType = "";
          let codec = "";
          const codecMap = new Map();
          const localCandMap = new Map();

          report.forEach((stat) => {
            if (stat.type === "codec" && stat.mimeType) codecMap.set(stat.id, stat.mimeType);
            if (stat.type === "local-candidate") localCandMap.set(stat.id, stat.candidateType || "");
          });

          report.forEach((stat) => {
            if (stat.type === "candidate-pair" && (stat.nominated || stat.state === "succeeded")) {
              if (typeof stat.currentRoundTripTime === "number") {
                rttMs = Math.round(stat.currentRoundTripTime * 1000);
              }
              if (stat.localCandidateId && localCandMap.has(stat.localCandidateId)) {
                candidateType = localCandMap.get(stat.localCandidateId);
              }
            }
            if (stat.type === "inbound-rtp" && stat.kind === "video") {
              if (typeof stat.framesPerSecond === "number") fps = Math.round(stat.framesPerSecond);
              if (typeof stat.frameWidth === "number") width = stat.frameWidth;
              if (typeof stat.frameHeight === "number") height = stat.frameHeight;
              if (stat.codecId && codecMap.has(stat.codecId)) {
                codec = String(codecMap.get(stat.codecId)).split("/").pop() || "";
              }
            }
            if (!codec && stat.type === "inbound-rtp" && stat.kind === "audio" && stat.codecId && codecMap.has(stat.codecId)) {
              codec = String(codecMap.get(stat.codecId)).split("/").pop() || "";
            }
          });

          this.onNetworkStats({
            mode: "webrtc",
            rttMs,
            fps,
            width,
            height,
            candidateType,
            codec: codec ? codec.toUpperCase() : "OPUS",
          });
        } catch {}
      }, 2000);
    }

    startStatusWatcher() {
      clearInterval(this.statusPollTimer);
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

    async activateLegacyFallback(reason) {
      if (this.stopped || this.legacyStarted || this.rtcConnected) return;
      this.legacyStarted = true;
      this.transportMode = "legacy";
      clearTimeout(this.fallbackTimer);
      this.onTransportMode("legacy", reason || "Legacy relay");

      if (this.pc) {
        try { this.pc.close(); } catch {}
        this.pc = null;
      }

      this.connectLegacyWebSocket();
      this.startLegacyFallbackLoops();
      await this.startLegacyAudioAndVideoCapture();
    }

    connectLegacyWebSocket() {
      if (this.stopped) return;
      try {
        const proto = window.location.protocol === "https:" ? "wss:" : "ws:";
        const url = `${proto}//${window.location.host}/ws/call?callId=${encodeURIComponent(this.callId)}&userId=${encodeURIComponent(this.userId)}`;
        const ws = new WebSocket(url);
        ws.binaryType = "arraybuffer";
        this.ws = ws;
        ws.onopen = () => {
          this.wsOpen = true;
          this.sendLegacyControlState();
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
          if (!this.stopped && this.legacyStarted) setTimeout(() => this.connectLegacyWebSocket(), 2000);
        };
      } catch {}
    }

    async startLegacyAudioAndVideoCapture() {
      try {
        await this.acquireLocalMedia();
        const AudioCtx = window.AudioContext || window.webkitAudioContext;
        if (AudioCtx) {
          this.audioCtx = new AudioCtx();
          if (this.audioCtx.state === "suspended") await this.audioCtx.resume().catch(() => {});
        }
        if (this.mediaStream && this.audioCtx) {
          const src = this.audioCtx.createMediaStreamSource(this.mediaStream);
          const proc = this.audioCtx.createScriptProcessor(2048, 1, 1);
          this.scriptNode = proc;
          const inRate = this.audioCtx.sampleRate || 48000;
          proc.onaudioprocess = (ev) => {
            if (this.stopped || this.muted || !this.legacyStarted) return;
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
        if (this.isVideo && this.captureCanvas) {
          clearInterval(this.videoTimer);
          this.videoTimer = setInterval(() => {
            if (this.stopped || !this.legacyStarted || !this.isVideo || !this.cameraOn || !this.localVideoEl || this.localVideoEl.readyState < 2) return;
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
      } catch {}
    }

    startLegacyFallbackLoops() {
      clearInterval(this.httpPollTimer);
      this.httpPollTimer = setInterval(async () => {
        if (this.stopped || !this.legacyStarted || this.wsOpen || !this.peerId) return;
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
      this.applyTrackMuteAndCamera();
      this.sendControlState();
    }

    setCameraOn(c) {
      this.cameraOn = Boolean(c);
      this.applyTrackMuteAndCamera();
      this.sendControlState();
    }

    sendLegacyControlState() {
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

    sendControlState() {
      this.sendSignal("media-state", {
        muted: this.muted,
        cameraOn: this.cameraOn,
      }).catch(() => {});
      this.sendLegacyControlState();
    }

    stop() {
      this.stopped = true;
      clearTimeout(this.fallbackTimer);
      clearTimeout(this.iceDisconnectTimer);
      clearInterval(this.signalPollTimer);
      clearInterval(this.statsTimer);
      clearInterval(this.statusPollTimer);
      clearInterval(this.videoTimer);
      clearInterval(this.httpPollTimer);
      if (this.pc) {
        try { this.pc.ontrack = null; this.pc.onicecandidate = null; this.pc.close(); } catch {}
        this.pc = null;
      }
      if (this.ws) { try { this.ws.close(); } catch {} this.ws = null; }
      if (this.scriptNode) { try { this.scriptNode.disconnect(); } catch {} this.scriptNode = null; }
      if (this.mediaStream) {
        for (const t of this.mediaStream.getTracks()) { try { t.stop(); } catch {} }
        this.mediaStream = null;
      }
      if (this.remoteStream) {
        for (const t of this.remoteStream.getTracks()) { try { t.stop(); } catch {} }
        this.remoteStream = null;
      }
      if (this.localVideoEl) this.localVideoEl.srcObject = null;
      if (this.remoteVideoEl) this.remoteVideoEl.srcObject = null;
      if (this.remoteAudioEl) this.remoteAudioEl.srcObject = null;
      if (this.audioCtx) { try { this.audioCtx.close(); } catch {} this.audioCtx = null; }
    }
  }

  const api = { QuackyWebCallSession, encodeAdpcmFrame, decodeAdpcmFrame, buildRtcIceServers };
  if (typeof module !== "undefined" && module.exports) {
    module.exports = api;
  } else {
    root.QuackyCallEngine = api;
  }
})(typeof globalThis !== "undefined" ? globalThis : this);
