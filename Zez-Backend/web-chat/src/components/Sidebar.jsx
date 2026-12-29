import React, { useEffect, useState } from "react";
import { Bell, Laptop, LogOut, MessageSquarePlus, Search, Settings, X } from "lucide-react";
import Avatar from "./Avatar.jsx";
import TickIcon from "./TickIcon.jsx";
import { formatRelativeDate, summarizeMessageText } from "../lib/api.js";

export default function Sidebar({
  user,
  conversations,
  activeConvId,
  onSelect,
  onNewChat,
  onOpenDevices,
  onOpenProfile,
  onEnableAlerts,
  showAlertsBtn,
  onLogout,
  connected,
  loading,
}) {
  const [rawQuery, setRawQuery] = useState("");
  const [query, setQuery] = useState("");

  useEffect(() => {
    const id = setTimeout(() => setQuery(rawQuery.trim().toLowerCase()), 300);
    return () => clearTimeout(id);
  }, [rawQuery]);

  const filtered = conversations.filter((c) => {
    if (!query) return true;
    const name = String(c.other_user_name || c.peer_name || "").toLowerCase();
    const phone = String(c.other_user_phone || c.peer_phone || "").toLowerCase();
    const last = String(c.last_message_text || "").toLowerCase();
    return name.includes(query) || phone.includes(query) || last.includes(query);
  });

  return (
    <aside className="flex flex-col h-full bg-slate-900 border-r border-slate-800 w-full md:w-[340px] lg:w-[380px] shrink-0">
      <header className="h-16 px-3.5 flex items-center justify-between gap-2 border-b border-slate-800 bg-slate-900/95">
        <button
          type="button"
          onClick={onOpenProfile}
          className="flex items-center gap-2.5 min-w-0 text-left group cursor-pointer"
        >
          <Avatar name={user?.name} src={user?.avatar_url} size="sm" online={connected} />
          <div className="min-w-0">
            <div className="text-sm font-semibold text-white truncate group-hover:text-emerald-300 transition">
              {user?.name || "Quacky User"}
            </div>
            <div className="text-[11px] text-slate-400 truncate">
              {connected ? user?.phone_number || "Connected" : "Reconnecting…"}
            </div>
          </div>
        </button>

        <div className="flex items-center gap-0.5 shrink-0">
          {showAlertsBtn && (
            <button
              type="button"
              onClick={onEnableAlerts}
              title="Enable desktop notifications"
              className="p-2 rounded-lg text-amber-400 hover:bg-slate-800 transition cursor-pointer"
            >
              <Bell className="w-4 h-4" />
            </button>
          )}
          <button
            type="button"
            onClick={onNewChat}
            title="New Chat"
            className="p-2 rounded-lg text-emerald-400 hover:bg-slate-800 transition cursor-pointer"
          >
            <MessageSquarePlus className="w-4 h-4" />
          </button>
          <button
            type="button"
            onClick={onOpenDevices}
            title="Linked Devices"
            className="p-2 rounded-lg text-slate-400 hover:text-white hover:bg-slate-800 transition cursor-pointer"
          >
            <Laptop className="w-4 h-4" />
          </button>
          <button
            type="button"
            onClick={onOpenProfile}
            title="Profile & Settings"
            className="p-2 rounded-lg text-slate-400 hover:text-white hover:bg-slate-800 transition cursor-pointer"
          >
            <Settings className="w-4 h-4" />
          </button>
          <button
            type="button"
            onClick={onLogout}
            title="Log out"
            className="p-2 rounded-lg text-slate-400 hover:text-rose-400 hover:bg-slate-800 transition cursor-pointer"
          >
            <LogOut className="w-4 h-4" />
          </button>
        </div>
      </header>

      <div className="p-3 border-b border-slate-800/80">
        <div className="relative">
          <Search className="w-4 h-4 text-slate-500 absolute left-3 top-1/2 -translate-y-1/2 pointer-events-none" />
          <input
            type="text"
            value={rawQuery}
            onChange={(e) => setRawQuery(e.target.value)}
            placeholder="Search chats or numbers"
            className="w-full rounded-xl bg-slate-950/70 border border-slate-800 focus:border-emerald-500/60 focus:outline-none pl-9 pr-8 py-2 text-sm text-slate-100 placeholder:text-slate-500 transition"
          />
          {rawQuery && (
            <button
              type="button"
              onClick={() => setRawQuery("")}
              className="absolute right-2.5 top-1/2 -translate-y-1/2 text-slate-500 hover:text-slate-300 cursor-pointer"
            >
              <X className="w-3.5 h-3.5" />
            </button>
          )}
        </div>
      </div>

      <div className="flex-1 overflow-y-auto chat-scroll divide-y divide-slate-800/40">
        {loading && conversations.length === 0 ? (
          <div className="p-4 space-y-3">
            {[1, 2, 3, 4].map((n) => (
              <div key={n} className="flex items-center gap-3 animate-pulse">
                <div className="w-11 h-11 rounded-full bg-slate-800 shrink-0" />
                <div className="flex-1 space-y-2">
                  <div className="h-3 bg-slate-800 rounded w-1/2" />
                  <div className="h-2.5 bg-slate-800/70 rounded w-3/4" />
                </div>
              </div>
            ))}
          </div>
        ) : filtered.length === 0 ? (
          <div className="p-8 text-center text-sm text-slate-500">
            {query ? "No matching chats found." : "No conversations yet. Tap + to start a chat."}
          </div>
        ) : (
          filtered.map((conv) => {
            const convId = conv.conversation_id || conv.id;
            const name =
              conv.other_user_name ||
              conv.peer_name ||
              conv.other_user_phone ||
              conv.peer_phone ||
              "Chat";
            const avatar = conv.other_user_avatar || conv.peer_avatar || "";
            const isMine =
              conv.last_message_sender_id &&
              user?.id &&
              String(conv.last_message_sender_id) === String(user.id);
            const unread = convId === activeConvId ? 0 : Number(conv.unread_count || 0);
            const active = convId === activeConvId;
            const preview = conv.last_message_text
              ? summarizeMessageText(conv.last_message_text)
              : "No messages yet";

            return (
              <button
                key={convId}
                type="button"
                onClick={() => onSelect(conv)}
                className={`w-full px-3.5 py-3 flex items-center gap-3 text-left transition cursor-pointer ${
                  active ? "bg-slate-800/90" : "hover:bg-slate-800/50"
                }`}
              >
                <Avatar name={name} src={avatar} />
                <div className="flex-1 min-w-0">
                  <div className="flex items-center justify-between gap-2">
                    <span className="text-sm font-medium text-white truncate">{name}</span>
                    <span
                      className={`text-[11px] shrink-0 ${
                        unread > 0 ? "text-emerald-400 font-medium" : "text-slate-500"
                      }`}
                    >
                      {formatRelativeDate(conv.last_message_time)}
                    </span>
                  </div>
                  <div className="mt-0.5 flex items-center justify-between gap-2">
                    <div className="flex items-center gap-1 min-w-0 text-xs text-slate-400">
                      {isMine && <TickIcon status={conv.last_message_status || "sent"} />}
                      <span className="truncate">{preview}</span>
                    </div>
                    {unread > 0 && (
                      <span className="min-w-[20px] h-5 px-1.5 rounded-full bg-emerald-500 text-slate-950 text-[11px] font-semibold flex items-center justify-center shrink-0">
                        {unread > 99 ? "99+" : unread}
                      </span>
                    )}
                  </div>
                </div>
              </button>
            );
          })
        )}
      </div>
    </aside>
  );
}
