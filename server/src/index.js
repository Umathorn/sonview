// SonView signaling server: pairs a phone with a browser by a 6-digit code,
// asks the phone to approve the browser, then relays WebRTC offer/answer/ICE messages
// between them. It also serves the web client.

import http from 'node:http';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { WebSocketServer } from 'ws';
import { Rooms } from './rooms.js';

const PORT = Number(process.env.PORT ?? 8080);
const WEB_DIR = process.env.WEB_DIR ?? path.resolve(path.dirname(fileURLToPath(import.meta.url)), '../../web');

// ICE servers handed to both sides. Set ICE_SERVERS to a JSON array to add TURN, e.g.
// [{"urls":"stun:stun.l.google.com:19302"},{"urls":"turn:turn.example.com:3478","username":"u","credential":"p"}]
const ICE_SERVERS = process.env.ICE_SERVERS
  ? JSON.parse(process.env.ICE_SERVERS)
  : [{ urls: 'stun:stun.l.google.com:19302' }];

// Behind a proxy or tunnel every connection comes from the proxy, so the real client IP
// (used for the wrong-code rate limit) must come from a header the proxy sets, e.g.
// TRUST_PROXY_HEADER=cf-connecting-ip for Cloudflare Tunnel. Leave it unset when clients
// connect directly: a header could then be faked to dodge the rate limit.
const TRUST_PROXY_HEADER = process.env.TRUST_PROXY_HEADER?.toLowerCase();
const clientIp = (req) =>
  (TRUST_PROXY_HEADER && String(req.headers[TRUST_PROXY_HEADER] ?? '').split(',')[0].trim()) || req.socket.remoteAddress;

const TYPES = { '.html': 'text/html; charset=utf-8', '.js': 'text/javascript', '.css': 'text/css', '.svg': 'image/svg+xml', '.png': 'image/png', '.ico': 'image/x-icon' };

const server = http.createServer((req, res) => {
  const url = new URL(req.url, 'http://x');
  if (url.pathname === '/healthz') return res.end('ok');
  const file = path.join(WEB_DIR, path.normalize(url.pathname === '/' ? '/index.html' : url.pathname));
  if (!file.startsWith(WEB_DIR)) return res.writeHead(403).end();
  fs.readFile(file, (err, data) => {
    if (err) return res.writeHead(404).end('not found');
    res.writeHead(200, { 'content-type': TYPES[path.extname(file)] ?? 'application/octet-stream' });
    res.end(data);
  });
});

const rooms = new Rooms();
// How long a PC waits for someone to tap "allow" on the phone.
const APPROVAL_TIMEOUT_MS = Number(process.env.APPROVAL_TIMEOUT_MS ?? 60_000);
const wss = new WebSocketServer({ server, path: '/ws', maxPayload: 64 * 1024 });

const send = (sock, msg) => sock && sock.readyState === 1 && sock.send(JSON.stringify(msg));
const askHost = (host, viewer) => send(host, { type: 'viewer-request', pcId: viewer.pcId, pcName: viewer.pcName });

wss.on('connection', (sock, req) => {
  const ip = clientIp(req);
  sock.isAlive = true;
  sock.on('pong', () => (sock.isAlive = true));

  sock.on('message', (raw) => {
    let msg;
    try { msg = JSON.parse(raw); } catch { return; }

    switch (msg.type) {
      case 'host': {
        const code = rooms.addHost(sock, typeof msg.deviceId === 'string' ? msg.deviceId.slice(0, 64) : null);
        sock.name = String(msg.name ?? 'Android').slice(0, 64);
        send(sock, { type: 'hosted', code, iceServers: ICE_SERVERS });
        // Phone reconnected while a PC was waiting: ask again.
        const waiting = rooms.pendingViewer(sock);
        if (waiting) askHost(sock, waiting);
        break;
      }
      case 'join': {
        clearTimeout(sock.approvalTimer);
        const r = rooms.join(sock, msg.code, ip, { pcId: msg.pcId, pcName: msg.pcName });
        if (!r.ok) return send(sock, { type: 'error', reason: r.reason });
        send(sock, { type: 'waiting', name: r.room.host.name });
        askHost(r.room.host, sock);
        sock.approvalTimer = setTimeout(() => {
          const host = r.room.host;
          if (host && rooms.pendingViewer(host) === sock && rooms.deny(host)) {
            send(sock, { type: 'error', reason: 'timeout' });
            send(host, { type: 'viewer-left' });
          }
        }, APPROVAL_TIMEOUT_MS);
        break;
      }
      case 'approve': {
        const viewer = rooms.approve(sock);
        if (!viewer) break;
        clearTimeout(viewer.approvalTimer);
        send(viewer, { type: 'joined', name: sock.name, iceServers: ICE_SERVERS });
        send(sock, { type: 'viewer-joined', pcName: viewer.pcName });
        break;
      }
      case 'deny': {
        const viewer = rooms.deny(sock);
        if (!viewer) break;
        clearTimeout(viewer.approvalTimer);
        send(viewer, { type: 'error', reason: 'denied' });
        break;
      }
      case 'signal': // { type:'signal', data:{ sdp | candidate } }, only once approved
        send(rooms.peerOf(sock), { type: 'signal', data: msg.data });
        break;
      case 'leave': {
        clearTimeout(sock.approvalTimer);
        const peer = rooms.remove(sock);
        send(peer, { type: sock.role === 'host' ? 'host-left' : 'viewer-left' });
        break;
      }
    }
  });

  sock.on('close', () => {
    clearTimeout(sock.approvalTimer);
    const role = sock.role;
    const peer = rooms.remove(sock);
    send(peer, { type: role === 'host' ? 'host-left' : 'viewer-left' });
  });
});

// Drop dead connections (phones that lost signal) every 30 s.
setInterval(() => {
  for (const sock of wss.clients) {
    if (!sock.isAlive) { sock.terminate(); continue; }
    sock.isAlive = false;
    sock.ping();
  }
}, 30_000).unref();

server.listen(PORT, () => console.log(`SonView server on :${PORT}, serving ${WEB_DIR}`));
