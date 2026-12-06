const EventEmitter = require("node:events");
const { GAME_EVENTS } = require("./types");

class TriangleChainEvents {
  constructor() {
    this.emitter = new EventEmitter();
    this.emitter.setMaxListeners(2000);
  }

  emitSessionEvent(gameId, eventName, payload) {
    const packet = {
      event: eventName,
      gameId,
      timestamp: new Date().toISOString(),
      ...payload,
    };
    this.emitter.emit(`tc_session:${gameId}`, packet);
  }

  emitInvitationEvent(invitationId, eventName, payload) {
    const packet = {
      event: eventName,
      invitationId,
      timestamp: new Date().toISOString(),
      ...payload,
    };
    this.emitter.emit(`tc_invite:${invitationId}`, packet);
  }

  waitForSessionUpdate(gameId, timeoutMs = 20000) {
    if (globalThis.__CF_WORKER__) {
      return Promise.resolve({ changed: false, timeout: true, packet: null });
    }
    return new Promise((resolve) => {
      let settled = false;
      const cleanup = () => {
        if (settled) return;
        settled = true;
        clearTimeout(timer);
        this.emitter.removeListener(`tc_session:${gameId}`, onUpdate);
      };
      const onUpdate = (packet) => {
        cleanup();
        resolve({ changed: true, timeout: false, packet });
      };
      const timer = setTimeout(() => {
        cleanup();
        resolve({ changed: false, timeout: true, packet: null });
      }, timeoutMs);
      this.emitter.once(`tc_session:${gameId}`, onUpdate);
    });
  }

  waitForInvitationUpdate(invitationId, timeoutMs = 20000) {
    if (globalThis.__CF_WORKER__) {
      return Promise.resolve({ changed: false, timeout: true, packet: null });
    }
    return new Promise((resolve) => {
      let settled = false;
      const cleanup = () => {
        if (settled) return;
        settled = true;
        clearTimeout(timer);
        this.emitter.removeListener(`tc_invite:${invitationId}`, onUpdate);
      };
      const onUpdate = (packet) => {
        cleanup();
        resolve({ changed: true, timeout: false, packet });
      };
      const timer = setTimeout(() => {
        cleanup();
        resolve({ changed: false, timeout: true, packet: null });
      }, timeoutMs);
      this.emitter.once(`tc_invite:${invitationId}`, onUpdate);
    });
  }
}

module.exports = {
  TriangleChainEvents,
  triangleChainEvents: new TriangleChainEvents(),
  GAME_EVENTS,
};
