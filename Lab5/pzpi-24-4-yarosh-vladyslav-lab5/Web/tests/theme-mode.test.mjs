import {test} from 'node:test';
import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import ts from 'typescript';
const source = readFileSync(new URL('../src/core/theme/themeMode.ts', import.meta.url), 'utf8');
const {outputText} = ts.transpileModule(source, {compilerOptions:{target:ts.ScriptTarget.ES2022,module:ts.ModuleKind.ESNext}});
const {normalizeThemeMode, resolveDark} = await import('data:text/javascript;base64,'+Buffer.from(outputText).toString('base64'));
test('system default and invalid saved values follow the device',()=>{
  for (const value of [undefined,null,false,true,'unknown','system']) assert.equal(normalizeThemeMode(value),'system');
  assert.equal(resolveDark('system',true),true);
  assert.equal(resolveDark('system',false),false);
});
test('explicit light and dark override the system',()=>{
  for (const system of [true,false]) {
    assert.equal(normalizeThemeMode('light'),'light');
    assert.equal(normalizeThemeMode('dark'),'dark');
    assert.equal(resolveDark('light',system),false);
    assert.equal(resolveDark('dark',system),true);
  }
});
