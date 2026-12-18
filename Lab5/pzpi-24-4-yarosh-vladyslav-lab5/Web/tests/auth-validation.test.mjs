import {test} from 'node:test';
import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import ts from 'typescript';
const source=readFileSync(new URL('../src/features/auth/authValidation.ts',import.meta.url),'utf8');
const {outputText}=ts.transpileModule(source,{compilerOptions:{target:ts.ScriptTarget.ES2022,module:ts.ModuleKind.ESNext}});
const {validateAuthFields}=await import('data:text/javascript;base64,'+Buffer.from(outputText).toString('base64'));
const valid={registering:true,name:'QA Test',email:'qa@example.com',password:'synthetic-password',confirmation:'synthetic-password',emailTypeMismatch:false};
const cases=[
 ['empty name',{name:'  '},'name','Введіть ім’я.'],
 ['empty email',{email:''},'email','Введіть електронну пошту.'],
 ['invalid email',{email:'invalid',emailTypeMismatch:true},'email','Введіть коректну адресу електронної пошти.'],
 ['empty password',{password:''},'password','Введіть пароль.'],
 ['short registration password',{password:'1234567'},'password','Пароль має містити щонайменше 8 символів.'],
 ['empty confirmation',{confirmation:''},'confirmation','Повторіть пароль.'],
 ['mismatched confirmation',{confirmation:'different-value'},'confirmation','Паролі не збігаються.'],
 ['long password',{password:'x'.repeat(129)},'password','Пароль має містити не більше 128 символів.'],
 ['long name',{name:'x'.repeat(121)},'name','Ім’я має містити не більше 120 символів.'],
];
for(const [label,patch,field,message] of cases)test(label,()=>assert.deepEqual(validateAuthFields({...valid,...patch}),{field,message}));
test('valid registration passes',()=>assert.equal(validateAuthFields(valid),null));
test('login preserves old minimum and ignores registration fields',()=>assert.equal(validateAuthFields({...valid,registering:false,name:'',password:'x',confirmation:''}),null));
