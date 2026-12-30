import React, { useEffect, useRef, useState } from "react";
import { Mic, MicOff, Phone, PhoneOff, ShieldCheck, Video, VideoOff } from "lucide-react";
import Avatar from "./Avatar.jsx";
import { formatDuration } from "../lib/api.js";

export function IncomingCallModal({ call, onAccept, onDecline }) {
  if (!call) return null;
  const isVideo = String(call.call_type || call.callType || "audio").toLowerCase() === "video";
  const name = call.caller_name || call.callerName || "Quacky Friend";
  const avatar = call.caller_avatar || call.callerAvatar || "";

  return (
    <div className="fixed inset-0 z-50 bg-black/70 backdrop-blur-sm flex items-center justify-center p-4">
      <div className="w-full max-w-sm rounded-3xl bg-slate-900 border border-slate-700/80 shadow-2xl p-8 flex flex-col items-center text-center">
        <div className="relative mb-5">
          <div className="absolute -inset-2 rounded-full bg-emerald-500/20 animate-ping" />
          <Avatar name={name} src={avatar} size="xl" />
        </div>
        <div className="text-xs font-medium uppercase tracking-wider text-emerald-400 mb-1">
          {isVideo ? "Incoming Video Call" : "Incoming Voice Call"}
        </div>
        <h3 className="text-xl font-semibold text-white truncate max-w-full">{name}</h3>
        <div className="mt-8 flex items-center justify-center gap-6">
          <button
            type="button"
            onClick={onDecline}
            className="w-14 h-14 rounded-full bg-rose-600 hover:bg-rose-500 text-white flex items-center justify-center shadow-lg transition cursor-pointer"
            title="Decline"
          >
            <PhoneOff className="w-6 h-6" />
          </button>
          <button
            type="button"
            onClick={onAccept}
            className="w-14 h-14 rounded-full bg-emerald-600 hover:bg-emerald-500 text-white flex items-center justify-center shadow-lg transition cursor-pointer"
            title="Accept"
          >
            {isVideo ? <Video className="w-6 h-6" /> : <Phone className="w-6 h-6" />}
          </button>
        </div>
      </div>
    </div>
  );
}

export function ActiveCallOverlay({
  call,
  user,
  peerName,
  peerAvatar,
  statusLabel,
  connected,
  isCaller,
  iceServers,
  signalSinkRef,
  onHangup,
  onRemoteHangup,
}) {
  const [muted, setMuted] = useState(false);
  const [cameraOn, setCameraOn] = useState(true);
  const [elapsedSec, setElapsedSec] = useState(0);
  const [hasRemoteVideo, setHasRemoteVideo] = useState(false);
  const [remoteFrameUrl, setRemoteFrameUrl] = useState("");
  const [remoteMuted, setRemoteMuted] = useState(false);
  const [remoteCamOn, setRemoteCamOn] = useState(true);
  const [qualityLabel, setQualityLabel] = useState("");

  const localVideoRef = useRef(null);
  const remoteVideoRef = useRef(null);
  const remoteAudioRef = useRef(null);
  const sessionRef = useRef(null);
  const lastObjUrlRef = useRef(null);
  const timerRef = useRef(null);
  const onRemoteHangupRef = useRef(onRemoteHangup);
  onRemoteHangupRef.current = onRemoteHangup;

  const isVideo = call
    ? String(call.call_type || call.callType || "audio").toLowerCase() === "video"
    : false;

  useEffect(() => {
    setMuted(false);
    setCameraOn(isVideo);
    setElapsedSec(0);
    setHasRemoteVideo(false);
    setRemoteFrameUrl("");
    setRemoteMuted(false);
    setRemoteCamOn(true);
    setQualityLabel("");
  }, [call?.id, isVideo]);

  useEffect(() => {
    if (!signalSinkRef) return;
    signalSinkRef.current = (sig) => {
      sessionRef.current?.handleIncomingSignal?.(sig);
    };
    return () => {
      if (signalSinkRef) signalSinkRef.current = null;
    };
  }, [signalSinkRef, call?.id]);

  useEffect(() => {
    if (!call || !user || !connected) return;
    if (sessionRef.current) return;
    if (!window.QuackyCallEngine?.QuackyWebCallSession) return;

    const callerId = call.caller_id || call.callerId;
    const calleeId = call.callee_id || call.calleeId;
    const peerId = String(callerId) === String(user.id) ? calleeId : callerId;
    const callerRole =
      isCaller !== undefined ? Boolean(isCaller) : String(callerId) === String(user.id);

    const startedAt = Date.now();
    timerRef.current = setInterval(() => {
      setElapsedSec(Math.floor((Date.now() - startedAt) / 1000));
    }, 1000);

    setQualityLabel("Connecting WebRTC…");

    const sess = new window.QuackyCallEngine.QuackyWebCallSession({
      callId: call.id,
      userId: user.id,
      peerId,
      isCaller: callerRole,
      isVideo,
      initialIceServers: iceServers || [],
      localVideoEl: localVideoRef.current,
      remoteVideoEl: remoteVideoRef.current,
      remoteAudioEl: remoteAudioRef.current,
      onRemoteStream: (stream) => {
        if (!stream) return;
        const vTracks = stream.getVideoTracks ? stream.getVideoTracks() : [];
        if (vTracks.length > 0) {
          setHasRemoteVideo(true);
          vTracks.forEach((t) => {
            t.onunmute = () => setHasRemoteVideo(true);
            t.onended = () => setHasRemoteVideo(false);
          });
        }
      },
      onRemoteFrame: (srcUrl, isObjUrl) => {
        if (lastObjUrlRef.current && lastObjUrlRef.current !== srcUrl) {
          try {
            URL.revokeObjectURL(lastObjUrlRef.current);
          } catch {
            // ignore
          }
        }
        lastObjUrlRef.current = isObjUrl ? srcUrl : null;
        setRemoteFrameUrl(srcUrl);
      },
      onTransportMode: (mode, note) => {
        if (mode === "webrtc") {
          setQualityLabel(isVideo ? "WebRTC · HD Video" : "WebRTC · Opus Audio");
        } else if (mode === "legacy") {
          setQualityLabel(note || "Legacy Relay");
        }
      },
      onNetworkStats: (stats) => {
        if (!stats || stats.mode !== "webrtc") return;
        const parts = ["WebRTC"];
        if (isVideo && stats.height) {
          parts.push(`${stats.height}p`);
        } else if (stats.codec) {
          parts.push(stats.codec);
        }
        if (isVideo && typeof stats.fps === "number" && stats.fps > 0) {
          parts.push(`${stats.fps}fps`);
        }
        if (stats.candidateType === "relay") {
          parts.push("TURN");
        }
        if (typeof stats.rttMs === "number") {
          parts.push(`${stats.rttMs}ms`);
        }
        setQualityLabel(parts.join(" · "));
      },
      onRemoteMediaState: (rMuted, rCamOn) => {
        setRemoteMuted(Boolean(rMuted));
        setRemoteCamOn(Boolean(rCamOn));
      },
      onRemoteHangup: (reason) => {
        onRemoteHangupRef.current?.(reason || "ended");
      },
    });
    sessionRef.current = sess;
    sess.start().catch(() => {});

    return () => {
      if (timerRef.current) clearInterval(timerRef.current);
      timerRef.current = null;
      if (sessionRef.current) {
        try {
          sessionRef.current.stop();
        } catch {
          // ignore
        }
        sessionRef.current = null;
      }
      if (lastObjUrlRef.current) {
        try {
          URL.revokeObjectURL(lastObjUrlRef.current);
        } catch {
          // ignore
        }
        lastObjUrlRef.current = null;
      }
    };
  }, [call?.id, user?.id, connected, isVideo, isCaller]);

  if (!call) return null;

  const toggleMute = () => {
    const next = !muted;
    setMuted(next);
    sessionRef.current?.setMuted(next);
  };

  const toggleCamera = () => {
    const next = !cameraOn;
    setCameraOn(next);
    sessionRef.current?.setCameraOn(next);
  };

  const showWebRtcVideo = Boolean(isVideo && hasRemoteVideo && remoteCamOn);
  const showLegacyVideo = Boolean(!showWebRtcVideo && isVideo && remoteFrameUrl && remoteCamOn);

  return (
    <div className="fixed inset-0 z-50 bg-slate-950/95 backdrop-blur-md flex flex-col justify-between p-6">
      <div className="flex items-center justify-between text-xs text-slate-400 gap-2">
        <div className="flex items-center gap-2 flex-wrap">
          <span className="inline-flex items-center gap-2 rounded-full bg-slate-900 border border-slate-800 px-3 py-1">
            <span className={`w-2 h-2 rounded-full ${connected ? "bg-emerald-400" : "bg-amber-400 animate-pulse"}`} />
            {statusLabel || (connected ? "Connected" : "Calling…")}
          </span>
          {qualityLabel && (
            <span className="inline-flex items-center gap-1.5 rounded-full bg-slate-900/90 border border-slate-800 px-3 py-1 text-emerald-300">
              <ShieldCheck className="w-3.5 h-3.5" />
              {qualityLabel}
            </span>
          )}
        </div>
        <span className="font-mono text-sm text-white shrink-0">{formatDuration(elapsedSec)}</span>
      </div>

      <div className="flex-1 flex flex-col items-center justify-center relative min-h-0 my-4">
        <video
          ref={remoteVideoRef}
          autoPlay
          playsInline
          className={
            showWebRtcVideo
              ? "max-h-full max-w-full rounded-2xl object-contain shadow-2xl border border-slate-800 bg-black"
              : "w-0 h-0 opacity-0 pointer-events-none absolute"
          }
        />

        <audio ref={remoteAudioRef} autoPlay playsInline className="w-0 h-0 opacity-0 pointer-events-none absolute" />

        {showLegacyVideo && (
          <img
            src={remoteFrameUrl}
            alt={peerName || "Remote video"}
            className="max-h-full max-w-full rounded-2xl object-contain shadow-2xl border border-slate-800"
          />
        )}

        {!showWebRtcVideo && !showLegacyVideo && (
          <div className="flex flex-col items-center text-center">
            <Avatar name={peerName} src={peerAvatar} size="xl" />
            <h2 className="mt-5 text-2xl font-semibold text-white">{peerName || "Quacky Call"}</h2>
            <p className="mt-1 text-sm text-slate-400">
              {remoteMuted ? "Peer muted" : isVideo && !remoteCamOn ? "Peer camera off" : isVideo ? "Video call" : "Voice call"}
            </p>
          </div>
        )}

        <video
          ref={localVideoRef}
          autoPlay
          muted
          playsInline
          className={`${
            isVideo && connected && cameraOn ? "block" : "w-0 h-0 opacity-0 pointer-events-none absolute"
          } w-32 sm:w-40 aspect-[4/3] object-cover -scale-x-100 rounded-xl border border-slate-700 shadow-xl bottom-2 right-2 bg-slate-900 ${
            isVideo && connected && cameraOn ? "absolute" : ""
          }`}
        />
      </div>

      <div className="flex items-center justify-center gap-4 pb-2">
        <button
          type="button"
          onClick={toggleMute}
          className={`w-14 h-14 rounded-full flex items-center justify-center transition cursor-pointer ${
            muted
              ? "bg-amber-500/20 text-amber-300 border border-amber-500/50"
              : "bg-slate-800 hover:bg-slate-700 text-white"
          }`}
          title={muted ? "Unmute" : "Mute"}
        >
          {muted ? <MicOff className="w-6 h-6" /> : <Mic className="w-6 h-6" />}
        </button>

        {isVideo && (
          <button
            type="button"
            onClick={toggleCamera}
            className={`w-14 h-14 rounded-full flex items-center justify-center transition cursor-pointer ${
              !cameraOn
                ? "bg-amber-500/20 text-amber-300 border border-amber-500/50"
                : "bg-slate-800 hover:bg-slate-700 text-white"
            }`}
            title={cameraOn ? "Turn Camera Off" : "Turn Camera On"}
          >
            {cameraOn ? <Video className="w-6 h-6" /> : <VideoOff className="w-6 h-6" />}
          </button>
        )}

        <button
          type="button"
          onClick={onHangup}
          className="w-16 h-14 rounded-full bg-rose-600 hover:bg-rose-500 text-white flex items-center justify-center shadow-lg transition cursor-pointer"
          title="End Call"
        >
          <PhoneOff className="w-6 h-6" />
        </button>
      </div>
    </div>
  );
}
