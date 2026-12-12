// SonView signaling server: pairs a phone with a browser by a 6-digit code
// and relays WebRTC offer/answer/ICE messages between them. It also serves the web client.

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
const wss = new WebSocketServer({ server, path: '/ws', maxPayload: 64 * 1024 });

const send = (sock, msg) => sock && sock.readyState === 1 && sock.send(JSON.stringify(msg));

wss.on('connection', (sock, req) => {
  const ip = req.headers['x-forwarded-for']?.split(',')[0].trim() ?? req.socket.remoteAddress;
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
        break;
      }
      case 'join': {
        const r = rooms.join(sock, msg.code, ip);
        if (!r.ok) return send(sock, { type: 'error', reason: r.reason });
        // The phone must approve the PC (or have it saved as trusted) before any video flows.
        const str = (v) => (typeof v === 'string' ? v.slice(0, 64) : '');
        send(sock, { type: 'joined', name: r.room.host.name, iceServers: ICE_SERVERS });
        send(r.room.host, { type: 'viewer-joined', viewerId: str(msg.viewerId), viewerName: str(msg.viewerName) });
        break;
      }
      case 'signal': // { type:'signal', data:{ sdp | candidate } }
        send(rooms.peerOf(sock), { type: 'signal', data: msg.data });
        break;
      case 'deny': { // phone rejected the PC
        if (sock.role !== 'host') break;
        const viewer = rooms.peerOf(sock);
        if (viewer) {
          rooms.remove(viewer);
          send(viewer, { type: 'error', reason: 'denied' });
        }
        break;
      }
      case 'leave': {
        const peer = rooms.remove(sock);
        send(peer, { type: sock.role === 'host' ? 'host-left' : 'viewer-left' });
        break;
      }
    }
  });

  sock.on('close', () => {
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
