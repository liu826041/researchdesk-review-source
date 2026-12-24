import { useState } from 'react';
import type { Paper, ScoredChunk } from '../types';
import { evidenceApi } from '../api';

type LocateTarget = {
  paperId: number;
  pageNumber: number;
  quote: string;
};

type Props = {
  projectId: number | null;
  papers: Paper[];
  pickedPaperIds: number[];
  onLocate: (t: LocateTarget) => void;
};

/** BM25 检索面板。 */
export function Bm25SearchPanel({ projectId, papers, pickedPaperIds, onLocate }: Props) {
  const [query, setQuery] = useState('');
  const [topK, setTopK] = useState(20);
  const [scopeMode, setScopeMode] = useState<'all' | 'picked'>('all');
  const [results, setResults] = useState<ScoredChunk[]>([]);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [searchedQuery, setSearchedQuery] = useState('');

  const [diverse, setDiverse] = useState(false);
  const [useCoverage, setUseCoverage] = useState(false);
  // Fuse the server ranking with a second ranking by distinct matched terms.
  // Equal coverage receives equal rank; BM25 breaks ties in the fused list.
  const coverage = (hit: ScoredChunk) => Object.keys(hit.matchedTerms ?? {}).length;
  const sortedCoverage = results.map(coverage).sort((a, b) => b - a);
  const ranked = useCoverage
    ? results.map((hit, index) => ({
        hit,
        score: 1 / (61 + index) + 1 / (61 + sortedCoverage.indexOf(coverage(hit))),
      })).sort((a, b) => b.score - a.score).map(row => row.hit)
    : results;
  const seen = new Set<number>();
  const visibleResults = ranked.filter(hit => {
    if (!diverse) return true;
    if (seen.has(hit.paperId)) return false;
    seen.add(hit.paperId);
    return true;
  });

  async function handleSearch() {
    if (!projectId) {
      setError('请先选择或创建项目');
      return;
    }
    const q = query.trim();
    if (!q) {
      setError('查询词不能为空');
      return;
    }
    if (scopeMode === 'picked' && pickedPaperIds.length === 0) {
      setError('未勾选任何文献，请先勾选或切换到「项目全部文献」');
      return;
    }
    setResults([]);
    setSearchedQuery('');
    setLoading(true);
    setError(null);
    try {
      const opts: { topK: number; paperIds?: number[] } = { topK };
      if (scopeMode === 'picked' && pickedPaperIds.length > 0) {
        opts.paperIds = pickedPaperIds;
      }
      const res = await evidenceApi.bm25Search(projectId, q, opts);
      setResults(res);
      setSearchedQuery(q);
    } catch (e) {
      setError(String(e));
    } finally {
      setLoading(false);
    }
  }

  function handleKey(e: React.KeyboardEvent<HTMLInputElement>) {
    if (!loading && e.key === 'Enter') void handleSearch();
  }

  function paperTitle(paperId: number) {
    return papers.find((p) => p.id === paperId)?.title ?? `论文 #${paperId}`;
  }

  return (
    <section className="panel" aria-label="BM25 医学文献检索">
      <h3>段落检索</h3><details><summary>查看检索与重排依据</summary><p>本页按 BM25 找原句，可用命中词项数调整候选顺序。阅读任务在接入向量库后另行融合语义排名。遇到 EGFR、T790M 这类大写标识时，关键词占 65%，其余问题两路各占 50%。</p></details>
      <p className="muted small">
        输入医学术语（中/英/混排均可），系统自动做同义词扩展，如「糖化血红蛋白」与「HbA1c」互扩。
      </p>

      <div style={{ display: 'flex', gap: 6, alignItems: 'center', flexWrap: 'wrap' }}>
        <input
          type="text"
          value={query}
          placeholder="如：糖化血红蛋白 HbA1c 不良反应"
          onChange={(e) => setQuery(e.target.value)}
          onKeyDown={handleKey}
          style={{ flex: 1, minWidth: 220 }}
        />
        <label style={{ fontSize: 12, display: 'inline-flex', alignItems: 'center', gap: 4 }}>
          TopK
          <input
            type="number"
            min={1}
            max={200}
            value={topK}
            onChange={(e) => setTopK(Math.max(1, Math.min(200, Number(e.target.value) || 20)))}
            style={{ width: 60 }}
          />
        </label>
        <select
          value={scopeMode}
          onChange={(e) => setScopeMode(e.target.value as 'all' | 'picked')}
          title="all=项目全量 picked=仅勾选的文献"
        >
          <option value="all">项目全部文献</option>
          <option value="picked">仅勾选文献（{pickedPaperIds.length}）</option>
        </select>
        <button onClick={() => void handleSearch()} disabled={loading || !projectId}>
          {loading ? '检索中…' : '检索'}
        </button>
      </div>

      {error && <p className="error">{error}</p>}

      {searchedQuery && !loading && (
        <p className="muted small" style={{ marginTop: 8 }}>
          查询命中 <strong>{results.length}</strong> 条证据 · 范围：
          {scopeMode === 'all' ? '项目全部文献' : `仅勾选 ${pickedPaperIds.length} 篇`}
        </p>
      )}

      {loading && <p className="muted">正在检索…</p>}

      {!loading && scopeMode === 'picked' && pickedPaperIds.length === 0 && (
        <p className="muted small" style={{ color: '#b45309', marginTop: 8 }}>
          ⚠ 当前范围选了「仅勾选文献」，但尚未勾选任何文献 — 请在文献列表勾选或切换到「项目全部文献」后再检索。
        </p>
      )}

      {!loading && results.length > 0 && (
        <><label><input type="checkbox" checked={useCoverage} onChange={e => setUseCoverage(e.target.checked)} /> 按词项覆盖重排</label>
        {useCoverage && <p className="muted small">在当前候选中合并 BM25 名次和命中词种类数名次。相关性分数仅用于找原文。</p>}
        <label><input type="checkbox" checked={diverse} onChange={e=>setDiverse(e.target.checked)} /> 每篇仅看首条结果</label><ul className="claim-list" style={{ marginTop: 6 }}>
          {visibleResults.map((r) => (
            <li
              key={r.id}
              className="claim-item"
              style={{ cursor: 'pointer', padding: '10px 14px' }}
            >
              <div
                style={{
                  display: 'flex',
                  justifyContent: 'space-between',
                  alignItems: 'center',
                  gap: 8,
                  marginBottom: 4,
                }}
              >
                <span style={{ fontWeight: 600, fontSize: 14 }}>
                  📄 {paperTitle(r.paperId)}
                </span>
                <span
                  title={`BM25 原始分数（越大相关性越强）`}
                  style={{
                    padding: '3px 10px',
                    borderRadius: 12,
                    background: 'rgba(59,130,246,0.12)',
                    color: 'rgb(37,99,235)',
                    fontSize: 12,
                    fontWeight: 700,
                    fontFamily: 'ui-monospace, SFMono-Regular, Menlo, Consolas, monospace',
                  }}
                >
                  BM25 {r.score.toFixed(3)}
                </span>
              </div>

              <div
                style={{
                  fontSize: 12,
                  color: '#4b5563',
                  marginBottom: 6,
                  display: 'flex',
                  gap: 12,
                  flexWrap: 'wrap',
                }}
              >
                <span>📑 第 {r.pageNumber} 页</span>
                {r.paperId && <span style={{ color: '#9ca3af' }}>paperId={r.paperId}</span>}
                {r.matchedTerms && Object.keys(r.matchedTerms).length > 0 && (
                  <span>
                    命中 <strong>{Object.values(r.matchedTerms).reduce((a, b) => a + b, 0)}</strong> 词/
                    <strong>{Object.keys(r.matchedTerms).length}</strong> 类
                  </span>
                )}
              </div>

              <p
                onClick={() => onLocate({ paperId: r.paperId, pageNumber: r.pageNumber, quote: r.text })}
                style={{ margin: '2px 0 6px', lineHeight: 1.6, cursor: 'pointer' }}
                dangerouslySetInnerHTML={{
                  __html: r.snippet
                    ? escapeHtmlPreserveMark(r.snippet)
                    : truncateHtml(r.text, 260),
                }}
              />

              <div
                className="muted small"
                style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', flexWrap: 'wrap' }}
              >
                <div style={{ display: 'flex', flexWrap: 'wrap', gap: 4 }}>
                  {r.matchedTerms && Object.keys(r.matchedTerms).length > 0 &&
                    Object.entries(r.matchedTerms)
                      .sort((a, b) => b[1] - a[1])
                      .slice(0, 8)
                      .map(([t, c]) => (
                        <span
                          key={t}
                          style={{
                            padding: '1px 8px',
                            borderRadius: 10,
                            background: 'rgba(251,191,36,0.22)',
                            color: '#92400e',
                            fontSize: 11,
                          }}
                        >
                          {t} × {c}
                        </span>
                      ))}
                </div>
                <button
                  className="link"
                  style={{ padding: 0 }}
                  onClick={() =>
                    onLocate({ paperId: r.paperId, pageNumber: r.pageNumber, quote: r.text })
                  }
                >
                  跳转到 PDF
                </button>
              </div>
              {projectId && <RelatedPassages key={projectId + '-' + r.id} projectId={projectId} chunkId={r.id} onLocate={onLocate}/>}
            </li>
          ))}
        </ul></>
      )}

      {!loading && searchedQuery && results.length === 0 && (
        <p className="muted">未检索到匹配证据。可以试试同义词。</p>
      )}
    </section>
  );
}

function escapeHtmlPreserveMark(html: string): string {
  return html
    .replace(/<mark>/g, '\x00MARK_OPEN\x00')
    .replace(/<\/mark>/g, '\x00MARK_CLOSE\x00')
    .replace(/[&<>"']/g, (c) => {
      const map: Record<string, string> = { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' };
      return map[c] ?? c;
    })
    .replace(/\x00MARK_OPEN\x00/g, '<mark>')
    .replace(/\x00MARK_CLOSE\x00/g, '</mark>');
}

function truncateHtml(text: string, n: number): string {
  const t = text.replace(/[&<>"']/g, (c) => {
    const map: Record<string, string> = { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' };
    return map[c] ?? c;
  });
  if (t.length <= n) return t;
  return t.slice(0, n) + '...';
}
function RelatedPassages({projectId, chunkId, onLocate}: {projectId:number; chunkId:number; onLocate:Props['onLocate']}) {
  const [rows,setRows] = useState<Awaited<ReturnType<typeof evidenceApi.related>> | null>(null);
  const [busy,setBusy] = useState(false);
  const [error,setError] = useState('');
  async function load() {
    setBusy(true); setError('');
    try { setRows(await evidenceApi.related(projectId,chunkId)); }
    catch(e) { setError(String(e)); }
    finally {setBusy(false);}
  }
  return <section className="related-passages">
    <button disabled={busy} onClick={()=>rows ? setRows(null) : void load()}>{busy ? '正在查找…' : rows ? '收起相似片段' : '在整个项目找相似原文'}</button>
    {error && <p role="alert">{error}</p>}
    {rows && <p>{rows.length ? '按词项向量余弦相似度排序' : '项目中没有共享词项的其他片段'}</p>}
    {rows?.map(row=><button key={row.chunkId} className="related-hit" onClick={()=>onLocate({paperId:row.paperId,pageNumber:row.page,quote:row.text})}>
      <strong>{row.title} · 第 {row.page} 页</strong><small>相似度 {row.similarity.toFixed(2)}</small><span>{row.text.slice(0,180)}</span>
    </button>)}
  </section>;
}
