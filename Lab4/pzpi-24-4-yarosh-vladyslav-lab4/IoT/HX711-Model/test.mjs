import fs from 'node:fs';
import assert from 'node:assert/strict';
const {instance}=await WebAssembly.instantiate(fs.readFileSync(new URL('./hx711.wasm',import.meta.url)),{});
const e=instance.exports; const mem=()=>new Uint8Array(e.memory.buffer,e.part_buffer(),e.part_buffer_len());
function load(b){mem().set(b);return b.length;}
function varint(b,p){let v=0n,s=0n,x;do{x=b[p.i++];v|=BigInt(x&127)<<s;s+=7n;}while(x&128);return Number(v);}
function parse(b){let p={i:0},out={};while(p.i<b.length){let t=varint(b,p),k=t>>3;if((t&7)===0)out[k]=varint(b,p);else if((t&7)===2){let n=varint(b,p);out[k]=b.slice(p.i,p.i+n);p.i+=n;}else throw Error('wire type');}return out;}
let pass=0;function check(x,y){assert.deepEqual(x,y);pass++;}
check(e.part_abi_version(),1);
e.part_configure(load(Uint8Array.of(10,8,10,4,68,79,85,84,16,4,10,7,10,3,83,67,75,16,5)));
let reg=parse(mem().slice(0,e.part_register()));check(reg[1],1);check(parse(parse(reg[3])[1]),{1:16,2:32});
let level=1;function poll(t){let n=e.part_poll(BigInt(t));if(n){let g=parse(parse(mem().slice(0,n))[6]);check(g[1],4);level=g[2]??0;}return level;}
function pins(hi,t){e.part_on_pins(hi?32n:0n,BigInt(t));return poll(t);}
function set(g){e.part_on_input(load(new TextEncoder().encode('set:grams='+g)));}
let t=0;pins(false,t);check(level,1);t=100000000;check(poll(t),0);
function sample(expect){let val=0;for(let b=0;b<24;b++){t+=2000;const prepared=level;const rising=pins(true,t);check(rising,prepared);val=val*2+prepared;t+=2000;pins(false,t);}t+=2000;check(pins(true,t),1);t+=2000;pins(false,t);check(val,expect);}
sample(100000);
for(const [g,v] of [[500,100210],[750,100315],[1000,100420],[5000,102100],[0,100000]]){set(g);t+=100000000;check(poll(t),0);sample(v);}
// Invalid mass does not change setting.
set(9999);t+=100000000;check(poll(t),0);sample(100000);
// Power-down and recovery after long high.
t+=100000000;check(poll(t),0);t+=1000;pins(true,t);t+=70000;check(poll(t),1);t+=1000;pins(false,t);t+=100000000;check(poll(t),0);sample(100000);
// Chip reset starts a fresh conversion without altering load.
set(750);t=0;pins(false,t);check(level,1);t=100000000;check(poll(t),0);sample(100315);
console.log(`PASS: ${pass} assertions; WASM exports, GPIO claims, raw samples, invalid input, power-down and reset`);
