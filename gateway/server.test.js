import test from 'node:test';
import assert from 'node:assert/strict';
import http from 'node:http';
import { once } from 'node:events';
import { configuration, createGateway, listenOptions } from './server.js';

const listen = async server => { server.listen(0, '127.0.0.1'); await once(server, 'listening'); return server.address().port; };
const close = async server => { server.close(); await once(server, 'close'); };
const testConfig = extra => ({ url: 'https://api.example.test/chat/completions', key: 'test-key', model: 'test-model', firebaseProjectId: 'test-project', ...extra });
const authenticateTestUser = async token => { if (token !== 'valid-test-token') throw Object.assign(new Error('unauthorized'), { status: 401 }); return 'test-user'; };


test('Render listener configuration binds publicly and uses PORT with a default', async () => {
  assert.deepEqual(listenOptions({}), { host: '0.0.0.0', port: 10000 });
  assert.deepEqual(listenOptions({ HOST: '127.0.0.1', PORT: '4321' }), { host: '0.0.0.0', port: 4321 });
  assert.deepEqual(listenOptions({ PORT: '10000' }), { host: '0.0.0.0', port: 10000 });
  assert.throws(() => listenOptions({ PORT: '0' }), /Invalid PORT/);
  assert.throws(() => listenOptions({ PORT: 'NaN' }), /Invalid PORT/);
});
const health = port => new Promise((resolve, reject) => {
  http.get({ hostname: '127.0.0.1', port, path: '/healthz', headers: { host: `127.0.0.1:${port}` } }, res => {
    let text = ''; res.setEncoding('utf8'); res.on('data', x => text += x); res.on('end', () => resolve({ status: res.statusCode, body: JSON.parse(text) }));
  }).on('error', reject);
});
const request = (port, body, extra = {}) => new Promise((resolve, reject) => {
  const req = http.request({ hostname: '127.0.0.1', port, path: '/v1/chat', method: 'POST', headers: { host: `127.0.0.1:${port}`, 'content-type': 'application/json', authorization: 'Bearer valid-test-token', ...extra } }, res => {
    let text = ''; res.setEncoding('utf8'); res.on('data', x => text += x); res.on('end', () => resolve({ status: res.statusCode, lines: text.trim().split('\n').filter(Boolean).map(JSON.parse) }));
  }); req.on('error', reject); req.end(JSON.stringify(body));
});

test('configuration requires explicit upstream settings', () => {
  assert.throws(() => configuration({}), /Set SHYLY_UPSTREAM/);
  assert.throws(() => configuration({ SHYLY_UPSTREAM_URL: 'http://example.test/chat', SHYLY_UPSTREAM_KEY: 'x', SHYLY_UPSTREAM_MODEL: 'm' }));
  assert.throws(() => configuration({ SHYLY_UPSTREAM_URL: 'https://api.example.test/chat', SHYLY_UPSTREAM_KEY: 'secret', SHYLY_UPSTREAM_MODEL: 'model' }), /FIREBASE_PROJECT_ID/);
  assert.equal(configuration({ SHYLY_UPSTREAM_URL: 'https://api.example.test/chat', SHYLY_UPSTREAM_KEY: 'secret', SHYLY_UPSTREAM_MODEL: 'model', FIREBASE_PROJECT_ID: 'shyly-test-123' }).model, 'model');
});

test('proxies streamed deltas and emits done', async t => {
  const logs = [];
  const upstream = http.createServer((req, res) => {
    assert.equal(req.headers.authorization, 'Bearer upstream-secret');
    res.writeHead(200, { 'content-type': 'text/event-stream' });
    res.write('data: {"choices":[{"delta":{"content":"hello"}}]}\n\n');
    setTimeout(() => { res.end('data: [DONE]\n\n'); }, 5);
  });
  const upstreamPort = await listen(upstream);
  const gateway = createGateway(testConfig({ url: `http://127.0.0.1:${upstreamPort}/v1/chat/completions`, key: 'upstream-secret' }), authenticateTestUser, entry => logs.push(entry));
  const gatewayPort = await listen(gateway);
  t.after(async () => { await close(gateway); await close(upstream); });
  assert.equal((await request(gatewayPort, { messages: [{ role: 'user', content: 'private-user-message' }] }, { authorization: 'Bearer invalid' })).status, 401);
  assert.equal((await request(gatewayPort, { messages: [{ role: 'user', content: 'private-user-message' }] })).status, 200);
  assert.deepEqual(await health(gatewayPort), { status: 200, body: { status: 'ok' } });
  assert.deepEqual((await request(gatewayPort, { messages: [{ role: 'user', content: 'private-user-message' }] })).lines, [{ type: 'delta', text: 'hello' }, { type: 'done' }]);
  assert.deepEqual(logs.map(({ event, outcome, status }) => [event, outcome, status]), [
    ['chat_request_received', undefined, undefined],
    ['firebase_authentication', 'failure', undefined],
    ['chat_request_received', undefined, undefined],
    ['firebase_authentication', 'success', undefined],
    ['upstream_response', 'success', 200],
    ['ndjson_stream', 'success', undefined],
    ['chat_request_received', undefined, undefined],
    ['firebase_authentication', 'success', undefined],
    ['upstream_response', 'success', 200],
    ['ndjson_stream', 'success', undefined],
  ]);
  const logText = JSON.stringify(logs);
  for (const privateValue of ['valid-test-token', 'invalid', 'upstream-secret', 'private-user-message']) assert.equal(logText.includes(privateValue), false);
});

test('returns safe error for upstream failure and rejects unsafe input', async t => {
  const logs = [];
  const upstream = http.createServer((_req, res) => res.writeHead(503).end());
  const upstreamPort = await listen(upstream);
  const gateway = createGateway(testConfig({ url: `http://127.0.0.1:${upstreamPort}/chat`, key: 'key' }), authenticateTestUser, entry => logs.push(entry));
  const gatewayPort = await listen(gateway);
  t.after(async () => { await close(gateway); await close(upstream); });
  const unauthorized = await request(gatewayPort, { messages: [{ role: 'user', content: 'hi' }] }, { authorization: 'Bearer invalid' });
  assert.equal(unauthorized.status, 401);
  const failure = await request(gatewayPort, { messages: [{ role: 'user', content: 'hi' }] });
  assert.equal(failure.status, 502); assert.deepEqual(failure.lines, [{ type: 'error', message: 'Upstream request failed.' }]);
  assert.deepEqual(logs.filter(entry => entry.event === 'upstream_response'), [{ event: 'upstream_response', status: 503, outcome: 'failure' }]);
  assert.equal((await request(gatewayPort, { messages: [{ role: 'system', content: 'no' }] })).status, 400);
  assert.equal((await request(gatewayPort, { messages: [{ role: 'user', content: 'no' }] }, { origin: 'http://evil.test' })).status, 403);
});

test('cancels upstream when client disconnects', async t => {
  let aborted = false;
  const upstream = http.createServer((_req, res) => {
    res.writeHead(200, { 'content-type': 'text/event-stream' });
    res.write('data: {"choices":[{"delta":{"content":"first"}}]}\n\n');
    res.on('close', () => { aborted = true; });
    const interval = setInterval(() => res.write('data: {"choices":[{"delta":{"content":"x"}}]}\n\n'), 10);
    res.on('close', () => clearInterval(interval));
  });
  const upstreamPort = await listen(upstream);
  const gateway = createGateway(testConfig({ url: `http://127.0.0.1:${upstreamPort}/chat`, key: 'key' }), authenticateTestUser);
  const gatewayPort = await listen(gateway);
  t.after(async () => { await close(gateway); await close(upstream); });
  await new Promise((resolve, reject) => {
    const req = http.request({ hostname: '127.0.0.1', port: gatewayPort, path: '/v1/chat', method: 'POST', headers: { host: `127.0.0.1:${gatewayPort}`, 'content-type': 'application/json', authorization: 'Bearer valid-test-token' } }, res => { res.once('data', () => { req.destroy(); resolve(); }); });
    req.on('error', err => { if (err.code !== 'ECONNRESET') reject(err); }); req.end(JSON.stringify({ messages: [{ role: 'user', content: 'cancel' }] }));
  });
  for (let i = 0; i < 20 && !aborted; i++) await new Promise(r => setTimeout(r, 10));
  assert.equal(aborted, true);
});


test('verifies signed Firebase claims with an offline RSA key', async () => {
  const { generateKeyPair, SignJWT } = await import('jose');
  const { verifyFirebaseToken } = await import('./server.js');
  const { privateKey, publicKey } = await generateKeyPair('RS256');
  const project = 'test-project';
  const now = Math.floor(Date.now() / 1000);
  const claims = { firebase: { sign_in_provider: 'password' }, auth_time: now, iat: now, exp: now + 600,
    iss: `https://securetoken.google.com/${project}`, aud: project, sub: 'test-user' };
  const sign = overrides => new SignJWT({ ...claims, ...overrides }).setProtectedHeader({ alg: 'RS256' }).sign(privateKey);
  assert.equal(await verifyFirebaseToken(await sign({}), project, publicKey), 'test-user');
  for (const overrides of [{ aud: 'other' }, { exp: now - 60 }, { exp: undefined }, { firebase: { sign_in_provider: 'anonymous' } }]) {
    await assert.rejects(verifyFirebaseToken(await sign(overrides), project, publicKey));
  }
});
