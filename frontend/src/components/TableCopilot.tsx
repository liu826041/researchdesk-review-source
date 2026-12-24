import { XiaoJi } from './XiaoJi';
import { useState } from 'react';
import { medicalReview, type MedicalAssessment, type ReviewPage } from '../api';
import type { Paper } from '../types';


export function TableCopilot({project,papers}:{project:number;papers:Paper[]}) {
  const [refs,setRefs]=useState<ReviewPage[]>([]);
  const [active,setActive]=useState(0);
  const [question,setQuestion]=useState('');
  const [busy,setBusy]=useState(false);
  const [error,setError]=useState('');
  const [result,setResult]=useState<MedicalAssessment|null>(null);
  const current=refs[active];
  const box=result?.evidence.find(e=>e.source.paper===current?.paper && e.source.page===current?.page)?.box;
  function edit(i:number,ref:ReviewPage) {
    const next=refs.slice(); next[i]=ref; setRefs((i===0&&!ref.paper?[]:next.filter(r=>r.paper)));setActive(ref.paper?i:0);setResult(null);setError('');
  }
  async function ask() {
    setBusy(true);setResult(null);setError('');
    try {setResult(await medicalReview.assess(project,question,refs))}
    catch(e){setError(e instanceof Error?e.message:'读取失败')}
    finally{setBusy(false)}
  }
  return <section className="table-review"><h3>核心数据速览</h3>
    <fieldset disabled={busy}>{[0,1].map(i=><label key={i}>论文 {i===0?'A':'B（选填）'} <select disabled={i===1&&!refs[0]} value={refs[i]?.paper||0} onChange={e=>edit(i,{paper:Number(e.target.value),page:1})}>
      <option value={0}>选择论文</option>{papers.map(p=><option key={p.id} value={p.id}>{p.title}</option>)}</select>
      {refs[i]&&<input type="number" aria-label={'论文物理页 '+(i+1)} min={1} max={papers.find(p=>p.id===refs[i]?.paper)?.pageCount} value={refs[i]?.page} onChange={e=>edit(i,{paper:refs[i]!.paper,page:Number(e.target.value)})}/>}</label>)}</fieldset>
    <div className="table-spread">{current&&current.page>0&&<div className="table-page"><img key={current.paper+'-'+current.page} src={medicalReview.image(project,current)} alt={'PDF 原页 '+current.page}/>{box?.length===4&&<span className="table-bounds" aria-label="模型定位的表格行" style={{left:box[0]!*100+'%',top:box[1]!*100+'%',width:(box[2]!-box[0]!)*100+'%',height:(box[3]!-box[1]!)*100+'%'}}/>}</div>}
    <aside><XiaoJi size={52} state={busy?'thinking':'idle'}/><h4>小迹 · 表格核读</h4><label>想核对什么？<textarea disabled={busy} value={question} maxLength={1000} placeholder="查找 EGFR 突变组的实验数据" onChange={e=>{setQuestion(e.target.value);setResult(null)}}/></label>
    <button disabled={busy||!refs.length||!question.trim()||refs.some(r=>r.page<1||r.page>(papers.find(p=>p.id===r.paper)?.pageCount||0))} onClick={()=>void ask()}>{busy?'正在核读…':'发送所选页给模型核读'}</button>
    {error&&<p role="alert">{error}</p>}{result&&<><p className={result.assessment==='conflict'?'review-alert':''}>{result.assessment==='conflict'?'结果方向冲突，需人工复核。 ':''}{result.rationale}</p>{result.evidence.map((e,i)=><article key={i}><strong>{[e.gene,e.drug].filter(Boolean).join(' · ')}</strong><p>{e.result}</p><blockquote>{e.quote}</blockquote><button onClick={()=>setActive(refs.findIndex(r=>r.paper===e.source.paper&&r.page===e.source.page))}>查看原表 · 第 {e.source.page} 页</button></article>)}</>}</aside></div></section>
}
