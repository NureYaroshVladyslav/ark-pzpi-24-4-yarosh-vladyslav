// Test the actual repository and HTTP client with synthetic records and mocked fetch.
import {test, after} from 'node:test';
import assert from 'node:assert/strict';
import {mkdtempSync, readFileSync, writeFileSync, mkdirSync, rmSync} from 'node:fs';
import {tmpdir} from 'node:os';
import {dirname, join, resolve, relative} from 'node:path';
import {fileURLToPath, pathToFileURL} from 'node:url';
import ts from 'typescript';

const root = fileURLToPath(new URL('../src/', import.meta.url));
const temp = mkdtempSync(join(tmpdir(), 'sn-provenance-'));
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
const {productRepository, fromApiProduct, toApiProductPatch} = await import(pathToFileURL(compile('data/repositories/productRepository.ts')));
const {valueSourceLabel} = await import(pathToFileURL(compile('core/utils/productProvenance.ts')));
const client = await import(pathToFileURL(compile('core/api/httpClient.ts')));
client.setSessionToken('qa-test-token');
const apiRecord = {id:'qa-product',name:'QA Fixture',brand:'QA',barcode:null,calories_per_100g:100,protein_per_100g:5,fat_per_100g:4,carbs_per_100g:11,created_at:'2026-01-01T00:00:00Z',value_source:'ocr_reviewed'};
const original = fromApiProduct(apiRecord);
const input = {name:original.name,brand:original.brand,barcode:original.barcode,calories:original.calories,protein:original.protein,fat:original.fat,carbs:original.carbs};
function expectRequest(method, path, body, response) {
  globalThis.fetch = async (url, options) => {
    assert.equal(url,path);
    assert.equal(options.method ?? 'GET',method);
    assert.equal(options.headers.get('Authorization'),'Bearer qa-test-token');
    if(body!==undefined) assert.deepEqual(JSON.parse(options.body),body);
    return Response.json(response);
  };
}
test('maps all supported sources, including unknown',()=>{
  for(const value_source of ['manual','unknown','ocr_reviewed']) assert.equal(fromApiProduct({...apiRecord,value_source}).valueSource,value_source);
});
test('missing and unrecognized sources use unknown',()=>{
  for(const value_source of [undefined,null,'unrecognized']) assert.equal(fromApiProduct({...apiRecord,value_source}).valueSource,'unknown');
});
test('Ukrainian labels are consistent with Android',()=>{
  assert.equal(valueSourceLabel('manual'),'Ручне введення');
  assert.equal(valueSourceLabel('ocr_reviewed'),'OCR · перевірено користувачем');
  assert.equal(valueSourceLabel(undefined),'Невідоме джерело');
});
test('list retains all source values from API',async()=>{
  expectRequest('GET','/api/products',undefined,[apiRecord,{...apiRecord,id:'qa-other',value_source:'manual'}]);
  assert.deepEqual((await productRepository.listRemote()).map(p=>p.valueSource),['ocr_reviewed','manual']);
});
test('manual creation declares manual provenance',async()=>{
  const {id,created_at,...body}=apiRecord;
  expectRequest('POST','/api/products',{...body,value_source:'manual'},{...apiRecord,value_source:'manual'});
  assert.equal((await productRepository.createRemote(input)).valueSource,'manual');
});
test('rename sends only name and preserves server OCR source',async()=>{
  expectRequest('PATCH','/api/products/qa-product',{name:'QA Renamed'},{...apiRecord,name:'QA Renamed'});
  assert.equal((await productRepository.updateRemote(original.id,{...input,name:'QA Renamed'},original)).valueSource,'ocr_reviewed');
});
test('brand and barcode edits do not redeclare the source',()=>{
  assert.deepEqual(toApiProductPatch({...input,brand:'QA New',barcode:'12345678'},original),{brand:'QA New',barcode:'12345678'});
  assert.deepEqual(toApiProductPatch({...input,brand:null},original),{brand:null});
  assert.deepEqual(toApiProductPatch({...input,barcode:null},{...original,barcode:'12345678'}),{barcode:null});
});
test('manual change to any numeric fixture field declares manual',()=>{
  for(const [local,remote] of [['calories','calories_per_100g'],['protein','protein_per_100g'],['fat','fat_per_100g'],['carbs','carbs_per_100g']]) {
    assert.deepEqual(toApiProductPatch({...input,[local]:0},original),{[remote]:0,value_source:'manual'});
  }
});
test('numeric update returns server source',async()=>{
  expectRequest('PATCH','/api/products/qa-product',{protein_per_100g:6,value_source:'manual'},{...apiRecord,protein_per_100g:6,value_source:'manual'});
  assert.equal((await productRepository.updateRemote(original.id,{...input,protein:6},original)).valueSource,'manual');
});
test('no-op and equivalent formatting do not send a source',()=>{
  assert.deepEqual(toApiProductPatch(input,original),{});
  assert.deepEqual(toApiProductPatch({...input,name:' QA Fixture ',brand:' QA ',barcode:''},original),{});
});

test('category codes map to Ukrainian labels and legacy records use other',()=>{
  const labels = {vegetables:'Овочі та зелень',fruit:'Фрукти та ягоди',meat:'М’ясо та птиця',fish:'Риба та морепродукти',dairy:'Молочні продукти',grain:'Крупи та макаронні вироби',bakery:'Хлібобулочні вироби',drinks:'Напої',sweets:'Солодощі',other:'Інше'};
  for(const [category,label] of Object.entries(labels)) {
    const product=fromApiProduct({...apiRecord,category});
    assert.equal(product.categoryCode,category);
    assert.equal(product.category,label);
  }
  for(const category of [undefined,null,'invalid','toString']) {
    assert.equal(fromApiProduct({...apiRecord,category}).categoryCode,'other');
  }
});
test('category dictionary is fetched from the authenticated API',async()=>{
  const categories=[{code:'fruit',label:'Фрукти та ягоди'},{code:'other',label:'Інше'}];
  expectRequest('GET','/api/products/categories',undefined,categories);
  assert.deepEqual(await productRepository.listCategories(),categories);
});
test('manual creation sends the selected category',async()=>{
  const {id,created_at,...body}=apiRecord;
  expectRequest('POST','/api/products',{...body,category:'dairy',value_source:'manual'},{...apiRecord,category:'dairy',value_source:'manual'});
  assert.equal((await productRepository.createRemote({...input,categoryCode:'dairy'})).categoryCode,'dairy');
});
test('category-only edit preserves OCR provenance',async()=>{
  const old=fromApiProduct({...apiRecord,category:'fruit'});
  expectRequest('PATCH','/api/products/qa-product',{category:'vegetables'},{...apiRecord,category:'vegetables'});
  const updated=await productRepository.updateRemote(old.id,{...input,categoryCode:'vegetables'},old);
  assert.equal(updated.categoryCode,'vegetables');
  assert.equal(updated.valueSource,'ocr_reviewed');
});
test('unchanged category is omitted and numeric edits retain provenance policy',()=>{
  const old=fromApiProduct({...apiRecord,category:'fruit'});
  assert.deepEqual(toApiProductPatch({...input,categoryCode:'fruit'},old),{});
  assert.deepEqual(toApiProductPatch({...input,categoryCode:'dairy',protein:6},old),{category:'dairy',protein_per_100g:6,value_source:'manual'});
});
test('category, multiple source values and encoded search are sent to API',async()=>{
  expectRequest('GET','/api/products?category=fruit&value_source=manual&value_source=unknown&q=QA+%26+%D0%90',undefined,[{...apiRecord,category:'fruit',value_source:'manual'}]);
  const result=await productRepository.listRemote({category:'fruit',valueSources:['manual','unknown','manual'],q:' QA & А '});
  assert.equal(result.length,1);
  assert.equal(result[0].categoryCode,'fruit');
});
test('empty filters request the unfiltered catalog and no matches remain empty',async()=>{
  expectRequest('GET','/api/products',undefined,[apiRecord]);
  assert.equal((await productRepository.listRemote({valueSources:[],q:'  '})).length,1);
  expectRequest('GET','/api/products?category=dairy',undefined,[]);
  assert.deepEqual(await productRepository.listRemote({category:'dairy'}),[]);
});
