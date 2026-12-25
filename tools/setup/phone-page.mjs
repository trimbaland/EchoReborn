// Drives the phone page in a real browser against the real server, on an address the browser treats as insecure, as at home.
// npm i puppeteer-core @sparticuz/chromium; javac -d OUT -sourcepath app/src/main/java tools/setup/Serve.java app/src/main/java/org/echoreborn/display/core/setup/PhoneLink.java; cp -r app/src/main/resources/* OUT; node tools/setup/phone-page.mjs OUT
import chromium from '@sparticuz/chromium'; import puppeteer from 'puppeteer-core'; import {spawn} from 'child_process';
const b=await puppeteer.launch({args:[...chromium.args,'--host-resolver-rules=MAP 192.168.1.50 127.0.0.1','--no-proxy-server'],executablePath:await chromium.executablePath(),headless:'shell'});
const wait=ms=>new Promise(r=>setTimeout(r,ms));
async function run(lang,part,scan){
  const j=spawn('java',['-cp',process.argv[2],'Serve','127.0.0.1',lang,part],{env:{...process.env,JAVA_TOOL_OPTIONS:'',_JAVA_OPTIONS:''}}); let out=''; j.stdout.on('data',d=>out+=d); j.stderr.on('data',d=>{const s=String(d); if(!s.includes('Picked'))process.stdout.write('ERR '+s)});
  while(!out.includes('LINK'))await wait(50); const [,link,code]=out.match(/LINK (\S+) (\S+)/); let url=link.replace('127.0.0.1','192.168.1.50'); if(!scan)url=url.split('#')[0];
  const p=await b.newPage(); await p.setViewport({width:390,height:844,deviceScaleFactor:1.5,isMobile:true,hasTouch:true}); p.on('console',m=>console.log('  console:',m.text())); p.on('pageerror',e=>console.log('  PAGEERROR',e.message));
  await p.goto(url); console.log(lang,'secure context:',await p.evaluate(()=>isSecureContext),'address bar keeps code:',await p.evaluate(()=>location.href.includes('#')),'open:',await p.evaluate(()=>[...document.querySelectorAll('details[open]')].map(x=>x.id).join()));
  await p.screenshot({path:`/tmp/phone-${lang}.png`});
  const send=async(id,vals)=>{await p.evaluate(i=>document.querySelector('#'+i).open=true,id); for(const [n,v] of Object.entries(vals))await p.$eval(`#${id} [name=${n}]`,(e,v)=>e.value=v,v); await p.$eval(`#${id} form`,f=>f.requestSubmit()); for(let i=0;i<60;i++){await wait(50); const t=await p.$eval(`#${id} output`,e=>e.className+'|'+e.textContent); if(!t.startsWith('|')||t=='|')return t;} return 'no answer'};
  if(!scan){console.log(' no code yet:',await send('town',{town:'Murcia, Spain'})); await p.type('#typed','AAAA-BBBB-CCCC'); console.log(' wrong code:',await send('town',{town:'Murcia, Spain'})); await p.$eval('#typed',e=>e.value=''); await p.type('#typed',code.toLowerCase().replaceAll('0','o').replaceAll('1','l'));}
  console.log(' town:',await send('town',{town:'Murcia, Spain'})); console.log(' recipe:',await send('recipe',{text:'Tortilla 🍳\n4 huevos\n'+'ñ'.repeat(3000)}));
  console.log(' youtube:',await send('youtube',{key:'AIzaX'})); console.log(' tapo:',await send('tapo',{email:'a@b.co',password:'p"w\\ñ'})); console.log(' smartlife:',await send('smartlife',{id:'i',secret:'s',uid:'u'})); console.log(' shopping:',await send('shopping',{text:'milk\neggs'}));
  await p.evaluate(()=>scrollTo(0,0)); await p.screenshot({path:`/tmp/phone-${lang}-after.png`,fullPage:true});
  console.log(out.split('\n').filter(l=>l.startsWith('GOT')).map(l=>'  '+l.slice(0,110)).join('\n')); j.kill(); await p.close();
}
await run('en','recipe',true); await run('es','x',false); await b.close(); process.exit(0);
