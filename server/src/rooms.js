// Pairing logic, kept free of networking so it can be unit tested.
// A "host" is a phone sharing its screen; a "viewer" is a browser on the PC.

import { randomInt, randomUUID } from 'node:crypto';

export class Rooms {
  constructor({ maxFailsPerMinute = 10, now = () => Date.now() } = {}) {
    this.byCode = new Map(); // code -> { host, viewer }
    this.codeByDevice = new Map(); // deviceId -> code (same phone keeps its code)
    this.fails = new Map(); // ip -> [timestamps]
    this.maxFails = maxFailsPerMinute;
    this.now = now;
  }

  newCode() {
    for (;;) {
      const code = String(randomInt(0, 1_000_000)).padStart(6, '0');
      if (!this.byCode.has(code)) return code;
    }
  }

  /** Register a phone. Returns its pairing code. */
  addHost(host, deviceId) {
    let code = deviceId && this.codeByDevice.get(deviceId);
    const existing = code && this.byCode.get(code);
    if (existing) {
      // Same phone reconnecting: replace the stale socket.
      if (existing.host && existing.host !== host) existing.host.close?.();
      existing.host = host;
    } else {
      if (!code) code = this.newCode();
      this.byCode.set(code, { host, viewer: null });
      if (deviceId) this.codeByDevice.set(deviceId, code);
    }
    host.code = code;
    host.role = 'host';
    return code;
  }

  /** Viewer asks to join a code. Returns { ok, room?, reason? }. */
  join(viewer, code, ip = '') {
    if (this.isRateLimited(ip)) return { ok: false, reason: 'rate-limited' };
    const room = this.byCode.get(String(code ?? '').trim());
    if (!room || !room.host) {
      this.recordFail(ip);
      return { ok: false, reason: 'not-found' };
    }
    if (room.viewer && room.viewer !== viewer) return { ok: false, reason: 'busy' };
    room.viewer = viewer;
    viewer.code = room.host.code;
    viewer.role = 'viewer';
    viewer.peerId = viewer.peerId ?? randomUUID();
    return { ok: true, room };
  }

  /** The other side of a socket's room, or null. */
  peerOf(sock) {
    const room = sock.code && this.byCode.get(sock.code);
    if (!room) return null;
    return sock.role === 'host' ? room.viewer : room.host;
  }

  /** Remove a socket. Returns the peer that should be told, if any. */
  remove(sock) {
    const room = sock.code && this.byCode.get(sock.code);
    if (!room) return null;
    if (sock.role === 'viewer' && room.viewer === sock) {
      room.viewer = null;
      return room.host;
    }
    if (sock.role === 'host' && room.host === sock) {
      room.host = null;
      const viewer = room.viewer;
      room.viewer = null;
      // Keep the code reserved for this device so it can reconnect with the same code.
      if (![...this.codeByDevice.values()].includes(sock.code)) this.byCode.delete(sock.code);
      return viewer;
    }
    return null;
  }

  recordFail(ip) {
    const list = (this.fails.get(ip) ?? []).filter((t) => this.now() - t < 60_000);
    list.push(this.now());
    this.fails.set(ip, list);
  }

  isRateLimited(ip) {
    const list = (this.fails.get(ip) ?? []).filter((t) => this.now() - t < 60_000);
    this.fails.set(ip, list);
    return list.length >= this.maxFails;
  }
}
