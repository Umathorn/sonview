import { test } from 'node:test';
import assert from 'node:assert/strict';
import { Rooms } from '../src/rooms.js';

const sock = () => ({ close() { this.closed = true; } });

test('phone gets a 6-digit code and viewer joins with it', () => {
  const r = new Rooms();
  const host = sock(), viewer = sock();
  const code = r.addHost(host, 'dev1');
  assert.match(code, /^\d{6}$/);
  assert.equal(r.join(viewer, code).ok, true);
  assert.equal(r.approve(host), viewer);
  assert.equal(r.peerOf(viewer), host);
  assert.equal(r.peerOf(host), viewer);
});

test('same device keeps its code after reconnecting', () => {
  const r = new Rooms();
  const a = sock();
  const code = r.addHost(a, 'dev1');
  r.remove(a);
  assert.equal(r.addHost(sock(), 'dev1'), code);
});

test('wrong code fails, second viewer is busy, rate limit kicks in', () => {
  const r = new Rooms({ maxFailsPerMinute: 3 });
  const code = r.addHost(sock(), 'd');
  assert.equal(r.join(sock(), code).ok, true);
  assert.equal(r.join(sock(), code).reason, 'busy');
  for (let i = 0; i < 3; i++) assert.equal(r.join(sock(), 'nope', 'ip').reason, 'not-found');
  assert.equal(r.join(sock(), code, 'ip').reason, 'rate-limited');
});

test('host leaving tells viewer; viewer leaving frees the slot', () => {
  const r = new Rooms();
  const host = sock(), v1 = sock(), v2 = sock();
  const code = r.addHost(host, 'd');
  r.join(v1, code);
  assert.equal(r.remove(v1), host);
  assert.equal(r.join(v2, code).ok, true);
  assert.equal(r.remove(host), v2);
  assert.equal(r.join(sock(), code).reason, 'not-found');
});

test('viewer is pending until the phone approves; no relay before that', () => {
  const r = new Rooms();
  const host = sock(), viewer = sock();
  const code = r.addHost(host, 'd');
  r.join(viewer, code, 'ip', { pcId: 'pc-1', pcName: 'Chrome บน Windows' });
  assert.equal(r.pendingViewer(host), viewer);
  assert.equal(viewer.pcId, 'pc-1');
  assert.equal(viewer.pcName, 'Chrome บน Windows');
  assert.equal(r.peerOf(viewer), null);
  assert.equal(r.peerOf(host), null);
  assert.equal(r.approve(host), viewer);
  assert.equal(r.pendingViewer(host), null);
  assert.equal(r.approve(host), null, 'nothing left to approve');
  assert.equal(r.peerOf(host), viewer);
});

test('deny frees the slot and counts as a failed attempt', () => {
  const r = new Rooms({ maxFailsPerMinute: 2 });
  const host = sock(), v1 = sock(), v2 = sock();
  const code = r.addHost(host, 'd');
  r.join(v1, code, 'ip');
  assert.equal(r.join(v2, code, 'other').reason, 'busy', 'pending viewer holds the slot');
  assert.equal(r.deny(host), v1);
  assert.equal(r.peerOf(v1), null);
  assert.equal(r.join(v2, code, 'other').ok, true);
  r.deny(host);
  r.join(v1, code, 'ip');
  r.deny(host);
  assert.equal(r.join(v1, code, 'ip').reason, 'rate-limited');
});

test('another socket cannot approve or read a room it does not host', () => {
  const r = new Rooms();
  const host = sock(), viewer = sock(), other = sock();
  const code = r.addHost(host, 'd');
  r.join(viewer, code);
  other.code = code; other.role = 'host';
  assert.equal(r.approve(other), null);
  assert.equal(r.approve(viewer), null);
  assert.equal(r.pendingViewer(host), viewer);
});
