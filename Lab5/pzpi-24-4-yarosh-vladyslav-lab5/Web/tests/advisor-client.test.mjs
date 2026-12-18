import test, { beforeEach, afterEach, after } from 'node:test';
import assert from 'node:assert/strict';
import { mkdtempSync, mkdirSync, readFileSync, writeFileSync, rmSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { dirname, join } from 'node:path';
import { createRequire } from 'node:module';
import { fileURLToPath } from 'node:url';

// Compile the actual project modules, not copies of their implementation.
// All HTTP responses and tokens below are synthetic. No live API calls.
const require = createRequire(import.meta.url);
const ts = require('typescript');
const root = fileURLToPath(new URL('../', import.meta.url));
const temp = mkdtempSync(join(tmpdir(), 'sn-advisor-test-'));
const originalFetch = globalThis.fetch;
after(() => { rmSync(temp, { recursive: true, force: true }); });
writeFileSync(join(temp, 'package.json'), '{"type":"commonjs"}');
for (const name of [
  'src/core/api/endpoints.ts',
  'src/core/api/httpClient.ts',
  'src/data/repositories/advisorRepository.ts',
]) {
  const source = readFileSync(join(root, name), 'utf8');
  const dest = join(temp, name.replace(/\.ts$/, '.js'));
  mkdirSync(dirname(dest), { recursive: true });
  const compiled = ts.transpileModule(source, {
    fileName: name,
    compilerOptions: { module: ts.ModuleKind.CommonJS, target: ts.ScriptTarget.ES2022 },
  });
  writeFileSync(dest, compiled.outputText);
}
const client = require(join(temp, 'src/core/api/httpClient.js'));
const { advisorRepository } = require(join(temp, 'src/data/repositories/advisorRepository.js'));
const TOKEN = 'qa-advisor-token';
const messages = [
  { role: 'user', content: 'Запропонуй кулінарну ідею.' },
  { role: 'assistant', content: 'Ось один варіант.' },
  { role: 'user', content: 'Розкажи детальніше.' },
];
const payload = {
  date: '2026-12-13',
  product_ids: ['f3e0231f-1e94-4053-b053-60826437c9ee'],
  cuisine: 'italian',
  share_with_ai: true,
};
const local = {
  date: payload.date, entry_count: 0, meal_count: 0, cuisine: payload.cuisine,
  summary: 'За обрану дату записів у щоденнику немає.', source: 'local', ideas: [],
};
const gemini = { ...local, source: 'gemini', ideas: [
  { title: 'Ідея 1', description: 'Опис 1', ingredients: ['Рис'] },
  { title: 'Ідея 2', description: 'Опис 2', ingredients: ['Рис'] },
  { title: 'Ідея 3', description: 'Опис 3', ingredients: ['Рис'] },
] };
const reply = { reply: '**Кулінарна ідея**', source: 'gemini', model: 'qa-model' };
const json = (body, status = 200) => new Response(JSON.stringify(body), {
  status, headers: { 'Content-Type': 'application/json' },
});
function inspect(url, options, path, body) {
  assert.equal(url, path);
  assert.equal(options.method, 'POST');
  const headers = new Headers(options.headers);
  assert.equal(headers.get('Authorization'), `Bearer ${TOKEN}`);
  assert.equal(headers.get('Content-Type'), 'application/json');
  assert.deepEqual(JSON.parse(options.body), body);
}
beforeEach(() => {
  client.setSessionToken(TOKEN);
  globalThis.fetch = async () => { throw new Error('Unexpected fetch'); };
});
afterEach(() => {
  globalThis.fetch = originalFetch;
  client.setSessionToken(null);
});

test('advisor chat sends authenticated history and preserves the reply', async () => {
  let calls = 0;
  globalThis.fetch = async (url, options) => {
    calls++;
    inspect(url, options, '/api/advisor/chat', { messages });
    return json(reply);
  };
  assert.deepEqual(await advisorRepository.chat(messages), reply);
  assert.equal(calls, 1);
});

test('advisor context sends only the selected request fields to the backend', async () => {
  let calls = 0;
  globalThis.fetch = async (url, options) => {
    calls++;
    inspect(url, options, '/api/advisor/context', payload);
    return json(gemini);
  };
  assert.deepEqual(await advisorRepository.context(payload), gemini);
  assert.equal(calls, 1);
});

test('advisor context preserves local fallback and an empty ideas list', async () => {
  globalThis.fetch = async () => json(local);
  assert.deepEqual(await advisorRepository.context(payload), local);
});

test('advisor consent rejection from API is propagated without losing the session', async () => {
  globalThis.fetch = async (url, options) => {
    inspect(url, options, '/api/advisor/context', { ...payload, share_with_ai: false });
    return json({ detail: [{ msg: 'Consent required' }] }, 422);
  };
  await assert.rejects(advisorRepository.context({ ...payload, share_with_ai: false }),
    error => error instanceof client.ApiError && error.status === 422);
  assert.equal(client.getSessionToken(), TOKEN);
});

test('advisor chat 503 reports a controlled error and preserves the session', async () => {
  globalThis.fetch = async () => json({ detail: 'ШІ-порадник тимчасово недоступний.' }, 503);
  await assert.rejects(advisorRepository.chat(messages),
    error => error instanceof client.ApiError && error.status === 503 && error.message === 'ШІ-порадник тимчасово недоступний.');
  assert.equal(client.getSessionToken(), TOKEN);
});

test('advisor network failure is reported without losing the session', async () => {
  globalThis.fetch = async () => { throw new TypeError('offline'); };
  await assert.rejects(advisorRepository.context(payload), client.ApiError);
  assert.equal(client.getSessionToken(), TOKEN);
});

test('advisor 401 clears an expired session', async () => {
  globalThis.fetch = async () => json({ detail: 'Unauthorized' }, 401);
  await assert.rejects(advisorRepository.chat(messages),
    error => error instanceof client.ApiError && error.status === 401);
  assert.equal(client.getSessionToken(), null);
});

test('late advisor chat reply cannot be returned after logout', async () => {
  let resolve, signal;
  globalThis.fetch = (_url, options) => {
    signal = options.signal;
    return new Promise(r => { resolve = r; });
  };
  const pending = advisorRepository.chat(messages);
  client.setSessionToken(null);
  assert.equal(signal.aborted, true);
  resolve(json(reply));
  await assert.rejects(pending, client.ApiError);
  assert.equal(client.getSessionToken(), null);
});

test('late advisor context response cannot cross accounts', async () => {
  let resolve;
  globalThis.fetch = () => new Promise(r => { resolve = r; });
  const pending = advisorRepository.context(payload);
  client.setSessionToken('qa-second-account-token');
  resolve(json(gemini));
  await assert.rejects(pending, client.ApiError);
  assert.equal(client.getSessionToken(), 'qa-second-account-token');
});

test('late advisor 401 cannot invalidate the next account', async () => {
  let resolve;
  globalThis.fetch = () => new Promise(r => { resolve = r; });
  const pending = advisorRepository.context(payload);
  client.setSessionToken('qa-second-account-token');
  resolve(json({ detail: 'Unauthorized' }, 401));
  await assert.rejects(pending, client.ApiError);
  assert.equal(client.getSessionToken(), 'qa-second-account-token');
});
