import test from 'node:test';
import assert from 'node:assert/strict';
import { mkdtempSync, mkdirSync, readFileSync, writeFileSync, rmSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { dirname, join } from 'node:path';
import { createRequire } from 'node:module';
import { fileURLToPath } from 'node:url';
const require = createRequire(import.meta.url);
const ts = require('typescript');
const root = fileURLToPath(new URL('../', import.meta.url));
const temp = mkdtempSync(join(tmpdir(), 'sn-advisor-state-'));
writeFileSync(join(temp,'package.json'),' {"type":"commonjs"}');
for (const file of ['src/features/advisor/advisorSessionState.ts','src/core/api/httpClient.ts']) {
  const target = join(temp,file.replace(/\.ts$/,'.js'));
  mkdirSync(dirname(target),{recursive:true});
  writeFileSync(target,ts.transpileModule(readFileSync(join(root,file),'utf8'),{compilerOptions:{module:ts.ModuleKind.CommonJS,target:ts.ScriptTarget.ES2022}}).outputText);
}
const key = 'smartnutrition:advisor-session:v1';
const data = new Map();
const oldStorage = globalThis.sessionStorage;
globalThis.sessionStorage = {getItem:k=>data.get(k)??null,setItem:(k,v)=>data.set(k,String(v)),removeItem:k=>data.delete(k)};
const state = require(join(temp,'src/features/advisor/advisorSessionState.js'));
const http = require(join(temp,'src/core/api/httpClient.js'));
const owner = 'qa@example.test';
const date = '2026-12-13';
const selected = ['f3e0231f-1e94-4053-b053-60826437c9ee'];
const fixture = () => ({open:true,tab:'ideas',messages:[{role:'user',content:'Рецепт?'},{role:'assistant',content:'Ідея.'}],draft:'Продовжуй',query:'рис',selected,cuisine:'italian',date,result:{key:state.advisorContextKey(date,'italian',selected),value:{date,cuisine:'italian',entry_count:1,meal_count:1,summary:'Запис',source:'gemini',ideas:[{title:'Рис',description:'Опис',ingredients:['Рис']}]}}});
test('restores chat, draft, ideas and parameters after a reload',()=>{
  state.writeAdvisorState(owner,fixture());
  assert.deepEqual(state.readAdvisorState(owner,'2026-12-14'),fixture());
});
test('another account never restores old state',()=>{
  assert.equal(state.readAdvisorState('other@example.test',date).messages.length,0);
  assert.equal(state.readAdvisorState('other@example.test',date).result,null);
});
test('consent and pending request data are never serialized',()=>{
  state.writeAdvisorState(owner,{...fixture(),consent:true,chatConsentVersion:1,busy:true});
  assert.ok(!/consent|busy/i.test(data.get(key)));
});
test('mismatched context discards old ideas',()=>{
  state.writeAdvisorState(owner,{...fixture(),cuisine:'asian'});
  assert.equal(state.readAdvisorState(owner,date).result,null);
});
test('corrupt storage falls back to a new chat',()=>{
  data.set(key,'{broken'); assert.deepEqual(state.readAdvisorState(owner,date).messages,[]);
});
test('logout and token replacement clear state; same token does not',()=>{
  http.setSessionToken('qa-token'); state.writeAdvisorState(owner,fixture());
  http.setSessionToken('qa-token'); assert.ok(data.has(key));
  http.setSessionToken('another-token'); assert.ok(!data.has(key));
  state.writeAdvisorState(owner,fixture()); http.setSessionToken(null); assert.ok(!data.has(key));
});
test('unavailable storage does not throw',()=>{
  const storage=globalThis.sessionStorage;
  try { globalThis.sessionStorage={getItem(){throw Error('blocked')},setItem(){throw Error('blocked')}};
    assert.equal(state.readAdvisorState(owner,date).result,null); assert.doesNotThrow(()=>state.writeAdvisorState(owner,fixture()));
  } finally { globalThis.sessionStorage=storage; }
});
test.after(()=>{globalThis.sessionStorage=oldStorage;rmSync(temp,{recursive:true,force:true});});
