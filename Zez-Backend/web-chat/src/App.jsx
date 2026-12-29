import React, { useCallback, useEffect, useRef, useState } from "react";
import { MessageSquare, ShieldCheck, Loader2 } from "lucide-react";
import QrLogin from "./components/QrLogin.jsx";
import Sidebar from "./components/Sidebar.jsx";
import ChatThread from "./components/ChatThread.jsx";
import ProfileModal from "./components/ProfileModal.jsx";
import { apiFetch } from "./lib/api.js";

export default function App() {
  const [booting, setBooting] = useState(true);
  const [user, setUser] = useState(null);
  const [conversations, setConversations] = useState([]);
  const [loadingConvs, setLoadingConvs] = useState(false);
  const [activeConv, setActiveConv] = useState(null);
  const [messages, setMessages] = useState([]);
  const [loadingMsgs, setLoadingMsgs] = useState(false);
  const [connected, setConnected] = useState(false);
  const [showProfile, setShowProfile] = useState(false);
  const [peerTyping, setPeerTyping] = useState(false);
  const wsRef = useRef(null);
  const activeConvRef = useRef(null);
  const typingTimerRef = useRef(null);

  useEffect(() => {
    activeConvRef.current = activeConv;
  }, [activeConv]);

  // Check existing HttpOnly session cookie
  useEffect(() => {
    let alive = true;
    (async () => {
      try {
        const { res, data } = await apiFetch("/api/chat/web/session");
        if (alive && res.ok && data?.authenticated && data?.user) {
          setUser(data.user);
        }
      } catch {
        // Not logged in yet
      } finally {
        if (alive) setBooting(false);
      }
    })();
    return () => {
      alive = false;
    };
  }, []);

  const loadConversations = useCallback(async (uid) => {
    if (!uid) return;
    setLoadingConvs(true);
    try {
      const { res, data } = await apiFetch(
        `/api/chat/conversations?userId=${encodeURIComponent(uid)}`
      );
      if (res.ok && data?.success && Array.isArray(data.conversations)) {
        setConversations(data.conversations);
      }
    } finally {
      setLoadingConvs(false);
    }
  }, []);

  const loadMessages = useCallback(async (conv, uid) => {
    const convId = conv?.conversation_id || conv?.id;
    if (!convId || !uid) return;
    setLoadingMsgs(true);
    try {
      const { res, data } = await apiFetch(
        `/api/chat/messages?conversationId=${encodeURIComponent(convId)}&userId=${encodeURIComponent(uid)}`
      );
      if (res.ok && data?.success && Array.isArray(data.messages)) {
        setMessages(data.messages);
        // Mark read
        apiFetch("/api/chat/messages/status", {
          method: "POST",
          body: JSON.stringify({ conversationId: convId, userId: uid, status: "read" }),
        }).catch(() => {});
      }
    } finally {
      setLoadingMsgs(false);
    }
  }, []);

  useEffect(() => {
    if (!user?.id) return;
    loadConversations(user.id);

    // WebSocket real-time updates with automatic polling fallback
    let closedByUser = false;
    let reconnectTimer = null;
    let pollTimer = null;

    const connectWs = () => {
      try {
        const proto = window.location.protocol === "https:" ? "wss:" : "ws:";
        const ws = new WebSocket(`${proto}//${window.location.host}/ws/notify`);
        wsRef.current = ws;
        ws.onopen = () => setConnected(true);
        ws.onclose = () => {
          setConnected(false);
          if (!closedByUser) {
            reconnectTimer = setTimeout(connectWs, 4000);
          }
        };
        ws.onerror = () => setConnected(false);
        ws.onmessage = (evt) => {
          try {
            const payload = JSON.parse(evt.data);
            if (payload.type === "message" || payload.event === "message") {
              loadConversations(user.id);
              const cur = activeConvRef.current;
              const curId = cur?.conversation_id || cur?.id;
              if (cur && payload.data?.conversation_id === curId) {
                loadMessages(cur, user.id);
              }
            } else if (payload.type === "typing") {
              const cur = activeConvRef.current;
              const curId = cur?.conversation_id || cur?.id;
              if (curId && payload.conversationId === curId) {
                setPeerTyping(true);
                if (typingTimerRef.current) clearTimeout(typingTimerRef.current);
                typingTimerRef.current = setTimeout(() => setPeerTyping(false), 3000);
              }
            }
          } catch {
            // ignore malformed frame
          }
        };
      } catch {
        setConnected(false);
      }
    };

    connectWs();
    pollTimer = setInterval(() => {
      loadConversations(user.id);
      if (activeConvRef.current) {
        loadMessages(activeConvRef.current, user.id);
      }
    }, 8000);

    return () => {
      closedByUser = true;
      if (reconnectTimer) clearTimeout(reconnectTimer);
      if (pollTimer) clearInterval(pollTimer);
      if (typingTimerRef.current) clearTimeout(typingTimerRef.current);
      if (wsRef.current) wsRef.current.close();
    };
  }, [user?.id, loadConversations, loadMessages]);

  const handleSelectConv = (conv) => {
    setActiveConv(conv);
    setPeerTyping(false);
    loadMessages(conv, user?.id);
  };

  const handleSend = async (messageText) => {
    if (!activeConv || !user) return;
    const convId = activeConv.conversation_id || activeConv.id;
    const receiverId = activeConv.peer_id || activeConv.other_user_id;
    const tempId = `temp-${Date.now()}`;

    // Optimistic UI: show immediately with pending clock tick
    const optimistic = {
      id: tempId,
      conversation_id: convId,
      sender_id: user.id,
      receiver_id: receiverId,
      message_text: messageText,
      status: "pending",
      created_at: new Date().toISOString(),
    };
    setMessages((prev) => [...prev, optimistic]);

    const { res, data } = await apiFetch("/api/chat/messages/send", {
      method: "POST",
      body: JSON.stringify({
        sender_id: user.id,
        receiver_id: receiverId,
        conversation_id: convId,
        message_text: messageText,
      }),
    });

    if (res.ok && data?.success && data.message) {
      setMessages((prev) => prev.map((m) => (m.id === tempId ? data.message : m)));
      loadConversations(user.id);
    } else {
      setMessages((prev) => prev.filter((m) => m.id !== tempId));
    }
  };

  const handleUploadFile = async (file) => {
    if (!activeConv || !user) return;
    const convId = activeConv.conversation_id || activeConv.id;
    const receiverId = activeConv.peer_id || activeConv.other_user_id;
    const fd = new FormData();
    fd.append("file", file);
    const up = await apiFetch("/api/chat/upload", { method: "POST", body: fd });
    if (!up.res.ok || !up.data?.url) return;
    const mediaType = file.type.startsWith("image/") ? "image" : "file";
    const sendRes = await apiFetch("/api/chat/messages/send", {
      method: "POST",
      body: JSON.stringify({
        sender_id: user.id,
        receiver_id: receiverId,
        conversation_id: convId,
        message_text: "",
        media_url: up.data.url,
        media_type: mediaType,
        file_name: file.name,
        file_size: file.size,
      }),
    });
    if (sendRes.res.ok && sendRes.data?.message) {
      setMessages((prev) => [...prev, sendRes.data.message]);
      loadConversations(user.id);
    }
  };

  const handleReact = async (msgId, reaction) => {
    const { res, data } = await apiFetch(`/api/chat/messages/${encodeURIComponent(msgId)}/react`, {
      method: "POST",
      body: JSON.stringify({ reaction }),
    });
    if (res.ok && data?.success) {
      setMessages((prev) => prev.map((m) => (m.id === msgId ? { ...m, reaction } : m)));
    }
  };

  const handleDeleteMessage = async (msgId) => {
    const { res } = await apiFetch(`/api/chat/messages/${encodeURIComponent(msgId)}/delete`, {
      method: "POST",
    });
    if (res.ok) {
      setMessages((prev) => prev.filter((m) => m.id !== msgId));
      loadConversations(user.id);
    }
  };

  const handleLogout = async () => {
    await apiFetch("/api/chat/web/logout", { method: "POST" }).catch(() => {});
    setUser(null);
    setConversations([]);
    setActiveConv(null);
    setMessages([]);
  };

  if (booting) {
    return (
      <div className="min-h-screen bg-slate-950 flex items-center justify-center">
        <Loader2 className="w-7 h-7 text-emerald-400 animate-spin" />
      </div>
    );
  }

  if (!user) {
    return <QrLogin onAuthenticated={(u) => setUser(u)} />;
  }

  const activeConvId = activeConv?.conversation_id || activeConv?.id;

  return (
    <div className="h-screen w-screen overflow-hidden flex bg-slate-950 text-slate-100">
      <div className={`${activeConv ? "hidden md:flex" : "flex"} h-full w-full md:w-auto`}>
        <Sidebar
          user={user}
          conversations={conversations}
          activeConvId={activeConvId}
          onSelect={handleSelectConv}
          onOpenProfile={() => setShowProfile(true)}
          onLogout={handleLogout}
          connected={connected}
          loading={loadingConvs}
        />
      </div>

      {activeConv ? (
        <ChatThread
          user={user}
          conversation={activeConv}
          messages={messages}
          loading={loadingMsgs}
          onBack={() => setActiveConv(null)}
          onSend={handleSend}
          onUploadFile={handleUploadFile}
          onReact={handleReact}
          onDeleteMessage={handleDeleteMessage}
          peerTyping={peerTyping}
        />
      ) : (
        <main className="hidden md:flex flex-1 flex-col items-center justify-center bg-slate-950/90 text-center p-8">
          <div className="w-16 h-16 rounded-2xl bg-emerald-500/10 border border-emerald-500/20 flex items-center justify-center text-emerald-400 mb-5">
            <MessageSquare className="w-8 h-8" />
          </div>
          <h2 className="text-xl font-semibold text-white">Quacky Web Chat</h2>
          <p className="mt-2 max-w-sm text-sm text-slate-400">
            Select a conversation to start messaging with live read ticks, reactions, attachments, and optimistic UI.
          </p>
          <div className="mt-6 inline-flex items-center gap-1.5 text-xs text-slate-500">
            <ShieldCheck className="w-3.5 h-3.5 text-emerald-500/80" />
            Protected by HttpOnly cookie session & React XSS escaping
          </div>
        </main>
      )}

      {showProfile && (
        <ProfileModal
          user={user}
          onClose={() => setShowProfile(false)}
          onSaved={(updated) => setUser(updated)}
        />
      )}
    </div>
  );
}
