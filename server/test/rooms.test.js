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
