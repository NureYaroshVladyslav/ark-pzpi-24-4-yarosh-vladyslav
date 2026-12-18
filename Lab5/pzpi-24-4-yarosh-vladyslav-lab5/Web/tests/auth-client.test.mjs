// Test the actual TypeScript HTTP client with mocked fetch/storage; no backend or real accounts required.
import {test} from 'node:test';
import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import ts from 'typescript';
const source = readFileSync(new URL('../src/core/api/httpClient.ts', import.meta.url), 'utf8');
const {outputText} = ts.transpileModule(source, {compilerOptions:{target:ts.ScriptTarget.ES2022,module:ts.ModuleKind.ESNext}});
const stored = new Map();
globalThis.sessionStorage = {getItem:k=>stored.get(k)??null,setItem:(k,v)=>stored.set(k,v),removeItem:k=>stored.delete(k)};
const client = await import('data:text/javascript;base64,'+Buffer.from(outputText).toString('base64'));
const ok = () => Response.json({ok:true});
test('session handling and authenticated requests', async t=>{
  await t.test('protected JSON and export requests carry the current token', async()=>{
    client.setSessionToken('test-token-A');
    globalThis.fetch=async(url,options)=>{assert.equal(options.headers.get('Authorization'),'Bearer test-token-A');assert.equal(options.cache,'no-store');return ok();};
    assert.deepEqual(await client.requestJSON('/api/products'),{ok:true});
    await client.requestResponse('/api/export?format=csv');
    assert.equal(stored.get('smartnutrition:session:v1'),'test-token-A');
  });
  await t.test('login does not receive existing token, and wrong password does not clear current session', async()=>{
    globalThis.fetch=async(url,options)=>{assert.equal(options.headers.get('Authorization'),null);return Response.json({detail:'bad credentials'},{status:401});};
    await assert.rejects(client.requestJSON('/api/auth/login',{method:'POST',body:'{}'},false),{status:401});
    assert.equal(client.getSessionToken(),'test-token-A');
  });
  await t.test('public health and external URL do not receive token',async()=>{
    globalThis.fetch=async(url,options)=>{assert.equal(options.headers.get('Authorization'),null);return ok();};
    await client.requestJSON('/health');
    await client.requestJSON('https://example.invalid/api/test');
  });
  await t.test('protected 401 clears session and notifies UI',async()=>{
    let notified=0; const unsubscribe=client.subscribeSession(()=>notified++);
    globalThis.fetch=async()=>Response.json({detail:'expired'},{status:401});
    await assert.rejects(client.requestJSON('/api/auth/me'),{status:401});
    assert.equal(client.getSessionToken(),null);assert.equal(stored.size,0);assert.equal(notified,1);unsubscribe();
  });
  await t.test('network error does not clear session',async()=>{
    client.setSessionToken('test-token-B');globalThis.fetch=async()=>{throw new Error('offline');};
    await assert.rejects(client.requestJSON('/api/auth/me'),/Немає з’єднання/);assert.equal(client.getSessionToken(),'test-token-B');
  });
  await t.test('late response from previous account cannot be used',async()=>{
    let resolve,signal;
    globalThis.fetch=async(url,options)=>{signal=options.signal;return new Promise(r=>{resolve=r;});};
    const pending=client.requestJSON('/api/products');
    client.setSessionToken('test-token-C');assert.equal(signal.aborted,true);
    resolve(ok());await assert.rejects(pending,/Сеанс завершено/);assert.equal(client.getSessionToken(),'test-token-C');
  });
  await t.test('stale 401 cannot clear new account',async()=>{
    let resolve;globalThis.fetch=async()=>new Promise(r=>{resolve=r;});
    const pending=client.requestJSON('/api/products');client.setSessionToken('test-token-D');
    resolve(Response.json({detail:'old'},{status:401}));await assert.rejects(pending,/Сеанс завершено/);assert.equal(client.getSessionToken(),'test-token-D');
  });
  await t.test('logout removes credentials and invalidates pending export',async()=>{
    const version=client.sessionVersion();client.setSessionToken(null);assert.equal(stored.size,0);assert.throws(()=>client.assertSession(version),/Сеанс завершено/);
  });
});
