import { useEffect, useState } from 'react';
import { wikiApi, type WikiEntry, type WikiTopic } from '../api';
import type { TopicBrief } from '../api';
import type { EvidenceJump } from './ReaderPanel';

export function WikiPanel({project,onJump}:{project:number;onJump:(jump:EvidenceJump)=>void}) {
  const [topics,setTopics]=useState<WikiTopic[]>([]);
  const [selected,select]=useState(0);
  const [title,setTitle]=useState('');
  const [entries,setEntries]=useState<WikiEntry[]|null>(null);
  const [error,setError]=useState('');
  const [saving,setSaving]=useState(false);
  useEffect(()=>{
    let active=true;
    wikiApi.topics(project).then(list=>{if(active){setTopics(list);select(list[0]?.id??0);}}).catch(e=>active&&setError(String(e)));
    return ()=>{active=false;};
  },[project]);
  useEffect(()=>{
    let active=true;
    if(selected) wikiApi.entries(project,selected).then(list=>active&&setEntries(list)).catch(e=>active&&setError(String(e)));
    return ()=>{active=false;};
  },[project,selected]);
  const [filter,setFilter]=useState('');
  const needle=filter.trim().toLowerCase();
  const visibleEntries=entries?.filter(e=>[e.statement,e.question,e.paperTitle,e.quote].some(text=>text?.toLowerCase().includes(needle)));
  async function save() {
    setSaving(true);setError('');
    try {
      const topic=await wikiApi.save(project,title.trim());
      setTopics(await wikiApi.topics(project));
      if(selected!==topic.id)setEntries(null);
      select(topic.id);setTitle('');
    }catch(e){setError(String(e));}finally{setSaving(false);}
  }
  return <section className="wiki-reader"><h3>专题证据索引</h3>
    <p>以医学术语建立专题，归集本项目阅读任务中已匹配原页的引文。</p>
    <form onSubmit={e=>{e.preventDefault();void save();}}><input aria-label="专题关键词" placeholder="专题关键词，如 HbA1c" maxLength={120} value={title} onChange={e=>setTitle(e.target.value)}/>
    <button className="btn-primary" disabled={saving||!title.trim()}>保存专题</button></form>
    <nav aria-label="我的专题">{topics.map(t=><button key={t.id} aria-pressed={t.id===selected} onClick={()=>{if(t.id!==selected){setError('');setEntries(null);select(t.id);}}}>{t.title}</button>)}</nav>
    {selected>0 && <BriefPanel key={selected} project={project} topic={selected} onJump={onJump}/>}
    {error&&<p role="alert">{error}</p>}
    {selected>0&&!entries&&!error&&<p role="status">正在汇集引文…</p>}
    {entries?.length===0&&<p>尚无对应引文。完成含此关键词的阅读任务后，重新打开专题即可查看。</p>}
    {entries && entries.length>0 && <label>在本专题证据中查找 <input type="search" value={filter} onChange={e=>setFilter(e.target.value)} placeholder="论文、结论或逐字引文"/> {visibleEntries?.length} 条匹配</label>}
    {visibleEntries?.map(e=><article key={e.citationId}><h4>{e.statement}</h4><small>研究问题 · {e.question}</small>
      <blockquote>{e.quote}</blockquote><button onClick={()=>onJump({paperId:e.paperId,pageNumber:e.page,snippet:e.quote})}>{e.paperTitle} · 第 {e.page} 页 ↗</button></article>)}
  </section>;
}

function BriefPanel({project,topic,onJump}:{project:number;topic:number;onJump:(jump:EvidenceJump)=>void}) {
  const [brief,setBrief]=useState<TopicBrief|null>(null);
  const [busy,setBusy]=useState(false);
  const [error,setError]=useState('');
  useEffect(()=>{
    const controller=new AbortController();
    fetch(`/api/projects/${project}/wiki/${topic}/brief`,{signal:controller.signal})
      .then(async r=>{if(r.status===204)return;if(!r.ok)throw Error('读取专题导读失败');const saved=await r.json();if(!controller.signal.aborted)setBrief(prev=>prev??saved);})
      .catch(e=>{if(!controller.signal.aborted)setError(String(e));});
    return ()=>controller.abort();
  },[project,topic]);
  async function generate() {
    setBusy(true);setError('');setBrief(null);
    try {setBrief(await wikiApi.brief(project,topic));}
    catch(e){setError(String(e));} finally {setBusy(false);}
  }
  return <section><button disabled={busy} onClick={()=>void generate()}>{busy?'正在整理证据…':'生成专题导读'}</button>
    {error && <p role="alert">{error}</p>}
    {brief && <><p style={{whiteSpace:'pre-wrap'}}>{brief.summary}</p>
    {brief.sources.map((s,i)=><details key={i}><summary>材料 {i+1} · {s.path} · {s.title} · 第 {s.page} 页</summary>
      <blockquote>{s.text}</blockquote><button onClick={()=>onJump({paperId:s.paperId,pageNumber:s.page,snippet:s.text})}>查看原页</button>
    </details>)}</>}
  </section>;
}
