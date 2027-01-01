import {hostKey, titleKey, recordEntry, mergeSettings, normalizeSpeed, sameName} from './core.js';
import {episodeID,seriesID,searchURL,safeURL,updateEpisode,moveRecords,rekeyMemory,mergeMemory,cleanMemory} from './continuation-core.js';
const queues = new Map();
function serial(key, fn) { const next = (queues.get(key) || Promise.resolve()).catch(()=>{}).then(fn); queues.set(key,next); next.finally(()=>{if(queues.get(key)===next) queues.delete(key);}).catch(()=>{}); return next; }
const get = async key => (await chrome.storage.local.get(key))[key];
async function context(tabId, sourceURL) { const tab = await chrome.tabs.get(tabId); const url = sourceURL || tab.url; const host = hostKey(url); if(!host) throw Error('Open a regular website to use AniBrave.'); return {tab,host,url}; }
// Mobile identity follows the running browser's Chromium version, never a stale literal.
const chromeMajor = (globalThis.navigator?.userAgent?.match(/Chrome\/(\d+)/) || [])[1] || '130';
const mobileUA = `Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/${chromeMajor}.0.0.0 Mobile Safari/537.36`;
const dropping = new Set(), suppressReapply = new Set();
async function device(tabId, mode, retry = true) {
  const target = {tabId}; const own = await chrome.storage.session.get('attached'); const attached = own.attached || [];
  if(mode === 'desktop') {
    if(attached.includes(tabId)) {
      dropping.add(tabId);
      try { await chrome.debugger.detach(target); } catch { /* already detached */ }
      finally { dropping.delete(tabId); }
      await chrome.storage.session.set({attached:attached.filter(x=>x!==tabId)});
    }
    return;
  }
  if(!attached.includes(tabId)) { await chrome.debugger.attach(target,'1.3'); await chrome.storage.session.set({attached:[...attached,tabId]}); }
  try {
    await chrome.debugger.sendCommand(target,'Emulation.setUserAgentOverride',{userAgent:mobileUA,platform:'Linux armv8l',userAgentMetadata:{brands:[{brand:'Chromium',version:chromeMajor}],fullVersionList:[{brand:'Chromium',version:`${chromeMajor}.0.0.0`}],platform:'Android',platformVersion:'13.0.0',architecture:'arm',model:'Pixel 7',mobile:true}});
    if(mode==='mobile') await chrome.debugger.sendCommand(target,'Emulation.setDeviceMetricsOverride',{width:412,height:915,screenWidth:412,screenHeight:915,deviceScaleFactor:1,mobile:true});
    else await chrome.debugger.sendCommand(target,'Emulation.clearDeviceMetricsOverride');
    await chrome.debugger.sendCommand(target,'Emulation.setTouchEmulationEnabled',{enabled:mode==='mobile',maxTouchPoints:1});
  } catch(error) {
    if(retry && mode!=='desktop') {
      dropping.add(tabId);
      try { await chrome.debugger.detach(target).catch(()=>{}); }
      finally { dropping.delete(tabId); }
      const fresh=await chrome.storage.session.get('attached');
      await chrome.storage.session.set({attached:(fresh.attached||[]).filter(x=>x!==tabId)});
      return device(tabId, mode, false);
    }
    suppressReapply.add(tabId);
    try { await device(tabId,'desktop', false); } finally { suppressReapply.delete(tabId); }
    throw error;
  }
}
async function getContinuation(tabId) {
  const key='continue:'+tabId;
  const pending=(await chrome.storage.session.get(key))[key];
  return pending && pending.expires>Date.now()?pending:null;
}
const readMemory=async()=>({history:await get('history')||{},episodes:await get('episodes')||{},seasons:await get('seasons')||{},titleAliases:await get('titleAliases')||{}});
let upgraded=null;
// One-time tidy of records written before seasons were separated from titles.
const upgradeMemory=()=>upgraded||=serial('history',async()=>{
  if(await get('memoryVersion')===2)return;
  await chrome.storage.local.set({...rekeyMemory(await readMemory()),memoryVersion:2});
}).catch(error=>{upgraded=null;throw error;});
upgradeMemory().catch(()=>{});

/** Carry settings, episodes and links to a website's new address. */
const moveSite=(from,to)=>serial('history',async()=>{
  const memory=await readMemory(),settings=await get('site:'+from);
  const records=Object.values(memory.history).concat(Object.values(memory.episodes));
  const used=records.some(e=>e?.host===from||e?.locations?.[from]);
  if(!used&&!settings)return false;
  const patch=used?moveRecords(memory,from,to):{};
  if(settings&&!await get('site:'+to))patch['site:'+to]=settings;
  if(!Object.keys(patch).length)return false;
  await chrome.storage.local.set(patch);
  return true;
});
// A correction or Forget must also drop what was learned from the mistake.
const dropAliases=(aliases,title)=>Object.fromEntries(Object.entries(aliases).filter(([id,value])=>titleKey(value.title)!==title&&id.split('|').slice(1,-1).join('|')!==title));
const pages=['newtab.html','library.html','popup.html'];
async function handlePage(m,sender) {
  if(m.type==='openEpisode') {
    const tabId=sender.tab?.id,entry=(await get('history')||{})[m.key],saved=entry&&m.id?(await get('episodes')||{})[m.id]:null;
    const target=saved?{...entry,...saved}:entry,destination=safeURL(target?.url);
    if(!Number.isInteger(tabId)||!destination)throw Error('Saved website unavailable.');
    await chrome.storage.session.set({['continue:'+tabId]:{entry:target,host:hostKey(destination),expires:Date.now()+30*60*1000,applied:false}});
    await chrome.tabs.update(tabId,{url:destination});return {destination};
  }
  if(m.type==='forget') return serial('history',async()=>{
    const memory=await readMemory(),title=titleKey(m.title),removed={history:{},episodes:{},seasons:{},titleAliases:{}};
    for(const group of ['history','episodes','seasons'])for(const [id,e]of Object.entries(memory[group]))if(titleKey(e.title)===title){removed[group][id]=e;delete memory[group][id];}
    const kept=dropAliases(memory.titleAliases,title);
    for(const [id,v]of Object.entries(memory.titleAliases))if(!kept[id])removed.titleAliases[id]=v;
    await chrome.storage.local.set({...memory,titleAliases:kept});
    return removed;
  });
  if(m.type==='restore') return serial('history',async()=>{
    const memory=rekeyMemory(cleanMemory(m.data));
    await chrome.storage.local.set(mergeMemory(await readMemory(),memory));
    let sites=0;
    for(const [id,value]of Object.entries(m.data?.sites||{}).slice(0,2000)){
      if(!/^[a-z0-9.-]{1,253}$/.test(id)||await get('site:'+id))continue;
      await chrome.storage.local.set({['site:'+id]:mergeSettings(value,{})});sites++;
    }
    return {shows:Object.keys(memory.history).length,episodes:Object.keys(memory.episodes).length,sites};
  });
}
async function handle(m,sender) {
  await upgradeMemory();
  const page=pages.some(name=>String(sender.url||'').split(/[?#]/)[0]===chrome.runtime.getURL(name));
  if(['openEpisode','forget','restore'].includes(m.type)) {
    if(!page)throw Error('Use the extension to change history.');
    return handlePage(m,sender);
  }
  const extensionUI=sender.url===chrome.runtime.getURL('popup.html');
  const tabId = extensionUI ? m.tabId : sender.tab?.id;
  if(!Number.isInteger(tabId)) throw Error('No active tab.');
  const {tab,host,url} = await context(tabId,!extensionUI && sender.frameId===0 ? sender.url : undefined);
  if(m.type==='state' && !extensionUI && sender.frameId) return {host,privateMode:!!tab.incognito,settings:mergeSettings(await get('site:'+host)||{},{}),history:[]};
  if(m.type==='state') return {host,privateMode:!!tab.incognito,continuation:tab.incognito?null:await getContinuation(tabId),dismissals:tab.incognito?{}:await get('reminderDismissals')||{},settings:mergeSettings(await get('site:'+host)||{},{}),history:tab.incognito?[]:Object.values(await get('history')||{}).sort((a,b)=>b.updated-a.updated)};
  if(tab.incognito && ['save','correct','moveSite','progress','continue','dismissReminder','finishContinuation','applyContinuation','returnPrevious'].includes(m.type)) throw Error('Episode memory is disabled in private windows.');
  if(['continue','dismissReminder','finishContinuation','applyContinuation','returnPrevious'].includes(m.type)) {
    if(!extensionUI && (!sender.tab || sender.frameId!==0)) throw Error('Use the main page.');
    if(m.type==='dismissReminder') return serial('dismissals',async()=>{
      const dismissals=await get('reminderDismissals')||{};
      dismissals[host+'|'+String(m.id).slice(0,300)]=Date.now();
      const bounded=Object.fromEntries(Object.entries(dismissals).sort((a,b)=>b[1]-a[1]).slice(0,1000));
      await chrome.storage.local.set({reminderDismissals:bounded});
      await chrome.storage.session.set({['continue:'+tabId]:null});return;
    });
    if(m.type==='finishContinuation') {await chrome.storage.session.set({['continue:'+tabId]:null});return;}
    if(m.type==='returnPrevious') {
      const history=await get('history')||{};const entry=history[m.key];const destination=safeURL(entry?.url);
      if(!entry||!destination)throw Error('Saved website unavailable.');
      await chrome.storage.session.set({['continue:'+tabId]:{entry,host:hostKey(destination),expires:Date.now()+30*60*1000,applied:false}});
      await chrome.tabs.update(tabId,{url:destination});return {destination};
    }
    if(m.type==='continue') {
      const history=await get('history')||{};let entry=history[m.key];if(!entry)throw Error('This saved episode is no longer available.');
      if(!entry.speed)entry={...entry,speed:(await get('site:'+entry.host))?.speed||1};
      const episodes=await get('episodes')||{};
      const known=episodes[episodeID(entry)]?.locations?.[host];
      const destination=safeURL(known,host)|| (entry.host===host?safeURL(entry.url,host):null) || searchURL(url,entry.title);
      const pending={entry,host,expires:Date.now()+30*60*1000,applied:false};
      await chrome.storage.session.set({['continue:'+tabId]:pending});
      if(destination && destination!==url)await chrome.tabs.update(tabId,{url:destination});
      else await chrome.tabs.sendMessage(tabId,{type:'continuationChanged'},{frameId:0}).catch(()=>{});
      return {destination,pending};
    }
    const pending=await getContinuation(tabId);if(!pending || pending.host!==host)throw Error('The continuation expired. Choose Continue here again.');
    if(m.identity?.title && Number(m.identity.episode)>0){
      const aliases=await get('titleAliases')||{};
const id=host+'|'+titleKey(m.identity.title)+'|s'+Number(m.identity.season||1),entry=pending.entry;
      // Only a difference is worth learning.
      if(titleKey(entry.title)===titleKey(m.identity.title)&&Number(entry.season||1)===Number(m.identity.season||1)&&entry.episode===Number(m.identity.episode))delete aliases[id];
      else aliases[id]={title:entry.title,season:entry.season,offset:entry.episode-Number(m.identity.episode)};
      await chrome.storage.local.set({titleAliases:aliases});
    }
    if(/^\/watch\//.test(new URL(url).pathname))await serial('history',async()=>{
      const episodes=await get('episodes')||{},id=episodeID(pending.entry);
      episodes[id]={...pending.entry,...episodes[id],locations:{...episodes[id]?.locations,[host]:url}};await chrome.storage.local.set({episodes});
    });
    const rate=Number(pending.entry.speed);
    if(Number.isFinite(rate) && rate>=.25 && rate<=5)await serial('site:'+host,async()=>{
      const settings=mergeSettings(await get('site:'+host)||{},{speed:rate});await chrome.storage.local.set({['site:'+host]:settings});
    });
    // Persist the handoff before broadcasting; retries on metadata events remain safe.
    pending.applied=true;await chrome.storage.session.set({['continue:'+tabId]:pending});
    await chrome.tabs.sendMessage(tabId,{type:'resumeEpisode',entry:pending.entry}).catch(()=>{});return;
  }
  if(m.type==='settings') return serial('site:'+host,async()=>{
    const settings = mergeSettings(await get('site:'+host)||{}, m);
    await chrome.storage.local.set({['site:'+host]:settings});
    if(m.mode!==undefined) { await serial('device',()=>device(tabId,settings.mode)); await chrome.tabs.reload(tabId); }
    return settings;
  });
  if(m.type==='progress') { if(!sender.tab || sender.frameId===0) throw Error('Invalid player frame.'); await chrome.tabs.sendMessage(tabId,{type:'playerProgress',position:m.position,duration:m.duration,watchedSeconds:m.watchedSeconds,ranges:m.ranges},{frameId:0}).catch(()=>{}); return; }
  if(m.type==='moveSite') {
    if(!extensionUI)throw Error('Use the extension to move a website.');
    const from=hostKey('https://'+m.from);if(!from||from===host)throw Error('Choose the old address.');
    if(!await moveSite(from,host))throw Error('Nothing is saved for that address.');
    return {from,host};
  }
  // "Wrong?": fix what this page is called from now on, and what was just recorded.
  if(m.type==='correct') {
    if(!extensionUI)throw Error('Use the extension to correct an episode.');
    return serial('history',async()=>{
      const memory=await readMemory(),wrong=m.detected;
      const entry=recordEntry({...m,seasonKnown:true},host,url);
      if(titleKey(wrong?.title)&&Number(wrong.episode)>0){
        const aliasKey=host+'|'+titleKey(wrong.title)+'|s'+Number(wrong.season||1),earlier=memory.titleAliases[aliasKey];
        const shown=earlier?{title:earlier.title,season:earlier.season,episode:Number(wrong.episode)+earlier.offset}:wrong;
        const shownID=episodeID(shown),previous=memory.episodes[shownID];
        if(previous&&shownID!==episodeID(entry)&&previous.host===host&&previous.url===url){
          delete memory.episodes[shownID];
          memory.episodes[episodeID(entry)]={...previous,...entry,position:previous.position,duration:previous.duration};
          Object.assign(entry,{position:previous.position,duration:previous.duration,speed:previous.speed,completed:previous.completed});
          const last=memory.history[titleKey(shown.title)];
          if(last?.url===url)delete memory.history[titleKey(shown.title)];
        }
        memory.titleAliases[aliasKey]={title:entry.title,season:entry.season,offset:entry.episode-Number(wrong.episode)};
      }
      memory.history[entry.key]=entry;
      await chrome.storage.local.set(memory);return entry;
    });
  }
  if(m.type==='save' && extensionUI && m.replaceKey) return serial('history',async()=>{
    // Editing corrects the label. The timestamp, link and website stay as they were.
    const memory=await readMemory(),old=memory.history[m.replaceKey];
    if(!old)throw Error('This saved episode is no longer available.');
    const entry={...old,...recordEntry({...old,...m,seasonKnown:true},old.host,old.url),updated:Date.now()};
    const oldID=episodeID(old),id=episodeID(entry);
    if(oldID!==id){
      const record=memory.episodes[oldID];delete memory.episodes[oldID];
      memory.episodes[id]={...record,...memory.episodes[id],...entry};
      if(entry.key!==old.key||entry.season!==old.season)memory.titleAliases[old.host+'|'+titleKey(old.title)+'|s'+(old.season||1)]={title:entry.title,season:entry.season,offset:0};
    }
    delete memory.history[m.replaceKey];memory.history[entry.key]=entry;
    await chrome.storage.local.set(memory);return entry;
  });
  if(m.type==='save') return serial('history',async()=>{
    const aliases=await get('titleAliases')||{};
    const alias=!extensionUI&&aliases[host+'|'+titleKey(m.title)+'|s'+Number(m.season||1)];
    const entry=recordEntry(alias?{...m,seasonKnown:true,title:alias.title,season:alias.season,episode:Number(m.episode)+alias.offset}:m,host,url); const history=await get('history')||{};
    const settings=await get('site:'+host);entry.speed=settings?.speed||1;entry.duration=Number.isFinite(Number(m.duration))?Math.max(0,Number(m.duration)):0;
    const episodes=await get('episodes')||{};const eid=episodeID(entry),previous=episodes[eid];
    const episode=updateEpisode(previous,{...entry,duration:Number(m.duration)||0,watchedSeconds:Math.max(previous?.watchedSeconds||0,Number(m.watchedSeconds)||0),ranges:Array.isArray(m.ranges)?m.ranges.slice(0,1000):[],locations:{...previous?.locations,[host]:url}});
    entry.completed=episode.completed;
    episodes[eid]=episode;
    await chrome.storage.local.set({episodes:Object.fromEntries(Object.entries(episodes).sort((a,b)=>b[1].updated-a[1].updated).slice(0,5000))});
    history[entry.key]=entry;
    const seasons=await get('seasons')||{};const sid=seriesID(entry);
    seasons[sid]={...entry,completedEpisodes:Object.values(episodes).filter(e=>seriesID(e)===sid&&e.completed).map(e=>e.episode)};
    await chrome.storage.local.set({seasons:Object.fromEntries(Object.entries(seasons).sort((a,b)=>b[1].updated-a[1].updated).slice(0,2000))});
    const trimmed=Object.fromEntries(Object.entries(history).sort((a,b)=>b[1].updated-a[1].updated).slice(0,1000));
    await chrome.storage.local.set({history:trimmed}); return entry;
  });
  throw Error('Unknown request.');
}
chrome.runtime.onMessage.addListener((m,sender,reply)=>{handle(m,sender).then(value=>reply({ok:true,value})).catch(e=>reply({ok:false,error:e.message}));return true;});
const badgeText=speed=>{const n=normalizeSpeed(speed);return n==null||n===1?'':String(n);};
async function badge(tabId,host) {
  await chrome.action.setBadgeText({tabId,text:badgeText((await get('site:'+host))?.speed)}).catch(()=>{});
}
chrome.action.setBadgeBackgroundColor?.({color:'#3a2f20'});chrome.action.setBadgeTextColor?.({color:'#f5f2ec'});

// A website that redirects to the same name on a new ending has moved: follow it.
const leaving=new Map();
chrome.webNavigation.onBeforeNavigate?.addListener(({tabId,frameId,url})=>{if(frameId===0)leaving.set(tabId,hostKey(url));});
chrome.tabs.onRemoved?.addListener(tabId=>{leaving.delete(tabId);chrome.storage.session.remove('continue:'+tabId).catch(()=>{});});
async function followMove(tabId,from,to) {
  await upgradeMemory();
  await moveSite(from,to);
  const key='continue:'+tabId,pending=(await chrome.storage.session.get(key))[key];
  if(pending?.host===from){
    const {history}=moveRecords({history:{entry:pending.entry}},from,to);
    await chrome.storage.session.set({[key]:{...pending,host:to,entry:history.entry}});
    await chrome.tabs.sendMessage(tabId,{type:'continuationChanged'},{frameId:0}).catch(()=>{});
  }
}
chrome.webNavigation.onCommitted.addListener(({tabId,frameId,url,transitionQualifiers=[]})=>{
  if(frameId!==0)return;
  const from=leaving.get(tabId),to=hostKey(url);leaving.delete(tabId);
  if(from&&to&&transitionQualifiers.includes('server_redirect')&&sameName(from,to))followMove(tabId,from,to).catch(()=>{});
  serial('device',async()=>{
    const host=hostKey(url); const stored=host&&await get('site:'+host);
    const mode=['desktop','mobile','identity'].includes(stored?.mode)?stored.mode:'desktop';
    await device(tabId,mode);
    await badge(tabId,host);
  }).catch(async()=>{await chrome.action.setBadgeText({tabId,text:'!'}).catch(()=>{});});
});
chrome.debugger.onDetach.addListener(({tabId})=>{
  const intentional=dropping.has(tabId)||suppressReapply.has(tabId);
  serial('device',async()=>{
    const {attached=[]}=await chrome.storage.session.get('attached');
    await chrome.storage.session.set({attached:attached.filter(x=>x!==tabId)});
    // A cancelled debugger notice/DevTools detachment must stay detached.
    // Saved emulation is reapplied on navigation or an explicit View selection.
    if (!intentional) await chrome.action.setBadgeText({tabId,text:'!'}).catch(()=>{});
  }).catch(()=>{});
});
chrome.storage.onChanged?.addListener((changes,area)=>{
  if(area!=='local')return;
  const hosts=Object.keys(changes).filter(key=>key.startsWith('site:')).map(key=>key.slice(5));
  if(hosts.length)chrome.tabs.query({}).then(tabs=>{for(const tab of tabs){const host=hostKey(tab.url);if(hosts.includes(host))badge(tab.id,host);}}).catch(()=>{});
});
chrome.commands?.onCommand.addListener(async(command,tab)=>{
  const host=hostKey(tab?.url);if(!host)return;
  if(command==='skip-intro'){await chrome.tabs.sendMessage(tab.id,{type:'skip',seconds:85}).catch(()=>{});return;}
  const step={'speed-up':.25,'speed-down':-.25}[command]??(command==='speed-reset'?0:null);if(step==null)return;
  await serial('site:'+host,async()=>{
    const current=mergeSettings(await get('site:'+host)||{},{}),now=Math.max(Date.now(),current.speedUpdated+1);
    await chrome.storage.local.set({['site:'+host]:mergeSettings(current,{speed:step?Math.min(5,Math.max(.25,current.speed+step)):1,speedUpdated:now})});
  }).catch(()=>{});
});
