import {CorpusEdges} from './CorpusEdges';
import {AbstractMatrix} from './AbstractMatrix';
import { useEffect,useState } from 'react';
import { corpusApi,type CorpusPaper,type CorpusResults } from '../api';

interface Notebook {q:string;design:string;concept:string;papers:CorpusPaper[];summary:string}
const key='researchdesk.corpus.notebook.v1';
function restore():Notebook|null {try{return JSON.parse(localStorage.getItem(key)||'null')}catch{return null}}
export function CorpusPanel(){
 const [initial]=useState(restore);
 const [q,setQ]=useState(initial?.q??'奥希替尼'),[input,setInput]=useState(q);
 const [design,setDesign]=useState(initial?.design??''),[concept,setConcept]=useState(initial?.concept??''),[offset,page]=useState(0);
 const [result,show]=useState<CorpusResults|null>(null),[error,fail]=useState(''),[busy,working]=useState(false);
 const [basket,pick]=useState<CorpusPaper[]>(initial?.papers??[]),[brief,write]=useState(initial?.summary??'');
 const [saved,saveState]=useState('');
 useEffect(()=>{let live=true;show(null);fail('');corpusApi.search(q,design,concept,offset).then(x=>live&&show(x)).catch(e=>live&&fail(String(e)));return()=>{live=false}},[q,design,concept,offset]);
 function search(text:string){setInput(text);setQ(text.trim());setDesign('');setConcept('');page(0);write('');saveState('')}
 function toggle(p:CorpusPaper){pick(prev=>prev.some(x=>x.id===p.id)?prev.filter(x=>x.id!==p.id):[...prev,p]);write('');saveState('')}
 async function generate(){working(true);fail('');try{write((await corpusApi.guide(q,basket.map(x=>x.id))).summary);saveState('')}catch(e){fail(String(e))}finally{working(false)}}
 useEffect(()=>{if(brief){try{localStorage.setItem(key,JSON.stringify({q,design,concept,papers:basket,summary:brief}))}catch{fail('无法保存导读，请检查浏览器存储空间')}}},[brief,q,design,concept,basket]);
 function save(){try{localStorage.setItem(key,JSON.stringify({q,design,concept,papers:basket,summary:brief}));saveState('专题已保存在本浏览器')}catch{fail('浏览器无法保存专题')}}
 return <section className="corpus" aria-label="医学循证知识引擎"><h2>从文献库追踪一个研究问题</h2>
 <p>检索 EGFR 靶向药相关题录，沿医学主题词找到相关研究，再比较不同研究设计。每篇记录都可凭 PMID 回查。</p>
 <a className="guest-review" href="/judge.html" target="_blank" rel="noopener">免登录体验：回查引文、纠正页码与核对证据 ↗</a>
 <form onSubmit={e=>{e.preventDefault();search(input)}}><input aria-label="检索题录" value={input} maxLength={200} onChange={e=>setInput(e.target.value)} placeholder="药物、英文关键词、MeSH 主题词或 PMID"/><button className="btn-primary">检索全库</button></form>
 <div className="corpus-links">{['奥希替尼 耐药','吉非替尼 生存','EGFR brain'].map(x=><button key={x} onClick={()=>search(x)}>{x}</button>)}</div>
 {error&&<p role="alert">{error}</p>}
 {result?<><h3>{result.matched.toLocaleString()} 篇命中 <small>／ {result.total.toLocaleString()} 篇已索引</small></h3>
 <p>候选先满足全部检索词，再按标题中命中词的稀有程度排序。同分沿用来源顺序。数字按当前库中的 PMID 去重；一篇研究可关联多个主题。内置快照来自 Europe PMC，首次公开于 2015–2025 年。</p>
 <div className="corpus-grid">{[0,1].map(i=>{const list=i?result.designs:result.concepts;const selected=i?design:concept;const choose=i?setDesign:setConcept;return <section key={i}><h4>{i?'研究设计与出版类型':'关联医学主题'}</h4>{selected&&<button onClick={()=>{choose('');page(0)}}>清除 · {selected}</button>}{list.slice(0,8).map(t=><button key={t.term} aria-pressed={selected===t.term} onClick={()=>{choose(t.term);page(0)}}>{t.term} <b>{t.count}</b></button>)}</section>})}</div>
  {concept&&<div className="corpus-path"><b>{q||'全库'}</b> → <b>{concept}</b> → {result.matched} 篇题录
 <p>路径依据：以下论文由来源数据库标引了该主题词。点击 PMID 可检查这条关联。</p></div>}
 <h3>候选研究</h3>{result.papers.map(p=><article key={p.id}><strong>{p.title}</strong>{p.types.some(t=>/retract|expression of concern|erratum/i.test(t))&&<p role="note" className="review-alert">来源记录含撤稿、关注声明或勘误标记，请打开 PMID 核对公告。</p>}<p>{p.year} · {p.journal} · {p.types.join(' / ')}</p><a href={'https://pubmed.ncbi.nlm.nih.gov/'+p.id+'/'} target="_blank" rel="noreferrer">PMID {p.id} ↗</a> <button disabled={busy||basket.length>=12&&!basket.some(x=>x.id===p.id)} onClick={()=>toggle(p)}>{basket.some(x=>x.id===p.id)?'移出专题':'加入专题'}</button> <CorpusEdges id={p.id} selected={basket.map(item=>item.id)} onSelect={toggle}/></article>)}
 <button disabled={!offset} onClick={()=>page(Math.max(0,offset-20))}>上一页</button> <button disabled={offset+20>=result.matched} onClick={()=>page(offset+20)}>下一页</button></>:!error&&<p>正在查询题录索引…</p>}
 <h3>专题 Wiki · 研究对照（{basket.length}/12）</h3><p>将不同设计的研究放入同一专题。题录用于发现研究；疗效方向需要回到全文核对人群、对照组与终点。</p>
 {basket.map(p=><article key={p.id}><b>{p.year} · {p.types.join(' / ')}</b><p>{p.title}</p><a href={'https://pubmed.ncbi.nlm.nih.gov/'+p.id+'/'}>PMID {p.id}</a> <button disabled={busy} onClick={()=>toggle(p)}>移出</button></article>)}
 <AbstractMatrix key={basket.map(p=>p.id).join(',')} papers={basket}/>
 <button disabled={busy||!basket.length} onClick={()=>void generate()}>{busy?'正在整理题录…':'按所选来源生成精读计划'}</button> <button disabled={busy} onClick={save}>保存当前专题</button> {saved}
 {brief&&<p style={{whiteSpace:'pre-wrap'}}>{brief}</p>}</section>
}
