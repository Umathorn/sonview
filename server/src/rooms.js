// Pairing logic, kept free of networking so it can be unit tested.
// A "host" is a phone sharing its screen; a "viewer" is a browser on the PC.
// A viewer who knows the code is only "pending" until the phone approves it;
// signaling is not relayed before that.

import { randomInt } from 'node:crypto';

export class Rooms {
  constructor({ maxFailsPerMinute = 10, now = () => Date.now() } = {}) {
    this.byCode = new Map(); // code -> { host, viewer, approved }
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
      this.byCode.set(code, { host, viewer: null, approved: false });
      if (deviceId) this.codeByDevice.set(deviceId, code);
    }
    host.code = code;
    host.role = 'host';
    return code;
  }

  /**
   * Viewer asks to join a code. On success the viewer is pending until the host approves.
   * `pc` identifies the browser: { pcId, pcName }. Returns { ok, room?, reason? }.
   */
  join(viewer, code, ip = '', pc = {}) {
    if (this.isRateLimited(ip)) return { ok: false, reason: 'rate-limited' };
    const room = this.byCode.get(String(code ?? '').trim());
    if (!room || !room.host) {
      this.recordFail(ip);
      return { ok: false, reason: 'not-found' };
    }
    if (room.viewer && room.viewer !== viewer) return { ok: false, reason: 'busy' };
    room.viewer = viewer;
    room.approved = false;
    viewer.code = room.host.code;
    viewer.role = 'viewer';
    viewer.ip = ip;
    viewer.pcId = typeof pc.pcId === 'string' ? pc.pcId.slice(0, 64) : '';
    viewer.pcName = typeof pc.pcName === 'string' && pc.pcName.trim() ? pc.pcName.trim().slice(0, 64) : 'คอมพิวเตอร์';
    return { ok: true, room };
  }

  /** The viewer waiting for this host's answer, or null. */
  pendingViewer(host) {
    const room = this.roomOfHost(host);
    return room && room.viewer && !room.approved ? room.viewer : null;
  }

  /** Host lets its pending viewer in. Returns that viewer, or null if nobody was waiting. */
  approve(host) {
    const viewer = this.pendingViewer(host);
    if (viewer) this.byCode.get(host.code).approved = true;
    return viewer;
  }

  /**
   * Host refuses (or the request timed out). Frees the slot and counts against the
   * viewer's IP like a wrong code, so requests cannot be spammed at the phone.
   * Returns the refused viewer, or null.
   */
  deny(host) {
    const viewer = this.pendingViewer(host);
    if (!viewer) return null;
    this.byCode.get(host.code).viewer = null;
    viewer.code = null;
    this.recordFail(viewer.ip ?? '');
    return viewer;
  }

  roomOfHost(host) {
    const room = host?.code && this.byCode.get(host.code);
    return room && room.host === host ? room : null;
  }

  /** The other side of a socket's room once approved, or null. */
  peerOf(sock) {
    const room = sock.code && this.byCode.get(sock.code);
    if (!room || !room.approved) return null;
    if (sock.role === 'host') return room.host === sock ? room.viewer : null;
    return room.viewer === sock ? room.host : null;
  }

  /** Remove a socket. Returns the peer that should be told, if any. */
  remove(sock) {
    const room = sock.code && this.byCode.get(sock.code);
    if (!room) return null;
    if (sock.role === 'viewer' && room.viewer === sock) {
      room.viewer = null;
      room.approved = false;
      return room.host;
    }
    if (sock.role === 'host' && room.host === sock) {
      room.host = null;
      const viewer = room.viewer;
      room.viewer = null;
      room.approved = false;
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
