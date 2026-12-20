'use strict';
const $=id=>document.getElementById(id),app=$('app'),dlg=$('dlg'),toastEl=$('toast');
const esc=x=>String(x??'').replace(/[&<>"']/g,c=>({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));
const colors=['#397A4A','#008673','#727A35','#C66A20','#A87500','#B7455D','#896348','#626661'];
const names=['森林绿','薄荷青','橄榄绿','暖橙','琥珀黄','玫瑰红','胡桃棕','石墨灰'];
const tabs=['首页','游戏库','探索','设置'],categories=['外观与布局','账户管理','游戏设置','操作与控制','性能设置','存储与维护','日志与诊断','关于'];
const loaders=['原版','Fabric','Forge','NeoForge'],tiles=['Trees','Mountain','Flower','Box','Leaf','Sun'];
let s=null,page=0,sub=-1,modal='',draft={},query='',filter={version:'',loader:''},chosen=null,jobTab=0,trial='';
let searchTimer=0,restored=false,authPending=false,authBaseline=null,lastOperationError='',lastMessage='',versionLimit=30,libraryQuery='',libraryFilter='';
const selectionWaiters=new Set();
function notifySelection(){for(const w of selectionWaiters)if(game()?.id===w.id){selectionWaiters.delete(w);clearTimeout(w.timer);w.resolve(true)}}
async function ensureSelected(i){
 const id=s.games[i]?.id;if(id==null)return false;
 if(game()?.id===id)return true;
 if(!await request('game.select',{id}))return false;
 if(game()?.id===id)return true;
 return new Promise(resolve=>{const w={id,resolve,timer:setTimeout(()=>{selectionWaiters.delete(w);toast('实例切换失败');resolve(false)},8000)};selectionWaiters.add(w)});
}
function plainText(value,max=120){
 if(typeof value!=='string'||/[:\/]|@/.test(value))return '';
 return value.slice(0,max);
}
function safeFilter(value){
 return {version:plainText(value?.version,48),loader:loaders.includes(value?.loader)?value.loader:''};
}
function snapshot(){
 return {page,sub,query:plainText(query),filter:safeFilter(filter),scroll:Math.max(0,Math.round(scrollY)),
  draft:{name:plainText(draft.name,48),version:plainText(draft.version,48),
   loader:loaders.includes(draft.loader)?draft.loader:'原版',icon:tiles.includes(draft.icon)?draft.icon:'Box'}};
}
function restore(value){
 if(restored)return;restored=true;
 if(!value||typeof value!=='object')return;
 page=Number.isInteger(value.page)&&value.page>=0&&value.page<4?value.page:0;
 sub=Number.isInteger(value.sub)&&value.sub>=-1&&value.sub<=8?value.sub:-1;
 query=plainText(value.query);filter=safeFilter(value.filter);
 const d=value.draft||{};draft={name:plainText(d.name,48),version:plainText(d.version,48),
  loader:loaders.includes(d.loader)?d.loader:'原版',icon:tiles.includes(d.icon)?d.icon:'Box'};
 const y=Number(value.scroll);if(Number.isFinite(y)&&y>0)requestAnimationFrame(()=>scrollTo(0,y));
}
function renderWithFocus(){
 const el=document.activeElement;
 const opened=[...app.querySelectorAll('details[data-menu][open]')].map(n=>n.dataset.menu);
 const key=el&&app.contains(el)?{id:el.id,name:el.name,form:el.form?.dataset.form,
  start:el.selectionStart,end:el.selectionEnd,value:el.value}:null;
 render();
 for(const n of app.querySelectorAll('details[data-menu]'))if(opened.includes(n.dataset.menu))n.open=true;
 if(key){
  const target=[...app.querySelectorAll('input,select,textarea')].find(n=>
   key.id?n.id===key.id:!!key.name&&n.name===key.name&&n.form?.dataset.form===key.form);
  if(target){target.value=key.value;target.focus({preventScroll:true});
   if(key.start!=null&&target.setSelectionRange)try{target.setSelectionRange(key.start,key.end)}catch{}}
 }
 if(modal==='picker'&&trial)theme(trial);
}
let seq=0;const pending=new Map();
function toast(t){const el=toastEl;el.textContent=t;(dlg.open?dlg:document.body).append(el);clearTimeout(toast.timer);toast.timer=setTimeout(()=>el.textContent='',2800)}
function request(action,args={}){
 if(!window.Zcl?.postMessage){toast('启动器连接不可用');return Promise.resolve(null)}
 const id=String(++seq);
 return new Promise(resolve=>{
  const timer=setTimeout(()=>{
   if(!pending.delete(id))return;
   toast(action==='step'?'启动器未响应，请重试':'请求超时，请确认操作结果');
   resolve(null);
  },action==='step'?8000:120000);
  pending.set(id,value=>{clearTimeout(timer);resolve(value)});
  try{window.Zcl.postMessage(JSON.stringify({id,action,args}))}
  catch(e){pending.get(id)?.(null);pending.delete(id);toast('操作失败')}
 });
}
// A state update between pointerdown and click must not detach the target.
const activePointers=new Set();
let redrawPending=false;
// Preserve scroll, focus and gesture targets while only transfer counters change.
let renderedState='';
function structure(){
 return JSON.stringify({...s,jobs:arr(s.jobs).map(({p,speed,files,...job})=>({...job,done:Number(p)>=100}))});
}
function updateProgress(){
 const current=arr(s.jobs).find(j=>j.id==='game'&&j.instanceId===game()?.id);
 const label=app.querySelector('[data-install-progress]');
 if(label&&current)label.textContent='安装中 · '+current.p+'%';
 if(modal!=='downloads'||!dlg.open)return;
 const jobs=arr(s.jobs).filter(j=>(j.error?2:Number(j.p)>=100?1:0)===jobTab);
 dlg.querySelectorAll('[data-transfer]').forEach((row,i)=>{
  const j=jobs[i];if(!j)return;
  row.querySelector('.tag').textContent=(j.p||0)+'%';
  row.querySelector('.track i').style.width=Math.max(0,Math.min(100,Number(j.p)||0))+'%';
  row.querySelector('small').textContent=[progressLabel(j),j.speed,j.files].join(' ');
 });
}
function redrawState(){
 if(activePointers.size){redrawPending=true;return}
 redrawPending=false;
 const next=structure();
 if(next===renderedState){updateProgress();return}
 renderedState=next;
 renderWithFocus();
 if(dlg.open)refreshLive();
}
function finishPointer(e){
 activePointers.delete(e.pointerId);
 if(!activePointers.size&&redrawPending)setTimeout(()=>{if(redrawPending)redrawState()},0);
}
document.addEventListener('pointerdown',e=>activePointers.add(e.pointerId),true);
document.addEventListener('pointerup',finishPointer,true);
document.addEventListener('pointercancel',finishPointer,true);
window.addEventListener('blur',()=>{activePointers.clear();if(redrawPending)redrawState()});
function receive(event){
 let msg;try{msg=typeof event.data==='string'?JSON.parse(event.data):event.data}catch{return}
 if(msg?.type==='state'&&msg.data){
  const first=!s,previous=s;s=msg.data;normalize();notifySelection();
  if(s.operationError&&s.operationError!==lastOperationError){lastOperationError=String(s.operationError);toast(lastOperationError)}
  if(!s.operationError)lastOperationError='';
  if(s.message&&s.message!==lastMessage){lastMessage=String(s.message);toast(lastMessage)}
  if(!s.message)lastMessage='';
  if(authPending){
   const u=user(),a=s.auth||{},status=String(a.status||'').toLowerCase();
   const completed=!!u&&(arr(s.users).length>authBaseline.count||u.id!==authBaseline.id||
    (authBaseline.expired&&!u.expired)||['success','complete','completed','authorized'].includes(status));
   if(completed){authPending=false;if(modal==='auth')closePop();if(s.step===2)step(3)}
  }
  if(first){restore(s.snapshot);renderedState=structure();renderWithFocus()}
  else redrawState();
  return
 }
 if(msg?.type==='operationError'){toast(msg.message||msg.error||msg.data?.message||'操作失败');return}
 if(msg?.type==='result'){
  const resolve=pending.get(String(msg.id));if(resolve){pending.delete(String(msg.id));resolve(msg.ok===false?null:msg.data??true)}
  if(msg.ok===false)toast(msg.error||'操作失败');
 }
}
function normalize(){
 s={step:0,color:colors[0],recent:[],mode:0,layout:0,users:[],u:0,games:[],g:0,jobs:[],versions:[],projects:[],settings:{},keys:[],size:48,logs:[],...s};
}
if(window.Zcl)window.Zcl.onmessage=receive;
window.addEventListener('message',receive);
const user=()=>s?.users?.[s.u],game=()=>s?.games?.[s.g];
const idOf=x=>x?.id;
const arr=x=>Array.isArray(x)?x:[];
const attr=x=>esc(JSON.stringify(x));
const btn=(label,cmd,args={},icon='',cls='')=>'<button type="button" class="'+cls+'" data-c="'+attr([cmd,args])+'">'+I(icon)+label+'</button>';
const iconBtn=(icon,cmd,args={},label='')=>'<button type="button" class="icon plain" aria-label="'+esc(label)+'" data-c="'+attr([cmd,args])+'">'+I(icon)+'</button>';
const group=x=>'<div class="group">'+x+'</div>';
const head=(t,a='')=>'<div class="spread"><h2>'+esc(t)+'</h2>'+a+'</div>';
const row=(t,d,cmd,args={},icon='',end='ChevronRight',cls='')=>btn('<span class="grow">'+esc(t)+'<small>'+esc(d)+'</small></span>'+I(end),cmd,args,icon,'row '+cls);
const tile=n=>'<span class="tile">'+I(n||'Box')+'</span>';
const tag=t=>'<span class="tag">'+esc(t)+'</span>';
const empty=(t,i='Box')=>'<div class="emptyState">'+I(i)+'<p>'+esc(t)+'</p></div>';
function menuField(label,key,options,value,type='form'){
 const selected=options.find(o=>String(o[0])===String(value))||options[0]||['',''];
 return '<div class="menuField">'+(label?'<small>'+esc(label)+'</small>':'')+'<details class="choiceField" data-menu="'+esc(type+':'+key)+'">'+
 '<summary><span>'+esc(selected[1])+'</span>'+I('ChevronDown')+'</summary><div class="choiceMenu">'+
 options.map(([v,t])=>btn(esc(t),'menuPick',{key,value:v,label:t,type},String(v)===String(selected[0])?'Check':'','row')).join('')+
 '</div><input type="hidden" name="'+esc(key)+'" value="'+esc(selected[0])+'"></details></div>';
}
async function pickMenu(button,a){
 const details=button.closest('details'),field=details?.querySelector('input[type=hidden]');
 if(!details||!field)return;
 field.value=String(a.value);details.querySelector('summary span').textContent=a.label;
 details.querySelectorAll('.choiceMenu button').forEach(b=>{b.querySelector('svg')?.remove()});
 details.open=false;
 if(a.type==='setting'||a.type==='numberSetting'){
  await request('settings.save',{key:a.key,value:a.type==='numberSetting'?Number(a.value):a.value});renderWithFocus();
 }else if(a.type==='libraryFilter'){
  libraryFilter=String(a.value);if($('libraryRows'))$('libraryRows').innerHTML=gameList('detailGame',true);
 }else if(a.type==='series'){
  if($('versionSearch'))$('versionSearch').value='';
  const vs=versionNames(),index=vs.findIndex(v=>seriesOf(v)===a.value);
  versionLimit=Math.max(30,index+30);drawVersions();
  const target=[...$('versionList').querySelectorAll('[data-series]')].find(n=>n.dataset.series===a.value);
  if(target){const list=$('versionList');list.scrollTop+=target.getBoundingClientRect().top-list.getBoundingClientRect().top}
 }else if(a.type==='filter'&&['version','loader'].includes(a.key)){
  filter={...filter,[a.key]:String(a.value)};await searchMods();
 }
}
function theme(hex=s?.color==='wallpaper'?(s.resolvedColor||colors[0]):s?.color||colors[0]){
 if(!/^#[0-9a-f]{6}$/i.test(hex))hex=colors[0];
 const dark=Number(s?.mode)===2||(!Number(s?.mode)&&matchMedia('(prefers-color-scheme: dark)').matches);
 const rgb=hex.slice(1).match(/../g).map(x=>parseInt(x,16));
 const mix=(v,n)=>rgb.map(x=>Math.round(x*(1-n)+v*n));
 const lum=a=>a.map(x=>x/255).map(x=>x<=.04045?x/12.92:((x+.055)/1.055)**2.4).reduce((r,x,i)=>r+x*[.2126,.7152,.0722][i],0);
 let p=rgb;for(let n=0;dark?lum(p)<.45:lum(p)>.18;n+=.03)p=mix(dark?255:0,n);
 const vars={p,on:dark?[10,25,15]:[255,255,255],bg:dark?mix(10,.92):mix(252,.95),ink:dark?mix(252,.89):mix(13,.85),muted:dark?mix(220,.82):mix(68,.87),card:dark?mix(30,.89):[255,255,255],soft:dark?mix(48,.68):mix(248,.77),err:dark?[255,175,160]:[165,30,15]};
 for(const [k,v] of Object.entries(vars))document.documentElement.style.setProperty('--'+k,'rgb('+v.join(',')+')');
 document.documentElement.style.colorScheme=dark?'dark':'light';
}
matchMedia('(prefers-color-scheme: dark)').addEventListener('change',()=>theme());
function layout(){
 const phone=Number(s?.layout)===1||!Number(s?.layout)&&innerWidth<600;
 const wide=!phone&&innerWidth>=840;
 app.className=phone?'phone':wide?'tablet':'tablet compact'+(innerWidth<600?' narrow':'');
 return {phone,wide};
}
function render(){
 if(!s){app.innerHTML='<main><p>正在连接启动器…</p></main>';return}
 layout();theme();
 const y=scrollY;
 app.innerHTML=Number(s.step)<5?intro():shell();
 scrollTo(0,y);
}
function shell(){
 return '<div class="shell"><nav class="rail">'+tabs.map((t,i)=>btn('<span>'+I(['Home','Library','Compass','Settings'][i])+'</span>'+t,'go',{i},' ',page===i?'sel':'')).join('')+'</nav><header>'+brand+'<div class="line">'+iconBtn('Download','downloads',{},'下载中心')+iconBtn('SlidersHorizontal','quickAppearance',{},'外观设置')+'</div></header><main>'+[home,library,explore,settings][page]()+'</main></div>';
}
function go(i){clearTimeout(searchTimer);closePop();page=i;sub=-1;query='';filter={version:'',loader:''};libraryQuery='';libraryFilter='';chosen=null;render();scrollTo(0,0)}
async function step(n){closePop();const ok=await request('step',{step:n});if(ok){if(s)s.step=n;page=0;render();scrollTo(0,0)}}
function intro(){
 const n=Math.max(0,Math.min(4,Number(s.step)||0));
 const titles=['欢迎使用 ZCL','选择你的外观','添加游戏账户','创建游戏实例','一切准备就绪'];
 const desc=['在 Android 上开启你的 Minecraft Java 版之旅。','选一种喜欢的颜色，随时可以在设置中更改。','登录 Microsoft 正版账户，或创建一个离线玩家。','实例会单独保存游戏版本、模组和配置。','你的启动器已经配置好了。'];
 return '<div class="intro"><header>'+brand+iconBtn('SlidersHorizontal','quickAppearance',{},'外观设置')+'</header><main class="welcome '+(n?'later':'')+'">'+scene+'<section><div class="dots">'+[0,1,2,3,4].map(i=>'<i class="'+(n===i?'now':'')+'"></i>').join('')+'</div><h1>'+titles[n]+'</h1><p>'+desc[n]+'</p>'+
 (n===1?appearance(false):n===2?(user()?account():'')+addUsers():n===3?group(row('安装推荐版本','Minecraft 26.3 · Fabric','recommend',{},'Sparkles')+row('新建实例','手动选择版本或从网络导入','create',{},'Box')):n===4?group(row(user()?.name||'添加账户','当前账户','step',{n:2},'User')+row(colorName(),'主题颜色','step',{n:1},'Palette')+row(game()?.name||'暂未创建','游戏实例','step',{n:3},'Box')):'')+
 '<div class="foot">'+(n?iconBtn('ArrowLeft','step',{n:n-1},'上一步'):'')+(n===2&&!user()?'<small>请先添加一个账户以继续</small>':btn(['开始使用','继续','继续',game()?'继续':'暂时跳过','进入启动器'][n],'step',{n:n+1},'ArrowRight',n===3?'plain':'primary large'))+'</div></section></main></div>';
}
function pop(title,html,kind=''){
 modal=kind;dlg.className=kind;dlg.innerHTML='<section>'+head(title,iconBtn('X','close',{},'关闭'))+html+'</section>';
 document.body.append(toastEl);if(!dlg.open)dlg.showModal();dlg.scrollTop=0;
}
function closePop(){if(dlg.open)dlg.close();modal='';document.body.append(toastEl);theme()}
dlg.addEventListener('cancel',()=>{modal='';document.body.append(toastEl);theme()});
dlg.addEventListener('click',e=>{if(e.target===dlg){const r=dlg.getBoundingClientRect();if(e.clientX<r.left||e.clientX>r.right||e.clientY<r.top||e.clientY>r.bottom)closePop()}});
function colorName(){return names[colors.indexOf(String(s.color).toUpperCase())]|| (s.color==='wallpaper'?'动态取色':s.color)}
function seg(labels,selected,cmd,key){return '<div class="seg">'+labels.map((t,i)=>btn(esc(t),cmd,{key,value:i},'',Number(selected)===i?'chosen':'')).join('')+'</div>'}
function appearance(full){
 const current=String(s.color||colors[0]).toUpperCase();
 return '<div class="spread preview"><span>'+I('Home')+'</span>'+I('Library')+I('Settings')+'<b>'+I('Play')+'启动</b></div>'+head('主题颜色',btn('自定义','picker',{},'Palette','plain'))+
 '<div class="palette">'+colors.map((c,i)=>btn('<span class="sw" style="background:'+c+'">'+(current===c?I('Check'):'')+'</span>'+names[i],'color',{color:c},'',current===c?'selected':'')).join('')+'</div>'+
 btn('动态取色','color',{color:'wallpaper'},'Leaf',s.color==='wallpaper'?'primary':'')+
 arr(s.recent).filter(c=>/^#[0-9a-f]{6}$/i.test(c)).map(c=>btn(esc(c),'color',{color:c})).join('')+
 seg(['跟随系统','浅色','深色'],s.mode,'appearance','mode')+
 (full?'<h3>窗口布局</h3>'+seg(['自动适配','手机','平板'],s.layout,'appearance','layout')+btn('恢复默认主题','resetTheme',{},'RotateCcw','plain'):'');
}
function account(){
 const u=user(),name=u?.name||'添加账户';
 return '<div class="account group"><button type="button" class="row" data-c="'+attr(['accounts',{}])+'"><span class="avatar">'+esc(name[0]?.toUpperCase()||'?')+'</span><span class="grow">'+esc(name)+'<small>'+esc(u?.ms?'Microsoft 正版账户':'离线账户')+'</small></span>'+I('ChevronDown')+'</button></div>';
}
function addUsers(){return group(row('添加 Microsoft 账户','使用设备码授权','microsoft',{},'ShieldCheck')+row('添加离线账户','仅需一个玩家名称','offline',{},'UserPlus'))}
function accounts(manage=false){
 pop(manage?'账户管理':'切换账户',group(arr(s.users).map((u,i)=>row(u.name,u.expired?'授权已过期':u.ms?'Microsoft 正版账户':'离线账户','selectUser',{i},'UserRound',i===s.u?'Check':'',i===s.u?'active':'')+(manage?btn('移除','removeUser',{i},'Trash2','plain'):'' )).join('')||empty('暂无账户','User'))+addUsers());
}
function offline(){pop('添加离线账户','<form data-form="offline" class="stack"><label>玩家名称<input name="name" required minlength="3" maxlength="16" pattern="[A-Za-z0-9_]{3,16}" placeholder="Steve" autocomplete="off"></label><small>3–16 位英文字母、数字或下划线</small><button class="primary">创建账户</button></form>')}
function authView(){
 const a=s.auth||{};
 pop('Microsoft 正版账户','<p>'+esc(a.status||'等待设备授权')+'</p>'+(a.code?'<div class="card"><small>设备码</small><h1>'+esc(a.code)+'</h1></div>':'')+
 btn('打开授权页','browser',{},'ArrowRight','primary')+btn('重新获取设备码','microsoft',{},'RefreshCw','plain'),'auth');
}
function confirmBox(title,description,cmd,args){pop(title,'<p>'+esc(description)+'</p>'+btn('确认',cmd,args,'Trash2','danger')+btn('取消','close',{},'','plain'),'confirm')}
function info(g){return esc(g.version)+' · '+esc(g.loader)}
function home(){
 const g=game(),j=arr(s.jobs).find(j=>j.instanceId===g?.id&&j.id==='game'&&Number(j.p)<100);
 return '<div class="home"><div class="card hero">'+scene+'<section>'+(g?'<div class="spread"><div class="grow"><h2>'+esc(g.name)+'</h2><p>'+info(g)+'</p></div>'+iconBtn('ChevronDown','switchGame',{},'切换实例')+'</div>'+'<div><span class="tag">'+I(j?'Download':'CircleCheck')+(j&&!j.error?'<span data-install-progress>安装中 · '+esc(j.p)+'%</span>':j?'安装失败':g.ready===false?'待安装':'准备就绪')+'</span></div>'+btn(j?j.error?'继续安装':'查看进度':g.ready===false?'安装游戏':'启动游戏',j?'downloads':'launch',j?{tab:j.error?2:0}:{},j||g.ready===false?'Download':'Play','primary large'):
 '<h2>创建你的第一个实例</h2><p>选择游戏版本，开始新的旅程。</p>'+btn('创建第一个实例','create',{},'Plus','primary large'))+'</section></div><aside class="stack">'+(user()?account():addUsers())+'<div class="group quick">'+(g?row('模组管理',arr(g.mods).length+' 个已安装','manageMods',{},'Blocks')+row('实例设置','名称与运行配置','config',{},'Settings'):row('探索模组','浏览 Modrinth','go',{i:2},'Compass'))+'</div>'+btn('切换或添加实例','switchGame',{},'Library','plain')+'</aside></div>';
}
function gameList(cmd='selectGame',filtered=false){
 const rows=arr(s.games).map((g,i)=>{
  if(filtered&&(!String(g.name||'').toLowerCase().includes(libraryQuery.toLowerCase())||(libraryFilter&&g.loader!==libraryFilter)))return '';
  return btn(tile(g.icon)+'<span class="grow">'+esc(g.name)+'<small>'+esc(g.version)+' · '+esc(g.loader)+'</small></span>'+I(i===s.g?'Check':'ChevronRight'),cmd,{i},'', 'row '+(i===s.g?'active':''));
 }).join('');
 return group(rows||empty(filtered?'没有匹配的实例':'尚未创建实例'));
}
function libraryList(){
 return '<div class="stack"><input type="search" id="librarySearch" placeholder="搜索实例" value="'+esc(libraryQuery)+'">'+
 menuField('','libraryLoader',[['','全部加载器'],...loaders.map(v=>[v,v])],libraryFilter,'libraryFilter')+
 '<div id="libraryRows">'+gameList('detailGame',true)+'</div></div>';
}
function switchGame(){pop('切换实例',gameList()+btn('创建实例','create',{},'Plus','primary'),'switch')}
function library(){
 const g=sub>=0?s.games[sub]:game(),wide=layout().wide;
 return '<section><div class="spread"><h1>游戏库</h1>'+btn('新建实例','create',{},'Plus','primary')+'</div><div class="split">'+(wide||sub<0?'<section>'+libraryList()+'</section>':'')+
 (wide||sub>=0?g?'<section class="card">'+(!wide?iconBtn('ArrowLeft','back',{},'返回'):'')+tile(g.icon)+'<h2>'+esc(g.name)+'</h2><p>'+info(g)+'</p>'+tag('实例')+
 group((sub>=0&&sub!==s.g?row('选用并返回首页','切换当前实例','selectGame',{i:sub},'Check'):'')+row(g.ready===false?'安装游戏':'启动游戏',g.ready===false?'下载游戏资源':'运行当前实例',g.ready===false?'installGame':'launchGame',{id:g.id},g.ready===false?'Download':'Play')+row('模组管理',arr(g.mods).length+' 个已安装','manageMods',{i:sub>=0?sub:s.g},'Blocks')+row('实例设置','名称与运行配置','config',{i:sub>=0?sub:s.g},'Settings')+
 row('复制实例','','duplicate',{i:sub>=0?sub:s.g},'Copy')+row('删除实例','','removeGame',{i:sub>=0?sub:s.g},'Trash2','ChevronRight','danger'))+'</section>':empty('尚未创建实例'):'')+'</div></section>';
}
function create(){
 draft={name:'',version:'',loader:'原版',icon:'Trees'};versions();
}
function versionNames(){
 return arr(s.versions).map(v=>typeof v==='string'?v:v?.name||v?.id).filter(v=>typeof v==='string'&&v.length<80);
}
function seriesOf(v){return /^(\d+\.\d+)/.exec(v)?.[1]||'其他'}
function versionSeries(){
 const series=[...new Set(versionNames().map(seriesOf))];
 return series.length?menuField('快速跳转','series',series.map(v=>[v,v]),series[0],'series'):'';
}
function versions(){
 versionLimit=30;request('versions.list');
 pop('选择游戏版本','<p>仅支持 Minecraft 26.2 及以上版本。</p><label>搜索版本<input id="versionSearch" placeholder="搜索版本"></label>'+
 '<div id="seriesJump">'+versionSeries()+'</div><div id="versionList" class="scrollList"></div>'+btn('从网络导入','networkImport',{},'Download','plain'),'versions');
 drawVersions();
}
function drawVersions(){
 const list=$('versionList');if(!list)return;
 const top=list.scrollTop;
 const q=($('versionSearch')?.value||'').toLowerCase(),vs=versionNames().filter(v=>v.toLowerCase().includes(q));
 list.innerHTML=versionRows(vs);list.scrollTop=top;
}
function versionRows(vs){
 const groups=new Map();
 for(const v of vs.slice(0,versionLimit)){const k=seriesOf(v);if(!groups.has(k))groups.set(k,[]);groups.get(k).push(v)}
 return [...groups].map(([k,values])=>'<div class="versionSection" data-series="'+esc(k)+'">'+esc(k)+'</div>'+group(values.map(v=>row(v,'','chooseVersion',{version:v},'Box')).join(''))).join('')+
 (vs.length>versionLimit?btn('加载更多','versionMore',{},'ChevronDown','plain'):'')||empty('暂无版本');
}
function chooseLoader(){
 pop('选择加载器','<p>Minecraft '+esc(draft.version)+'</p>'+
 group(loaders.map((v,i)=>row(v,['无模组加载器','轻量模组支持','Forge 模组生态','NeoForge 模组生态'][i],'pickLoader',{loader:v},'Layers',v===draft.loader?'Check':'ChevronRight')).join(''))+
 btn('上一步','versions',{},'ArrowLeft','plain'),'createLoader');
}
function nameGame(){
 pop('名称与图标','<form data-form="createName" class="stack"><p>Minecraft '+esc(draft.version)+' · '+esc(draft.loader)+'</p>'+
 '<label>实例名称<input name="name" maxlength="48" required value="'+esc(draft.name)+'" placeholder="我的生存世界"></label>'+
 menuField('图标','icon',tiles.map(v=>[v,v]),draft.icon)+
 '<button class="primary">下一步</button></form>'+btn('上一步','chooseLoader',{},'ArrowLeft','plain'),'createName');
}
function confirmGame(){
 pop('确认安装','<div class="card stack">'+tile(draft.icon)+'<h2>'+esc(draft.name)+'</h2><p>Minecraft '+esc(draft.version)+' · '+esc(draft.loader)+'</p></div>'+
 btn('确认安装','confirmGame',{},'Download','primary')+btn('上一步','nameGame',{},'ArrowLeft','plain'),'createConfirm');
}
function config(i=s.g){
 const g=s.games[i];if(!g)return;
 pop('实例设置','<form data-form="config" data-index="'+i+'" class="stack"><label>实例名称<input name="name" required maxlength="48" value="'+esc(g.name)+'"></label>'+
 menuField('图标','icon',tiles.map(v=>[v,v]),g.icon)+
 '<label>内存 GB<input name="ram" type="number" min="1" max="8" step="0.5" value="'+esc(g.ram||s.settings.ram||4)+'"></label><button class="primary">保存</button></form>');
}
function explore(){
 const projects=arr(s.projects),detail=layout().wide&&chosen!=null?projects.find(m=>m.id===chosen):null;
 const versionOptions=versionNames();
 return '<section><h1>探索</h1><p>Modrinth · 模组与兼容信息</p>'+ (s.searchMessage?'<p role="status">'+esc(s.searchMessage)+'</p>':'') +
 '<form data-form="search" class="stack"><input name="query" type="search" placeholder="搜索模组" aria-label="搜索模组" value="'+esc(query)+'">'+
 '<div class="line">'+menuField('','version',[['','全部版本'],...[...new Set(versionOptions)].map(v=>[v,v])],filter.version,'filter')+
 menuField('','loader',[['','全部加载器'],...loaders.slice(1).map(v=>[v,v])],filter.loader,'filter')+'</div></form>'+
 '<div class="'+(detail?'home':'')+'"><div id="results" class="grid">'+(projects.map((m,i)=>btn(tile(m.icon||'Blocks')+'<span class="grow">'+esc(m.name)+'<small>'+esc(m.description||'')+'</small><small>'+esc([m.loader,m.version].filter(Boolean).join(' · '))+'</small></span>','showMod',{i},'','row '+(detail===m?'active':''))).join('')||empty('没有匹配的模组，请调整筛选条件。','Search'))+'</div>'+(detail?'<section class="card">'+head(detail.name,iconBtn('X','closeDetail',{},'关闭详情'))+modContent(detail)+'</section>':'')+'</div></section>';
}
function searchMods(){
 return request('mods.search',{query,...(filter.version?{version:filter.version}:{}),...(filter.loader?{loader:filter.loader}:{})});
}
function modTargetStatus(m,g){
 const installed=arr(g.mods).some(x=>x&&(x.projectId===m.id||x.id===m.id||x.name===m.name));
 if(installed)return '已安装';
 const pending=arr(s.jobs).some(j=>j&&Number(j.p)<100&&!j.error&&j.instanceId===g.id);
 if(pending)return '请先完成下载';
 if(m.version&&g.version!==m.version)return '版本不兼容';
 const knownLoader=loaders.find(v=>v.toLowerCase()===String(m.loader||'').toLowerCase());
 if(knownLoader&&g.loader!==knownLoader)return '加载器不兼容';
 return '';
}
function modPane(i){
 const m=s.projects[i];if(!m)return;
 if(layout().wide){chosen=m.id;render();return}
 pop(m.name,modContent(m),'mod');
}
function modContent(m){
 return tile(m.icon||'Blocks')+'<p>'+esc(m.description)+'</p>'+tag([m.loader,m.version].filter(Boolean).join(' · '))+'<h3>选择安装目标</h3>'+
 (arr(s.games).length?group(arr(s.games).map((g,n)=>{
  const status=modTargetStatus(m,g);
  return row(g.name,g.version+' · '+g.loader+' · '+(status||'点击安装'),status?'modStatus':'installMod',{i:n,projectId:m.id,status},'Box',status?'Info':'Download');
 }).join('')):btn('先创建实例','create',{},'Plus','primary'));
}
function manageMods(i=s.g){
 const g=s.games[i];if(!g)return;
 pop('模组管理','<p>'+esc(g.name)+' · '+info(g)+'</p>'+group(arr(g.mods).map(m=>row(m.name,m.enabled===false?'已停用':'已启用','toggleMod',{i,name:m.name},'Blocks',m.enabled===false?'Plus':'Check')+
 btn('移除','removeMod',{i,name:m.name},'Trash2','plain')).join('')||empty('暂未安装模组','Blocks'))+btn('探索模组','go',{i:2},'Compass','primary'),'mods');
}
function networkImport(){pop('从网络导入','<form data-form="importPreview" class="stack"><label>清单地址<input name="url" type="url" required placeholder="https://" value="'+esc(s.manifestUrl||'')+'"></label><button class="primary">读取清单</button></form>','import')}
function supportedVersion(v){
 const m=typeof v==='string'&&/^(\d+)\.(\d+)(?:\.\d+)*$/.exec(v);
 return !!m&&(+m[1]>26||+m[1]===26&&+m[2]>=2);
}
function progressLabel(j){return j.error?'失败':Number(j.p)>=100?'已完成':'进行中'}
function downloads(tab=0){
 jobTab=tab;
 const jobs=arr(s.jobs).filter(j=>(j.error?2:Number(j.p)>=100?1:0)===tab);
 pop('下载中心',seg(['进行中','已完成','失败'],tab,'jobTab','tab')+
 (jobs.map(j=>'<div data-transfer class="card stack">'+head(j.name||'任务',tag((j.p||0)+'%'))+'<div class="track"><i style="display:block;width:'+Math.max(0,Math.min(100,Number(j.p)||0))+'%"></i></div><small>'+esc(progressLabel(j))+' '+esc(j.speed||'')+' '+esc(j.files||'')+'</small>'+(j.error?btn('重试','retry',{id:j.id},'RefreshCw','primary'):'')+'</div>').join('')||empty('暂无任务','Download')),'downloads');
}
function refreshLive(){
 const y=dlg.scrollTop,focused=dlg.contains(document.activeElement)?document.activeElement?.dataset?.c:null;
 if(modal==='appearance')pop('外观与布局',appearance(true),'appearance');else if(modal==='downloads')downloads(jobTab);else if(modal==='mods')manageMods(s.g);else if(modal==='auth'&&s.auth)authView();
 else if(modal==='versions'&&$('versionSearch')){
  const list=$('versionList'),top=list.scrollTop;drawVersions();list.scrollTop=top;
  const jump=$('seriesJump'),signature=JSON.stringify([...new Set(versionNames().map(seriesOf))]);
  if(jump.dataset.signature!==signature){jump.innerHTML=versionSeries();jump.dataset.signature=signature}
 }
 if(dlg.open){dlg.scrollTop=y;if(focused){const target=[...dlg.querySelectorAll('[data-c]')].find(n=>n.dataset.c===focused);target?.focus({preventScroll:true})}}
}
function setting(i){
 const v=s.settings||{};
 const range=(label,key,min,max,fallback,step=1)=>'<label class="card">'+esc(label)+' <b>'+esc(v[key]??fallback)+'</b><input type="range" min="'+min+'" max="'+max+'" step="'+step+'" value="'+esc(v[key]??fallback)+'" data-setting="'+key+'"></label>';
 const toggle=(label,key,fallback=false)=>'<label class="spread card">'+esc(label)+'<input type="checkbox" data-setting="'+key+'" '+((v[key]??fallback)?'checked':'')+'></label>';
 const choice=(label,key,values,fallback)=>menuField(label,key,values,v[key]??fallback,'setting');
 switch(i){
 case 0:return appearance(true);
 case 1:return group(arr(s.users).map((u,n)=>row(u.name,u.ms?'Microsoft 正版账户':'离线账户','selectUser',{i:n},'UserRound',n===s.u?'Check':'')+btn('移除','removeUser',{i:n},'Trash2','plain')).join('')||empty('暂无账户','User'))+addUsers();
 case 2:return '<label class="card">默认内存 GB <b>'+esc(v.ram??s.ram??4)+'</b><input type="range" min="1" max="8" step="0.5" value="'+esc(v.ram??s.ram??4)+'" data-setting="ram"></label>'+
 menuField('渲染高度','res',[0,720,900,1080].map(n=>[n,n?n+'p':'原生']),Number(v.res??s.res??0),'numberSetting')+
 choice('画质预设','graphicsPreset',[['fast','快速'],['fancy','精美'],['fabulous','极佳']],'fancy');
 case 3:return group(row('触控布局编辑器','拖动调整键位','controls',{},'Gamepad2'))+toggle('事件输入','eventInput')+
 choice('陀螺仪','gyro',[['off','关闭'],['always','始终开启'],['touch','触摸时'],['key','按键时']],'off')+
 range('水平灵敏度','gx',0.1,3,1,0.1)+range('垂直灵敏度','gy',0.1,3,1,0.1)+
 toggle('反转水平','invertX')+toggle('反转垂直','invertY')+toggle('自动校准','calibrate',true)+range('噪声阈值','noise',0,0.08,0.012,0.001);
 case 4:return choice('性能配置','performanceProfile',[['balanced','均衡'],['fast','高性能'],['save','省电'],['custom','自定义'],['legacy','兼容']],'balanced')+
 range('渲染距离','renderDistance',2,32,12)+range('模拟距离','simulationDistance',2,32,8)+range('最大帧率','maxFps',15,240,60)+range('界面比例','guiScale',0,6,0)+
 toggle('垂直同步','enableVsync')+toggle('性能采集','performanceCapture')+toggle('性能监视','monitor')+toggle('自动内存分配','autoHeap')+
 group(row('高级实验选项','渲染与线程设置','detail',{i:8},'SlidersHorizontal'));
 case 8:return toggle('SurfaceView 实验','surfaceViewExperiment')+toggle('核心实验','coreExperiment')+toggle('垃圾回收日志','gcLog')+range('模组并行数','modParallel',1,8,2);
 case 5:return group(row('修复 JRE','检查并修复运行环境','repair',{},'Wrench')+row('下载与安装','查看下载任务','downloads',{},'Download')+row('清理缓存','清除可重新下载的缓存','clearCache',{},'Trash2'));
 case 6:return '<div class="card">Android · '+innerWidth+' × '+innerHeight+'</div>'+group(row('运行诊断','检查设备与运行环境','diagnostics',{},'Cpu'))+group(arr(s.logs).map((l,n)=>{let name=typeof l==='string'?l:l.name;return row(name,'查看日志','logRead',{name},'FileText')}).join('')||empty('暂无日志','FileText'));
 case 7:return brand+'<p>Material 3 Expressive</p><p>界面图标来自 Lucide。</p>';
 default:return '';
 }
}
function settings(){
 const i=Math.max(0,sub),wide=layout().wide,title=wide||sub<0?'设置':categories[i]||'高级实验选项';
 return '<section><div class="line">'+(!wide&&sub>=0?iconBtn('ArrowLeft','back',{},'返回'):'')+'<h1>'+esc(title)+'</h1></div><div class="split">'+
 (wide||sub<0?group(categories.map((t,n)=>row(t,'','detail',{i:n},['Palette','UserRound','Gamepad2','MousePointer2','Gauge','HardDrive','FileText','Info'][n],'ChevronRight',wide&&i===n?'active':'')).join('')):'')+
 (wide||sub>=0?'<section>'+(i===8?head('高级实验选项',btn('返回','detail',{i:4},'ArrowLeft','plain')):'')+setting(i)+'</section>':'')+'</div></section>';
}
function picker(){
 trial=/^#[0-9a-f]{6}$/i.test(s.color)?s.color:colors[0];
 pop('自定义颜色','<div id="sv"><i id="pin"></i></div><input aria-label="色相" id="hue" type="range" max="360"><div class="line"><span id="sample" class="tile"></span><input aria-label="HEX" maxlength="7" id="hex"></div><small>输入六位 HEX 色值，或在色板中拖动取色。</small><div class="actions">'+arr(s.recent).filter(c=>/^#[0-9a-f]{6}$/i.test(c)).map(c=>btn(esc(c),'pickRecent',{color:c},'','plain')).join('')+'</div>'+btn('应用颜色','applyColor',{},'Check','primary'),'picker');
 fromHex(trial);
 const sv=$('sv');sv.onpointerdown=e=>{sv.setPointerCapture(e.pointerId);drag(e)};
 sv.onpointermove=e=>{if(sv.hasPointerCapture(e.pointerId))drag(e)};
 function drag(e){const r=sv.getBoundingClientRect();sat=Math.max(0,Math.min(1,(e.clientX-r.left)/r.width));v=1-Math.max(0,Math.min(1,(e.clientY-r.top)/r.height));paint()}
 $('hue').oninput=e=>{h=+e.target.value;paint()};$('hex').oninput=e=>fromHex(e.target.value);
}
let h=0,sat=0,v=0;
function fromHex(x){
 if(!/^#?[\da-f]{6}$/i.test(x))return;
 const [r,g,b]=x.replace('#','').match(/../g).map(t=>parseInt(t,16)/255);
 v=Math.max(r,g,b);const d=v-Math.min(r,g,b);sat=v?d/v:0;
 h=d?((v===r?(g-b)/d:v===g?(b-r)/d+2:(r-g)/d+4)*60+360)%360:0;
 $('hue').value=h;paint();
}
function paint(){
 trial='#'+[5,3,1].map(n=>{const k=(n+h/60)%6;return Math.round(255*v*(1-sat*Math.max(0,Math.min(k,4-k,1)))).toString(16).padStart(2,'0')}).join('').toUpperCase();
 $('sv').style.background='linear-gradient(transparent,black),linear-gradient(90deg,white,hsl('+h+' 100% 50%))';
 $('pin').style.cssText='left:'+sat*100+'%;top:'+(1-v)*100+'%';
 $('hex').value=trial;$('sample').style.background=trial;theme(trial);
}
async function perform(cmd,a={}){
 switch(cmd){
 case 'close':closePop();return;
 case 'quickAppearance':pop('外观与布局',appearance(true),'appearance');return;
 case 'go':go(a.i);if(a.i===2)await searchMods();return;
 case 'step':return step(a.n);
 case 'back':return back();
 case 'detail':sub=a.i;render();scrollTo(0,0);return;
 case 'appearance':await request('appearance',{[a.key]:a.value});return;
 case 'color':await request('appearance',{color:a.color});return;
 case 'resetTheme':{const ok=await request('appearance',{color:colors[0],mode:0});if(ok){render();if(modal==='appearance')pop('外观与布局',appearance(true),'appearance')}return}
 case 'picker':picker();return;
 case 'pickRecent':fromHex(a.color);return;
 case 'applyColor':{
  if(!/^#[0-9a-f]{6}$/i.test($('hex').value)){toast('请输入有效的 HEX 色值');return}
  const recent=[trial,...arr(s.recent).filter(c=>c!==trial)].slice(0,6);
  if(await request('appearance',{color:trial,recent})){closePop();render()}return}
 case 'offline':offline();return;
 case 'microsoft':{
  authBaseline={id:user()?.id,count:arr(s.users).length,expired:!!user()?.expired};authPending=true;
  const ok=await request('account.microsoft');if(!ok){authPending=false;return}
  if(authPending)authView();return}
 case 'browser':await request('account.browser');return;
 case 'accounts':accounts();return;
 case 'selectUser':{const u=s.users[a.i];if(u&&await request('account.select',{id:u.id})){closePop();render()}return}
 case 'removeUser':{const u=s.users[a.i];if(u)confirmBox('移除账户？',u.name,'confirmRemoveUser',{id:u.id});return}
 case 'confirmRemoveUser':if(await request('account.remove',a)){closePop();render()}return;
 case 'create':create();return;
 case 'recommend':{const ok=await request('game.create',{name:'我的生存世界',version:'26.3',loader:'Fabric',icon:'Trees'});if(ok){closePop();if(s.step===3)await step(4);else render()}return}
 case 'versionMore':versionLimit+=30;drawVersions();return;
 case 'chooseVersion':draft.version=a.version;chooseLoader();return;
 case 'versions':versions();return;
 case 'chooseLoader':chooseLoader();return;
 case 'pickLoader':draft.loader=a.loader;nameGame();return;
 case 'nameGame':nameGame();return;
 case 'confirmGame':if(await request('game.create',draft)){closePop();if(s.step===3)await step(4);else render()}return;
 case 'networkImport':networkImport();return;
 case 'importConfirm':if(await request('import',a)){closePop();render()}return;
 case 'switchGame':switchGame();return;
 case 'detailGame':sub=a.i;render();return;
 case 'selectGame':{const g=s.games[a.i];if(g&&await request('game.select',{id:g.id})){closePop();go(0)}return}
 case 'config':config(a.i??s.g);return;
 case 'duplicate':{const g=s.games[a.i];if(g&&await request('game.duplicate',{id:g.id}))render();return}
 case 'removeGame':{const g=s.games[a.i];if(g)confirmBox('删除实例？',g.name,'confirmRemoveGame',{id:g.id});return}
 case 'confirmRemoveGame':if(await request('game.remove',a)){closePop();sub=-1;render()}return;
 case 'launch':return perform('launchGame',{id:game()?.id});
 case 'installGame':if(a.id!=null)await request('game.install',{id:a.id});return;
 case 'launchGame':{
  if(a.id==null)return;
  const g=arr(s.games).find(x=>x.id===a.id);
  if(g&&!supportedVersion(g.version)){
   pop('版本不受支持','<p>ZCL 使用 Vulkan，仅支持 Minecraft 26.2 及以上版本。</p>'+btn('关闭','close',{},'','primary'),'warning');return
  }
  if(g?.ready===false){await request('game.install',{id:a.id});return}
  await request('game.launch',{id:a.id,snapshot:snapshot()});return}
 case 'downloads':downloads(a.tab||0);return;
 case 'jobTab':downloads(a.value);return;
 case 'retry':await request('downloads.retry',{id:a.id});return;
 case 'manageMods':{const i=a.i??s.g;if(await ensureSelected(i))manageMods(i);return;}
 case 'closeDetail':chosen=null;render();return;
 case 'showMod':modPane(a.i);return;
 case 'modStatus':toast(a.status);return;
 case 'installMod':{const id=s.games[a.i]?.id;
  if(id!=null&&await ensureSelected(a.i)&&await request('mod.install',{id,projectId:a.projectId}))downloads();return}
 case 'toggleMod':{const g=s.games[a.i];if(g&&await request('mod.toggle',{id:g.id,name:a.name})){manageMods(a.i);render()}return}
 case 'removeMod':{const g=s.games[a.i];if(g)confirmBox('移除模组？',a.name,'confirmRemoveMod',{id:g.id,name:a.name,i:a.i});return}
 case 'confirmRemoveMod':if(await request('mod.remove',{id:a.id,name:a.name})){manageMods(a.i);render()}return;
 case 'controls':await request('controls.open');return;
 case 'repair':await request('runtime.repair');return;
 case 'clearCache':confirmBox('清理缓存？','缓存可在需要时重新下载。','confirmClearCache',{});return;
 case 'confirmClearCache':if(await request('cache.clear')){closePop();render()}return;
 case 'diagnostics':{
  const result=await request('diagnostics.run');if(result){
   const report=result.text??result.report??s.socReport??'';
   pop('运行诊断','<pre>'+esc(typeof report==='string'?report:JSON.stringify(report,null,2))+'</pre>','diagnostics');
  }return}
 case 'logRead':{const data=await request('logs.read',a);if(data)pop(a.name,'<pre>'+esc(data.text||'')+'</pre>'+btn('导出','logExport',a,'Download','primary'),'log');return}
 case 'logExport':await request('logs.export',a);return;
 }
}
document.addEventListener('click',e=>{
 const b=e.target.closest('[data-c]');if(!b)return;
 try{const [cmd,a]=JSON.parse(b.dataset.c);Promise.resolve(cmd==='menuPick'?pickMenu(b,a):perform(cmd,a)).catch(()=>toast('操作失败'))}catch{toast('操作失败')}
});
document.addEventListener('input',e=>{
 const el=e.target;
 if(el.id==='librarySearch'){libraryQuery=el.value;if($('libraryRows'))$('libraryRows').innerHTML=gameList('detailGame',true)}
 if(el.id==='versionSearch'){versionLimit=30;drawVersions();$('versionList').scrollTop=0}
 if(el.name==='query'&&el.form?.dataset.form==='search'){
  query=el.value;clearTimeout(searchTimer);searchTimer=setTimeout(()=>searchMods(),350);
 }
 if(el.dataset.setting&&el.type==='range')el.previousElementSibling.textContent=el.value;
});
document.addEventListener('change',e=>{
 const el=e.target;
 if(el.dataset.exploreFilter&&['version','loader'].includes(el.dataset.exploreFilter)){
  filter={...filter,[el.dataset.exploreFilter]:el.value};searchMods();return
 }
 if(!el.dataset.setting)return;
 const value=el.type==='checkbox'?el.checked:el.dataset.string?el.value:Number(el.value);
 request('settings.save',{key:el.dataset.setting,value}).then(ok=>{if(ok&& !dlg.open)render()});
});
document.addEventListener('submit',async e=>{
 const f=e.target;if(!f.dataset.form)return;e.preventDefault();
 const data=Object.fromEntries(new FormData(f));
 switch(f.dataset.form){
 case 'offline':if(await request('account.offline',{name:data.name})){closePop();if(s.step===2)await step(3);else render()}break;
 case 'createName':{
  if(!data.name.trim()){toast('请输入实例名称');break}
  draft.name=data.name.trim();draft.icon=tiles.includes(data.icon)?data.icon:draft.icon;confirmGame();break}
 case 'config':{
  const g=s.games[Number(f.dataset.index)];if(g&&await request('game.update',{id:g.id,patch:{...data,ram:Number(data.ram)}})){closePop();render()}break}
 case 'search':clearTimeout(searchTimer);query=data.query;await searchMods();renderWithFocus();break;
 case 'importPreview':{
  const preview=await request('import.preview',{url:data.url});if(!preview)return;
  const p=preview;pop('导入预览','<p>'+esc(p.name)+' · '+esc(p.version)+' · '+esc(p.loader)+'</p><p>'+esc(p.count)+' 个模组</p>'+btn('确认导入','importConfirm',{url:data.url},'Download','primary'),'import');break}
 }
});
function back(){
 if(!dlg.open&&page===2&&chosen!=null){chosen=null;render();return true}
 if(dlg.open){closePop();render();return true}
 if(page===3&&sub===8){sub=4;render();return true}
 if(sub>=0){sub=-1;render();return true}
 if(page!==0){go(0);return true}
 if(s&&s.step>0&&s.step<5){step(s.step-1);return true}
 return false;
}
window.zclBack=back;
document.addEventListener('keydown',e=>{if(e.key==='Escape'&&!dlg.open&&back())e.preventDefault()});
window.addEventListener('resize',()=>{if(s&&!document.activeElement?.matches('input,select,textarea'))render()});
dlg.addEventListener('close',()=>{if(s)render()});
render();request('ready');
