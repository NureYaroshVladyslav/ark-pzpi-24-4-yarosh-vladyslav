/* SmartNutrition virtual HX711, ESP-EMU Part ABI v1. Simulation only.
 * Models channel A, gain 128, 10 samples/s, ideal load (no noise).
 * v1.1: pre-stage next data bit on falling edge for ESP-EMU GPIO latency.
 * Model generates only positive raw counts, so the first (sign) bit is always 0.
 * Raw counts = 100000 + round(0.42 * load_g). No real sensor calibration implied.
 */
#include <stdint.h>
#include <stddef.h>
#define EXPORT __attribute__((visibility("default")))
static uint8_t buf[512];
static int dt=-1, sck=-1, configured, seen, clock_high, ready, bits, desired=1, sent=-1;
static uint32_t load_g, raw, reads;
static uint64_t next_at, last_time, high_at;
static int high_armed;
static unsigned putv(uint8_t *p, uint64_t n){unsigned i=0;while(n>=128){p[i++]=(uint8_t)(n|128);n>>=7;}p[i++]=(uint8_t)n;return i;}
static unsigned field(uint8_t*p,unsigned f,uint64_t v){unsigned n=putv(p,f*8);return n+putv(p+n,v);}
static unsigned bytes(uint8_t*p,unsigned f,const uint8_t*q,unsigned len){unsigned n=putv(p,f*8+2);n+=putv(p+n,len);for(unsigned i=0;i<len;i++)p[n+i]=q[i];return n+len;}
static int getv(const uint8_t*p,unsigned end,unsigned *pos,uint64_t*v){*v=0;for(unsigned s=0;s<64;s+=7){if(*pos>=end)return 0;uint8_t x=p[(*pos)++];*v|=(uint64_t)(x&127)<<s;if(!(x&128))return 1;}return 0;}
static int eq(const uint8_t*p,unsigned n,const char*s){unsigned i=0;while(s[i]){if(i>=n||p[i]!=(uint8_t)s[i])return 0;i++;}return i==n;}
EXPORT int part_abi_version(void){return 1;}
EXPORT uintptr_t part_buffer(void){return (uintptr_t)buf;}
EXPORT int part_buffer_len(void){return sizeof buf;}
EXPORT void part_configure(int len){dt=sck=-1;configured=0;unsigned i=0;if(len<0||len>(int)sizeof buf)return;while(i<(unsigned)len){uint64_t tag,n;if(!getv(buf,len,&i,&tag))return;if((tag&7)==0){if(!getv(buf,len,&i,&n))return;continue;}if((tag&7)!=2||!getv(buf,len,&i,&n)||n>(unsigned)len-i)return;unsigned end=i+(unsigned)n;if(tag==10){int name=0,pin=0;while(i<end){uint64_t t,v;if(!getv(buf,end,&i,&t))return;if(t==10){if(!getv(buf,end,&i,&v)||v>end-i)return;if(eq(buf+i,v,"DOUT"))name=1;else if(eq(buf+i,v,"SCK"))name=2;i+=(unsigned)v;}else if(t==16){if(!getv(buf,end,&i,&v)||v>63)return;pin=(int)v;}else return;}if(name==1)dt=pin;if(name==2)sck=pin;}i=end;}configured=dt>=0&&sck>=0&&dt!=sck;}
EXPORT int part_register(void){uint8_t g[32],c[40];unsigned a=0,b=0,n=0;n+=field(buf+n,1,1);n+=bytes(buf+n,2,(const uint8_t*)"SmartNutrition HX711",19);if(configured){a+=field(g+a,1,1ULL<<dt);a+=field(g+a,2,1ULL<<sck);b=bytes(c,1,g,a);n+=bytes(buf+n,3,c,b);}return n;}
static void conversion(uint64_t now){ready=0;bits=0;desired=1;next_at=now+100000000ULL;}
static void reset(uint64_t now){seen=0;sent=-1;high_armed=0;conversion(now);}
static void advance(uint64_t now){if(now<last_time)reset(now);last_time=now;if(seen&&clock_high&&high_armed&&now-high_at>=60000){conversion(now);high_armed=0;}if(seen&&!clock_high&&!ready&&now>=next_at){raw=100000+(load_g*42+50)/100;bits=0;ready=1;desired=0;}}
EXPORT void part_on_pins(uint64_t levels,uint64_t now){if(!configured)return;advance(now);int hi=(levels>>sck)&1;if(!seen){seen=1;clock_high=hi;conversion(now);return;}if(hi==clock_high)return;clock_high=hi;if(hi){high_at=now;high_armed=1;if(ready){if(bits<24){bits++;}else if(bits==24){bits++;desired=1;ready=0;reads++;next_at=now+100000000ULL;}}}else{if(!high_armed||now-high_at>=60000){conversion(now);}else if(ready && bits>0 && bits<24){desired=(raw>>(23-bits))&1;}high_armed=0;}}
EXPORT int part_poll(uint64_t now){if(!configured)return 0;advance(now);if(sent==desired)return 0;sent=desired;uint8_t g[24];unsigned a=0,n=0;a+=field(g+a,1,(unsigned)dt);a+=field(g+a,2,(unsigned)desired);n+=field(buf+n,1,now);n+=bytes(buf+n,6,g,a);return n;}
EXPORT void part_on_input(int len){const char prefix[]="set:grams=";if(len<11||len>(int)sizeof buf)return;for(unsigned i=0;i<10;i++)if(buf[i]!=(uint8_t)prefix[i])return;uint32_t n=0;for(int i=10;i<len;i++){if(buf[i]<'0'||buf[i]>'9')return;if(n>5000)return;n=n*10+(buf[i]-'0');}if(n<=5000)load_g=n;}
static unsigned decimal(uint8_t*p,uint32_t x){uint8_t rev[16];unsigned n=0;do{rev[n++]=(uint8_t)('0'+x%10);x/=10;}while(x);for(unsigned i=0;i<n;i++)p[i]=rev[n-i-1];return n;}
static unsigned entry(uint8_t*p,const char*k,unsigned kl,uint32_t v){uint8_t a[64],b[16];unsigned n=bytes(a,1,(const uint8_t*)k,kl);unsigned l=decimal(b,v);n+=bytes(a+n,2,b,l);return bytes(p,1,a,n);}
EXPORT int part_state(void){unsigned n=0;n+=entry(buf+n,"grams",5,load_g);n+=entry(buf+n,"reads",5,reads);n+=entry(buf+n,"raw",3,raw);return n;}
