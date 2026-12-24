import {useState} from 'react';
import {methodGuide,compareMethods,type MethodReport,type MethodCell} from '../api';
import type {EvidenceJump} from './ReaderPanel';

interface TopicNote {key:string; title:string; text:string; sources:{id:string;locator:string;url:string;page:number;paperId:number|null;quote:string}[]}
function readNotes(key:string):TopicNote[]{
  try{
    const archive:unknown=JSON.parse(localStorage.getItem(key+'.v2')??'null');
    if(Array.isArray(archive))return archive.filter(n=>typeof n?.text==='string' && Array.isArray(n.sources));
    const previous=localStorage.getItem(key);
    return previous?[{key:'previous',title:'历史专题',text:previous,sources:[]}]:[];
  }catch{return []}
}
const dimensions=['设计','人群','对照','终点','分析'];
export function MethodsPanel({project,onJump}:{project:number|null;onJump:(v:EvidenceJump)=>void}){
  const [question,edit]=useState('奥希替尼研究用了哪些设计和统计方法？');
  const storageKey='researchdesk.methods.wiki.'+(project??'public');
  const [guide,write]=useState('');
  const [saved,store]=useState(()=>readNotes(storageKey));
  const [entity,setEntity]=useState('');
  const [active,setActive]=useState('');
  const [result,show]=useState<MethodReport|null>(null);
  const [error,fail]=useState('');
  const [busy,setBusy]=useState(false);
  async function run(text:string,offset:number,filter=entity){
    setBusy(true);fail('');write('');
    try{show(await compareMethods(text,project,offset,filter));setActive(text);setEntity(filter)}
    catch(e){fail(e instanceof Error?e.message:'读取失败');show(null)}
    finally{setBusy(false)}
  }
  return <section className="corpus" aria-label="研究方法对照">
    <h2>围绕一个问题，对照研究方法</h2>
    <p>同时检索题录、开放许可的方法段落和当前项目中的 PDF。点开方法线索可核对出处。</p>
    <form onSubmit={e=>{e.preventDefault();void run(question.trim(),0,"")}}>
      <input aria-label="医学研究问题" maxLength={240} value={question} onChange={e=>edit(e.target.value)}/>
      <button className="btn-primary" disabled={busy||!question.trim()}>{busy?'正在检索…':'查找方法证据'}</button>
    </form>
    {error&&<p role="alert">{error}</p>}
    {result&&<><h3>{active}</h3>
      <p>检索词：{result.terms.join('、')}。在 {result.indexed.toLocaleString()} 条题录中找到 {result.matchingRecords.toLocaleString()} 条候选，另有 {result.matchedUploads} 篇项目 PDF 命中。开放全文方法索引覆盖 {result.openStudies} 篇。</p>
      <section aria-label="实体与证据"><h3>按方法原文中的实体追踪</h3>
        <p>数字按研究去重。选择药物、疾病或突变后，只比较方法证据中提到它的研究。</p>
        <div className="corpus-links"><button disabled={busy} aria-pressed={!entity} onClick={()=>void run(active,0,'')}>全部研究</button>
        {Object.entries(result.entityCounts).map(([name,count])=><button key={name} disabled={busy} aria-pressed={name===entity} onClick={()=>void run(active,0,name)}>{name} · {count}</button>)}</div>
      </section>
      <h3>{result.withEvidence} 篇有可回查的方法线索</h3>
      {result.withEvidence>0&&<p>{Object.entries(result.cueCounts).map(([k,v])=>k+' '+v+' 篇').join('　')}。同一论文可计入多项。</p>}
      {result.studies.length>0&&<div style={{overflowX:'auto'}}><table><caption>不同研究的方法线索对照（当前页）</caption><thead><tr><th>研究</th>{dimensions.map(d=><th key={d}>{d}</th>)}</tr></thead>
      <tbody>{result.studies.map(s=><tr key={s.id}><th scope="row">{s.id}</th>{dimensions.map(d=><td key={d}>{Object.values(s.cells).filter(c=>c.dimension===d).map(c=><a key={c.cue} href={'#method-'+s.id+'-'+c.cue} onClick={e=>{e.preventDefault();const el=document.getElementById('method-'+s.id+'-'+c.cue) as HTMLDetailsElement|null;if(el){el.open=true;el.scrollIntoView({block:'nearest'});el.querySelector('summary')?.focus()}}}>{c.cue} </a>)}{!Object.values(s.cells).some(c=>c.dimension===d)&&'未定位'}</td>)}</tr>)}</tbody></table></div>}
      <p>线索来自原文用词。两篇论文提到相同终点时，还需核对入组人群、比较对象和随访时间。</p>
      {result.studies.length>0&&<section><button disabled={busy} onClick={async()=>{
        setBusy(true);fail('');try{const g=await methodGuide(active,project,result.offset,entity);write((g.mode==='llm'?'模型按问题排序':g.mode==='fallback'?'模型服务暂不可用，已按来源整理':'按来源整理')+'\n'+g.text)}catch(e){fail(String(e))}finally{setBusy(false)}
      }}>生成本组对照导读</button>
      {guide&&<><p style={{whiteSpace:'pre-wrap'}}>{guide}</p><button onClick={()=>{try{
        const title=active+(entity?' · '+entity:'')+' · 第 '+(1+Math.floor(result.offset/8))+' 组';
        const note:TopicNote={key:JSON.stringify([active,entity,result.offset]),title,text:guide,sources:[]};
        for(const study of result.studies)for(const cell of Object.values(study.cells)){
          if(entity&&!cell.entities.includes(entity))continue;
          if(!note.sources.some(s=>s.id===study.id&&s.locator===cell.locator)){
            note.sources.push({id:study.id,locator:cell.locator,url:cell.url,page:cell.page,paperId:study.paperId,quote:cell.quote});
          }
        }
        const notes=[note,...readNotes(storageKey).filter(n=>n.key!==note.key)];
        localStorage.setItem(storageKey+'.v2',JSON.stringify(notes));store(notes);
      }catch{fail('浏览器无法保存专题')}}}>保存为本机专题 Wiki</button></>}</section>}
      {result.studies.map(s=><article key={s.id}><strong>{s.title.replace(/<[^>]+>/g,'')}</strong><p>{s.id} {s.author} {s.license&&<a href={s.license} target="_blank" rel="noreferrer">来源许可</a>}</p>
        {(Object.values(s.cells) as MethodCell[]).map(c=><details id={'method-'+s.id+'-'+c.cue} key={c.cue}><summary>{c.dimension} · {c.cue}　{c.locator}</summary>{c.entities.length>0&&<p>本段提及：{c.entities.join("、")}</p>}<blockquote>{c.quote}</blockquote>
         {s.paperId!==null?<button onClick={()=>onJump({paperId:s.paperId!,pageNumber:c.page,snippet:c.quote})}>回到 PDF 原页</button>:<a href={c.url} target="_blank" rel="noreferrer">打开全文章节</a>}</details>)}</article>)}
      {result.withEvidence>8&&<p><button disabled={busy||!result.offset} onClick={()=>void run(active,result.offset-8)}>上一组</button>　{result.offset+1}–{result.offset+result.studies.length} ／ {result.withEvidence}　<button disabled={busy||result.offset+8>=result.withEvidence} onClick={()=>void run(active,result.offset+8)}>下一组</button></p>}
    </>}
    {saved.length>0&&<details><summary>已保存的方法专题</summary>{saved.map(note=><article key={note.key}><strong>{note.title}</strong>
      <p style={{whiteSpace:'pre-wrap'}}>{note.text}</p>{note.sources.map(source=><details key={source.id+source.locator}>
        <summary>{source.id} · {source.locator}</summary><blockquote>{source.quote}</blockquote>
        {source.paperId!==null?<button onClick={()=>onJump({paperId:source.paperId!,pageNumber:source.page,snippet:source.quote})}>回到 PDF 原页</button>
          :<a href={source.url} target="_blank" rel="noreferrer">打开来源</a>}</details>)}</article>)}</details>}
  </section>
}
