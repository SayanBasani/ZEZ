import React, { useCallback, useEffect, useRef, useState } from "react";
import { Loader2, MessageSquare, ShieldCheck } from "lucide-react";
import QrLogin from "./components/QrLogin.jsx";
import Sidebar from "./components/Sidebar.jsx";
import ChatThread from "./components/ChatThread.jsx";
import ProfileModal from "./components/ProfileModal.jsx";
import NewChatModal from "./components/NewChatModal.jsx";
import LinkedDevicesModal from "./components/LinkedDevicesModal.jsx";
import TicTacToeModal from "./components/TicTacToeModal.jsx";
import { ActiveCallOverlay, IncomingCallModal } from "./components/CallOverlay.jsx";
import {
  apiFetch,
  applyTheme,
  compressImageToWebp,
  getStoredMute,
  getStoredTheme,
  playChime,
  saveMute,
  setUnauthorizedHandler,
  summarizeMessageText,
} from "./lib/api.js";

const INITIAL_PAGE_SIZE = 50;

export default function App() {
  const [booting, setBooting] = useState(true);
  const [user, setUser] = useState(null);
  const [session, setSession] = useState(null);
  const [conversations, setConversations] = useState([]);
  const [loadingConvs, setLoadingConvs] = useState(false);
  const [activeConv, setActiveConv] = useState(null);
  const [messages, setMessages] = useState([]);
  const [loadingMsgs, setLoadingMsgs] = useState(false);
  const [hasMoreMessages, setHasMoreMessages] = useState(false);
  const [loadingOlder, setLoadingOlder] = useState(false);
  const [unreadDivider, setUnreadDivider] = useState({ firstId: null, count: 0 });
  const [peerStatus, setPeerStatus] = useState(null);
  const [replyTo, setReplyTo] = useState(null);

  const [theme, setTheme] = useState(() => getStoredTheme());
  const [muted, setMuted] = useState(() => getStoredMute());
  const [connected, setConnected] = useState(false);
  const [browserOnline, setBrowserOnline] = useState(() =>
    typeof navigator !== "undefined" ? navigator.onLine : true
  );
  const [wsEpoch, setWsEpoch] = useState(0);

  const [showProfile, setShowProfile] = useState(false);
  const [showNewChat, setShowNewChat] = useState(false);
  const [showDevices, setShowDevices] = useState(false);
  const [showAlertsBtn, setShowAlertsBtn] = useState(false);
  const [toast, setToast] = useState("");

  const [activeGame, setActiveGame] = useState(null);
  const [incomingCall, setIncomingCall] = useState(null);
  const [activeCall, setActiveCall] = useState(null);
  const [callMeta, setCallMeta] = useState({
    peerName: "",
    peerAvatar: "",
    statusLabel: "",
    connected: false,
    isCaller: false,
    iceServers: [],
  });

  const wsRef = useRef(null);
  const callSignalSinkRef = useRef(null);
  const activeConvRef = useRef(null);
  const userRef = useRef(null);
  const sessionRef = useRef(null);
  const convsRef = useRef([]);
  const activeCallRef = useRef(null);
  const incomingCallRef = useRef(null);
  const lastPollIsoRef = useRef("");
  const typingTimerRef = useRef(null);
  const lastTypingSentRef = useRef(0);
  const toastTimerRef = useRef(null);

  activeConvRef.current = activeConv;
  userRef.current = user;
  sessionRef.current = session;
  convsRef.current = conversations;
  activeCallRef.current = activeCall;
  incomingCallRef.current = incomingCall;

  useEffect(() => {
    applyTheme(theme);
  }, [theme]);

  useEffect(() => {
    const onOnline = () => setBrowserOnline(true);
    const onOffline = () => {
      setBrowserOnline(false);
      setConnected(false);
    };
    window.addEventListener("online", onOnline);
    window.addEventListener("offline", onOffline);
    return () => {
      window.removeEventListener("online", onOnline);
      window.removeEventListener("offline", onOffline);
    };
  }, []);

  const showToast = useCallback((msg) => {
    if (!msg) return;
    setToast(msg);
    if (toastTimerRef.current) clearTimeout(toastTimerRef.current);
    toastTimerRef.current = setTimeout(() => setToast(""), 2800);
  }, []);

  const toggleTheme = useCallback(() => {
    setTheme((t) => (t === "dark" ? "light" : "dark"));
  }, []);

  const toggleMute = useCallback(() => {
    setMuted((prev) => {
      const next = saveMute(!prev);
      showToast(next ? "Notification sounds muted" : "Notification sounds unmuted");
      return next;
    });
  }, [showToast]);

  const notifyEvent = useCallback(
    (title, body, kind = "msg") => {
      playChime(kind);
      if (document.hidden) showToast(`${title}: ${body}`);
      if ("Notification" in window && Notification.permission === "granted") {
        try {
          new Notification(title, { body, icon: "/chat/icon-192.png" });
        } catch {
          // ignore
        }
      }
    },
    [showToast]
  );

  const cleanupCall = useCallback(() => {
    setIncomingCall(null);
    setActiveCall(null);
    setCallMeta({ peerName: "", peerAvatar: "", statusLabel: "", connected: false, isCaller: false, iceServers: [] });
  }, []);

  const handleSessionEnded = useCallback(
    (message) => {
      if (wsRef.current) {
        try {
          wsRef.current.close();
        } catch {
          // ignore
        }
        wsRef.current = null;
      }
      cleanupCall();
      setActiveGame(null);
      setUser(null);
      setSession(null);
      setConversations([]);
      setActiveConv(null);
      setMessages([]);
      setHasMoreMessages(false);
      setUnreadDivider({ firstId: null, count: 0 });
      setPeerStatus(null);
      setReplyTo(null);
      setConnected(false);
      if (message) showToast(message);
    },
    [cleanupCall, showToast]
  );

  useEffect(() => {
    setUnauthorizedHandler(handleSessionEnded);
    return () => setUnauthorizedHandler(null);
  }, [handleSessionEnded]);

  useEffect(() => {
    if ("Notification" in window && Notification.permission === "default") {
      setShowAlertsBtn(true);
    }
  }, []);

  // Global Esc shortcut for top-level modals
  useEffect(() => {
    const onKeyDown = (e) => {
      if (e.key !== "Escape") return;
      if (showProfile) {
        setShowProfile(false);
      } else if (showNewChat) {
        setShowNewChat(false);
      } else if (showDevices) {
        setShowDevices(false);
      } else if (activeGame) {
        setActiveGame(null);
      }
    };
    window.addEventListener("keydown", onKeyDown);
    return () => window.removeEventListener("keydown", onKeyDown);
  }, [showProfile, showNewChat, showDevices, activeGame]);

  useEffect(() => {
    let alive = true;
    (async () => {
      try {
        const { res, data } = await apiFetch("/api/chat/web/session");
        if (alive && res.ok && data?.authenticated && data?.user) {
          setUser(data.user);
          setSession(data.session || null);
        }
      } finally {
        if (alive) setBooting(false);
      }
    })();
    return () => {
      alive = false;
    };
  }, []);

  const loadConversations = useCallback(async (uid) => {
    const id = uid || userRef.current?.id;
    if (!id) return;
    setLoadingConvs(true);
    try {
      const { res, data } = await apiFetch(`/api/chat/conversations?userId=${encodeURIComponent(id)}`);
      if (res.ok && Array.isArray(data?.conversations)) {
        setConversations(data.conversations);
      }
    } finally {
      setLoadingConvs(false);
    }
  }, []);

  const markThreadRead = useCallback((convId, msgs) => {
    const uid = userRef.current?.id;
    if (!uid || !convId || !Array.isArray(msgs)) return;
    const hasUnread = msgs.some((m) => String(m.receiver_id) === String(uid) && m.status !== "read");
    if (!hasUnread) return;
    apiFetch("/api/chat/messages/status", {
      method: "POST",
      body: JSON.stringify({ conversation_id: convId, receiver_id: uid, status: "read" }),
    }).catch(() => {});
  }, []);

  const upsertMessage = useCallback((msg) => {
    if (!msg?.id) return;
    const cur = activeConvRef.current;
    if (cur && msg.conversation_id && String(msg.conversation_id) !== String(cur.conversation_id)) {
      return;
    }
    setMessages((prev) => {
      const idx = prev.findIndex((x) => String(x.id) === String(msg.id));
      if (idx >= 0) {
        const copy = prev.slice();
        copy[idx] = { ...copy[idx], ...msg };
        return copy;
      }
      return [...prev, msg];
    });
  }, []);

  const openConversation = useCallback(
    async (conv) => {
      const uid = userRef.current?.id;
      if (!conv || !uid) return;
      setActiveConv({ ...conv, unread_count: 0 });
      setReplyTo(null);
      setHasMoreMessages(false);
      setUnreadDivider({ firstId: null, count: 0 });
      setLoadingMsgs(true);
      try {
        const modeParam =
          conv.is_secret_mode && conv.secret_session_id
            ? `&mode=secret&secretSessionId=${encodeURIComponent(conv.secret_session_id)}`
            : "&mode=normal";
        const url = `/api/chat/messages?conversationId=${encodeURIComponent(
          conv.conversation_id
        )}&userId=${encodeURIComponent(uid)}&limit=${INITIAL_PAGE_SIZE}${modeParam}`;
        const { res, data } = await apiFetch(url);
        if (res.ok && Array.isArray(data?.messages)) {
          const unreadMsgs = data.messages.filter(
            (m) => String(m.receiver_id) === String(uid) && m.status !== "read"
          );
          setUnreadDivider(
            unreadMsgs.length > 0
              ? { firstId: unreadMsgs[0].id, count: unreadMsgs.length }
              : { firstId: null, count: 0 }
          );
          setMessages(data.messages);
          setHasMoreMessages(
            data.has_more !== undefined
              ? Boolean(data.has_more)
              : data.messages.length >= INITIAL_PAGE_SIZE
          );
          lastPollIsoRef.current = data.timestamp || new Date().toISOString();
          setPeerStatus(data.peer_status || null);
          markThreadRead(conv.conversation_id, data.messages);
        }
      } finally {
        setLoadingMsgs(false);
      }
    },
    [markThreadRead]
  );

  const loadOlderMessages = useCallback(async () => {
    const cur = activeConvRef.current;
    const uid = userRef.current?.id;
    const oldest = messages[0];
    if (!cur || !uid || !oldest?.created_at || loadingOlder) return;
    setLoadingOlder(true);
    try {
      const modeParam =
        cur.is_secret_mode && cur.secret_session_id
          ? `&mode=secret&secretSessionId=${encodeURIComponent(cur.secret_session_id)}`
          : "&mode=normal";
      const url = `/api/chat/messages?conversationId=${encodeURIComponent(
        cur.conversation_id
      )}&userId=${encodeURIComponent(uid)}&limit=${INITIAL_PAGE_SIZE}&before=${encodeURIComponent(
        oldest.created_at
      )}${modeParam}`;
      const { res, data } = await apiFetch(url);
      if (res.ok && Array.isArray(data?.messages)) {
        setMessages((prev) => {
          const seen = new Set(prev.map((m) => String(m.id)));
          const older = data.messages.filter((m) => !seen.has(String(m.id)));
          return [...older, ...prev];
        });
        setHasMoreMessages(
          data.has_more !== undefined
            ? Boolean(data.has_more)
            : data.messages.length >= INITIAL_PAGE_SIZE
        );
      }
    } finally {
      setLoadingOlder(false);
    }
  }, [loadingOlder, messages]);

  const handleIncomingMessage = useCallback(
    (msg, fromRealtime) => {
      if (!msg?.id || !userRef.current) return;
      const isMine = String(msg.sender_id) === String(userRef.current.id);
      const cur = activeConvRef.current;
      const inActive = cur && String(msg.conversation_id) === String(cur.conversation_id);
      if (inActive) {
        upsertMessage(msg);
        if (!isMine && !document.hidden) markThreadRead(cur.conversation_id, [msg]);
      }
      if (!isMine && fromRealtime) {
        notifyEvent(msg.sender_name || "New Quacky Message", summarizeMessageText(msg.message_text), "msg");
      }
      loadConversations();
    },
    [loadConversations, markThreadRead, notifyEvent, upsertMessage]
  );

  const handleIncomingCall = useCallback(
    (rawCall) => {
      if (!rawCall?.id || !userRef.current) return;
      const callerId = rawCall.caller_id || rawCall.callerId;
      const calleeId = rawCall.callee_id || rawCall.calleeId;
      const callType = String(rawCall.call_type || rawCall.callType || "audio").toLowerCase();
      const convMatch = convsRef.current.find((c) => String(c.other_user_id) === String(callerId));
      const callerName =
        rawCall.caller_name || rawCall.callerName || convMatch?.other_user_name || "Quacky Friend";
      const callerAvatar =
        rawCall.caller_avatar || rawCall.callerAvatar || convMatch?.other_user_avatar || "";

      if (activeCallRef.current && String(activeCallRef.current.id) === String(rawCall.id)) return;
      if (incomingCallRef.current && String(incomingCallRef.current.id) === String(rawCall.id)) return;
      if (activeCallRef.current) {
        apiFetch("/api/call/respond", {
          method: "POST",
          body: JSON.stringify({ callId: rawCall.id, action: "busy" }),
        }).catch(() => {});
        return;
      }

      const normalized = {
        ...rawCall,
        caller_id: callerId,
        callee_id: calleeId,
        call_type: callType,
        caller_name: callerName,
        caller_avatar: callerAvatar,
      };
      setIncomingCall(normalized);
      notifyEvent("Incoming Call", `${callerName} (${callType === "video" ? "Video" : "Voice"})`, "call");
      apiFetch("/api/call/ringing", {
        method: "POST",
        body: JSON.stringify({ callId: rawCall.id }),
      }).catch(() => {});
    },
    [notifyEvent]
  );

  const handleCallSignalUpdate = useCallback(
    (call) => {
      const cur = activeCallRef.current;
      if (!call || !cur || String(call.id) !== String(cur.id)) return;
      setActiveCall((prev) => (prev ? { ...prev, ...call } : prev));
      if (call.status === "accepted" || call.status === "connected" || call.status === "active") {
        setCallMeta((prev) => ({ ...prev, statusLabel: "Connected", connected: true }));
      } else if (["ended", "rejected", "missed", "busy"].includes(call.status)) {
        showToast(`Call ${call.status}`);
        cleanupCall();
      }
    },
    [cleanupCall, showToast]
  );

  // Realtime WebSocket (/ws/notify) + 3s polling fallback
  useEffect(() => {
    if (!user?.id) return;
    loadConversations(user.id);

    let closed = false;
    let reconnectTimer = null;

    const connectWs = () => {
      if (closed) return;
      try {
        const proto = window.location.protocol === "https:" ? "wss:" : "ws:";
        const ws = new WebSocket(`${proto}//${window.location.host}/ws/notify?userId=${encodeURIComponent(user.id)}`);
        wsRef.current = ws;
        ws.onopen = () => setConnected(true);
        ws.onerror = () => setConnected(false);
        ws.onclose = () => {
          setConnected(false);
          wsRef.current = null;
          if (!closed) reconnectTimer = setTimeout(connectWs, 4000);
        };
        ws.onmessage = (ev) => {
          try {
            const pkt = JSON.parse(ev.data);
            if (pkt.type === "message" && pkt.message) {
              handleIncomingMessage(pkt.message, true);
            } else if (pkt.type === "chat_status") {
              upsertMessage(pkt);
            } else if (
              pkt.type === "typing" &&
              activeConvRef.current &&
              String(pkt.conversationId ?? pkt.conversation_id) === String(activeConvRef.current.conversation_id)
            ) {
              const typingActive = pkt.isTyping !== false && pkt.is_typing !== false;
              setPeerStatus((prev) => ({ ...(prev || {}), isTyping: typingActive, isOnline: true }));
              if (typingTimerRef.current) {
                clearTimeout(typingTimerRef.current);
                typingTimerRef.current = null;
              }
              if (typingActive) {
                typingTimerRef.current = setTimeout(() => {
                  typingTimerRef.current = null;
                  setPeerStatus((prev) => ({ ...(prev || {}), isTyping: false, isOnline: true }));
                }, 2600);
              }
            } else if (pkt.type === "call_signal") {
              if (activeCallRef.current && String(pkt.callId) === String(activeCallRef.current.id)) {
                callSignalSinkRef.current?.(pkt);
              }
            } else if (pkt.type === "call_status") {
              const cid = pkt.callId || pkt.id;
              if (activeCallRef.current && String(cid) === String(activeCallRef.current.id)) {
                handleCallSignalUpdate({ id: cid, status: pkt.status });
              }
            } else if (
              pkt.type === "call_incoming" ||
              pkt.type === "incoming_call"
            ) {
              const c = pkt.call || pkt;
              if (c && (c.status === "calling" || c.status === "ringing")) {
                handleIncomingCall(c);
              } else if (c && activeCallRef.current && String(c.id || c.callId) === String(activeCallRef.current.id)) {
                handleCallSignalUpdate({ ...c, id: c.id || c.callId });
              }
            } else if (pkt.type === "call_ended") {
              const cid = pkt.callId || pkt.call?.id;
              if (incomingCallRef.current && String(cid) === String(incomingCallRef.current.id)) {
                cleanupCall();
              } else if (activeCallRef.current && String(cid) === String(activeCallRef.current.id)) {
                handleCallSignalUpdate({ id: cid, status: pkt.status || pkt.reason || "ended" });
              }
            } else if (pkt.type === "web_session_revoked") {
              if (!pkt.sessionId || (sessionRef.current && String(sessionRef.current.id) === String(pkt.sessionId))) {
                handleSessionEnded("Logged out from phone Linked Devices.");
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

    const pollTimer = setInterval(async () => {
      if (!userRef.current) return;
      const cur = activeConvRef.current;
      const convParam = cur ? `&conversationId=${encodeURIComponent(cur.conversation_id)}` : "";
      const sinceParam = lastPollIsoRef.current ? `&since=${encodeURIComponent(lastPollIsoRef.current)}` : "";
      const { res, data } = await apiFetch(
        `/api/chat/poll?userId=${encodeURIComponent(userRef.current.id)}${convParam}${sinceParam}`
      );
      if (!res.ok) return;
      lastPollIsoRef.current = data.timestamp || new Date().toISOString();

      for (const m of Array.isArray(data.incoming) ? data.incoming : []) {
        handleIncomingMessage(m, true);
      }
      for (const st of Array.isArray(data.status_updates) ? data.status_updates : []) {
        upsertMessage(st);
      }
      if (data.peer_status) {
        setPeerStatus((prev) => ({
          ...data.peer_status,
          isTyping:
            data.peer_status.isTyping !== undefined
              ? data.peer_status.isTyping
              : Boolean(typingTimerRef.current && prev?.isTyping),
        }));
      }
      if (data.conversation_mode && cur) {
        const m = data.conversation_mode;
        const enabled = Boolean(m.isSecretMode !== undefined ? m.isSecretMode : m.is_secret_mode);
        const sessId = m.secretSessionId || m.secret_session_id || null;
        setActiveConv((prev) =>
          prev ? { ...prev, is_secret_mode: enabled, secret_session_id: sessId } : prev
        );
      }
      if (data.incoming_call && (data.incoming_call.status === "calling" || data.incoming_call.status === "ringing")) {
        handleIncomingCall(data.incoming_call);
      }
    }, 3000);

    return () => {
      closed = true;
      if (reconnectTimer) clearTimeout(reconnectTimer);
      if (typingTimerRef.current) clearTimeout(typingTimerRef.current);
      clearInterval(pollTimer);
      if (wsRef.current) wsRef.current.close();
    };
  }, [
    user?.id,
    wsEpoch,
    loadConversations,
    handleIncomingMessage,
    handleIncomingCall,
    handleCallSignalUpdate,
    handleSessionEnded,
    cleanupCall,
    upsertMessage,
  ]);

  // Active call status polling fallback
  useEffect(() => {
    if (!activeCall?.id) return;
    const cid = activeCall.id;
    const id = setInterval(async () => {
      const { res, data } = await apiFetch(`/api/call/status?callId=${encodeURIComponent(cid)}`);
      if (res.ok && data?.status) {
        handleCallSignalUpdate({ id: cid, status: data.status });
      }
    }, 1800);
    return () => clearInterval(id);
  }, [activeCall?.id, handleCallSignalUpdate]);

  const handleSend = useCallback(
    async (rawText) => {
      const cur = activeConvRef.current;
      const u = userRef.current;
      if (!cur || !u || !rawText.trim()) return;
      let finalBody = rawText.trim();
      if (replyTo) {
        const cleanSender = String(replyTo.senderName || "Reply").replace(/[|\]]/g, " ").trim();
        const cleanSnippet = String(replyTo.snippet || "").replace(/[|\]]/g, " ").trim().slice(0, 80);
        const mediaPart = replyTo.mediaUrl ? "|" + String(replyTo.mediaUrl).replace(/\]/g, ")") : "";
        finalBody = `[reply:${cleanSender}|${cleanSnippet}${mediaPart}]\n${finalBody}`;
      }
      const tempId = `temp-${Date.now()}`;
      setUnreadDivider({ firstId: null, count: 0 });
      setMessages((prev) => [
        ...prev,
        {
          id: tempId,
          conversation_id: cur.conversation_id,
          sender_id: u.id,
          receiver_id: cur.other_user_id,
          message_text: finalBody,
          status: "pending",
          created_at: new Date().toISOString(),
        },
      ]);
      setReplyTo(null);

      if (lastTypingSentRef.current > 0) {
        lastTypingSentRef.current = 0;
        apiFetch("/api/chat/typing", {
          method: "POST",
          body: JSON.stringify({ userId: u.id, conversationId: cur.conversation_id, isTyping: false }),
        }).catch(() => {});
      }

      const { res, data } = await apiFetch("/api/chat/messages/send", {
        method: "POST",
        body: JSON.stringify({
          sender_id: u.id,
          receiver_id: cur.other_user_id,
          message_text: finalBody,
          mode: cur.is_secret_mode ? "secret" : "normal",
          secret_session_id: cur.secret_session_id || null,
        }),
      });
      if (res.ok && data?.message) {
        setMessages((prev) => prev.map((m) => (m.id === tempId ? data.message : m)));
        loadConversations();
      } else {
        setMessages((prev) => prev.filter((m) => m.id !== tempId));
        showToast(data?.error || "Could not send message");
      }
    },
    [replyTo, loadConversations, showToast]
  );

  const handleTyping = useCallback(() => {
    const cur = activeConvRef.current;
    const u = userRef.current;
    if (!cur || !u) return;
    const now = Date.now();
    if (now - lastTypingSentRef.current < 1500) return;
    lastTypingSentRef.current = now;
    apiFetch("/api/chat/typing", {
      method: "POST",
      body: JSON.stringify({ userId: u.id, conversationId: cur.conversation_id, isTyping: true }),
    }).catch(() => {});
  }, []);

  const handleUploadFile = async (file, caption = "") => {
    const cur = activeConvRef.current;
    const u = userRef.current;
    if (!cur || !u) return;
    const uploadFile = await compressImageToWebp(file, 1600, 0.82);
    const fd = new FormData();
    fd.append("file", uploadFile);
    showToast("Uploading attachment…");
    const { res, data } = await apiFetch("/api/chat/upload", { method: "POST", body: fd });
    if (!res.ok || !data?.url) {
      showToast(data?.error || "Upload failed");
      return;
    }
    setUnreadDivider({ firstId: null, count: 0 });
    const sendRes = await apiFetch("/api/chat/messages/send", {
      method: "POST",
      body: JSON.stringify({
        sender_id: u.id,
        receiver_id: cur.other_user_id,
        message_text: caption || "",
        media_url: data.url,
        media_type: data.mediaType,
        file_name: data.fileName,
        file_size: data.fileSize,
        mode: cur.is_secret_mode ? "secret" : "normal",
        secret_session_id: cur.secret_session_id || null,
      }),
    });
    if (sendRes.res.ok && sendRes.data?.message) {
      upsertMessage(sendRes.data.message);
      loadConversations();
    } else {
      showToast(sendRes.data?.error || "Failed to send attachment");
    }
  };

  const handleForwardMessage = async (msg, targetConv) => {
    const u = userRef.current;
    if (!u || !msg || !targetConv?.other_user_id) return;
    const bodyText = summarizeMessageText(msg.message_text);
    const isMedia = Boolean(msg.media_url);
    const { res, data } = await apiFetch("/api/chat/messages/send", {
      method: "POST",
      body: JSON.stringify({
        sender_id: u.id,
        receiver_id: targetConv.other_user_id,
        message_text: isMedia ? (msg.message_text || "") : bodyText,
        media_url: msg.media_url || null,
        media_type: msg.media_type || null,
        file_name: msg.file_name || null,
        file_size: msg.file_size || null,
        mode: targetConv.is_secret_mode ? "secret" : "normal",
        secret_session_id: targetConv.secret_session_id || null,
      }),
    });
    if (res.ok && data?.message) {
      if (
        activeConvRef.current &&
        String(targetConv.conversation_id) === String(activeConvRef.current.conversation_id)
      ) {
        upsertMessage(data.message);
      }
      loadConversations();
      showToast(`Forwarded to ${targetConv.other_user_name || targetConv.other_user_phone || "chat"}`);
    } else {
      showToast(data?.error || "Forward failed");
    }
  };

  const handleReact = async (msgId, reaction) => {
    const { res, data } = await apiFetch(`/api/chat/messages/${encodeURIComponent(msgId)}/react`, {
      method: "POST",
      body: JSON.stringify({ userId: user.id, reaction }),
    });
    if (res.ok && data?.message) upsertMessage(data.message);
  };

  const handleDeleteMessage = async (msgId, type) => {
    const { res } = await apiFetch(`/api/chat/messages/${encodeURIComponent(msgId)}/delete`, {
      method: "POST",
      body: JSON.stringify({ userId: user.id, type }),
    });
    if (res.ok) {
      if (type === "for_everyone") {
        upsertMessage({
          id: msgId,
          is_deleted_for_everyone: true,
          message_text: "🚫 This message was deleted",
          media_url: null,
        });
      } else {
        setMessages((prev) => prev.filter((x) => String(x.id) !== String(msgId)));
      }
      loadConversations();
    }
  };

  const handleToggleSecretMode = async () => {
    if (!user || !activeConv) return;
    const nextSecret = !activeConv.is_secret_mode;
    const { res, data } = await apiFetch(
      `/api/chat/conversation/${encodeURIComponent(activeConv.conversation_id)}/mode`,
      {
        method: "POST",
        body: JSON.stringify({ userId: user.id, isSecretMode: nextSecret }),
      }
    );
    if (res.ok && (data.isSecretMode !== undefined || data.conversation)) {
      const modeObj = data.conversation || data;
      const enabled = Boolean(modeObj.isSecretMode !== undefined ? modeObj.isSecretMode : modeObj.is_secret_mode);
      const sessId = modeObj.secretSessionId || modeObj.secret_session_id || null;
      const nextConv = { ...activeConv, is_secret_mode: enabled, secret_session_id: sessId };
      showToast(enabled ? "Secret mode enabled" : "Secret mode disabled");
      openConversation(nextConv);
    }
  };

  const handleClearChat = async () => {
    if (!user || !activeConv) return;
    const { res } = await apiFetch(
      `/api/chat/conversations/${encodeURIComponent(activeConv.conversation_id)}/clear`,
      {
        method: "POST",
        body: JSON.stringify({ userId: user.id }),
      }
    );
    if (res.ok) {
      setMessages([]);
      setHasMoreMessages(false);
      showToast("Chat cleared");
    }
  };

  const handleDeleteConversation = async () => {
    if (!user || !activeConv) return;
    const { res } = await apiFetch("/api/chat/conversations/delete", {
      method: "POST",
      body: JSON.stringify({ userId: user.id, conversationIds: [activeConv.conversation_id] }),
    });
    if (res.ok) {
      setActiveConv(null);
      setMessages([]);
      setHasMoreMessages(false);
      loadConversations();
      showToast("Conversation deleted");
    }
  };

  const initiateCall = async (callType) => {
    if (!user || !activeConv?.other_user_id) return;
    const { res, data } = await apiFetch("/api/call/initiate", {
      method: "POST",
      body: JSON.stringify({ calleeId: activeConv.other_user_id, callType }),
    });
    if (!res.ok || !data?.call) {
      showToast(data?.error || "Unable to start call");
      return;
    }
    setActiveCall(data.call);
    setCallMeta({
      peerName: activeConv.other_user_name || activeConv.other_user_phone || "Quacky User",
      peerAvatar: activeConv.other_user_avatar || "",
      statusLabel: callType === "video" ? "Video Calling…" : "Ringing…",
      connected: false,
      isCaller: true,
      iceServers: Array.isArray(data.iceServers) ? data.iceServers : [],
    });
  };

  const acceptIncomingCall = async () => {
    if (!incomingCall || !user) return;
    const call = incomingCall;
    setIncomingCall(null);
    const { res, data } = await apiFetch("/api/call/respond", {
      method: "POST",
      body: JSON.stringify({ callId: call.id, action: "accept" }),
    });
    if (!res.ok) {
      showToast(data?.error || "Could not answer call");
      return;
    }
    setActiveCall(data?.call || { ...call, status: "accepted" });
    setCallMeta({
      peerName: call.caller_name || "Quacky Friend",
      peerAvatar: call.caller_avatar || "",
      statusLabel: "Connected",
      connected: true,
      isCaller: false,
      iceServers: Array.isArray(data?.iceServers) ? data.iceServers : [],
    });
  };

  const declineIncomingCall = async () => {
    if (!incomingCall) return;
    const cid = incomingCall.id;
    setIncomingCall(null);
    await apiFetch("/api/call/respond", {
      method: "POST",
      body: JSON.stringify({ callId: cid, action: "reject" }),
    }).catch(() => {});
  };

  const hangupActiveCall = async () => {
    const cid = activeCall?.id;
    cleanupCall();
    if (cid) {
      await apiFetch("/api/call/end", {
        method: "POST",
        body: JSON.stringify({ callId: cid, reason: "ended" }),
      }).catch(() => {});
    }
  };

  const startTicTacToe = async () => {
    if (!user || !activeConv?.other_user_id) return;
    const gameId = window.crypto?.randomUUID ? crypto.randomUUID() : `ttt-${Date.now()}`;
    const { res, data } = await apiFetch("/api/chat/game/create", {
      method: "POST",
      body: JSON.stringify({
        gameId,
        conversationId: activeConv.conversation_id,
        hostId: user.id,
        guestId: activeConv.other_user_id,
        hostName: user.name || "Host",
        guestName: activeConv.other_user_name || "Friend",
        gameType: "tictactoe",
      }),
    });
    if (!res.ok || !data?.game) {
      showToast(data?.error || "Failed to start Tic Tac Toe");
      return;
    }
    setActiveGame(data.game);
    const inviteText = `[game:tictactoe|${data.game.id}|${user.id}|${(user.name || "Friend").replace(/[|\]]/g, " ")}]`;
    await handleSend(inviteText);
  };

  const openTicTacToe = async (gameId) => {
    if (!user || !gameId) return;
    let { res, data } = await apiFetch(`/api/chat/game/${encodeURIComponent(gameId)}/join`, {
      method: "POST",
      body: JSON.stringify({ userId: user.id }),
    });
    if (!res.ok && res.status === 409 && data?.game) {
      setActiveGame(data.game);
      return;
    }
    if (!res.ok || !data?.game) {
      const g = await apiFetch(`/api/chat/game/${encodeURIComponent(gameId)}`);
      if (!g.res.ok || !g.data?.game) {
        showToast(data?.error || "Unable to open game");
        return;
      }
      data = g.data;
    }
    setActiveGame(data.game);
  };

  const makeGameMove = async (gameId, cellIndex) => {
    if (!user) return;
    const { res, data } = await apiFetch(`/api/chat/game/${encodeURIComponent(gameId)}/move`, {
      method: "POST",
      body: JSON.stringify({ userId: user.id, cellIndex }),
    });
    if (data?.game) setActiveGame(data.game);
    else if (!res.ok) showToast(data?.error || "Invalid move");
  };

  const rematchGame = async () => {
    if (!activeGame || !user) return;
    const { data } = await apiFetch(`/api/chat/game/${encodeURIComponent(activeGame.id)}/rematch`, {
      method: "POST",
      body: JSON.stringify({ userId: user.id }),
    });
    if (data?.game) setActiveGame(data.game);
  };

  const endGame = async () => {
    if (!activeGame || !user) return;
    const gid = activeGame.id;
    await apiFetch(`/api/chat/game/${encodeURIComponent(gid)}/end`, {
      method: "POST",
      body: JSON.stringify({ userId: user.id }),
    });
    setActiveGame(null);
    showToast("Game ended");
  };

  const handleEnableAlerts = async () => {
    if ("Notification" in window) {
      const perm = await Notification.requestPermission();
      setShowAlertsBtn(perm === "default");
      showToast(perm === "granted" ? "Desktop notifications enabled" : "Notifications blocked in browser");
    }
  };

  const handleLogout = async () => {
    await apiFetch("/api/chat/web/logout", { method: "POST" }).catch(() => {});
    handleSessionEnded("Logged out of Quacky Web.");
  };

  if (booting) {
    return (
      <div className="min-h-screen bg-slate-50 dark:bg-slate-950 flex items-center justify-center">
        <Loader2 className="w-7 h-7 text-emerald-500 dark:text-emerald-400 animate-spin" />
      </div>
    );
  }

  if (!user) {
    return (
      <>
        <QrLogin
          onAuthenticated={(u, s) => {
            setUser(u);
            setSession(s || null);
          }}
          onToast={showToast}
          theme={theme}
          onToggleTheme={toggleTheme}
        />
        {toast && (
          <div className="fixed bottom-5 left-1/2 -translate-x-1/2 z-50 rounded-full bg-slate-800 border border-slate-700 px-4 py-2 text-xs text-white shadow-xl">
            {toast}
          </div>
        )}
      </>
    );
  }

  const topModalOpen = Boolean(showProfile || showNewChat || showDevices || activeGame);

  return (
    <div className="h-screen w-screen overflow-hidden flex bg-slate-50 dark:bg-slate-950 text-slate-900 dark:text-slate-100">
      <div className={`${activeConv ? "hidden md:flex" : "flex"} h-full w-full md:w-auto`}>
        <Sidebar
          user={user}
          conversations={conversations}
          activeConvId={activeConv?.conversation_id}
          onSelect={openConversation}
          onNewChat={() => setShowNewChat(true)}
          onOpenDevices={() => setShowDevices(true)}
          onOpenProfile={() => setShowProfile(true)}
          onEnableAlerts={handleEnableAlerts}
          showAlertsBtn={showAlertsBtn}
          theme={theme}
          onToggleTheme={toggleTheme}
          muted={muted}
          onToggleMute={toggleMute}
          onLogout={handleLogout}
          connected={connected}
          browserOnline={browserOnline}
          loading={loadingConvs}
        />
      </div>

      {activeConv ? (
        <ChatThread
          user={user}
          conversation={activeConv}
          conversations={conversations}
          messages={messages}
          loading={loadingMsgs}
          hasMore={hasMoreMessages}
          loadingOlder={loadingOlder}
          onLoadOlder={loadOlderMessages}
          unreadDivider={unreadDivider}
          peerStatus={peerStatus}
          replyTo={replyTo}
          onSetReply={setReplyTo}
          onBack={() => setActiveConv(null)}
          onSend={handleSend}
          onTyping={handleTyping}
          onUploadFile={handleUploadFile}
          onForwardMessage={handleForwardMessage}
          onReact={handleReact}
          onDeleteMessage={handleDeleteMessage}
          onAudioCall={() => initiateCall("audio")}
          onVideoCall={() => initiateCall("video")}
          onStartTicTacToe={startTicTacToe}
          onOpenTicTacToe={openTicTacToe}
          onToggleSecretMode={handleToggleSecretMode}
          onClearChat={handleClearChat}
          onDeleteConversation={handleDeleteConversation}
          browserOnline={browserOnline}
          connected={connected}
          onReconnectWs={() => setWsEpoch((n) => n + 1)}
          onToast={showToast}
          modalSuppressed={topModalOpen}
        />
      ) : (
        <main className="hidden md:flex flex-1 flex-col items-center justify-center bg-slate-100/80 dark:bg-slate-950/90 text-center p-8">
          <div className="w-16 h-16 rounded-2xl bg-emerald-500/10 border border-emerald-500/20 flex items-center justify-center text-emerald-600 dark:text-emerald-400 mb-5">
            <MessageSquare className="w-8 h-8" />
          </div>
          <h2 className="text-xl font-semibold text-slate-900 dark:text-white">Quacky Web Chat</h2>
          <p className="mt-2 max-w-sm text-sm text-slate-500 dark:text-slate-400">
            Select a conversation to message, make voice/video calls, or play live Tic-Tac-Toe.
          </p>
          <div className="mt-6 inline-flex items-center gap-1.5 text-xs text-slate-500">
            <ShieldCheck className="w-3.5 h-3.5 text-emerald-600 dark:text-emerald-500/80" />
            Protected by HttpOnly cookie session & React XSS escaping
          </div>
        </main>
      )}

      {showProfile && (
        <ProfileModal
          user={user}
          onClose={() => setShowProfile(false)}
          onSaved={(updated) => setUser(updated)}
          onToast={showToast}
        />
      )}
      {showNewChat && (
        <NewChatModal
          onClose={() => setShowNewChat(false)}
          onStarted={(conv) => {
            loadConversations();
            openConversation(conv);
          }}
          onToast={showToast}
        />
      )}
      {showDevices && (
        <LinkedDevicesModal
          onClose={() => setShowDevices(false)}
          onSessionRevoked={handleSessionEnded}
        />
      )}
      <TicTacToeModal
        game={activeGame}
        user={user}
        onMove={makeGameMove}
        onRematch={rematchGame}
        onEnd={endGame}
        onClose={() => setActiveGame(null)}
        onGameUpdate={setActiveGame}
      />
      <IncomingCallModal
        call={incomingCall}
        onAccept={acceptIncomingCall}
        onDecline={declineIncomingCall}
      />
      <ActiveCallOverlay
        call={activeCall}
        user={user}
        peerName={callMeta.peerName}
        peerAvatar={callMeta.peerAvatar}
        statusLabel={callMeta.statusLabel}
        connected={callMeta.connected}
        isCaller={callMeta.isCaller}
        iceServers={callMeta.iceServers}
        signalSinkRef={callSignalSinkRef}
        onHangup={hangupActiveCall}
        onRemoteHangup={(reason) => {
          showToast(`Call ${reason}`);
          cleanupCall();
        }}
      />
      {toast && (
        <div className="fixed bottom-5 left-1/2 -translate-x-1/2 z-[80] rounded-full bg-slate-900 dark:bg-slate-800 border border-slate-700 px-4 py-2 text-xs text-white shadow-xl">
          {toast}
        </div>
      )}
    </div>
  );
}
