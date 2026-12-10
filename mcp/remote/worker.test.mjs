import test from "node:test";
import assert from "node:assert/strict";
import {webcrypto} from "node:crypto";
if(!globalThis.crypto)globalThis.crypto=webcrypto;
import worker,{RelayRoom,validArgs} from "./worker.mjs";
const origin="https://example.test",resource=origin+"/mcp",redirect="https://chatgpt.com/connector_platform_oauth_redirect";
function env(){const rooms=new Map(),storage=new Map();return {restart(){rooms.clear()},ROOMS:{idFromName:n=>n,get(n){if(!rooms.has(n)){const sql={exec(q,value){if(q.startsWith("INSERT"))storage.set(n,value);if(q.startsWith("DELETE"))storage.delete(n);return {toArray:()=>storage.has(n)?[{value:storage.get(n)}]:[]}}};rooms.set(n,new RelayRoom({storage:{sql}},{}))}const r=rooms.get(n);return {fetch:(u,i)=>r.fetch(new Request(u,i))}}}}}
const call=(e,path,init)=>worker.fetch(new Request(origin+path,init),e);
const post=(e,path,data,headers={})=>call(e,path,{method:"POST",headers:{"Content-Type":"application/json",...headers},body:JSON.stringify(data)});
test("authorization metadata, unauthenticated requests and input schema",async()=>{
 const e=env();
 const r=await call(e,"/mcp");assert.equal(r.status,401);assert.match(r.headers.get("www-authenticate"),/oauth-protected-resource/);
 assert.equal((await (await call(e,"/.well-known/oauth-protected-resource/mcp")).json()).resource,resource);
 assert.ok((await (await call(e,"/.well-known/oauth-authorization-server")).json()).code_challenge_methods_supported.includes("S256"));
 assert.equal((await post(e,"/register",{redirect_uris:["https://evil.test/callback"]})).status,400);
 assert.equal(validArgs("set_done",{id:"x",done:"true"}),false);assert.equal(validArgs("delete_item",{id:"x"}),false);assert.equal(validArgs("create_item",{kind:"task",title:"Study",parent_id:"r"}),true)
});
test("pairing, PKCE, relay, isolation and revoke",async()=>{
 const e=env(),room="a".repeat(32),device="b".repeat(64),pair="c".repeat(64);
 const dev=(path,extra={})=>post(e,"/device/"+path,{room,device,...extra});
 assert.equal((await dev("start",{pair})).status,200);
 assert.equal((await post(e,"/device/poll",{room,device:"f".repeat(64)})).status,401);
 const reg=await (await post(e,"/register",{redirect_uris:[redirect],token_endpoint_auth_method:"none"})).json();
 const verifier="v".repeat(43),challenge=Buffer.from(await crypto.subtle.digest("SHA-256",new TextEncoder().encode(verifier))).toString("base64url");
 const p=new URLSearchParams({client_id:reg.client_id,redirect_uri:redirect,code_challenge:challenge,code_challenge_method:"S256",response_type:"code",state:"test-state",resource,scope:"produtividade",pair:room+"."+pair});
 const q=new URLSearchParams(p);q.delete("pair");
 const form=await call(e,"/authorize?"+q);
 assert.equal(form.status,200);
 assert.equal(form.headers.get("referrer-policy"),"strict-origin");
 assert.match(form.headers.get("content-security-policy"),/form-action 'self'/);
 assert.equal(form.headers.get("cache-control"),"no-store");
 for(const sent of [undefined,"null","https://other.example"]){
  const rejected=await call(e,"/authorize",{method:"POST",headers:sent===undefined?{}:{Origin:sent},body:p});
  assert.equal(rejected.status,403);assert.equal((await rejected.json()).error,"Origem inválida");
 }
 const auth=()=>call(e,"/authorize",{method:"POST",headers:{Origin:origin},body:p});
 const a=await auth();assert.equal(a.status,303);const loc=new URL(a.headers.get("location"));assert.equal(loc.searchParams.get("iss"),origin);assert.equal(loc.searchParams.get("state"),"test-state");assert.equal((await auth()).status,401);
 const code=loc.searchParams.get("code");
 const exchange=v=>call(e,"/token",{method:"POST",body:new URLSearchParams({grant_type:"authorization_code",code,client_id:reg.client_id,redirect_uri:redirect,resource,code_verifier:v})});
 assert.equal((await exchange("x".repeat(43))).status,400);
 const t=await exchange(verifier);assert.equal(t.status,200);const credentials=await t.json();let token=credentials.access_token;assert.equal((await exchange(verifier)).status,400);
 const rpc=(method,params={},authToken=token)=>post(e,"/mcp",{jsonrpc:"2.0",id:1,method,params},{Authorization:"Bearer "+authToken});
 assert.equal((await rpc("tools/list")).status,200);
 assert.equal((await rpc("tools/list",{},"d".repeat(32)+"."+token.split(".")[1])).status,401);
 const poll=dev("poll");const pending=rpc("tools/call",{name:"list_items",arguments:{limit:3}});
 const cmd=(await (await poll).json()).command;assert.equal(cmd.tool,"list_items");
 assert.equal((await dev("result",{id:cmd.id,value:{items:[],total:0}})).status,200);
 const answer=await (await pending).json();assert.equal(answer.result.isError,false);
 assert.equal((await dev("stop")).status,200);assert.equal((await rpc("tools/list")).status,200);
 e.restart();
 assert.equal((await rpc("tools/list")).status,200);
 const offline=await (await rpc("tools/call",{name:"status"})).json();assert.equal(offline.result.isError,true);
 const refresh=()=>call(e,"/token",{method:"POST",body:new URLSearchParams({grant_type:"refresh_token",refresh_token:credentials.refresh_token,client_id:reg.client_id,resource})});
 const next=await refresh();assert.equal(next.status,200);const renewed=await next.json();assert.equal((await refresh()).status,400);
 assert.equal((await rpc("tools/list")).status,401);token=renewed.access_token;assert.equal((await rpc("tools/list")).status,200);
 assert.equal((await (await dev("start",{pair})).json()).paired,true);
 assert.equal((await dev("revoke")).status,200);assert.equal((await rpc("tools/list")).status,401);
 assert.equal((await call(e,"/token",{method:"POST",body:new URLSearchParams({grant_type:"refresh_token",refresh_token:renewed.refresh_token,client_id:reg.client_id,resource})})).status,400)
});

async function pairingFixture(){
 const e=env(), room="1".repeat(32), device="2".repeat(64);
 const dev=(path,extra={})=>post(e,"/device/"+path,{room,device,...extra});
 const reg=await (await post(e,"/register",{redirect_uris:[redirect],token_endpoint_auth_method:"none"})).json();
 const verifier="v".repeat(43),challenge=Buffer.from(await crypto.subtle.digest("SHA-256",new TextEncoder().encode(verifier))).toString("base64url");
 const authorize=pair=>call(e,"/authorize",{method:"POST",headers:{Origin:origin},body:new URLSearchParams({client_id:reg.client_id,redirect_uri:redirect,code_challenge:challenge,code_challenge_method:"S256",response_type:"code",state:"test-only",resource,scope:"produtividade",pair:room+"."+pair})});
 const exchange=code=>call(e,"/token",{method:"POST",body:new URLSearchParams({grant_type:"authorization_code",code,client_id:reg.client_id,redirect_uri:redirect,resource,code_verifier:verifier})});
 return {e,dev,authorize,exchange};
}
test("renewal acknowledges only registered codes and preserves an in-flight browser connection",async()=>{
 const {dev,authorize,exchange}=await pairingFixture(), first="3".repeat(64), next="4".repeat(64);
 const original=await dev("start",{pair:first});
 assert.equal(original.status,200);
 assert.equal((await original.json()).pair_accepted,true);
 const callback=await authorize(first);
 assert.equal(callback.status,303);
 const start=await dev("start",{pair:next});
 assert.equal(start.status,200);
 assert.deepEqual(await start.json(),{ok:true,paired:false,pair_accepted:false});
 const fail=await authorize(next);
 assert.equal(fail.status,401);
 assert.equal((await fail.json()).error,"Código inválido, utilizado ou sessão expirada");
 const code=new URL(callback.headers.get("location")).searchParams.get("code");
 assert.equal((await exchange(code)).status,200);
 assert.deepEqual(await (await dev("start",{pair:next})).json(),{ok:true,paired:true,pair_accepted:false});
});
test("an ordinary start after a Worker instance restart restores valid pairing",async()=>{
 const {e,dev,authorize}=await pairingFixture(), pair="5".repeat(64);
 assert.equal((await dev("start",{pair})).status,200);
 e.restart();
 assert.equal((await authorize(pair)).status,401);
 assert.equal((await dev("start",{pair})).status,200);
 assert.equal((await authorize(pair)).status,303);
});

test("an abandoned browser attempt expires and the next code can be confirmed",async t=>{
 const now=Date.now();
 const clock=t.mock.method(Date,"now",()=>now);
 const {dev,authorize}=await pairingFixture(), first="6".repeat(64), next="7".repeat(64);
 assert.equal((await (await dev("start",{pair:first})).json()).pair_accepted,true);
 assert.equal((await authorize(first)).status,303);
 assert.equal((await (await dev("start",{pair:next})).json()).pair_accepted,false);
 clock.mock.mockImplementation(()=>now+120001);
 assert.equal((await (await dev("start",{pair:next})).json()).pair_accepted,true);
 assert.equal((await authorize(next)).status,303);
});
