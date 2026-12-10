// Remote MCP relay. Personal data is never written to durable storage.
const json=(v,status=200,headers={})=>new Response(JSON.stringify(v),{status,headers:{"Content-Type":"application/json","Cache-Control":"no-store",...headers}});
const err=(message,status=400)=>json({error:message},status);
const hex=n=>Array.from(crypto.getRandomValues(new Uint8Array(n)),x=>x.toString(16).padStart(2,"0")).join("");
const roomOK=x=>typeof x==="string"&&/^[a-f0-9]{32}$/.test(x);
const secretOK=x=>typeof x==="string"&&/^[a-f0-9]{64}$/.test(x);
const tokenParts=x=>{if(typeof x!=="string")return null;const p=x.split(".");return p.length===2&&roomOK(p[0])&&secretOK(p[1])?p:null};
const sha=async x=>new Uint8Array(await crypto.subtle.digest("SHA-256",new TextEncoder().encode(x)));
const b64=x=>btoa(String.fromCharCode(...x)).replace(/\+/g,"-").replace(/\//g,"_").replace(/=+$/,"");
const digest=async x=>Array.from(await sha(x));
const eq=(a,b)=>{if(!a||!b||a.length!==b.length)return false;let v=0;for(let i=0;i<a.length;i++)v|=a[i]^b[i];return v===0};
const object=x=>x!==null&&typeof x==="object"&&!Array.isArray(x);
const esc=x=>String(x).replace(/[&<>"']/g,c=>({"&":"&amp;","<":"&lt;",">":"&gt;",'"':"&quot;","'":"&#39;"}[c]));
const S={type:"string"}, B={type:"boolean"}, K={type:"string",enum:["goal","area","project","task","list","check","reminder"]}, R={type:"string",enum:["none","daily","weekly","monthly"]};
const fields={title:S,notes:S,due:S,reminder_at:S,alarm:B,repeat:R};
const tool=(name,description,properties,required=[],read=false)=>({name,description,inputSchema:{type:"object",properties,required,additionalProperties:false},annotations:{readOnlyHint:read,destructiveHint:false,openWorldHint:false}});
export const tools=[
 tool("status","Verificar sessão, fuso e permissões do Android.",{},[],true),
 tool("list_items","Consultar metas, ramos, tarefas, checklists e lembretes. Use IDs e paginação next_offset.",{kind:K,parent_id:S,query:S,offset:{type:"integer",minimum:0},limit:{type:"integer",minimum:1,maximum:100}},[],true),
 tool("get_item","Consultar item por ID.",{id:S},["id"],true),
 tool("create_item","Criar meta, ramo, sub-ramo, tarefa, lista, item de checklist ou lembrete. Use parent_id existente e reminder_at ISO 8601 com fuso; due AAAA-MM-DD.",{kind:K,parent_id:S,...fields},["kind","title"]),
 tool("edit_item","Editar campos informados; omitir campos preserva valores. reminder_at vazio remove o aviso de tarefa.",{id:S,...fields},["id"]),
 tool("set_done","Concluir ou reabrir tarefa, lembrete ou item de checklist.",{id:S,done:B},["id","done"]),
 tool("move_item","Mover ramo ou tarefa dentro da árvore, sem ciclos.",{id:S,parent_id:S},["id","parent_id"])
];
export function validArgs(name,args){
 const t=tools.find(x=>x.name===name);if(!t||!object(args))return false;
 const s=t.inputSchema;if(s.required.some(k=>!Object.hasOwn(args,k)))return false;
 return Object.entries(args).every(([k,v])=>{const r=s.properties[k];return r&&(r.type==="string"?typeof v==="string"&&v.length<=3000:r.type==="boolean"?typeof v==="boolean":Number.isSafeInteger(v))&&(!r.enum||r.enum.includes(v))&&(r.minimum===undefined||v>=r.minimum)&&(r.maximum===undefined||v<=r.maximum)});
}
async function body(req,max=65536){
 const reader=req.body?.getReader();if(!reader)return "";
 let size=0;const parts=[];while(true){const {done,value}=await reader.read();if(done)break;size+=value.length;if(size>max){await reader.cancel();throw Error("size")}parts.push(value)}
 const arr=new Uint8Array(size);let off=0;for(const p of parts){arr.set(p,off);off+=p.length}return new TextDecoder().decode(arr)
}
const rpc=(id,result)=>({jsonrpc:"2.0",id,result});
const rpcErr=(id,code,message)=>({jsonrpc:"2.0",id,error:{code,message}});
const result=(v)=>({content:[{type:"text",text:JSON.stringify(v)}],isError:Object.hasOwn(v,"error")});
const versions=["2025-11-25","2025-06-18","2025-03-26"];
const stableRedirect="https://chatgpt.com/connector_platform_oauth_redirect";
const redirectOK=x=>typeof x==="string"&&(x===stableRedirect||/^https:\/\/chatgpt\.com\/connector\/oauth\/[A-Za-z0-9_-]{1,180}$/.test(x));
const clientID=redirect=>b64(new TextEncoder().encode(redirect));
const clientOK=(id,redirect)=>redirectOK(redirect)&&id===clientID(redirect);
const bearer=req=>req.headers.get("Authorization")?.match(/^Bearer ([a-f0-9]+\.[a-f0-9]+)$/i)?.[1]||"";
const post=(stub,path,data)=>stub.fetch("https://room.invalid/"+path,{method:"POST",body:JSON.stringify(data)});
const scope="produtividade";
export class RelayRoom {
 constructor(state,env){
  this.sql=state.storage.sql;this.sql.exec("CREATE TABLE IF NOT EXISTS auth_state (id INTEGER PRIMARY KEY, value TEXT NOT NULL)");
  const saved=this.sql.exec("SELECT value FROM auth_state WHERE id=1").toArray()[0];this.auth=saved?JSON.parse(saved.value):null;
  this.pending=null;this.poller=null;this.last=0;
 }
 save(){if(this.auth)this.sql.exec("INSERT OR REPLACE INTO auth_state(id,value) VALUES (1,?)",JSON.stringify(this.auth));else this.sql.exec("DELETE FROM auth_state WHERE id=1")}
 finish(value){const p=this.pending;this.pending=null;if(p){clearTimeout(p.timer);p.resolve(value)}}
 release(){this.finish({error:"Telefone desconectado; autorização preservada"});if(this.poller){this.poller(null);this.poller=null}this.last=0}
 live(){return this.last>0&&Date.now()-this.last<=45000}
 paired(){return !!this.auth?.refresh}
 async issue(){
  const access=hex(32),refresh=hex(32);
  const [accessHash,refreshHash]=await Promise.all([digest(access),digest(refresh)]);
  return {access,refresh,accessHash,refreshHash}
 }
 applyIssue(t,client,resource){
  this.auth.access=t.accessHash;this.auth.accessUntil=Date.now()+3600000;
  this.auth.refresh=t.refreshHash;this.auth.client=client;this.auth.resource=resource;this.auth.pair=null;this.auth.code=null;this.save();
  return json({access_token:t.access,refresh_token:t.refresh,token_type:"Bearer",expires_in:3600,scope})
 }
 async fetch(req){
  const path=new URL(req.url).pathname.slice(1),a=await req.json();
  if(path==="start"){
   if(!secretOK(a.device)||!secretOK(a.pair))return err("Credenciais inválidas");
   const [device,pair]=await Promise.all([digest(a.device),digest(a.pair)]);
   if(this.auth&&!eq(device,this.auth.device))return err("Não autorizado",401);
   if(!this.auth)this.auth={device,pair:null,pairUntil:0,code:null,access:null,refresh:null};
   const pairAccepted=!this.paired()&&(!this.auth.code||this.auth.code.expires<Date.now());
   if(pairAccepted){this.auth.pair=pair;this.auth.pairUntil=Date.now()+600000;this.auth.code=null;this.save()}
   this.last=Date.now();return json({ok:true,paired:this.paired(),pair_accepted:pairAccepted})
  }
  if(!this.auth)return err("invalid_token",401);
  if(path==="authorize"){
   const auth=this.auth;
   if(this.paired()||!secretOK(a.pair)||!auth.pair||Date.now()>auth.pairUntil||!this.live())return err("Código inválido ou expirado",401);
   const code=hex(32);const [pairHash,codeHash]=await Promise.all([digest(a.pair),digest(code)]);
   if(this.auth!==auth||!eq(pairHash,auth.pair)||Date.now()>auth.pairUntil||this.paired())return err("Código inválido ou já utilizado",401);
   auth.pair=null;auth.code={hash:codeHash,challenge:a.challenge,client:a.client,redirect:a.redirect,resource:a.resource,expires:Date.now()+120000};this.save();return json({code})
  }
  if(path==="token"){
   const c=this.auth.code,auth=this.auth;
   if(!c||Date.now()>c.expires||c.client!==a.client||c.redirect!==a.redirect||c.resource!==a.resource||!secretOK(a.code)||typeof a.verifier!=="string"||!/^[A-Za-z0-9._~-]{43,128}$/.test(a.verifier))return err("invalid_grant");
   const [h,v,t]=await Promise.all([digest(a.code),sha(a.verifier),this.issue()]);
   if(this.auth!==auth||auth.code!==c||!eq(h,c.hash)||b64(v)!==c.challenge||Date.now()>c.expires)return err("invalid_grant");
   return this.applyIssue(t,a.client,a.resource)
  }
  if(path==="refresh"){
   const auth=this.auth,old=auth.refresh;
   if(!old||!secretOK(a.refresh)||a.client!==auth.client||a.resource!==auth.resource)return err("invalid_grant");
   const [h,t]=await Promise.all([digest(a.refresh),this.issue()]);
   if(this.auth!==auth||auth.refresh!==old||!eq(h,old))return err("invalid_grant");
   return this.applyIssue(t,a.client,a.resource)
  }
  if(path==="mcp"){
   const auth=this.auth;if(!secretOK(a.secret)||!auth.access||!eq(await digest(a.secret),auth.access)||this.auth!==auth||Date.now()>=auth.accessUntil)return err("invalid_token",401);
   const q=a.rpc;
   if(!object(q)||q.jsonrpc!=="2.0"||typeof q.method!=="string")return json(rpcErr(null,-32600,"Invalid request"),400);
   if(!Object.hasOwn(q,"id"))return new Response(null,{status:202,headers:{"Cache-Control":"no-store"}});
   const p=q.params??{};
   if(q.method==="initialize")return json(rpc(q.id,{protocolVersion:versions.includes(p.protocolVersion)?p.protocolVersion:versions[0],capabilities:{tools:{}},serverInfo:{name:"produtividade-remoto",version:"1.7.0"},instructions:"Somente sessão autorizada no celular. Edição depende de permissão local. Sem exclusão."}));
   if(q.method==="ping")return json(rpc(q.id,{}));
   if(q.method==="tools/list")return json(rpc(q.id,{tools}));
   if(q.method!=="tools/call")return json(rpcErr(q.id,-32601,"Method not found"));
   if(!object(p)||!validArgs(p.name,p.arguments??{}))return json(rpcErr(q.id,-32602,"Invalid arguments"));
   if(!this.live())return json(rpc(q.id,result({error:"Telefone offline. Abra o Produtividade e ative o MCP remoto. A autorização permanece salva."})));
   if(this.pending)return json(rpc(q.id,result({error:"Outra operação em andamento. Consulte o estado antes de repetir."})));
   const value=await new Promise(resolve=>{
    const cmd={id:hex(16),tool:p.name,arguments:p.arguments??{}};
    this.pending={cmd,resolve,delivered:false,timer:setTimeout(()=>this.finish({error:"Sem resposta do telefone. Verifique o estado antes de repetir uma edição."}),20000)};
    if(this.poller){const wake=this.poller;this.poller=null;this.pending.delivered=true;wake(cmd)}
   });
   return json(rpc(q.id,result(value)));
  }
  const auth=this.auth;if(!secretOK(a.device)||!eq(await digest(a.device),auth.device)||this.auth!==auth)return err("Não autorizado",401);
  this.last=Date.now();
  if(path==="revoke"){this.release();this.auth={device:auth.device,pair:null,pairUntil:0,code:null,access:null,refresh:null};this.save();return json({ok:true})}
  if(path==="stop"){this.release();return json({ok:true})}
  if(path==="result"){
   if(!this.pending||!this.pending.delivered||a.id!==this.pending.cmd.id||!object(a.value))return err("Operação expirada",409);
   this.finish(a.value);return json({ok:true})
  }
  if(path==="poll"){
   if(this.pending&&!this.pending.delivered){this.pending.delivered=true;return json({command:this.pending.cmd,paired:this.paired()})}
   if(this.poller)return err("Já há uma consulta do dispositivo",409);
   const command=await new Promise(resolve=>{const timer=setTimeout(()=>{if(this.poller===wake)this.poller=null;resolve(null)},15000);const wake=value=>{clearTimeout(timer);resolve(value)};this.poller=wake});
   return json({command,paired:this.paired()});
  }
  return err("Não encontrado",404)
 }
}
export default {async fetch(req,env){
 const u=new URL(req.url),base=u.origin,resource=base+"/mcp",path=u.pathname;
 const meta=base+"/.well-known/oauth-protected-resource/mcp";
 const unauthorized=()=>json({error:"invalid_token"},401,{"WWW-Authenticate":'Bearer resource_metadata="'+meta+'", scope="'+scope+'"'});
 const stub=room=>env.ROOMS.get(env.ROOMS.idFromName(room));
 try{
  if(req.method==="GET"&&path==="/health")return json({service:"produtividade-mcp",version:"1.7.0",status:"ok"});
  if(req.method==="GET"&&(path==="/.well-known/oauth-protected-resource/mcp"||path==="/.well-known/oauth-protected-resource"))return json({resource,authorization_servers:[base],scopes_supported:[scope],bearer_methods_supported:["header"]});
  if(req.method==="GET"&&path==="/.well-known/oauth-authorization-server")return json({issuer:base,authorization_endpoint:base+"/authorize",token_endpoint:base+"/token",registration_endpoint:base+"/register",response_types_supported:["code"],grant_types_supported:["authorization_code","refresh_token"],token_endpoint_auth_methods_supported:["none"],code_challenge_methods_supported:["S256"],scopes_supported:[scope],authorization_response_iss_parameter_supported:true});
  if(req.method==="POST"&&path==="/register"){
   const a=JSON.parse(await body(req,16000)),r=a.redirect_uris;
   if(!Array.isArray(r)||r.length!==1||!redirectOK(r[0])||(a.token_endpoint_auth_method&&a.token_endpoint_auth_method!=="none"))return err("invalid_client_metadata");
   return json({client_id:clientID(r[0]),redirect_uris:r,token_endpoint_auth_method:"none",grant_types:["authorization_code","refresh_token"],response_types:["code"],client_name:"Produtividade"},201)
  }
  if(path==="/authorize"&&(req.method==="GET"||req.method==="POST")){
   const p=req.method==="GET"?u.searchParams:new URLSearchParams(await body(req,16000));
   const client=p.get("client_id"),redirect=p.get("redirect_uri"),challenge=p.get("code_challenge"),state=p.get("state")??"",aud=p.get("resource")??resource;
   if(!clientOK(client,redirect)||p.get("response_type")!=="code"||p.get("code_challenge_method")!=="S256"||!/^[A-Za-z0-9_-]{43}$/.test(challenge??"")||aud!==resource||state.length>2048||(p.get("scope")??scope)!==scope)return err("invalid_request");
   if(req.method==="GET"){
    const fields=["client_id","redirect_uri","code_challenge","code_challenge_method","response_type","state","resource","scope"].map(k=>'<input type="hidden" name="'+k+'" value="'+esc(k==="resource"?aud:k==="scope"?scope:p.get(k)??"")+'">').join("");
    return new Response('<!doctype html><html lang="pt-BR"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>Conectar Produtividade</title><style>body{font:16px system-ui;background:#10141b;color:#f1f3f7;max-width:420px;margin:12vh auto;padding:24px}form{display:grid;gap:16px}input,button{font:inherit;padding:14px;border-radius:12px;border:1px solid #45516a}button{background:#a0b6ff;color:#111a32;font-weight:bold}small{color:#b8c2d4}</style><h1>Conectar Produtividade</h1><p>Autorize este agente usando o código temporário exibido no celular. Ele poderá consultar dados e, se você habilitar, criar ou editar itens. Não poderá excluir.</p><form method="post" action="/authorize">'+fields+'<label for="pair">Código de pareamento</label><input id="pair" name="pair" type="password" required autocomplete="off" autocapitalize="none" maxlength="97"><button>Autorizar conexão</button><small>Use somente códigos gerados pelo seu próprio aplicativo.</small></form></html>',{headers:{"Content-Type":"text/html;charset=utf-8","Cache-Control":"no-store","Content-Security-Policy":"default-src 'none'; style-src 'unsafe-inline'; form-action 'self'; frame-ancestors 'none'","Referrer-Policy":"strict-origin","X-Content-Type-Options":"nosniff"}})
   }
   if(req.headers.get("Origin")!==base)return err("Origem inválida",403);
   const pair=tokenParts(p.get("pair")?.trim());if(!pair)return err("Código inválido");
   const r=await post(stub(pair[0]),"authorize",{pair:pair[1],challenge,client,redirect,resource:aud});if(!r.ok)return err("Código inválido, utilizado ou sessão expirada",401);
   const {code}=await r.json();const target=new URL(redirect);target.searchParams.set("code",pair[0]+"."+code);target.searchParams.set("state",state);target.searchParams.set("iss",base);return new Response(null,{status:303,headers:{Location:target.href,"Cache-Control":"no-store","Referrer-Policy":"no-referrer"}});
  }
  if(req.method==="POST"&&path==="/token"){
   const p=new URLSearchParams(await body(req,16000)),client=p.get("client_id"),redirect=p.get("redirect_uri"),aud=p.get("resource")??resource;
   if(aud!==resource)return err("invalid_grant");
   const refreshing=p.get("grant_type")==="refresh_token";
   const code=tokenParts(p.get(refreshing?"refresh_token":"code"));
   if(!code||(!refreshing&&(p.get("grant_type")!=="authorization_code"||!clientOK(client,redirect))))return err("invalid_grant");
   const r=await post(stub(code[0]),refreshing?"refresh":"token",refreshing?{refresh:code[1],client,resource:aud}:{code:code[1],client,redirect,resource:aud,verifier:p.get("code_verifier")});
   if(!r.ok)return err("invalid_grant");const a=await r.json();a.access_token=code[0]+"."+a.access_token;a.refresh_token=code[0]+"."+a.refresh_token;return json(a)
  }
  if(path==="/mcp"){
   const origin=req.headers.get("Origin");if(origin&&origin!==base)return err("Origem inválida",403);
   const token=tokenParts(bearer(req));if(!token)return unauthorized();
   if(req.method!=="POST")return new Response(null,{status:405,headers:{Allow:"POST","Cache-Control":"no-store"}});
   let q;try{q=JSON.parse(await body(req))}catch{return json(rpcErr(null,-32700,"Parse error"),400)}
   const r=await post(stub(token[0]),"mcp",{secret:token[1],rpc:q});return r.status===401||r.status===410?unauthorized():r
  }
  if(req.method==="POST"&&/^\/device\/(start|poll|result|stop|revoke)$/.test(path)){
   const a=JSON.parse(await body(req,path.endsWith("/result")?1048576:65536));if(!roomOK(a.room)||!secretOK(a.device))return err("Credenciais inválidas");return post(stub(a.room),path.slice(8),a)
  }
  return err("Não encontrado",404)
 }catch{return err("Solicitação inválida ou serviço indisponível",400)}
}};
