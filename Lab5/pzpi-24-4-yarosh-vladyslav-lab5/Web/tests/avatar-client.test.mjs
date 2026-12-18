// Test the actual repository and HTTP client with synthetic records and mocked fetch.
import {test, after} from 'node:test';
import assert from 'node:assert/strict';
import {mkdtempSync, readFileSync, writeFileSync, mkdirSync, rmSync} from 'node:fs';
import {tmpdir} from 'node:os';
import {dirname, join, resolve, relative} from 'node:path';
import {fileURLToPath, pathToFileURL} from 'node:url';
import ts from 'typescript';

const root = fileURLToPath(new URL('../src/', import.meta.url));
const temp = mkdtempSync(join(tmpdir(), 'sn-avatar-'));
writeFileSync(join(temp, 'package.json'), '{"type":"module"}');
after(() => rmSync(temp, {recursive:true, force:true}));
const compiled = new Set();
function compile(path) {
  const source = resolve(root, path);
  const target = join(temp, relative(root, source).replace(/\.ts$/, '.js'));
  if (compiled.has(source)) return target;
  compiled.add(source);
  const {outputText} = ts.transpileModule(readFileSync(source, 'utf8'), {
    compilerOptions:{target:ts.ScriptTarget.ES2022, module:ts.ModuleKind.ESNext},
  });
  const result = outputText.replace(/(from\s+['"])(\.[^'"]+)(['"])/g, (_, prefix, spec, suffix) => {
    compile(resolve(dirname(source), spec + '.ts'));
    return prefix + spec + '.js' + suffix;
  });
  mkdirSync(dirname(target), {recursive:true});
  writeFileSync(target, result);
  return target;
}
const storage = new Map();
globalThis.sessionStorage = {getItem:k=>storage.get(k)??null,setItem:(k,v)=>storage.set(k,v),removeItem:k=>storage.delete(k)};
const {authRepository,MAX_AVATAR_BYTES} = await import(pathToFileURL(compile('data/repositories/authRepository.ts')));
const client = await import(pathToFileURL(compile('core/api/httpClient.ts')));
const path='/api/auth/me/avatar';
const account={id:'qa',name:'QA Test',email:'qa@example.test',created_at:'2026-12-10',avatar_url:path,avatar_version:'v1'};
const file = new File([new Uint8Array([255,216,255,217])],'qa.jpg',{type:'image/jpeg'});
const photo = ()=>new Response(new Uint8Array([255,216,255,217]),{headers:{'Content-Type':'image/jpeg'}});
function check(url,options,method='GET') {
  assert.equal(url,path);assert.equal(options.method??'GET',method);
  assert.equal(options.headers.get('Authorization'),'Bearer qa-token');assert.equal(options.cache,'no-store');
}
test('private avatar API and session handling', async t=>{
  client.setSessionToken('qa-token');
  await t.test('upload sends multipart with file field and lets browser set boundary',async()=>{
    globalThis.fetch=async(url,options)=>{check(url,options,'PUT');assert.ok(options.body instanceof FormData);assert.equal(options.body.get('file').name,'qa.jpg');assert.equal(options.headers.get('Content-Type'),null);return Response.json(account);};
    assert.deepEqual(await authRepository.uploadAvatar(file),account);
  });
  await t.test('get uses bearer token and returns a JPEG blob',async()=>{
    globalThis.fetch=async(url,options)=>{check(url,options);assert.equal(options.headers.get('Accept'),'image/jpeg');return photo();};
    const blob=await authRepository.getAvatar();assert.equal(blob.type,'image/jpeg');assert.equal(blob.size,4);
  });
  await t.test('delete accepts 204 with no response body',async()=>{
    globalThis.fetch=async(url,options)=>{check(url,options,'DELETE');return new Response(null,{status:204});};
    await authRepository.deleteAvatar();
  });
  await t.test('missing avatar reports 404 without clearing session',async()=>{
    globalThis.fetch=async()=>Response.json({detail:'Аватар відсутній'},{status:404});
    await assert.rejects(authRepository.getAvatar(),{status:404});assert.equal(client.getSessionToken(),'qa-token');
  });
  await t.test('bad file types, empty and oversized files are rejected before sending',async()=>{
    globalThis.fetch=async()=>{assert.fail('invalid file sent');};
    await assert.rejects(authRepository.uploadAvatar(new File(['x'],'qa.txt',{type:'text/plain'})),/JPEG/);
    await assert.rejects(authRepository.uploadAvatar(new File([],'empty.png',{type:'image/png'})),/порожній/);
    await assert.rejects(authRepository.uploadAvatar(new File([new Uint8Array(MAX_AVATAR_BYTES+1)],'big.png',{type:'image/png'})),/завеликий/);
  });
  await t.test('server validation message is preserved',async()=>{
    globalThis.fetch=async()=>Response.json({detail:'Не вдалося прочитати зображення.'},{status:422});
    await assert.rejects(authRepository.uploadAvatar(file),/Не вдалося прочитати/);
  });
  await t.test('unexpected non-image body is rejected',async()=>{
    globalThis.fetch=async()=>Response.json({ok:true});await assert.rejects(authRepository.getAvatar(),/некоректне зображення/);
  });
  await t.test('late blob from old session is rejected even after response headers',async()=>{
    let resolveBlob,started;const reading=new Promise(r=>{started=r;});
    globalThis.fetch=async()=>({ok:true,blob:()=>{started();return new Promise(r=>{resolveBlob=r;});}});
    const pending=authRepository.getAvatar();await reading;client.setSessionToken('next-token');resolveBlob(new Blob(['x'],{type:'image/jpeg'}));
    await assert.rejects(pending,/Сеанс завершено/);assert.equal(client.getSessionToken(),'next-token');
  });
  await t.test('401 clears expired session',async()=>{
    globalThis.fetch=async()=>Response.json({detail:'expired'},{status:401});await assert.rejects(authRepository.getAvatar(),{status:401});assert.equal(client.getSessionToken(),null);
  });
});
