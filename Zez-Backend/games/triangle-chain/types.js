const GAME_TYPE = "triangle_chain";

const INVITATION_STATUS = Object.freeze({
  PENDING: "PENDING",
  ACCEPTED: "ACCEPTED",
  DECLINED: "DECLINED",
  EXPIRED: "EXPIRED",
  CANCELLED: "CANCELLED",
});

const SESSION_STATUS = Object.freeze({
  ACTIVE: "ACTIVE",
  FINISHED: "FINISHED",
  ABANDONED: "ABANDONED",
  EXPIRED: "EXPIRED",
});

const CONNECTION_STATUS = Object.freeze({
  ONLINE: "ONLINE",
  DISCONNECTED: "DISCONNECTED",
});

const DEFAULT_PLAYER_COLORS = ["#2563EB", "#EF4444"];

const GAME_EVENTS = Object.freeze({
  INVITE_RECEIVED: "tc_invite_received",
  INVITE_ACCEPTED: "tc_invite_accepted",
  INVITE_DECLINED: "tc_invite_declined",
  INVITE_EXPIRED: "tc_invite_expired",
  STARTED: "tc_started",
  MOVE_APPLIED: "tc_move_applied",
  TURN_CHANGED: "tc_turn_changed",
  PLAYER_DISCONNECTED: "tc_player_disconnected",
  PLAYER_RECONNECTED: "tc_player_reconnected",
  FINISHED: "tc_finished",
  RESIGNED: "tc_resigned",
});

module.exports = {
  GAME_TYPE,
  INVITATION_STATUS,
  SESSION_STATUS,
  CONNECTION_STATUS,
  DEFAULT_PLAYER_COLORS,
  GAME_EVENTS,
};
