import React, { useEffect, useRef, useState } from "react";
import { ArrowLeft, Paperclip, Send, Trash2, Lock, FileText } from "lucide-react";
import Avatar from "./Avatar.jsx";
import TickIcon from "./TickIcon.jsx";
import { formatTime } from "../lib/api.js";

const REACTIONS = ["👍", "❤️", "😂", "😮", "😢", "🙏"];

export default function ChatThread({
  user,
  conversation,
  messages,
  loading,
  onBack,
  onSend,
  onUploadFile,
  onReact,
  onDeleteMessage,
  peerTyping,
}) {
  const [text, setText] = useState("");
  const [uploading, setUploading] = useState(false);
  const [pickerFor, setPickerFor] = useState(null);
  const bottomRef = useRef(null);
  const fileRef = useRef(null);

  const peerName =
    conversation?.peer_name || conversation?.other_user_name || conversation?.peer_phone || "Chat";
  const peerAvatar = conversation?.peer_avatar || conversation?.other_user_avatar || "";

  useEffect(() => {
    bottomRef.current?.scrollIntoView({ behavior: "smooth" });
  }, [messages.length, peerTyping]);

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
    <section className="flex flex-col h-full flex-1 min-w-0 bg-slate-950">
      <header className="h-16 px-3 md:px-5 flex items-center justify-between gap-3 bg-slate-900 border-b border-slate-800 shrink-0">
        <div className="flex items-center gap-3 min-w-0">
          <button
            type="button"
            onClick={onBack}
            className="md:hidden p-2 -ml-1 rounded-lg text-slate-300 hover:bg-slate-800 cursor-pointer"
          >
            <ArrowLeft className="w-5 h-5" />
          </button>
          <Avatar name={peerName} src={peerAvatar} size="sm" />
          <div className="min-w-0">
            <div className="text-sm font-semibold text-white truncate">{peerName}</div>
            <div className="text-[11px] text-emerald-400 truncate">
              {peerTyping ? "typing…" : conversation?.peer_phone || "Quacky chat"}
            </div>
          </div>
        </div>
        <div className="hidden sm:flex items-center gap-1.5 text-[11px] text-slate-500">
          <Lock className="w-3.5 h-3.5" />
          Secured session
        </div>
      </header>

      <div
        className="flex-1 overflow-y-auto chat-scroll chat-wallpaper px-3 md:px-6 py-4 space-y-2"
        onClick={() => setPickerFor(null)}
      >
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
            const isMine = m.sender_id === user?.id;
            const prev = messages[idx - 1];
            const grouped = prev && prev.sender_id === m.sender_id;
            const isImage =
              m.media_url &&
              (m.media_type === "image" || /\.(png|jpe?g|gif|webp)$/i.test(m.media_url));

            return (
              <div
                key={m.id}
                className={`flex flex-col ${isMine ? "items-end" : "items-start"} ${
                  grouped ? "mt-0.5" : "mt-3"
                }`}
              >
                <div className="relative group max-w-[82%] md:max-w-[68%]">
                  <div
                    className={`rounded-2xl px-3.5 py-2 shadow-sm text-sm leading-relaxed break-words ${
                      isMine
                        ? "bg-emerald-700 text-white rounded-tr-md"
                        : "bg-slate-800 text-slate-100 rounded-tl-md"
                    } ${m.status === "pending" ? "opacity-80" : ""}`}
                  >
                    {isImage && (
                      <a href={m.media_url} target="_blank" rel="noreferrer" className="block mb-1.5">
                        <img
                          src={m.media_url}
                          alt={m.file_name || "Image"}
                          loading="lazy"
                          className="rounded-xl max-h-64 object-cover"
                        />
                      </a>
                    )}
                    {!isImage && m.media_url && (
                      <a
                        href={m.media_url}
                        target="_blank"
                        rel="noreferrer"
                        className="flex items-center gap-2 rounded-lg bg-black/20 px-2.5 py-2 mb-1.5 hover:bg-black/30 transition"
                      >
                        <FileText className="w-4 h-4 shrink-0" />
                        <span className="truncate text-xs">{m.file_name || "Attachment"}</span>
                      </a>
                    )}
                    {m.message_text && (
                      <span className="whitespace-pre-wrap">{m.message_text}</span>
                    )}
                    <div
                      className={`mt-1 flex items-center justify-end gap-1 text-[10px] ${
                        isMine ? "text-emerald-100/80" : "text-slate-400"
                      }`}
                    >
                      <span>{formatTime(m.created_at)}</span>
                      {isMine && <TickIcon status={m.status || "sent"} />}
                    </div>
                  </div>

                  {m.reaction && (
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

                  {m.status !== "pending" && (
                    <div
                      className={`hidden group-hover:flex items-center gap-1 absolute top-1 ${
                        isMine ? "-left-16" : "-right-10"
                      }`}
                    >
                      <button
                        type="button"
                        onClick={(e) => {
                          e.stopPropagation();
                          setPickerFor(pickerFor === m.id ? null : m.id);
                        }}
                        title="React"
                        className="w-7 h-7 rounded-full bg-slate-800 border border-slate-700 text-xs hover:bg-slate-700 transition cursor-pointer"
                      >
                        😊
                      </button>
                      {isMine && (
                        <button
                          type="button"
                          onClick={(e) => {
                            e.stopPropagation();
                            onDeleteMessage(m.id);
                          }}
                          title="Delete"
                          className="w-7 h-7 rounded-full bg-slate-800 border border-slate-700 text-slate-300 hover:text-rose-400 hover:bg-slate-700 flex items-center justify-center transition cursor-pointer"
                        >
                          <Trash2 className="w-3.5 h-3.5" />
                        </button>
                      )}
                    </div>
                  )}

                  {pickerFor === m.id && (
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
                            onReact(m.id, emoji);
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

      <form
        onSubmit={handleSubmit}
        className="px-3 md:px-5 py-3 bg-slate-900 border-t border-slate-800 flex items-center gap-2 shrink-0"
      >
        <input
          ref={fileRef}
          type="file"
          className="hidden"
          onChange={handleFileChange}
        />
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
          type="text"
          value={text}
          onChange={(e) => setText(e.target.value)}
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
