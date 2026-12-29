import React, { useEffect, useRef, useState } from "react";
import {
  ArrowLeft,
  Eraser,
  FileText,
  Gamepad2,
  Lock,
  MoreVertical,
  Paperclip,
  Phone,
  Reply,
  Send,
  ShieldAlert,
  Trash2,
  User,
  Video,
  X,
} from "lucide-react";
import Avatar from "./Avatar.jsx";
import TickIcon from "./TickIcon.jsx";
import {
  formatTime,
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
        <div className="rounded-xl bg-black/25 border border-white/10 p-3 min-w-[210px] space-y-2">
          <div className="flex items-center gap-2 text-sm font-semibold text-white">
            <Gamepad2 className="w-4 h-4 text-emerald-400" />
            Tic Tac Toe
          </div>
          <div className="text-xs text-slate-300">{hName} invited you to a live match</div>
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
      <div className="rounded-xl bg-black/25 border border-white/10 p-3 min-w-[200px] space-y-1">
        <div className="flex items-center gap-2 text-sm font-semibold text-white">
          <Gamepad2 className="w-4 h-4 text-emerald-400" />
          {label}
        </div>
        <div className="text-xs text-slate-300">{hName} sent a game invite (open in Android app)</div>
      </div>
    );
  }
  if (clean.startsWith("[game_end:") && clean.endsWith("]")) {
    const p = clean.slice(10, -1).split("|");
    return (
      <div className="rounded-xl bg-black/25 border border-white/10 p-3 min-w-[200px] space-y-1">
        <div className="text-sm font-semibold text-white">
          {p[0] === "tictactoe" ? "Tic Tac Toe" : p[0] || "Game"} Finished
        </div>
        <div className="text-xs text-slate-300">{p[2] || "Match completed"}</div>
      </div>
    );
  }
  if (clean.startsWith("[contact|") && clean.endsWith("]")) {
    const p = clean.slice(9, -1).split("|");
    return (
      <div className="rounded-xl bg-black/25 border border-white/10 p-3 min-w-[200px] flex items-center gap-2.5">
        <div className="w-8 h-8 rounded-full bg-slate-700 flex items-center justify-center shrink-0">
          <User className="w-4 h-4 text-emerald-300" />
        </div>
        <div className="min-w-0">
          <div className="text-sm font-semibold text-white truncate">{p[1] || "Contact"}</div>
          <div className="text-xs text-slate-300 truncate">{p[2] || ""}</div>
        </div>
      </div>
    );
  }
  return null;
}

export default function ChatThread({
  user,
  conversation,
  messages,
  loading,
  peerStatus,
  replyTo,
  onSetReply,
  onBack,
  onSend,
  onTyping,
  onUploadFile,
  onReact,
  onDeleteMessage,
  onAudioCall,
  onVideoCall,
  onStartTicTacToe,
  onOpenTicTacToe,
  onToggleSecretMode,
  onClearChat,
  onDeleteConversation,
}) {
  const [text, setText] = useState("");
  const [uploading, setUploading] = useState(false);
  const [pickerFor, setPickerFor] = useState(null);
  const [menuOpen, setMenuOpen] = useState(false);
  const bottomRef = useRef(null);
  const fileRef = useRef(null);
  const inputRef = useRef(null);

  const peerName =
    conversation?.other_user_name ||
    conversation?.peer_name ||
    conversation?.other_user_phone ||
    conversation?.peer_phone ||
    "Chat";
  const peerAvatar = conversation?.other_user_avatar || conversation?.peer_avatar || "";
  const isSecret = Boolean(conversation?.is_secret_mode);

  useEffect(() => {
    bottomRef.current?.scrollIntoView({ behavior: "smooth" });
  }, [messages.length, peerStatus?.isTyping]);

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
    await onSend(trimmed);
  };

  const handleFileChange = async (e) => {
    const file = e.target.files?.[0];
    e.target.value = "";
    if (!file) return;
    setUploading(true);
    try {
      await onUploadFile(file);
    } finally {
      setUploading(false);
    }
  };

  return (
    <section
      className="flex flex-col h-full flex-1 min-w-0 bg-slate-950"
      onClick={() => {
        setMenuOpen(false);
        setPickerFor(null);
      }}
    >
      <header className="h-16 px-3 md:px-5 flex items-center justify-between gap-2 bg-slate-900 border-b border-slate-800 shrink-0 relative z-20">
        <div className="flex items-center gap-2.5 min-w-0">
          <button
            type="button"
            onClick={onBack}
            className="md:hidden p-2 -ml-1 rounded-lg text-slate-300 hover:bg-slate-800 cursor-pointer"
          >
            <ArrowLeft className="w-5 h-5" />
          </button>
          <Avatar name={peerName} src={peerAvatar} size="sm" online={peerStatus?.isOnline} />
          <div className="min-w-0">
            <div className="flex items-center gap-2">
              <span className="text-sm font-semibold text-white truncate">{peerName}</span>
              {isSecret && (
                <span className="inline-flex items-center gap-1 rounded-full bg-purple-500/20 border border-purple-500/30 px-2 py-0.5 text-[10px] font-medium text-purple-300 shrink-0">
                  <Lock className="w-2.5 h-2.5" />
                  Secret
                </span>
              )}
            </div>
            <div className={`text-[11px] truncate ${statusOnline ? "text-emerald-400" : "text-slate-400"}`}>
              {statusLine || "Quacky chat"}
            </div>
          </div>
        </div>

        <div className="flex items-center gap-1 shrink-0">
          <button
            type="button"
            onClick={onAudioCall}
            title="Voice Call"
            className="p-2 rounded-lg text-slate-300 hover:text-emerald-400 hover:bg-slate-800 transition cursor-pointer"
          >
            <Phone className="w-4 h-4" />
          </button>
          <button
            type="button"
            onClick={onVideoCall}
            title="Video Call"
            className="p-2 rounded-lg text-slate-300 hover:text-emerald-400 hover:bg-slate-800 transition cursor-pointer"
          >
            <Video className="w-4 h-4" />
          </button>
          <button
            type="button"
            onClick={onStartTicTacToe}
            title="Play Tic Tac Toe"
            className="p-2 rounded-lg text-slate-300 hover:text-emerald-400 hover:bg-slate-800 transition cursor-pointer"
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
              className="p-2 rounded-lg text-slate-300 hover:text-white hover:bg-slate-800 transition cursor-pointer"
            >
              <MoreVertical className="w-4 h-4" />
            </button>
            {menuOpen && (
              <div
                onClick={(e) => e.stopPropagation()}
                className="absolute right-0 top-11 w-48 rounded-xl bg-slate-900 border border-slate-700 shadow-2xl py-1.5 z-30"
              >
                <button
                  type="button"
                  onClick={() => {
                    setMenuOpen(false);
                    onToggleSecretMode();
                  }}
                  className="w-full px-3.5 py-2 text-left text-xs text-slate-200 hover:bg-slate-800 flex items-center gap-2 cursor-pointer"
                >
                  <ShieldAlert className="w-3.5 h-3.5 text-purple-400" />
                  {isSecret ? "Exit Secret Mode" : "Enable Secret Mode"}
                </button>
                <button
                  type="button"
                  onClick={() => {
                    setMenuOpen(false);
                    onClearChat();
                  }}
                  className="w-full px-3.5 py-2 text-left text-xs text-slate-200 hover:bg-slate-800 flex items-center gap-2 cursor-pointer"
                >
                  <Eraser className="w-3.5 h-3.5 text-amber-400" />
                  Clear Chat
                </button>
                <button
                  type="button"
                  onClick={() => {
                    setMenuOpen(false);
                    onDeleteConversation();
                  }}
                  className="w-full px-3.5 py-2 text-left text-xs text-rose-400 hover:bg-slate-800 flex items-center gap-2 cursor-pointer"
                >
                  <Trash2 className="w-3.5 h-3.5" />
                  Delete Conversation
                </button>
              </div>
            )}
          </div>
        </div>
      </header>

      <div className="flex-1 overflow-y-auto chat-scroll chat-wallpaper px-3 md:px-6 py-4 space-y-1.5">
        {loading && messages.length === 0 ? (
          <div className="text-center text-xs text-slate-500 py-8">Loading messages…</div>
        ) : messages.length === 0 ? (
          <div className="flex justify-center py-10">
            <span className="rounded-xl bg-slate-900/90 border border-slate-800 px-4 py-2 text-xs text-slate-400">
              No messages yet. Say hello!
            </span>
          </div>
        ) : (
          messages.map((m, idx) => {
            const isMine = user && String(m.sender_id) === String(user.id);
            const prev = messages[idx - 1];
            const grouped = prev && String(prev.sender_id) === String(m.sender_id);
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

            return (
              <div
                key={m.id}
                className={`flex flex-col ${isMine ? "items-end" : "items-start"} ${
                  grouped ? "mt-0.5" : "mt-3"
                }`}
              >
                <div className="relative group max-w-[84%] md:max-w-[68%]">
                  <div
                    className={`rounded-2xl px-3.5 py-2 shadow-sm text-sm leading-relaxed break-words ${
                      isMine
                        ? "bg-emerald-700 text-white rounded-tr-md"
                        : "bg-slate-800 text-slate-100 rounded-tl-md"
                    } ${m.status === "pending" ? "opacity-80" : ""}`}
                  >
                    {parsed.quoted && !m.is_deleted_for_everyone && (
                      <div className="mb-1.5 rounded-lg bg-black/25 border-l-2 border-emerald-400 px-2.5 py-1 text-xs">
                        <div className="font-semibold text-emerald-300 truncate">{parsed.quoted.sender}</div>
                        <div className="text-slate-300 truncate">{parsed.quoted.snippet || "Attachment"}</div>
                      </div>
                    )}

                    {safeMedia && (
                      m.media_type === "image" ? (
                        <a href={safeMedia} target="_blank" rel="noopener noreferrer" className="block mb-1.5">
                          <img
                            src={safeMedia}
                            alt={m.file_name || "Photo"}
                            loading="lazy"
                            className="rounded-xl max-h-64 object-cover"
                          />
                        </a>
                      ) : m.media_type === "video" ? (
                        <video
                          src={safeMedia}
                          controls
                          className="rounded-xl max-h-64 mb-1.5 w-full bg-black"
                        />
                      ) : (m.media_type === "audio" || /\.(?:mp3|wav|ogg|m4a|aac|opus|flac)(?:$|\?)/i.test(safeMedia)) ? (
                        <div className="mb-1.5 min-w-[210px] max-w-full">
                          <audio
                            src={safeMedia}
                            controls
                            preload="metadata"
                            className="w-full max-w-[260px] h-9"
                          />
                          {m.file_name && (
                            <div className="text-[11px] opacity-80 truncate mt-1">{m.file_name}</div>
                          )}
                        </div>
                      ) : (
                        <a
                          href={safeMedia}
                          target="_blank"
                          rel="noopener noreferrer"
                          className="flex items-center gap-2 rounded-lg bg-black/20 px-2.5 py-2 mb-1.5 hover:bg-black/30 transition"
                        >
                          <FileText className="w-4 h-4 shrink-0" />
                          <span className="truncate text-xs">{m.file_name || "Download attachment"}</span>
                        </a>
                      )
                    )}

                    {isSpecialMatch && !m.is_deleted_for_everyone
                      ? specialCard
                      : parsed.body && <span className="whitespace-pre-wrap">{parsed.body}</span>}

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
                      } rounded-full bg-slate-900 border border-slate-700 px-1.5 py-0.5 text-xs shadow cursor-pointer`}
                    >
                      {m.reaction}
                    </button>
                  )}

                  {m.status !== "pending" && !m.is_deleted_for_everyone && (
                    <div
                      className={`hidden group-hover:flex items-center gap-1 absolute top-1 ${
                        isMine ? "-left-[94px]" : "-right-[94px]"
                      }`}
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
                          inputRef.current?.focus();
                        }}
                        title="Reply"
                        className="w-7 h-7 rounded-full bg-slate-800 border border-slate-700 text-slate-300 hover:text-white hover:bg-slate-700 flex items-center justify-center transition cursor-pointer"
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
                        className="w-7 h-7 rounded-full bg-slate-800 border border-slate-700 text-xs hover:bg-slate-700 transition cursor-pointer"
                      >
                        😊
                      </button>
                      <button
                        type="button"
                        onClick={(e) => {
                          e.stopPropagation();
                          onDeleteMessage(m.id, isMine ? "for_everyone" : "for_me");
                        }}
                        title="Delete"
                        className="w-7 h-7 rounded-full bg-slate-800 border border-slate-700 text-slate-300 hover:text-rose-400 hover:bg-slate-700 flex items-center justify-center transition cursor-pointer"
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
                      } z-20 flex items-center gap-1 rounded-full bg-slate-900 border border-slate-700 px-2 py-1 shadow-xl`}
                    >
                      {REACTIONS.map((emoji) => (
                        <button
                          key={emoji}
                          type="button"
                          onClick={() => {
                            setPickerFor(null);
                            onReact(m.id, m.reaction === emoji ? "" : emoji);
                          }}
                          className="w-7 h-7 rounded-full hover:bg-slate-800 text-base transition cursor-pointer"
                        >
                          {emoji}
                        </button>
                      ))}
                    </div>
                  )}
                </div>
              </div>
            );
          })
        )}
        <div ref={bottomRef} />
      </div>

      {replyTo && (
        <div className="px-4 py-2 bg-slate-900 border-t border-slate-800 flex items-center justify-between gap-3">
          <div className="min-w-0 border-l-2 border-emerald-500 pl-2.5">
            <div className="text-[11px] font-semibold text-emerald-400 truncate">
              Replying to {replyTo.senderName}
            </div>
            <div className="text-xs text-slate-400 truncate">{replyTo.snippet}</div>
          </div>
          <button
            type="button"
            onClick={() => onSetReply(null)}
            className="p-1.5 rounded-lg text-slate-400 hover:text-white hover:bg-slate-800 cursor-pointer"
          >
            <X className="w-4 h-4" />
          </button>
        </div>
      )}

      <form
        onSubmit={handleSubmit}
        className="px-3 md:px-5 py-3 bg-slate-900 border-t border-slate-800 flex items-center gap-2 shrink-0"
      >
        <input ref={fileRef} type="file" className="hidden" onChange={handleFileChange} />
        <button
          type="button"
          disabled={uploading}
          onClick={() => fileRef.current?.click()}
          title="Attach file"
          className="p-2.5 rounded-full text-slate-400 hover:text-white hover:bg-slate-800 disabled:opacity-50 transition cursor-pointer"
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
          placeholder={uploading ? "Uploading attachment…" : "Type a message"}
          className="flex-1 rounded-full bg-slate-950 border border-slate-800 focus:border-emerald-500/70 focus:outline-none px-4 py-2.5 text-sm text-white placeholder:text-slate-500 transition"
        />
        <button
          type="submit"
          disabled={!text.trim() || uploading}
          className="p-2.5 rounded-full bg-emerald-600 hover:bg-emerald-500 disabled:opacity-40 text-white transition cursor-pointer"
          title="Send"
        >
          <Send className="w-5 h-5" />
        </button>
      </form>
    </section>
  );
}
