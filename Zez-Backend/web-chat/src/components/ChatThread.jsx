import React, { useEffect, useLayoutEffect, useRef, useState } from "react";
import {
  ArrowLeft,
  ChevronUp,
  Copy,
  Eraser,
  FileText,
  Forward,
  Gamepad2,
  Loader2,
  Lock,
  Mic,
  MoreVertical,
  Paperclip,
  Phone,
  RefreshCw,
  Reply,
  Send,
  ShieldAlert,
  Smile,
  Trash2,
  Upload,
  User,
  Video,
  WifiOff,
  X,
} from "lucide-react";
import Avatar from "./Avatar.jsx";
import TickIcon from "./TickIcon.jsx";
import AudioNotePlayer from "./AudioNotePlayer.jsx";
import EmojiPickerPopover from "./EmojiPickerPopover.jsx";
import {
  AttachmentPreviewModal,
  ConfirmActionModal,
  DeleteMessageModal,
  ForwardMessageModal,
  ImageLightboxModal,
} from "./ChatOverlays.jsx";
import {
  copyTextToClipboard,
  formatDateDivider,
  formatDuration,
  formatTime,
  getDateDividerKey,
  isAutoMediaPlaceholder,
  isSafeMediaUrl,
  parseReplyEnvelope,
  summarizeMessageText,
} from "../lib/api.js";

const REACTIONS = ["👍", "❤️", "😂", "😮", "😢", "🙏"];

function SpecialBubbleCard({ body, onOpenTicTacToe }) {
  const clean = String(body || "").trim();
  if (clean.startsWith("[game:") && clean.endsWith("]")) {
    const p = clean.slice(6, -1).split("|");
    const gType = p[0] || "tictactoe";
    const gId = p[1] || "";
    const hName = p[3] || "Friend";
    if (gType === "tictactoe") {
      return (
        <div className="rounded-xl bg-black/15 dark:bg-black/25 border border-black/10 dark:border-white/10 p-3 min-w-[210px] space-y-2">
          <div className="flex items-center gap-2 text-sm font-semibold">
            <Gamepad2 className="w-4 h-4 text-emerald-500 dark:text-emerald-400" />
            Tic Tac Toe
          </div>
          <div className="text-xs opacity-80">{hName} invited you to a live match</div>
          <button
            type="button"
            onClick={() => onOpenTicTacToe(gId)}
            className="w-full rounded-lg bg-emerald-600 hover:bg-emerald-500 text-white text-xs font-medium py-1.5 px-3 transition cursor-pointer"
          >
            Open Board
          </button>
        </div>
      );
    }
    const label =
      gType === "snakes_and_ladders"
        ? "Snakes & Ladders"
        : gType === "triangle_chain"
          ? "Triangle Chain"
          : gType;
    return (
      <div className="rounded-xl bg-black/15 dark:bg-black/25 border border-black/10 dark:border-white/10 p-3 min-w-[200px] space-y-1">
        <div className="flex items-center gap-2 text-sm font-semibold">
          <Gamepad2 className="w-4 h-4 text-emerald-500 dark:text-emerald-400" />
          {label}
        </div>
        <div className="text-xs opacity-80">{hName} sent a game invite (open in Android app)</div>
      </div>
    );
  }
  if (clean.startsWith("[game_end:") && clean.endsWith("]")) {
    const p = clean.slice(10, -1).split("|");
    return (
      <div className="rounded-xl bg-black/15 dark:bg-black/25 border border-black/10 dark:border-white/10 p-3 min-w-[200px] space-y-1">
        <div className="text-sm font-semibold">
          {p[0] === "tictactoe" ? "Tic Tac Toe" : p[0] || "Game"} Finished
        </div>
        <div className="text-xs opacity-80">{p[2] || "Match completed"}</div>
      </div>
    );
  }
  if (clean.startsWith("[contact|") && clean.endsWith("]")) {
    const p = clean.slice(9, -1).split("|");
    return (
      <div className="rounded-xl bg-black/15 dark:bg-black/25 border border-black/10 dark:border-white/10 p-3 min-w-[200px] flex items-center gap-2.5">
        <div className="w-8 h-8 rounded-full bg-slate-700/80 flex items-center justify-center shrink-0">
          <User className="w-4 h-4 text-emerald-300" />
        </div>
        <div className="min-w-0">
          <div className="text-sm font-semibold truncate">{p[1] || "Contact"}</div>
          <div className="text-xs opacity-80 truncate">{p[2] || ""}</div>
        </div>
      </div>
    );
  }
  return null;
}

function pickSupportedAudioMime() {
  if (typeof MediaRecorder === "undefined") return "";
  const candidates = [
    "audio/webm;codecs=opus",
    "audio/webm",
    "audio/ogg;codecs=opus",
    "audio/mp4",
  ];
  for (const m of candidates) {
    if (typeof MediaRecorder.isTypeSupported === "function" && MediaRecorder.isTypeSupported(m)) {
      return m;
    }
  }
  return "";
}

export default function ChatThread({
  user,
  conversation,
  conversations,
  messages,
  loading,
  hasMore,
  loadingOlder,
  onLoadOlder,
  unreadDivider,
  peerStatus,
  replyTo,
  onSetReply,
  onBack,
  onSend,
  onTyping,
  onUploadFile,
  onForwardMessage,
  onReact,
  onDeleteMessage,
  onAudioCall,
  onVideoCall,
  onStartTicTacToe,
  onOpenTicTacToe,
  onToggleSecretMode,
  onClearChat,
  onDeleteConversation,
  browserOnline,
  connected,
  onReconnectWs,
  onToast,
  modalSuppressed,
}) {
  const [text, setText] = useState("");
  const [uploading, setUploading] = useState(false);
  const [pickerFor, setPickerFor] = useState(null);
  const [menuOpen, setMenuOpen] = useState(false);
  const [emojiOpen, setEmojiOpen] = useState(false);
  const [lightboxItem, setLightboxItem] = useState(null);
  const [attachmentDraft, setAttachmentDraft] = useState(null);
  const [deleteTarget, setDeleteTarget] = useState(null);
  const [forwardTarget, setForwardTarget] = useState(null);
  const [confirmAction, setConfirmAction] = useState(null);
  const [dragActive, setDragActive] = useState(false);
  const [selectedMsgId, setSelectedMsgId] = useState(null);

  const [recording, setRecording] = useState(false);
  const [recordSec, setRecordSec] = useState(0);

  const scrollRef = useRef(null);
  const bottomRef = useRef(null);
  const fileRef = useRef(null);
  const inputRef = useRef(null);
  const dragDepthRef = useRef(0);
  const recorderRef = useRef(null);
  const recordStreamRef = useRef(null);
  const recordChunksRef = useRef([]);
  const recordTimerRef = useRef(null);
  const cancelRecordingRef = useRef(false);

  const prevScrollHeightRef = useRef(0);
  const prevFirstIdRef = useRef(null);
  const prevLastIdRef = useRef(null);
  const prevConvIdRef = useRef(null);

  const convId = conversation?.conversation_id || conversation?.id;
  const peerName =
    conversation?.other_user_name ||
    conversation?.peer_name ||
    conversation?.other_user_phone ||
    conversation?.peer_phone ||
    "Chat";
  const peerAvatar = conversation?.other_user_avatar || conversation?.peer_avatar || "";
  const isSecret = Boolean(conversation?.is_secret_mode);

  const stopRecordingResources = () => {
    if (recordTimerRef.current) {
      clearInterval(recordTimerRef.current);
      recordTimerRef.current = null;
    }
    if (recordStreamRef.current) {
      recordStreamRef.current.getTracks().forEach((t) => {
        try {
          t.stop();
        } catch {
          // ignore
        }
      });
      recordStreamRef.current = null;
    }
    recorderRef.current = null;
    setRecording(false);
    setRecordSec(0);
  };

  useEffect(() => {
    setEmojiOpen(false);
    setMenuOpen(false);
    setPickerFor(null);
    setSelectedMsgId(null);
    setAttachmentDraft(null);
    setDeleteTarget(null);
    setForwardTarget(null);
    setConfirmAction(null);
    setLightboxItem(null);
    cancelRecordingRef.current = true;
    try {
      if (recorderRef.current && recorderRef.current.state !== "inactive") {
        recorderRef.current.stop();
      }
    } catch {
      // ignore
    }
    stopRecordingResources();
  }, [convId]);

  useEffect(() => () => {
    cancelRecordingRef.current = true;
    try {
      if (recorderRef.current && recorderRef.current.state !== "inactive") {
        recorderRef.current.stop();
      }
    } catch {
      // ignore
    }
    stopRecordingResources();
  }, []);

  useLayoutEffect(() => {
    const el = scrollRef.current;
    const firstId = messages[0]?.id || null;
    const lastId = messages[messages.length - 1]?.id || null;
    const convChanged = prevConvIdRef.current !== convId;

    if (!convChanged && el && prevScrollHeightRef.current > 0 && firstId !== prevFirstIdRef.current) {
      const delta = el.scrollHeight - prevScrollHeightRef.current;
      el.scrollTop = Math.max(0, delta);
      prevScrollHeightRef.current = 0;
    } else if (convChanged || (lastId && lastId !== prevLastIdRef.current)) {
      bottomRef.current?.scrollIntoView({ behavior: convChanged ? "auto" : "smooth" });
    }

    prevConvIdRef.current = convId;
    prevFirstIdRef.current = firstId;
    prevLastIdRef.current = lastId;
  }, [convId, messages]);

  useEffect(() => {
    if (peerStatus?.isTyping) {
      bottomRef.current?.scrollIntoView({ behavior: "smooth" });
    }
  }, [peerStatus?.isTyping]);

  useEffect(() => {
    const onKeyDown = (e) => {
      if (e.key !== "Escape" || modalSuppressed) return;
      if (lightboxItem) {
        setLightboxItem(null);
      } else if (attachmentDraft) {
        setAttachmentDraft(null);
      } else if (deleteTarget) {
        setDeleteTarget(null);
      } else if (forwardTarget) {
        setForwardTarget(null);
      } else if (confirmAction) {
        setConfirmAction(null);
      } else if (emojiOpen || menuOpen || pickerFor || selectedMsgId) {
        setEmojiOpen(false);
        setMenuOpen(false);
        setPickerFor(null);
        setSelectedMsgId(null);
      } else if (replyTo) {
        onSetReply(null);
      } else {
        onBack();
      }
    };
    window.addEventListener("keydown", onKeyDown);
    return () => window.removeEventListener("keydown", onKeyDown);
  }, [
    modalSuppressed,
    lightboxItem,
    attachmentDraft,
    deleteTarget,
    forwardTarget,
    confirmAction,
    emojiOpen,
    menuOpen,
    pickerFor,
    selectedMsgId,
    replyTo,
    onSetReply,
    onBack,
  ]);

  let statusLine = conversation?.other_user_phone || "";
  let statusOnline = false;
  if (peerStatus?.isTyping) {
    statusLine = "Typing…";
    statusOnline = true;
  } else if (peerStatus?.isOnline) {
    statusLine = "Online";
    statusOnline = true;
  } else if (peerStatus?.lastSeen) {
    statusLine = `Last seen ${formatTime(peerStatus.lastSeen)}`;
  }

  const handleSubmit = async (e) => {
    e.preventDefault();
    const trimmed = text.trim();
    if (!trimmed) return;
    setText("");
    setEmojiOpen(false);
    await onSend(trimmed);
  };

  const handleFileChange = (e) => {
    const file = e.target.files?.[0];
    e.target.value = "";
    if (!file) return;
    setAttachmentDraft({ file });
  };

  const handleSendAttachment = async (file, caption) => {
    setUploading(true);
    try {
      await onUploadFile(file, caption);
      setAttachmentDraft(null);
    } finally {
      setUploading(false);
    }
  };

  const handlePaste = (e) => {
    const files = e.clipboardData?.files;
    if (files && files.length > 0) {
      const f = files[0];
      if (f) {
        e.preventDefault();
        setAttachmentDraft({ file: f });
        return;
      }
    }
    const items = e.clipboardData?.items;
    if (!items) return;
    for (const it of items) {
      if (it.kind === "file") {
        const f = it.getAsFile();
        if (f) {
          e.preventDefault();
          setAttachmentDraft({ file: f });
          return;
        }
      }
    }
  };

  const handleDragEnter = (e) => {
    e.preventDefault();
    dragDepthRef.current += 1;
    if (e.dataTransfer?.types?.includes("Files")) setDragActive(true);
  };

  const handleDragOver = (e) => {
    e.preventDefault();
  };

  const handleDragLeave = (e) => {
    e.preventDefault();
    dragDepthRef.current = Math.max(0, dragDepthRef.current - 1);
    if (dragDepthRef.current === 0) setDragActive(false);
  };

  const handleDrop = (e) => {
    e.preventDefault();
    dragDepthRef.current = 0;
    setDragActive(false);
    const f = e.dataTransfer?.files?.[0];
    if (f) setAttachmentDraft({ file: f });
  };

  const insertEmoji = (emoji) => {
    const el = inputRef.current;
    if (!el || typeof el.selectionStart !== "number") {
      setText((prev) => prev + emoji);
      return;
    }
    const start = el.selectionStart;
    const end = el.selectionEnd ?? start;
    const next = text.slice(0, start) + emoji + text.slice(end);
    setText(next);
    onTyping?.();
    requestAnimationFrame(() => {
      el.focus();
      const pos = start + emoji.length;
      el.setSelectionRange(pos, pos);
    });
  };

  const startVoiceRecording = async () => {
    if (recording || uploading) return;
    if (!navigator.mediaDevices?.getUserMedia || typeof MediaRecorder === "undefined") {
      onToast?.("Voice recording is not supported in this browser.");
      return;
    }
    try {
      const stream = await navigator.mediaDevices.getUserMedia({ audio: true });
      const mimeType = pickSupportedAudioMime();
      const recorder = mimeType ? new MediaRecorder(stream, { mimeType }) : new MediaRecorder(stream);
      recordStreamRef.current = stream;
      recorderRef.current = recorder;
      recordChunksRef.current = [];
      cancelRecordingRef.current = false;

      recorder.ondataavailable = (ev) => {
        if (ev.data && ev.data.size > 0) recordChunksRef.current.push(ev.data);
      };

      recorder.onstop = async () => {
        const shouldSend = !cancelRecordingRef.current && recordChunksRef.current.length > 0;
        const actualMime = recorder.mimeType || mimeType || "audio/webm";
        const chunks = recordChunksRef.current.slice();
        stopRecordingResources();
        if (!shouldSend) return;

        const ext = actualMime.includes("ogg")
          ? "ogg"
          : actualMime.includes("mp4") || actualMime.includes("m4a")
            ? "m4a"
            : "webm";
        const blob = new Blob(chunks, { type: actualMime });
        const voiceFile = new File([blob], `voice-note-${Date.now()}.${ext}`, {
          type: actualMime,
          lastModified: Date.now(),
        });
        setUploading(true);
        try {
          await onUploadFile(voiceFile, "");
        } finally {
          setUploading(false);
        }
      };

      recorder.start(250);
      setRecording(true);
      setRecordSec(0);
      recordTimerRef.current = setInterval(() => {
        setRecordSec((s) => s + 1);
      }, 1000);
    } catch {
      stopRecordingResources();
      onToast?.("Microphone permission denied.");
    }
  };

  const finishVoiceRecording = (cancel) => {
    cancelRecordingRef.current = Boolean(cancel);
    try {
      if (recorderRef.current && recorderRef.current.state !== "inactive") {
        recorderRef.current.stop();
        return;
      }
    } catch {
      // ignore
    }
    stopRecordingResources();
  };

  const triggerLoadOlder = async () => {
    if (!hasMore || loadingOlder || messages.length === 0) return;
    if (scrollRef.current) {
      prevScrollHeightRef.current = scrollRef.current.scrollHeight;
    }
    await onLoadOlder();
  };

  return (
    <section
      className="flex flex-col h-full flex-1 min-w-0 bg-slate-50 dark:bg-slate-950 relative"
      onDragEnter={handleDragEnter}
      onDragOver={handleDragOver}
      onDragLeave={handleDragLeave}
      onDrop={handleDrop}
      onPaste={handlePaste}
      onClick={() => {
        setMenuOpen(false);
        setPickerFor(null);
        setEmojiOpen(false);
      }}
    >
      <header className="h-16 px-3 md:px-5 flex items-center justify-between gap-2 bg-white dark:bg-slate-900 border-b border-slate-200 dark:border-slate-800 shrink-0 relative z-20">
        <div className="flex items-center gap-2.5 min-w-0">
          <button
            type="button"
            onClick={onBack}
            className="md:hidden p-2 -ml-1 rounded-lg text-slate-600 dark:text-slate-300 hover:bg-slate-100 dark:hover:bg-slate-800 cursor-pointer"
          >
            <ArrowLeft className="w-5 h-5" />
          </button>
          <Avatar name={peerName} src={peerAvatar} size="sm" online={peerStatus?.isOnline} />
          <div className="min-w-0">
            <div className="flex items-center gap-2">
              <span className="text-sm font-semibold text-slate-900 dark:text-white truncate">{peerName}</span>
              {isSecret && (
                <span className="inline-flex items-center gap-1 rounded-full bg-purple-500/15 border border-purple-500/30 px-2 py-0.5 text-[10px] font-medium text-purple-700 dark:text-purple-300 shrink-0">
                  <Lock className="w-2.5 h-2.5" />
                  Secret
                </span>
              )}
            </div>
            <div
              className={`text-[11px] truncate ${
                statusOnline
                  ? "text-emerald-600 dark:text-emerald-400"
                  : "text-slate-500 dark:text-slate-400"
              }`}
            >
              {statusLine || "Quacky chat"}
            </div>
          </div>
        </div>

        <div className="flex items-center gap-1 shrink-0">
          <button
            type="button"
            onClick={onAudioCall}
            title="Voice Call"
            className="p-2 rounded-lg text-slate-600 dark:text-slate-300 hover:text-emerald-600 dark:hover:text-emerald-400 hover:bg-slate-100 dark:hover:bg-slate-800 transition cursor-pointer"
          >
            <Phone className="w-4 h-4" />
          </button>
          <button
            type="button"
            onClick={onVideoCall}
            title="Video Call"
            className="p-2 rounded-lg text-slate-600 dark:text-slate-300 hover:text-emerald-600 dark:hover:text-emerald-400 hover:bg-slate-100 dark:hover:bg-slate-800 transition cursor-pointer"
          >
            <Video className="w-4 h-4" />
          </button>
          <button
            type="button"
            onClick={onStartTicTacToe}
            title="Play Tic Tac Toe"
            className="p-2 rounded-lg text-slate-600 dark:text-slate-300 hover:text-emerald-600 dark:hover:text-emerald-400 hover:bg-slate-100 dark:hover:bg-slate-800 transition cursor-pointer"
          >
            <Gamepad2 className="w-4 h-4" />
          </button>
          <div className="relative">
            <button
              type="button"
              onClick={(e) => {
                e.stopPropagation();
                setMenuOpen((v) => !v);
              }}
              title="More options"
              className="p-2 rounded-lg text-slate-600 dark:text-slate-300 hover:text-slate-900 dark:hover:text-white hover:bg-slate-100 dark:hover:bg-slate-800 transition cursor-pointer"
            >
              <MoreVertical className="w-4 h-4" />
            </button>
            {menuOpen && (
              <div
                onClick={(e) => e.stopPropagation()}
                className="absolute right-0 top-11 w-48 rounded-xl bg-white dark:bg-slate-900 border border-slate-200 dark:border-slate-700 shadow-2xl py-1.5 z-30"
              >
                <button
                  type="button"
                  onClick={() => {
                    setMenuOpen(false);
                    onToggleSecretMode();
                  }}
                  className="w-full px-3.5 py-2 text-left text-xs text-slate-700 dark:text-slate-200 hover:bg-slate-100 dark:hover:bg-slate-800 flex items-center gap-2 cursor-pointer"
                >
                  <ShieldAlert className="w-3.5 h-3.5 text-purple-500 dark:text-purple-400" />
                  {isSecret ? "Exit Secret Mode" : "Enable Secret Mode"}
                </button>
                <button
                  type="button"
                  onClick={() => {
                    setMenuOpen(false);
                    setConfirmAction({
                      type: "clear",
                      title: "Clear chat history?",
                      description: `Messages in your chat with ${peerName} will be cleared from this view.`,
                      confirmLabel: "Clear Chat",
                    });
                  }}
                  className="w-full px-3.5 py-2 text-left text-xs text-slate-700 dark:text-slate-200 hover:bg-slate-100 dark:hover:bg-slate-800 flex items-center gap-2 cursor-pointer"
                >
                  <Eraser className="w-3.5 h-3.5 text-amber-500 dark:text-amber-400" />
                  Clear Chat
                </button>
                <button
                  type="button"
                  onClick={() => {
                    setMenuOpen(false);
                    setConfirmAction({
                      type: "delete",
                      title: "Delete conversation?",
                      description: `Delete this conversation with ${peerName} from your list?`,
                      confirmLabel: "Delete",
                    });
                  }}
                  className="w-full px-3.5 py-2 text-left text-xs text-rose-600 dark:text-rose-400 hover:bg-slate-100 dark:hover:bg-slate-800 flex items-center gap-2 cursor-pointer"
                >
                  <Trash2 className="w-3.5 h-3.5" />
                  Delete Conversation
                </button>
              </div>
            )}
          </div>
        </div>
      </header>

      {(!browserOnline || !connected) && (
        <div
          className={`px-4 py-1.5 text-xs flex items-center justify-between gap-3 border-b shrink-0 ${
            !browserOnline
              ? "bg-rose-500/10 border-rose-500/20 text-rose-700 dark:text-rose-300"
              : "bg-amber-500/10 border-amber-500/20 text-amber-800 dark:text-amber-200"
          }`}
        >
          <span className="inline-flex items-center gap-2 min-w-0 truncate">
            <WifiOff className="w-3.5 h-3.5 shrink-0" />
            {!browserOnline
              ? "You're offline — waiting for network connection"
              : "Realtime connection paused — polling fallback active"}
          </span>
          {browserOnline && onReconnectWs && (
            <button
              type="button"
              onClick={onReconnectWs}
              className="inline-flex items-center gap-1 font-medium hover:underline shrink-0 cursor-pointer"
            >
              <RefreshCw className="w-3 h-3" />
              Reconnect
            </button>
          )}
        </div>
      )}

      <div
        ref={scrollRef}
        className="flex-1 overflow-y-auto chat-scroll chat-wallpaper px-3 md:px-6 py-4 space-y-1.5"
      >
        {hasMore && (
          <div className="flex justify-center pb-2">
            <button
              type="button"
              disabled={loadingOlder}
              onClick={triggerLoadOlder}
              className="inline-flex items-center gap-1.5 rounded-full bg-white/90 dark:bg-slate-900/90 border border-slate-200 dark:border-slate-700 px-3.5 py-1.5 text-xs font-medium text-slate-700 dark:text-slate-200 hover:bg-white dark:hover:bg-slate-800 shadow-sm transition cursor-pointer disabled:opacity-60"
            >
              {loadingOlder ? (
                <>
                  <Loader2 className="w-3.5 h-3.5 animate-spin" />
                  Loading older…
                </>
              ) : (
                <>
                  <ChevronUp className="w-3.5 h-3.5" />
                  Load older messages
                </>
              )}
            </button>
          </div>
        )}

        {loading && messages.length === 0 ? (
          <div className="text-center text-xs text-slate-500 py-8">Loading messages…</div>
        ) : messages.length === 0 ? (
          <div className="flex justify-center py-10">
            <span className="rounded-xl bg-white/90 dark:bg-slate-900/90 border border-slate-200 dark:border-slate-800 px-4 py-2 text-xs text-slate-500 dark:text-slate-400">
              No messages yet. Say hello!
            </span>
          </div>
        ) : (
          messages.map((m, idx) => {
            const isMine = user && String(m.sender_id) === String(user.id);
            const prev = messages[idx - 1];
            const dayKey = getDateDividerKey(m.created_at);
            const prevDayKey = prev ? getDateDividerKey(prev.created_at) : "";
            const showDateDivider = Boolean(dayKey && dayKey !== prevDayKey);
            const showUnreadDivider =
              Boolean(unreadDivider?.firstId) && String(m.id) === String(unreadDivider.firstId);
            const grouped =
              prev &&
              !showDateDivider &&
              !showUnreadDivider &&
              String(prev.sender_id) === String(m.sender_id);

            const parsed = parseReplyEnvelope(m.message_text);
            const safeMedia = !m.is_deleted_for_everyone ? isSafeMediaUrl(m.media_url) : null;
            const specialCard =
              parsed.body && !m.is_deleted_for_everyone ? (
                <SpecialBubbleCard body={parsed.body} onOpenTicTacToe={onOpenTicTacToe} />
              ) : null;
            const isSpecialMatch =
              parsed.body &&
              (parsed.body.trim().startsWith("[game:") ||
                parsed.body.trim().startsWith("[game_end:") ||
                parsed.body.trim().startsWith("[contact|")) &&
              parsed.body.trim().endsWith("]");
            const hideAutoCaption = isAutoMediaPlaceholder(parsed.body, safeMedia);
            const isAudio =
              safeMedia &&
              (m.media_type === "audio" ||
                /\.(?:mp3|wav|ogg|m4a|aac|opus|flac|webm)(?:$|\?)/i.test(safeMedia));
            const isSelected = String(selectedMsgId) === String(m.id);

            return (
              <React.Fragment key={m.id}>
                {showDateDivider && (
                  <div className="flex justify-center py-2.5">
                    <span className="rounded-full bg-white/90 dark:bg-slate-900/90 border border-slate-200 dark:border-slate-800 px-3 py-1 text-[11px] font-medium text-slate-600 dark:text-slate-300 shadow-sm">
                      {formatDateDivider(m.created_at)}
                    </span>
                  </div>
                )}

                {showUnreadDivider && (
                  <div className="flex items-center gap-3 py-2">
                    <div className="flex-1 h-px bg-emerald-500/40" />
                    <span className="rounded-full bg-emerald-500/15 border border-emerald-500/30 px-3 py-0.5 text-[11px] font-semibold text-emerald-700 dark:text-emerald-300">
                      {unreadDivider.count} unread message{unreadDivider.count > 1 ? "s" : ""}
                    </span>
                    <div className="flex-1 h-px bg-emerald-500/40" />
                  </div>
                )}

                <div
                  className={`flex flex-col ${isMine ? "items-end" : "items-start"} ${
                    grouped ? "mt-0.5" : "mt-3"
                  }`}
                >
                  <div className="relative group max-w-[84%] md:max-w-[68%]">
                    <div
                      onClick={(e) => {
                        if (m.status !== "pending" && !m.is_deleted_for_everyone) {
                          e.stopPropagation();
                          setSelectedMsgId((cur) => (String(cur) === String(m.id) ? null : m.id));
                        }
                      }}
                      className={`rounded-2xl px-3.5 py-2 shadow-sm text-sm leading-relaxed break-words ${
                        isMine
                          ? "bg-emerald-600 dark:bg-emerald-700 text-white rounded-tr-md"
                          : "bg-white dark:bg-slate-800 text-slate-900 dark:text-slate-100 border border-slate-200/70 dark:border-transparent rounded-tl-md"
                      } ${m.status === "pending" ? "opacity-80" : ""}`}
                    >
                      {parsed.quoted && !m.is_deleted_for_everyone && (
                        <div
                          className={`mb-1.5 rounded-lg border-l-2 border-emerald-400 px-2.5 py-1 text-xs ${
                            isMine ? "bg-black/20" : "bg-slate-100 dark:bg-black/25"
                          }`}
                        >
                          <div
                            className={`font-semibold truncate ${
                              isMine ? "text-emerald-100" : "text-emerald-600 dark:text-emerald-300"
                            }`}
                          >
                            {parsed.quoted.sender}
                          </div>
                          <div className="opacity-80 truncate">{parsed.quoted.snippet || "Attachment"}</div>
                        </div>
                      )}

                      {safeMedia &&
                        (m.media_type === "image" ? (
                          <button
                            type="button"
                            onClick={(e) => {
                              e.stopPropagation();
                              setLightboxItem({
                                src: safeMedia,
                                title: m.file_name || "Photo",
                                caption: hideAutoCaption ? "" : parsed.body,
                                timestamp: m.created_at,
                              });
                            }}
                            className="block mb-1.5 cursor-zoom-in text-left"
                          >
                            <img
                              src={safeMedia}
                              alt={m.file_name || "Photo"}
                              loading="lazy"
                              className="rounded-xl max-h-64 object-cover"
                            />
                          </button>
                        ) : m.media_type === "video" ? (
                          <video
                            src={safeMedia}
                            controls
                            onClick={(e) => e.stopPropagation()}
                            className="rounded-xl max-h-64 mb-1.5 w-full bg-black"
                          />
                        ) : isAudio ? (
                          <AudioNotePlayer
                            src={safeMedia}
                            fileName={m.file_name}
                            isMine={isMine}
                          />
                        ) : (
                          <a
                            href={safeMedia}
                            target="_blank"
                            rel="noopener noreferrer"
                            onClick={(e) => e.stopPropagation()}
                            className={`flex items-center gap-2 rounded-lg px-2.5 py-2 mb-1.5 transition ${
                              isMine
                                ? "bg-black/20 hover:bg-black/30"
                                : "bg-slate-100 dark:bg-black/20 hover:bg-slate-200 dark:hover:bg-black/30"
                            }`}
                          >
                            <FileText className="w-4 h-4 shrink-0" />
                            <span className="truncate text-xs">{m.file_name || "Download attachment"}</span>
                          </a>
                        ))}

                      {isSpecialMatch && !m.is_deleted_for_everyone
                        ? specialCard
                        : !hideAutoCaption &&
                          parsed.body && <span className="whitespace-pre-wrap">{parsed.body}</span>}

                      <div
                        className={`mt-1 flex items-center justify-end gap-1 text-[10px] ${
                          isMine ? "text-emerald-100/80" : "text-slate-400"
                        }`}
                      >
                        <span>{formatTime(m.created_at)}</span>
                        {isMine && <TickIcon status={m.status || "sent"} />}
                      </div>
                    </div>

                    {m.reaction && !m.is_deleted_for_everyone && (
                      <button
                        type="button"
                        onClick={(e) => {
                          e.stopPropagation();
                          onReact(m.id, "");
                        }}
                        title="Remove reaction"
                        className={`absolute -bottom-2.5 ${
                          isMine ? "left-2" : "right-2"
                        } rounded-full bg-white dark:bg-slate-900 border border-slate-200 dark:border-slate-700 px-1.5 py-0.5 text-xs shadow cursor-pointer`}
                      >
                        {m.reaction}
                      </button>
                    )}

                    {m.status !== "pending" && !m.is_deleted_for_everyone && (
                      <div
                        className={`${
                          isSelected ? "flex" : "hidden group-hover:flex"
                        } items-center gap-1 mt-1 ${isMine ? "justify-end" : "justify-start"}`}
                      >
                        <button
                          type="button"
                          onClick={(e) => {
                            e.stopPropagation();
                            onSetReply({
                              id: m.id,
                              senderName: isMine ? user.name || "You" : peerName,
                              snippet: summarizeMessageText(m.message_text),
                              mediaUrl: safeMedia || "",
                            });
                            setSelectedMsgId(null);
                            inputRef.current?.focus();
                          }}
                          title="Reply"
                          className="w-7 h-7 rounded-full bg-white dark:bg-slate-800 border border-slate-200 dark:border-slate-700 text-slate-600 dark:text-slate-300 hover:text-slate-900 dark:hover:text-white flex items-center justify-center shadow-sm transition cursor-pointer"
                        >
                          <Reply className="w-3.5 h-3.5" />
                        </button>
                        <button
                          type="button"
                          onClick={(e) => {
                            e.stopPropagation();
                            setPickerFor(String(pickerFor) === String(m.id) ? null : m.id);
                          }}
                          title="React"
                          className="w-7 h-7 rounded-full bg-white dark:bg-slate-800 border border-slate-200 dark:border-slate-700 text-xs flex items-center justify-center shadow-sm transition cursor-pointer"
                        >
                          😊
                        </button>
                        <button
                          type="button"
                          onClick={async (e) => {
                            e.stopPropagation();
                            const ok = await copyTextToClipboard(parsed.body || safeMedia || "");
                            setSelectedMsgId(null);
                            onToast?.(ok ? "Copied to clipboard" : "Nothing to copy");
                          }}
                          title="Copy"
                          className="w-7 h-7 rounded-full bg-white dark:bg-slate-800 border border-slate-200 dark:border-slate-700 text-slate-600 dark:text-slate-300 hover:text-slate-900 dark:hover:text-white flex items-center justify-center shadow-sm transition cursor-pointer"
                        >
                          <Copy className="w-3.5 h-3.5" />
                        </button>
                        <button
                          type="button"
                          onClick={(e) => {
                            e.stopPropagation();
                            setSelectedMsgId(null);
                            setForwardTarget(m);
                          }}
                          title="Forward"
                          className="w-7 h-7 rounded-full bg-white dark:bg-slate-800 border border-slate-200 dark:border-slate-700 text-slate-600 dark:text-slate-300 hover:text-emerald-600 dark:hover:text-emerald-400 flex items-center justify-center shadow-sm transition cursor-pointer"
                        >
                          <Forward className="w-3.5 h-3.5" />
                        </button>
                        <button
                          type="button"
                          onClick={(e) => {
                            e.stopPropagation();
                            setSelectedMsgId(null);
                            setDeleteTarget({ message: m, isMine });
                          }}
                          title="Delete"
                          className="w-7 h-7 rounded-full bg-white dark:bg-slate-800 border border-slate-200 dark:border-slate-700 text-slate-600 dark:text-slate-300 hover:text-rose-500 dark:hover:text-rose-400 flex items-center justify-center shadow-sm transition cursor-pointer"
                        >
                          <Trash2 className="w-3.5 h-3.5" />
                        </button>
                      </div>
                    )}

                    {String(pickerFor) === String(m.id) && !m.is_deleted_for_everyone && (
                      <div
                        onClick={(e) => e.stopPropagation()}
                        className={`absolute -top-11 ${
                          isMine ? "right-0" : "left-0"
                        } z-20 flex items-center gap-1 rounded-full bg-white dark:bg-slate-900 border border-slate-200 dark:border-slate-700 px-2 py-1 shadow-xl`}
                      >
                        {REACTIONS.map((emoji) => (
                          <button
                            key={emoji}
                            type="button"
                            onClick={() => {
                              setPickerFor(null);
                              setSelectedMsgId(null);
                              onReact(m.id, m.reaction === emoji ? "" : emoji);
                            }}
                            className="w-7 h-7 rounded-full hover:bg-slate-100 dark:hover:bg-slate-800 text-base transition cursor-pointer"
                          >
                            {emoji}
                          </button>
                        ))}
                      </div>
                    )}
                  </div>
                </div>
              </React.Fragment>
            );
          })
        )}
        <div ref={bottomRef} />
      </div>

      {replyTo && (
        <div className="px-4 py-2 bg-white dark:bg-slate-900 border-t border-slate-200 dark:border-slate-800 flex items-center justify-between gap-3">
          <div className="min-w-0 border-l-2 border-emerald-500 pl-2.5">
            <div className="text-[11px] font-semibold text-emerald-600 dark:text-emerald-400 truncate">
              Replying to {replyTo.senderName}
            </div>
            <div className="text-xs text-slate-500 dark:text-slate-400 truncate">{replyTo.snippet}</div>
          </div>
          <button
            type="button"
            onClick={() => onSetReply(null)}
            className="p-1.5 rounded-lg text-slate-500 hover:text-slate-900 dark:text-slate-400 dark:hover:text-white hover:bg-slate-100 dark:hover:bg-slate-800 cursor-pointer"
          >
            <X className="w-4 h-4" />
          </button>
        </div>
      )}

      <div className="relative bg-white dark:bg-slate-900 border-t border-slate-200 dark:border-slate-800 shrink-0">
        {emojiOpen && <EmojiPickerPopover onSelect={insertEmoji} />}

        {recording ? (
          <div className="px-3 md:px-5 py-3 flex items-center justify-between gap-3">
            <div className="flex items-center gap-2.5 text-sm font-medium text-rose-600 dark:text-rose-400">
              <span className="w-2.5 h-2.5 rounded-full bg-rose-500 animate-pulse" />
              <span>Recording voice note… {formatDuration(recordSec)}</span>
            </div>
            <div className="flex items-center gap-2">
              <button
                type="button"
                onClick={() => finishVoiceRecording(true)}
                title="Cancel recording"
                className="p-2.5 rounded-full text-slate-500 hover:text-rose-500 hover:bg-slate-100 dark:hover:bg-slate-800 transition cursor-pointer"
              >
                <Trash2 className="w-5 h-5" />
              </button>
              <button
                type="button"
                onClick={() => finishVoiceRecording(false)}
                title="Send voice note"
                className="p-2.5 rounded-full bg-emerald-600 hover:bg-emerald-500 text-white transition cursor-pointer"
              >
                <Send className="w-5 h-5" />
              </button>
            </div>
          </div>
        ) : (
          <form onSubmit={handleSubmit} className="px-3 md:px-5 py-3 flex items-center gap-1.5 sm:gap-2">
            <input ref={fileRef} type="file" className="hidden" onChange={handleFileChange} />
            <button
              type="button"
              onClick={(e) => {
                e.stopPropagation();
                setEmojiOpen((v) => !v);
              }}
              title="Emoji picker"
              className={`p-2.5 rounded-full transition cursor-pointer ${
                emojiOpen
                  ? "text-emerald-600 dark:text-emerald-400 bg-slate-100 dark:bg-slate-800"
                  : "text-slate-500 dark:text-slate-400 hover:text-slate-900 dark:hover:text-white hover:bg-slate-100 dark:hover:bg-slate-800"
              }`}
            >
              <Smile className="w-5 h-5" />
            </button>
            <button
              type="button"
              disabled={uploading}
              onClick={() => fileRef.current?.click()}
              title="Attach file"
              className="p-2.5 rounded-full text-slate-500 dark:text-slate-400 hover:text-slate-900 dark:hover:text-white hover:bg-slate-100 dark:hover:bg-slate-800 disabled:opacity-50 transition cursor-pointer"
            >
              <Paperclip className="w-5 h-5" />
            </button>
            <input
              ref={inputRef}
              type="text"
              value={text}
              onChange={(e) => {
                setText(e.target.value);
                onTyping?.();
              }}
              placeholder={uploading ? "Uploading attachment…" : "Type a message (or paste/drop file)"}
              className="flex-1 rounded-full bg-slate-100 dark:bg-slate-950 border border-slate-200 dark:border-slate-800 focus:border-emerald-500/70 focus:outline-none px-4 py-2.5 text-sm text-slate-900 dark:text-white placeholder:text-slate-400 dark:placeholder:text-slate-500 transition"
            />
            {text.trim() ? (
              <button
                type="submit"
                disabled={uploading}
                className="p-2.5 rounded-full bg-emerald-600 hover:bg-emerald-500 disabled:opacity-40 text-white transition cursor-pointer"
                title="Send"
              >
                <Send className="w-5 h-5" />
              </button>
            ) : (
              <button
                type="button"
                disabled={uploading}
                onClick={startVoiceRecording}
                className="p-2.5 rounded-full bg-emerald-600 hover:bg-emerald-500 disabled:opacity-40 text-white transition cursor-pointer"
                title="Record voice note"
              >
                <Mic className="w-5 h-5" />
              </button>
            )}
          </form>
        )}
      </div>

      {dragActive && (
        <div className="absolute inset-0 z-40 bg-emerald-950/80 backdrop-blur-xs border-2 border-dashed border-emerald-400 flex flex-col items-center justify-center text-white pointer-events-none">
          <div className="w-14 h-14 rounded-2xl bg-emerald-500/20 flex items-center justify-center mb-3">
            <Upload className="w-7 h-7 text-emerald-300" />
          </div>
          <div className="text-base font-semibold">Drop file to attach</div>
          <div className="text-xs text-emerald-200 mt-1">You can preview and add a caption before sending</div>
        </div>
      )}

      <ImageLightboxModal item={lightboxItem} onClose={() => setLightboxItem(null)} />
      <AttachmentPreviewModal
        draft={attachmentDraft}
        onCancel={() => setAttachmentDraft(null)}
        onSend={handleSendAttachment}
      />
      <DeleteMessageModal
        target={deleteTarget}
        onCancel={() => setDeleteTarget(null)}
        onConfirm={async (msgId, deleteType) => {
          setDeleteTarget(null);
          await onDeleteMessage(msgId, deleteType);
        }}
      />
      <ForwardMessageModal
        message={forwardTarget}
        conversations={conversations}
        onCancel={() => setForwardTarget(null)}
        onForward={async (msg, conv) => {
          await onForwardMessage(msg, conv);
          setForwardTarget(null);
        }}
      />
      <ConfirmActionModal
        state={confirmAction}
        onCancel={() => setConfirmAction(null)}
        onConfirm={async () => {
          const act = confirmAction;
          setConfirmAction(null);
          if (act?.type === "clear") await onClearChat();
          else if (act?.type === "delete") await onDeleteConversation();
        }}
      />
    </section>
  );
}
