import test from 'node:test';
import assert from 'node:assert/strict';
import http from 'node:http';
import net from 'node:net';
import { once } from 'node:events';
import { configuration, createGateway, listenOptions, TOOL_DEFINITIONS } from './server.js';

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
    let text = ''; res.setEncoding('utf8'); res.on('data', x => text += x); res.on('end', () => resolve({ status: res.statusCode, headers: res.headers, lines: text.trim().split('\n').filter(Boolean).map(JSON.parse) }));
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
  assert.equal(failure.status, 502); assert.deepEqual(failure.lines, [{ type: 'error', code: 'upstream_unavailable', message: 'Upstream request failed.' }]);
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

// ---- Stage 5 Step 0: additive structured tool protocol ----

const sse = (res, payload) => res.write(`data: ${JSON.stringify(payload)}\n\n`);
const textDelta = text => ({ choices: [{ delta: { content: text } }] });
const toolDelta = toolCalls => ({ choices: [{ delta: { tool_calls: toolCalls } }] });
const weatherTool = (name = 'get_weather') => ({
  type: 'function',
  function: {
    name,
    description: 'Look up current weather for a city.',
    parameters: { type: 'object', properties: { city: { type: 'string', description: 'City name' } }, required: ['city'], additionalProperties: false },
  },
});
const emptyArgsTool = (name = 'list_notes') => ({
  type: 'function',
  function: { name, description: 'List saved notes.', parameters: { type: 'object', properties: {}, additionalProperties: false } },
});
const startUpstream = async (t, respond, capture = {}) => {
  const server = http.createServer(async (req, res) => {
    let text = '';
    for await (const chunk of req) text += chunk;
    capture.body = JSON.parse(text);
    respond(res);
  });
  const port = await listen(server);
  t.after(async () => close(server));
  return `http://127.0.0.1:${port}/v1/chat/completions`;
};
const startGateway = async (t, url, logs = []) => {
  const gateway = createGateway(testConfig({ url }), authenticateTestUser, entry => logs.push(entry));
  const port = await listen(gateway);
  t.after(async () => close(gateway));
  return port;
};
const runToolStream = async (t, tools, chunks, body = { messages: [{ role: 'user', content: 'Act.' }] }) => {
  const capture = {};
  const url = await startUpstream(t, res => {
    res.writeHead(200, { 'content-type': 'text/event-stream' });
    for (const chunk of chunks) sse(res, chunk);
    res.end('data: [DONE]\n\n');
  }, capture);
  const port = await startGateway(t, url);
  return { result: await request(port, tools ? { ...body, tools } : body), capture };
};

test('ordinary chat stays backward compatible and forwards a plain message array', async t => {
  const capture = {};
  const url = await startUpstream(t, res => {
    res.writeHead(200, { 'content-type': 'text/event-stream' });
    sse(res, textDelta('hi'));
    res.end('data: [DONE]\n\n');
  }, capture);
  const port = await startGateway(t, url);
  const result = await request(port, { messages: [{ role: 'user', content: 'hello' }] });
  assert.equal(result.status, 200);
  assert.deepEqual(result.lines, [{ type: 'delta', text: 'hi' }, { type: 'done' }]);
  assert.deepEqual(Object.keys(capture.body).sort(), ['max_tokens', 'messages', 'model', 'stream']);
  assert.equal(capture.body.messages[0].role, 'system');
  assert.match(capture.body.messages[0].content, /no tools or access to the device/);
  assert.deepEqual(capture.body.messages.slice(1), [{ role: 'user', content: 'hello' }]);
});

test('rejects invalid or unbounded tool definitions before contacting the provider', async t => {
  let hits = 0;
  const url = await startUpstream(t, res => {
    hits++;
    res.writeHead(200, { 'content-type': 'text/event-stream' });
    res.end('data: [DONE]\n\n');
  });
  const port = await startGateway(t, url);
  const messages = [{ role: 'user', content: 'check' }];
  const badTools = [
    [],
    [weatherTool(), weatherTool()],
    Array.from({ length: 17 }, (_, i) => weatherTool(`tool_${i}`)),
    [{ type: 'function', function: { name: 'Bad Name', parameters: { type: 'object', properties: {} } } }],
    [{ ...weatherTool(), extra: true }],
    [{ type: 'function', function: { ...weatherTool().function, extra: 1 } }],
    [{ type: 'function', function: { name: 'get_weather', parameters: [] } }],
    [{ type: 'function', function: { name: 'get_weather', parameters: { type: 'object', properties: { city: { type: 'array' } } } } }],
    [{ type: 'function', function: { name: 'get_weather', parameters: { type: 'object', properties: { city: { type: 'string' } }, required: ['town'] } } }],
    [{ type: 'function', function: { name: 'get_weather', parameters: { type: 'object', properties: {}, extra: true } } }],
    [{ type: 'function', function: { name: 'get_weather', description: '', parameters: { type: 'object', properties: {} } } }],
  ];
  for (const tools of badTools) {
    assert.equal((await request(port, { messages, tools })).status, 400, JSON.stringify(tools));
  }
  assert.equal((await request(port, { messages, tools: [weatherTool()], max_tokens: 10 })).status, 400);
  assert.equal(hits, 0);
});

test('emits validated structured tool calls without logging private values', async t => {
  const capture = {}, logs = [];
  const url = await startUpstream(t, res => {
    res.writeHead(200, { 'content-type': 'text/event-stream' });
    sse(res, textDelta('Checking the forecast. '));
    sse(res, toolDelta([{ index: 0, id: 'call_abc123', type: 'function', function: { name: 'get_weather', arguments: '{"city":' } }]));
    sse(res, toolDelta([{ index: 0, function: { arguments: '"Paris"}' } }]));
    res.end('data: [DONE]\n\n');
  }, capture);
  const port = await startGateway(t, url, logs);
  const tools = [weatherTool()];
  const result = await request(port, { messages: [{ role: 'user', content: 'Weather in Paris?' }], tools });
  assert.equal(result.status, 200);
  assert.deepEqual(result.lines, [
    { type: 'delta', text: 'Checking the forecast. ' },
    { type: 'tool_call', id: 'call_abc123', name: 'get_weather', arguments: { city: 'Paris' } },
    { type: 'done' },
  ]);
  assert.deepEqual(capture.body.tools, tools);
  assert.match(capture.body.messages[0].content, /declared device tools/);
  const logText = JSON.stringify(logs);
  assert.equal(logText.includes('get_weather'), false);
  assert.equal(logText.includes('Paris'), false);
  assert.deepEqual(logs.filter(entry => entry.event === 'ndjson_stream').map(entry => entry.tool_calls), [1]);
});

test('emits each parallel tool call once, in index order', async t => {
  const { result } = await runToolStream(t, [emptyArgsTool()], [toolDelta([
    { index: 1, id: 'call_second', type: 'function', function: { name: 'list_notes', arguments: '{}' } },
    { index: 0, id: 'call_first', type: 'function', function: { name: 'list_notes', arguments: '{}' } },
  ])]);
  assert.equal(result.status, 200);
  assert.deepEqual(result.lines, [
    { type: 'tool_call', id: 'call_first', name: 'list_notes', arguments: {} },
    { type: 'tool_call', id: 'call_second', name: 'list_notes', arguments: {} },
    { type: 'done' },
  ]);
});

test('round-trips its own structured tool_call event into the next request', async t => {
  const tools = [weatherTool()];
  const first = await runToolStream(t, tools, [toolDelta([
    { index: 0, id: 'call_abc123', type: 'function', function: { name: 'get_weather', arguments: '{"city":"Paris"}' } },
  ])]);
  const call = first.result.lines.find(event => event.type === 'tool_call');
  assert.deepEqual(call, { type: 'tool_call', id: 'call_abc123', name: 'get_weather', arguments: { city: 'Paris' } });
  const messages = [
    { role: 'user', content: 'Weather in Paris?' },
    { role: 'assistant', content: '', tool_calls: [{ id: call.id, type: 'function', function: { name: call.name, arguments: JSON.stringify(call.arguments) } }] },
    { role: 'tool', tool_call_id: call.id, content: '18 C and clear.' },
  ];
  const second = await runToolStream(t, tools, [textDelta('It is 18 C.')], { messages });
  assert.equal(second.result.status, 200);
  assert.deepEqual(second.result.lines, [{ type: 'delta', text: 'It is 18 C.' }, { type: 'done' }]);
  assert.deepEqual(second.capture.body.messages.slice(1), messages);

  // Parallel calls may be answered in any order, each exactly once.
  const parallel = [
    { role: 'assistant', content: '', tool_calls: [
      { id: 'call_one', type: 'function', function: { name: 'get_weather', arguments: '{"city":"Rome"}' } },
      { id: 'call_two', type: 'function', function: { name: 'get_weather', arguments: '{"city":"Oslo"}' } },
    ] },
    { role: 'tool', tool_call_id: 'call_two', content: 'Cold.' },
    { role: 'tool', tool_call_id: 'call_one', content: 'Warm.' },
  ];
  const third = await runToolStream(t, tools, [textDelta('Done.')], { messages: [{ role: 'user', content: 'Two cities?' }, ...parallel] });
  assert.equal(third.result.status, 200);
  assert.deepEqual(third.capture.body.messages.slice(1), [{ role: 'user', content: 'Two cities?' }, ...parallel]);
});

test('passes through a provider that ignores tool definitions or emits text only', async t => {
  const { result } = await runToolStream(t, [weatherTool()], [
    textDelta('TOOL_CALL {"tool":"get_weather","arguments":{"city":"Paris"}}'),
    textDelta(' Plain answer.'),
  ]);
  assert.equal(result.status, 200);
  assert.deepEqual(result.lines, [
    { type: 'delta', text: 'TOOL_CALL {"tool":"get_weather","arguments":{"city":"Paris"}}' },
    { type: 'delta', text: ' Plain answer.' },
    { type: 'done' },
  ]);
});

test('fails closed on malformed or unrequested provider tool calls', async t => {
  const cases = [
    [toolDelta([{ index: 0, id: 'call_x', type: 'function', function: { name: 'delete_everything', arguments: '{}' } }])],
    [toolDelta([{ index: 0, id: 'call_x', type: 'function', function: { name: 'get_weather', arguments: 'not json' } }])],
    [toolDelta([{ index: 0, id: 'call_x', type: 'function', function: { name: 'get_weather', arguments: '[]' } }])],
    [toolDelta([{ index: 0, type: 'function', function: { name: 'get_weather', arguments: '{}' } }])],
    [toolDelta([{ index: 0, id: 'call_x', type: 'function', function: { name: 'get_weather', arguments: 'x'.repeat(9000) } }])],
    [toolDelta(Array.from({ length: 9 }, (_, i) => ({ index: i, id: `call_${i}`, type: 'function', function: { name: 'get_weather', arguments: '{}' } })))],
    [toolDelta([
      { index: 0, id: 'call_one', type: 'function', function: { name: 'get_weather', arguments: '{}' } },
      { index: 0, id: 'call_two', type: 'function', function: { name: 'get_weather', arguments: '{}' } },
    ])],
  ];
  for (const chunks of cases) {
    const { result } = await runToolStream(t, [weatherTool()], chunks);
    assert.equal(result.status, 502);
    assert.deepEqual(result.lines, [{ type: 'error', code: 'invalid_tool_call', message: 'The model returned an invalid tool call.' }]);
  }
  const unrequested = await runToolStream(t, undefined, [toolDelta([
    { index: 0, id: 'call_x', type: 'function', function: { name: 'get_weather', arguments: '{}' } },
  ])]);
  assert.equal(unrequested.result.status, 502);
  assert.deepEqual(unrequested.result.lines, [{ type: 'error', code: 'invalid_tool_call', message: 'The model returned an invalid tool call.' }]);

  // Once headers and text are on the wire the status cannot change, but the
  // stream still ends with an explicit error event and never a done event.
  const partial = await runToolStream(t, [weatherTool()], [
    textDelta('Partial answer. '),
    toolDelta([{ index: 0, id: 'call_x', type: 'function', function: { name: 'get_weather', arguments: 'not json' } }]),
  ]);
  assert.equal(partial.result.status, 200);
  assert.deepEqual(partial.result.lines, [
    { type: 'delta', text: 'Partial answer. ' },
    { type: 'error', code: 'invalid_tool_call', message: 'The model returned an invalid tool call.' },
  ]);

  const legacy = await runToolStream(t, [weatherTool()], [{ choices: [{ delta: { function_call: { name: 'get_weather', arguments: '{}' } } }] }]);
  assert.equal(legacy.result.status, 502);
  assert.deepEqual(legacy.result.lines, [{ type: 'error', code: 'upstream_unavailable', message: 'Upstream request failed.' }]);
});

test('accepts validated tool results for a subsequent model round', async t => {
  const assistant = {
    role: 'assistant', content: '',
    tool_calls: [{ id: 'call_abc123', type: 'function', function: { name: 'get_weather', arguments: '{"city":"Paris"}' } }],
  };
  const tool = { role: 'tool', tool_call_id: 'call_abc123', content: '18 C and clear.' };
  const messages = [{ role: 'user', content: 'Weather in Paris?' }, assistant, tool];
  const { result, capture } = await runToolStream(t, [weatherTool()], [textDelta('It is 18 C in Paris.')], { messages });
  assert.equal(result.status, 200);
  assert.deepEqual(result.lines, [{ type: 'delta', text: 'It is 18 C in Paris.' }, { type: 'done' }]);
  assert.deepEqual(capture.body.messages.slice(1), messages);
  assert.deepEqual(capture.body.tools, [weatherTool()]);

  const followUp = [...messages, { role: 'user', content: 'Thanks' }];
  const next = await runToolStream(t, [weatherTool()], [textDelta('Welcome.')], { messages: followUp });
  assert.equal(next.result.status, 200);
  assert.deepEqual(next.capture.body.messages.slice(1), followUp);
});

test('rejects forged, orphaned or incomplete tool rounds', async t => {
  let hits = 0;
  const url = await startUpstream(t, res => {
    hits++;
    res.writeHead(200, { 'content-type': 'text/event-stream' });
    res.end('data: [DONE]\n\n');
  });
  const port = await startGateway(t, url);
  const assistant = {
    role: 'assistant', content: 'Checking.',
    tool_calls: [{ id: 'call_abc123', type: 'function', function: { name: 'get_weather', arguments: '{"city":"Paris"}' } }],
  };
  const tool = { role: 'tool', tool_call_id: 'call_abc123', content: '18 C and clear.' };
  const user = { role: 'user', content: 'Weather in Paris?' };
  const cases = [
    [{ messages: [user, assistant, tool] }],
    [{ messages: [user, assistant] }],
    [{ messages: [user, tool], tools: [weatherTool()] }],
    [{ messages: [user, assistant, { ...tool, tool_call_id: 'call_other' }], tools: [weatherTool()] }],
    [{ messages: [user, assistant, { role: 'user', content: 'next' }], tools: [weatherTool()] }],
    [{ messages: [user, assistant, tool, tool], tools: [weatherTool()] }],
    [{ messages: [user, assistant, { ...tool, extra: true }], tools: [weatherTool()] }],
    [{ messages: [user, assistant, { ...tool, content: 'x'.repeat(16385) }], tools: [weatherTool()] }],
    [{ messages: [user, { ...assistant, tool_calls: [{ ...assistant.tool_calls[0], id: 'bad id' }] }, tool], tools: [weatherTool()] }],
    [{ messages: [user, { ...assistant, tool_calls: [{ ...assistant.tool_calls[0], function: { name: 'get_weather', arguments: 'x'.repeat(8193) } }] }, tool], tools: [weatherTool()] }],
    [{ messages: [user, { ...assistant, tool_calls: [{ ...assistant.tool_calls[0], function: { name: 'other_tool', arguments: '{}' } }] }, tool], tools: [weatherTool()] }],
    [{ messages: [user, { ...assistant, tool_calls: [{ ...assistant.tool_calls[0], function: { name: 'get_weather', arguments: 'not json' } }] }, tool], tools: [weatherTool()] }],
    [{ messages: [user, { ...assistant, tool_calls: [{ ...assistant.tool_calls[0], id: 'call_dup' }, { ...assistant.tool_calls[0], id: 'call_dup' }] }, tool], tools: [weatherTool()] }],
  ];
  for (const body of cases) assert.equal((await request(port, body)).status, 400, JSON.stringify(body));
  const tooMany = Array.from({ length: 5 }, (_, i) => ({
    role: 'assistant', content: '',
    tool_calls: Array.from({ length: 8 }, (_v, j) => ({ id: `call_${i}_${j}`, type: 'function', function: { name: 'get_weather', arguments: '{}' } })),
  })).flatMap(message => [message, ...message.tool_calls.map(call => ({ role: 'tool', tool_call_id: call.id, content: 'ok' }))]);
  assert.equal((await request(port, { messages: [user, ...tooMany], tools: [weatherTool()] })).status, 400);
  assert.equal(hits, 0);
});

test('health check answers for localhost Host when bound publicly', async t => {
  const gateway = createGateway(testConfig(), authenticateTestUser, () => {});
  gateway.listen(0, '0.0.0.0');
  await once(gateway, 'listening');
  t.after(async () => { await close(gateway); });
  const port = gateway.address().port;
  const result = await new Promise((resolve, reject) => {
    http.get({ hostname: '127.0.0.1', port, path: '/healthz', headers: { host: `localhost:${port}` } }, res => {
      let text = ''; res.setEncoding('utf8'); res.on('data', x => text += x); res.on('end', () => resolve({ status: res.statusCode, body: JSON.parse(text) }));
    }).on('error', reject);
  });
  assert.deepEqual(result, { status: 200, body: { status: 'ok' } });
});

// ---- Error-path hardening: fast coded errors, bounded auth/upstream ----

test('unauthenticated chat is rejected fast with a coded 401 JSON error', async t => {
  const gateway = createGateway(testConfig(), authenticateTestUser, () => {});
  const port = await listen(gateway);
  t.after(async () => close(gateway));
  const body = { messages: [{ role: 'user', content: 'hi' }] };
  for (const authorization of ['', 'Bearer ', 'Basic abc']) {
    const started = Date.now();
    const result = await request(port, body, { authorization });
    assert.equal(result.status, 401);
    assert.match(result.headers['content-type'], /application\/json/);
    assert.deepEqual(result.lines, [{ type: 'error', code: 'unauthorized', message: 'Authentication required.' }]);
    assert.ok(Date.now() - started < 1000, 'unauthenticated rejection must be fast');
  }
  const invalid = await request(port, body, { authorization: 'Bearer invalid' });
  assert.equal(invalid.status, 401);
  assert.equal(invalid.lines[0].code, 'unauthorized');
});

test('unauthenticated request with a stalled partial body still gets its 401', async t => {
  const gateway = createGateway(testConfig(), authenticateTestUser, () => {});
  const port = await listen(gateway);
  t.after(async () => close(gateway));
  const started = Date.now();
  const received = await new Promise((resolve, reject) => {
    const socket = net.connect(port, '127.0.0.1', () => {
      socket.write(`POST /v1/chat HTTP/1.1\r\nHost: 127.0.0.1:${port}\r\nContent-Type: application/json\r\nContent-Length: 100\r\n\r\n0123456789`);
    });
    let text = '';
    socket.setEncoding('utf8');
    socket.on('data', chunk => { text += chunk; });
    socket.on('close', () => resolve(text));
    socket.on('error', err => { if (text) resolve(text); else reject(err); });
    setTimeout(() => { socket.destroy(); reject(new Error('no response to partial-body unauthenticated request')); }, 3000);
  });
  assert.match(received, /401 Unauthorized/);
  assert.match(received, /"code":"unauthorized"/);
  assert.ok(Date.now() - started < 2500);
});

test('stalled authentication times out as a coded 503, never a hang', async t => {
  const gateway = createGateway(
    testConfig({ authTimeoutMs: 50 }),
    () => new Promise(() => {}), // e.g. a JWKS fetch whose body stalls
    () => {},
  );
  const port = await listen(gateway);
  t.after(async () => close(gateway));
  const started = Date.now();
  const result = await request(port, { messages: [{ role: 'user', content: 'hi' }] });
  assert.equal(result.status, 503);
  assert.equal(result.lines[0].code, 'auth_timeout');
  assert.ok(Date.now() - started < 2000);
});

test('JWKS network failure is a retryable 503, not a sign-out 401', async () => {
  const { generateKeyPair, SignJWT } = await import('jose');
  const { verifyFirebaseToken } = await import('./server.js');
  const { privateKey } = await generateKeyPair('RS256');
  const now = Math.floor(Date.now() / 1000);
  const token = await new SignJWT({
    firebase: { sign_in_provider: 'password' }, auth_time: now, iat: now, exp: now + 600,
    iss: 'https://securetoken.google.com/test-project', aud: 'test-project', sub: 'test-user',
  }).setProtectedHeader({ alg: 'RS256', kid: 'test' }).sign(privateKey);
  const offlineKeys = async () => { throw Object.assign(new Error('getaddrinfo failed'), { code: 'ENOTFOUND' }); };
  await assert.rejects(verifyFirebaseToken(token, 'test-project', offlineKeys),
    err => err.status === 503 && err.code === 'auth_unavailable');
});

test('upstream rate limit and timeout keep their own status and code', async t => {
  const limited = await startUpstream(t, res => res.writeHead(429, { 'retry-after': '17' }).end());
  const limitedPort = await startGateway(t, limited);
  const rateLimited = await request(limitedPort, { messages: [{ role: 'user', content: 'hi' }] });
  assert.equal(rateLimited.status, 429);
  assert.equal(rateLimited.lines[0].code, 'rate_limited');
  assert.equal(rateLimited.headers['retry-after'], '17');

  const slow = await startUpstream(t, res => setTimeout(() => {
    res.writeHead(200, { 'content-type': 'text/event-stream' });
    res.end('data: [DONE]\n\n');
  }, 500));
  const gateway = createGateway(testConfig({ url: slow, upstreamTimeoutMs: 50 }), authenticateTestUser, () => {});
  const slowPort = await listen(gateway);
  t.after(async () => close(gateway));
  const started = Date.now();
  const timedOut = await request(slowPort, { messages: [{ role: 'user', content: 'hi' }] });
  assert.equal(timedOut.status, 504);
  assert.equal(timedOut.lines[0].code, 'upstream_timeout');
  assert.ok(Date.now() - started < 2000);
});

test('upstream 402 payment required keeps its own status and code', async t => {
  const broke = await startUpstream(t, res => res.writeHead(402).end());
  const port = await startGateway(t, broke);
  const result = await request(port, { messages: [{ role: 'user', content: 'hi' }] });
  assert.equal(result.status, 402);
  assert.equal(result.lines[0].code, 'upstream_payment_required');
  assert.match(result.lines[0].message, /balance or credits/);
});

test('an upstream stream with no reply text is an empty-reply error, not done', async t => {
  const url = await startUpstream(t, res => {
    res.writeHead(200, { 'content-type': 'text/event-stream' });
    res.end('data: [DONE]\n\n');
  });
  const port = await startGateway(t, url);
  const result = await request(port, { messages: [{ role: 'user', content: 'hi' }] });
  assert.equal(result.status, 502);
  assert.deepEqual(result.lines, [{
    type: 'error', code: 'empty_reply',
    message: 'The AI service returned an empty reply. Please try again.',
  }]);
});


test('device tool definitions mirror the Android registry and are accepted', async t => {
  assert.equal(TOOL_DEFINITIONS.length, 16);
  assert.deepEqual(TOOL_DEFINITIONS.map(tool => tool.function.name), [
    'launch_app', 'open_website', 'get_weather', 'translate_text', 'open_dialer',
    'set_alarm', 'open_app', 'play_media', 'make_call', 'send_message',
    'device_control', 'set_brightness', 'set_timer', 'share_text',
    'device_info', 'quick_action',
  ]);
  for (const tool of TOOL_DEFINITIONS) {
    assert.equal(tool.type, 'function');
    assert.equal(tool.function.parameters.type, 'object');
    assert.equal(tool.function.parameters.additionalProperties, false);
  }
  const makeCall = TOOL_DEFINITIONS.find(tool => tool.function.name === 'make_call');
  assert.deepEqual(makeCall.function.parameters.required, ['target']);
  assert.equal(makeCall.function.parameters.properties.direct.type, 'boolean');

  // The full definition set passes gateway validation, is forwarded to the
  // provider, and the system guidance covers the device tools. A streamed
  // device tool call comes back on the same NDJSON contract.
  const tools = structuredClone(TOOL_DEFINITIONS);
  const { result, capture } = await runToolStream(t, tools, [
    toolDelta([{ index: 0, id: 'call_1', type: 'function',
      function: { name: 'device_control', arguments: '{"setting":"flashlight","value":"on"}' } }]),
    textDelta(''),
  ]);
  assert.equal(result.status, 200);
  assert.deepEqual(result.lines, [
    { type: 'tool_call', id: 'call_1', name: 'device_control',
      arguments: { setting: 'flashlight', value: 'on' } },
    { type: 'done' },
  ]);
  assert.deepEqual(capture.body.tools, tools);
  assert.match(capture.body.messages[0].content, /declared device tools/);
  assert.match(capture.body.messages[0].content, /open_app for app names/);
  assert.match(capture.body.messages[0].content, /direct=true only when the user explicitly/);
  assert.match(capture.body.messages[0].content, /does not let apps toggle those directly/);
});
