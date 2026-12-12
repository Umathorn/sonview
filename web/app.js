// SonView web client: joins a phone by code, shows its screen, and sends touch/keys back.
// Input messages on the "input" data channel use coordinates from 0 to 1:
//   {t:'tap',x,y} {t:'long',x,y} {t:'swipe',x1,y1,x2,y2,ms} {t:'key',k:'back'|'home'|'recents'} {t:'text',s}

const $ = (id) => document.getElementById(id);
const wsUrl = `${location.protocol === 'https:' ? 'wss' : 'ws'}://${location.host}/ws`;

let ws, pc, input, pendingCandidates = [];

// This browser's identity. The phone can remember it as trusted so it is not asked again.
// pcId is a random secret kept only here: anyone holding it plus the code skips the question.
const pcId = localStorage.getItem('sonview.pcId') ?? (() => {
  const id = crypto.randomUUID();
  localStorage.setItem('sonview.pcId', id);
  return id;
})();
const pcName = (() => {
  const ua = navigator.userAgent;
  const browser = /Edg\//.test(ua) ? 'Edge' : /OPR\//.test(ua) ? 'Opera' : /Firefox\//.test(ua) ? 'Firefox'
    : /Chrome\//.test(ua) ? 'Chrome' : /Safari\//.test(ua) ? 'Safari' : 'เบราว์เซอร์';
  const os = /Windows/.test(ua) ? 'Windows' : /Android/.test(ua) ? 'Android' : /iPhone|iPad/.test(ua) ? 'iOS'
    : /Mac OS X/.test(ua) ? 'Mac' : /CrOS/.test(ua) ? 'Chromebook' : /Linux/.test(ua) ? 'Linux' : '';
  return os ? `${browser} บน ${os}` : browser;
})();

$('code').value = localStorage.getItem('sonview.code') ?? '';
$('code').addEventListener('input', (e) => (e.target.value = e.target.value.replace(/\D/g, '')));

$('form').addEventListener('submit', (e) => {
  e.preventDefault();
  const code = $('code').value;
  if (!/^\d{6}$/.test(code)) return status('รหัสต้องเป็นตัวเลข 6 หลัก');
  connect(code);
});

$('hangup').addEventListener('click', () => disconnect('ตัดการเชื่อมต่อแล้ว', true));
$('cancel').addEventListener('click', () => disconnect('ยกเลิกแล้ว', true));

function status(text, ok = false) {
  $('status').textContent = text;
  $('status').className = ok ? 'ok' : '';
}

function connect(code) {
  $('go').disabled = true;
  status('กำลังเชื่อมต่อ…', true);
  const sock = (ws = new WebSocket(wsUrl));
  sock.onopen = () => sock.send(JSON.stringify({ type: 'join', code, pcId, pcName }));
  // Ignore close events from sockets we already dropped ourselves.
  sock.onclose = () => ws === sock && !pc && disconnect('การเชื่อมต่อกับเซิร์ฟเวอร์หลุด');
  sock.onmessage = async (ev) => {
    const msg = JSON.parse(ev.data);
    switch (msg.type) {
      case 'error':
        return disconnect({
          'not-found': 'ไม่พบรหัสนี้ ตรวจดูว่ามือถือเปิด SonView อยู่',
          busy: 'มือถือเครื่องนี้มีคนเชื่อมต่ออยู่แล้ว',
          'rate-limited': 'ใส่รหัสผิดหลายครั้ง รอสักครู่แล้วลองใหม่',
          denied: 'มือถือไม่อนุญาตให้เชื่อมต่อ',
          timeout: 'ไม่มีใครกดอนุญาตบนมือถือ ลองใหม่อีกครั้ง',
        }[msg.reason] ?? 'เชื่อมต่อไม่สำเร็จ');
      case 'waiting':
        localStorage.setItem('sonview.code', code);
        $('cancel').hidden = false;
        return status(`กด "อนุญาต" บนมือถือ ${msg.name ?? ''} เพื่อเชื่อมต่อ (คอมนี้ชื่อ "${pcName}")`, true);
      case 'joined':
        $('cancel').hidden = true;
        $('name').textContent = msg.name ?? '';
        status('อนุญาตแล้ว กำลังเปิดภาพ…', true);
        return createPeer(msg.iceServers);
      case 'signal':
        return onSignal(msg.data);
      case 'host-left':
        return disconnect('มือถือหยุดแชร์หน้าจอแล้ว');
    }
  };
}

function createPeer(iceServers) {
  pc = new RTCPeerConnection({ iceServers });
  pc.onicecandidate = (e) => e.candidate && signal({ candidate: e.candidate });
  pc.ontrack = (e) => {
    $('video').srcObject = e.streams[0] ?? new MediaStream([e.track]);
    $('connect').hidden = true;
    $('viewer').hidden = false;
  };
  pc.ondatachannel = (e) => { if (e.channel.label === 'input') input = e.channel; };
  pc.onconnectionstatechange = () => {
    if (pc && ['failed', 'closed'].includes(pc.connectionState)) disconnect('การเชื่อมต่อขาด ลองใหม่อีกครั้ง');
  };
}

async function onSignal(data) {
  if (data.sdp) {
    await pc.setRemoteDescription(data.sdp);
    for (const c of pendingCandidates) await pc.addIceCandidate(c);
    pendingCandidates = [];
    if (data.sdp.type === 'offer') {
      await pc.setLocalDescription(await pc.createAnswer());
      signal({ sdp: pc.localDescription });
    }
  } else if (data.candidate) {
    if (pc.remoteDescription) await pc.addIceCandidate(data.candidate);
    else pendingCandidates.push(data.candidate);
  }
}

function signal(data) {
  ws?.readyState === 1 && ws.send(JSON.stringify({ type: 'signal', data }));
}

function disconnect(reason, sendLeave = false) {
  if (sendLeave && ws?.readyState === 1) ws.send(JSON.stringify({ type: 'leave' }));
  const old = ws; ws = null; old?.close();
  pc?.close(); pc = null; input = null; pendingCandidates = [];
  $('video').srcObject = null;
  $('viewer').hidden = true;
  $('connect').hidden = false;
  $('cancel').hidden = true;
  $('go').disabled = false;
  status(reason);
}

// ---- Input: mouse/touch on the video becomes taps and swipes on the phone ----

const send = (m) => input?.readyState === 'open' && input.send(JSON.stringify(m));

/** Pointer position as 0..1 of the phone screen, accounting for letterboxing. */
function norm(e) {
  const v = $('video'), r = v.getBoundingClientRect();
  const vw = v.videoWidth || r.width, vh = v.videoHeight || r.height;
  const scale = Math.min(r.width / vw, r.height / vh);
  const w = vw * scale, h = vh * scale;
  const x = (e.clientX - r.left - (r.width - w) / 2) / w;
  const y = (e.clientY - r.top - (r.height - h) / 2) / h;
  return { x: Math.min(1, Math.max(0, x)), y: Math.min(1, Math.max(0, y)) };
}

let down = null;
const video = $('video');
video.addEventListener('pointerdown', (e) => {
  video.setPointerCapture(e.pointerId);
  down = { ...norm(e), t: performance.now() };
});
video.addEventListener('pointerup', (e) => {
  if (!down) return;
  const up = norm(e), ms = performance.now() - down.t;
  const moved = Math.hypot(up.x - down.x, up.y - down.y) > 0.01;
  if (!moved) send(ms > 500 ? { t: 'long', x: up.x, y: up.y } : { t: 'tap', x: up.x, y: up.y });
  else send({ t: 'swipe', x1: down.x, y1: down.y, x2: up.x, y2: up.y, ms: Math.max(50, Math.min(ms, 2000)) });
  down = null;
});
video.addEventListener('contextmenu', (e) => { e.preventDefault(); send({ t: 'key', k: 'back' }); });
video.addEventListener('wheel', (e) => {
  e.preventDefault();
  const p = norm(e), dy = Math.sign(e.deltaY) * 0.25;
  send({ t: 'swipe', x1: p.x, y1: p.y, x2: p.x, y2: Math.min(1, Math.max(0, p.y - dy)), ms: 150 });
}, { passive: false });

document.querySelectorAll('[data-key]').forEach((b) => b.addEventListener('click', () => send({ t: 'key', k: b.dataset.key })));

// Typing goes to whatever text field is focused on the phone.
document.addEventListener('keydown', (e) => {
  if ($('viewer').hidden || e.ctrlKey || e.altKey || e.metaKey) return;
  if (e.key === 'Escape') send({ t: 'key', k: 'back' });
  else if (e.key === 'Backspace') send({ t: 'key', k: 'backspace' });
  else if (e.key === 'Enter') send({ t: 'key', k: 'enter' });
  else if (e.key.length === 1) send({ t: 'text', s: e.key });
  else return;
  e.preventDefault();
});

// Ctrl+V on the PC pastes the clipboard text into the phone's focused field.
document.addEventListener('paste', (e) => {
  if ($('viewer').hidden) return;
  const s = e.clipboardData?.getData('text');
  if (s) { send({ t: 'text', s: s.slice(0, 4000) }); e.preventDefault(); }
});
