// Exercise the actual repository and authenticated HTTP client without real accounts.
import {test} from 'node:test';
import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import ts from 'typescript';
function compile(path) {
  return ts.transpileModule(readFileSync(new URL(path,import.meta.url),'utf8'),{compilerOptions:{target:ts.ScriptTarget.ES2022,module:ts.ModuleKind.ESNext}}).outputText;
}
const asModule = source => 'data:text/javascript;base64,'+Buffer.from(source).toString('base64');
const storage=new Map();
globalThis.sessionStorage={getItem:k=>storage.get(k)??null,setItem:(k,v)=>storage.set(k,v),removeItem:k=>storage.delete(k)};
const clientUrl=asModule(compile('../src/core/api/httpClient.ts'));
const client=await import(clientUrl);
const {measurementArchiveRepository:repo,parseArchiveMeasurement:parse,mergeArchiveRows:merge,filterArchiveRows:filter,archiveSourceLabel:label}=await import(asModule(compile('../src/data/repositories/measurementArchiveRepository.ts').replace('../../core/api/httpClient',clientUrl)));
const m={id:'10000000-0000-4000-8000-000000000001',measurement_id:'20000000-0000-4000-8000-000000000002',device_id:'sim-test',mass_grams:123.45,unit:'g',source:'simulation',created_at:'2026-12-12T18:00:00Z'};
const qa={...m,id:'10000000-0000-4000-8000-000000000003',source:'esp32',device_id:'QA-WEB-ESP32-TEST'};
function mock(data,offset=0,status=200){client.setSessionToken('synthetic-token');globalThis.fetch=async(url,options)=>{assert.equal(url,`/api/measurements?limit=100&offset=${offset}`);assert.equal(options.headers.get('Authorization'),'Bearer synthetic-token');assert.equal(options.method??'GET','GET');return Response.json(data,{status});};}
test('authenticated GET preserves decimal mass and both sources',async()=>{mock([qa,m]);assert.deepEqual(await repo.list(),[qa,m]);});
test('pagination and empty archive',async()=>{mock([],100);assert.deepEqual(await repo.list(100),[]);});
test('invalid offsets rejected without a request',async()=>{globalThis.fetch=()=>{assert.fail('unexpected request');};for(const v of [-1,1.5,NaN,Infinity])await assert.rejects(repo.list(v));});
test('invalid records rejected',()=>{for(const patch of [{id:'invalid'},{measurement_id:'x'},{mass_grams:0},{mass_grams:Infinity},{mass_grams:100001},{mass_grams:'250'},{unit:'kg'},{source:'other'},{device_id:''},{created_at:'bad'}])assert.throws(()=>parse({...m,...patch}));});
test('invalid list and duplicate ids rejected',async()=>{for(const data of [{rows:[m]},[m,m],Array(101).fill(m)]){mock(data);await assert.rejects(repo.list());}});
test('filters and counts use loaded rows only; QA source remains explicit',()=>{assert.deepEqual(filter([qa,m],'all'),[qa,m]);assert.deepEqual(filter([qa,m],'esp32'),[qa]);assert.deepEqual(filter([qa,m],'simulation'),[m]);assert.equal(label(qa),'ESP32 · QA-тест');assert.equal(label(m),'Симуляція');assert.equal(label({...qa,device_id:'device'}),'ESP32 · заявлене джерело');});
test('pagination merge retains order and suppresses repeated IDs',()=>{assert.deepEqual(merge([qa],[qa,m]),[qa,m]);});
test('server failure and offline are not empty lists',async()=>{mock({detail:'unavailable'},0,500);await assert.rejects(repo.list(),{status:500});globalThis.fetch=async()=>{throw new Error('offline');};await assert.rejects(repo.list(),/Немає з’єднання/);});
test('late response from another session rejected',async()=>{client.setSessionToken('A');let finish;globalThis.fetch=()=>new Promise(r=>{finish=r;});const pending=repo.list();client.setSessionToken('B');finish(Response.json([m]));await assert.rejects(pending,/Сеанс завершено/);});
test('401 invalidates session',async()=>{mock({detail:'expired'},0,401);await assert.rejects(repo.list(),{status:401});assert.equal(client.getSessionToken(),null);});
