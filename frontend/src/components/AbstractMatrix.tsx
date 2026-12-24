import {useState} from 'react';
import type {CorpusPaper} from '../api';

interface Row {paper:CorpusPaper;text:string;status:string}
export function AbstractMatrix({papers}:{papers:CorpusPaper[]}){
 const [rows,setRows]=useState<Row[]>([]),[busy,setBusy]=useState(false);
 async function compare(){
  setBusy(true);setRows([]);
  try{
   const records=await Promise.all(papers.map(async paper=>{
    try{
     const params=new URLSearchParams({query:'EXT_ID:'+paper.id+' AND SRC:MED',format:'json',resultType:'core',pageSize:'1'});
     const resp=await fetch('https://www.ebi.ac.uk/europepmc/webservices/rest/search?'+params,{signal:AbortSignal.timeout(25000)});
     if(!resp.ok)throw Error();
     const data=await resp.json();const raw=data.resultList?.result?.find((p:{pmid:string})=>p.pmid===paper.id)?.abstractText;
     if(!raw)return {paper,text:'',status:'来源未提供摘要'};
     const body=new DOMParser().parseFromString(String(raw).replace(/<(?:br|\/p|\/title|\/h[1-6])\b[^>]*>/gi,' '),'text/html').body.textContent??'';
     const passages=body.split(/(?<=[.!?])\s+/);
     const hits=passages.filter(x=>/\b(?:HR|hazard ratio|progression.free survival|overall survival|PFS|ORR|response rate|resistance)\b/i.test(x)&&/(?:\b\d+(?:\.\d+)?\s*(?:%|months?\b|weeks?\b|years?\b|patients?\b)|\b(?:HR|OR|hazard ratio|odds ratio)\s*[=:]?\s*\d+(?:\.\d+)?\b)/i.test(x));
     return {paper,text:hits.slice(0,2).map(s=>s.trim()).join('\n'),status:hits.length?'摘要中报告的结果':'未定位含数值的结果句'};
    }catch{return {paper,text:'',status:'来源暂不可用，可打开 PMID 复核'}}
   }));
   setRows(records);
  }finally{setBusy(false)}
 }
 const withResults=rows.filter(r=>r.text);
 const endpoints=[['PFS','progression.free survival|\\bPFS\\b'],['OS','overall survival|\\bOS\\b'],['ORR','response rate|\\bORR\\b']];
 return <section>{rows.length>0&&<><h4>研究间可比性</h4><p>已为 {withResults.length} / {rows.length} 篇定位含数值的摘要句。下表仅统计句中提及的终点；治疗线次、人群或对照组不同，不能合并估计值。</p><table><thead><tr><th>终点</th><th>报告该终点的候选研究</th></tr></thead><tbody>{endpoints.map(([name,pattern])=>{const hits=withResults.filter(r=>new RegExp(pattern!,'i').test(r.text));return <tr key={name}><td>{name}</td><td>{hits.length?hits.map(r=><a key={r.paper.id} href={'https://pubmed.ncbi.nlm.nih.gov/'+r.paper.id+'/'}> {r.paper.id} </a>):'未定位'}</td></tr>})}</tbody></table></>}<button disabled={busy||papers.length<2} onClick={()=>void compare()}>{busy?'正在按 PMID 读取原摘要…':'并排核对各研究的摘要结果'}</button>
 {rows.map(r=><article key={r.paper.id}><strong>{r.status} · {r.paper.year}</strong><p>{r.paper.title}</p><blockquote>{r.text}</blockquote><a href={'https://pubmed.ncbi.nlm.nih.gov/'+r.paper.id+'/'} target="_blank" rel="noreferrer">核对摘要 · PMID {r.paper.id}</a></article>)}</section>
}
