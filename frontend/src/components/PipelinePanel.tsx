import {useEffect,useState} from 'react';
import {pipelineApi,type PipelineSnapshot} from '../api';
import type {EvidenceJump} from './ReaderPanel';

export function PipelinePanel({project,onJump}:{project:number;onJump:(v:EvidenceJump)=>void}){
  const [question,edit]=useState('HbA1c'),[history,setHistory]=useState<PipelineSnapshot[]>([]);
  const [busy,setBusy]=useState(true),[error,fail]=useState('');
  useEffect(()=>{let alive=true;pipelineApi.history(project).then(rows=>{if(alive)setHistory(rows)}).catch(e=>{if(alive)fail(String(e))}).finally(()=>{if(alive)setBusy(false)});return()=>{alive=false}},[project]);
  async function submit(id?:string){
    setBusy(true);fail('');
    try{const next=await (id?pipelineApi.restore(project,id):pipelineApi.run(project,question.trim()));setHistory(prev=>[next,...prev].slice(0,50));edit(next.question)}
    catch(e){fail(String(e))}
    finally{setBusy(false)}
  }
  const current=history[0];
  return <section className="corpus" aria-label="项目证据链"><h2>项目证据链</h2>
    <p>检索当前项目的 PDF，逐页核对命中片段，并将本次结果保存为专题快照。</p>
    <form onSubmit={e=>{e.preventDefault();void submit()}}><input aria-label="证据链问题" value={question} maxLength={240} onChange={e=>edit(e.target.value)}/><button disabled={busy||!question.trim()}>运行证据链</button></form>
    {error&&<p role="alert">{error}</p>}
    {current&&<><h3>{current.question}</h3><ol>{current.events.map((e,i)=><li key={i}><strong>{e.step}</strong>　{e.detail} <small>{new Date(e.at).toLocaleTimeString()}</small></li>)}</ol>
    {current.sources.map((s,i)=><details key={i}><summary>论文 {s.paper} · 第 {s.page} 页 · {s.status}</summary><blockquote>{s.quote}</blockquote><button onClick={()=>onJump({paperId:s.paper,pageNumber:s.page,snippet:s.quote})}>打开原页</button></details>)}
    <details><summary>专题快照（{history.length}）</summary>{history.map((s,i)=><p key={s.id}>{s.question} · {new Date(s.events[0]!.at).toLocaleString()} · {s.id.slice(0,8)}　{i===0?'当前版本':<button disabled={busy} onClick={()=>void submit(s.id)}>恢复此版</button>}</p>)}</details></>}
  </section>
}
