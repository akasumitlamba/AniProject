import './sites.js';
const {family, splitTitle} = globalThis.AniSites;
// Shared, independent continuation policy. No catalog or remote history service.
export const normalizeTitle = value => String(value || '').normalize('NFKC').toLowerCase().replace(/[^\p{L}\p{N}]+/gu,' ').trim();
export const episodeID = entry => `${normalizeTitle(entry.title)}|s${entry.season || 1}|e${entry.episode}`;
export const seriesID = entry => `${normalizeTitle(entry.title)}|s${entry.season || 1}`;
export const supportedSite = host => family(host) !== null;
export function searchURL(origin, title) {
 const u = new URL(origin); if(!/^https?:$/.test(u.protocol)) return null;
 if(family(u.hostname)==='crunchyroll')return new URL('/search?q='+encodeURIComponent(title),u).href;
 if(family(u.hostname)==='hianime')return new URL('/search?keyword='+encodeURIComponent(title),u).href;
 // Unknown search forms are filled by the content script instead of inventing routes.
 return null;
}
export function safeURL(value, host) { try { const u=new URL(value);return /^https?:$/.test(u.protocol) && (!host || u.hostname.replace(/^www\./,'')===host.replace(/^www\./,''))?u.href:null; } catch {return null;} }
export function canResume(entry, detected) {return !!detected && normalizeTitle(entry.title)===normalizeTitle(detected.title) && Number(entry.season||1)===Number(detected.season||1) && Number(entry.episode)===Number(detected.episode);}
export function updateEpisode(old, entry, now=Date.now()) {
 const duration=Number(entry.duration), watched=Number(entry.watchedSeconds);
 const ranges=mergeRanges(old?.ranges||[],entry.ranges||[]);
 const covered=ranges.reduce((sum,[start,end])=>sum+Math.max(0,Math.min(end,duration)-start),0);
 const completed=!!old?.completed || (Number.isFinite(duration) && duration>=60 && (ranges.length?covered:watched)>=duration*.85);
 return {...old,...entry,ranges,completed,updated:now};
}

export function mergeRanges(...groups) {
 const sorted=groups.flat().filter(r=>Array.isArray(r)&&r.length===2&&Number.isFinite(r[0])&&Number.isFinite(r[1])&&r[0]>=0&&r[1]>r[0]).sort((a,b)=>a[0]-b[0]);
 const out=[];for(const r of sorted){const last=out[out.length-1];if(last&&r[0]<=last[1]+.5)last[1]=Math.max(last[1],r[1]);else out.push([...r]);}return out.slice(0,1000);
}

/** Finished, and not partway through a rewatch. */
export const isFinished = entry => !!entry.completed && (!(entry.duration > 0) || !(entry.position > 0) || entry.position >= entry.duration * .85);

/** The same page on a website's new address. */
export function swapHost(value, from, to) {
 try { const u=new URL(value);if(u.hostname.replace(/^www\./,'')!==from)return value;u.protocol='https:';u.port='';u.hostname=to;return u.href; } catch { return value; }
}

const newest = (a, b) => !a ? b : !b ? a : (Number(b.updated)||0) >= (Number(a.updated)||0) ? b : a;
const mergeEpisode = (a, b) => {
 if(!a||!b)return a||b;
 const top=newest(a,b),merged={...top,completed:!!(a.completed||b.completed),ranges:mergeRanges(a.ranges||[],b.ranges||[])};
 if(a.locations||b.locations)merged.locations={...a.locations,...b.locations,...top.locations};
 return merged;
};
const mergeSeason = (a, b) => !a||!b ? a||b : {...newest(a,b),completedEpisodes:[...new Set([...a.completedEpisodes||[],...b.completedEpisodes||[]])]};

/** Combine two sets of records; the more recent watch wins and finished marks are never lost. */
export function mergeMemory(a, b) {
 const join=(x={},y={},pick)=>{const out={...x};for(const [id,value]of Object.entries(y||{}))out[id]=pick(out[id],value);return out;};
 return {history:join(a.history,b.history,newest),episodes:join(a.episodes,b.episodes,mergeEpisode),seasons:join(a.seasons,b.seasons,mergeSeason),titleAliases:{...a.titleAliases,...b.titleAliases}};
}

/** Rewrite every saved record from a website's old address to its new one. */
export function moveRecords(data, from, to) {
 const move=entry=>{
  if(!entry)return entry;
  const next={...entry};
  if(next.host===from){next.host=to;next.url=swapHost(next.url,from,to);}
  if(next.locations?.[from]){next.locations={...next.locations,[to]:next.locations[to]||swapHost(next.locations[from],from,to)};delete next.locations[from];}
  return next;
 };
 const all=group=>Object.fromEntries(Object.entries(group||{}).map(([id,entry])=>[id,move(entry)]));
 const titleAliases={};
 for(const [id,value]of Object.entries(data.titleAliases||{})){const next=id.startsWith(from+'|')?to+id.slice(from.length):id;if(next===id||!data.titleAliases[next])titleAliases[next]=value;}
 return {history:all(data.history),episodes:all(data.episodes),seasons:all(data.seasons),titleAliases};
}

/** Older versions kept "Title 2nd Season" as a separate show. */
export function rekeyMemory(data) {
 const out={history:{},episodes:{},seasons:{},titleAliases:{}};
 const fix=entry=>{const split=splitTitle(entry.title),next={...entry,title:split.title};if(split.season&&Number(entry.season||1)===1)next.season=split.season;return next;};
 for(const [id,raw]of Object.entries(data.history||{})){if(!raw?.title){out.history[id]=raw;continue;}const e=fix(raw);e.key=normalizeTitle(e.title);out.history[e.key]=newest(out.history[e.key],e);}
 for(const [id,raw]of Object.entries(data.episodes||{})){if(!raw?.title){out.episodes[id]=raw;continue;}const e=fix(raw),next=episodeID(e);e.key=normalizeTitle(e.title);out.episodes[next]=mergeEpisode(out.episodes[next],e);}
 for(const [id,raw]of Object.entries(data.seasons||{})){if(!raw?.title){out.seasons[id]=raw;continue;}const e=fix(raw),next=seriesID(e);e.key=normalizeTitle(e.title);out.seasons[next]=mergeSeason(out.seasons[next],e);}
 for(const [id,value]of Object.entries(data.titleAliases||{})){
  const part=id.match(/^([^|]+)\|(.+)\|s(\d+)$/);if(!part||!value?.title){out.titleAliases[id]=value;continue;}
  const from=splitTitle(part[2]),to=splitTitle(value.title);
  out.titleAliases[`${part[1]}|${normalizeTitle(from.title)}|s${from.season&&part[3]==='1'?from.season:part[3]}`]={...value,title:to.title,season:to.season&&Number(value.season||1)===1?to.season:value.season};
 }
 return out;
}

/** Keep only well-formed records from a backup file. */
export function cleanMemory(data) {
 const text=(v,n)=>typeof v==='string'?v.slice(0,n):'';
 const num=v=>Number.isFinite(Number(v))?Math.max(0,Number(v)):0;
 const entry=raw=>{
  const title=text(raw?.title,200).trim(),episode=Number(raw?.episode),season=Number(raw?.season||1);
  if(!normalizeTitle(title)||!(episode>0&&episode<=10000)||!Number.isInteger(season)||season<1||season>100)return null;
  const e={key:normalizeTitle(title),title,episode,season,host:text(raw.host,253),url:safeURL(raw.url)||'',updated:num(raw.updated),position:num(raw.position),duration:num(raw.duration),completed:raw.completed===true,speed:raw.speed>=.25&&raw.speed<=5?Number(raw.speed):1};
  if(raw.kind==='movie')e.kind='movie';if(raw.seasonKnown===false)e.seasonKnown=false;
  return e;
 };
 const out={history:{},episodes:{},seasons:{},titleAliases:{}};
 const rows=group=>group&&typeof group==='object'?Object.values(group):[];
 for(const raw of rows(data?.history).slice(0,1000)){const e=entry(raw);if(e)out.history[e.key]=newest(out.history[e.key],e);}
 for(const raw of rows(data?.episodes).slice(0,5000)){const e=entry(raw);if(!e)continue;e.ranges=mergeRanges(Array.isArray(raw.ranges)?raw.ranges:[]);e.watchedSeconds=num(raw.watchedSeconds);e.locations={};
  for(const [host,url]of Object.entries(raw.locations||{})){const safe=safeURL(url,host);if(safe)e.locations[host]=safe;}out.episodes[episodeID(e)]=e;}
 for(const raw of rows(data?.seasons).slice(0,2000)){const e=entry(raw);if(e)out.seasons[seriesID(e)]={...e,completedEpisodes:(Array.isArray(raw.completedEpisodes)?raw.completedEpisodes:[]).map(Number).filter(n=>n>0&&n<=10000)};}
 for(const [id,v]of Object.entries(data?.titleAliases||{}).slice(0,2000))if(/^[^|]+\|.+\|s\d+$/.test(id)&&normalizeTitle(v?.title)&&Number.isInteger(Number(v.season))&&Number.isFinite(Number(v.offset)))out.titleAliases[id]={title:text(v.title,200),season:Number(v.season),offset:Number(v.offset)};
 return out;
}
