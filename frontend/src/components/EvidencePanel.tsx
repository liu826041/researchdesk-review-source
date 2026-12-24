import { useEffect, useMemo, useState } from 'react';
import type { Claim, Citation, CitationVerifyResult, Paper, PaperPage } from '../types';
import { papersApi, evidenceApi, translationApi, type TranslateResponse } from '../api';

type Props = {
  papers: Paper[];
  pickedPaper: Paper | null;
  onPickPaper: (p: Paper) => void;
  initialQuote?: string;
  highlight?: { paperId: number; pageNumber: number; quote: string; claim?: Claim | null } | null;
};

function escapeRegExp(s: string) {
  return s.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
}

function highlightText(text: string, phrase?: string | null) {
  if (!phrase || phrase.trim().length < 2) return text;
  const safe = escapeRegExp(phrase.trim());
  // split 带捕获组时，命中片段落在奇数下标，据此区分是否需要高亮。
  const parts = text.split(new RegExp(`(${safe})`, 'gi'));
  return parts.map((part, i) =>
    i % 2 === 1 ? <mark key={i}>{part}</mark> : <span key={i}>{part}</span>,
  );
}

export function EvidencePanel({ papers, pickedPaper, onPickPaper, highlight }: Props) {
  const [page, setPage] = useState(1);
  const [pageData, setPageData] = useState<PaperPage | null>(null);
  const [loading, setLoading] = useState(false);
  const [keyword, setKeyword] = useState('');
  const [quote, setQuote] = useState('');
  const [verifying, setVerifying] = useState(false);
  const [verifyResult, setVerifyResult] = useState<CitationVerifyResult | null>(null);
  const [activeCitationIdx, setActiveCitationIdx] = useState(0);
  const [translateOpen, setTranslateOpen] = useState(false);
  const [translateLoading, setTranslateLoading] = useState(false);
  const [translateResp, setTranslateResp] = useState<TranslateResponse | null>(null);
  const [translateError, setTranslateError] = useState<string | null>(null);
  const [translateAutoFollow, setTranslateAutoFollow] = useState(false);
  const [isBilingualFullscreen, setIsBilingualFullscreen] = useState(false);

  const claim = highlight?.claim ?? null;
  const citations: Citation[] = useMemo(() => {
    if (!claim) return [];
    return (claim.citations ?? []).filter((c) => c && c.paperId != null);
  }, [claim]);

  const missingEvidence =
    claim != null &&
    citations.length === 0 &&
    (claim.paperId == null || claim.pageNumber == null);

  // 切换论文时回到第 1 页并清空核验结果
  useEffect(() => {
    if (highlight && pickedPaper?.id === (citations[activeCitationIdx]?.paperId ?? highlight.paperId)) return;
    setPage(1);
    setPageData(null);
    setVerifyResult(null);
    setQuote('');
  }, [pickedPaper?.id]);

  // 被外部跳转时：选择对应论文/页码/引文
  useEffect(() => {
    if (!highlight) {
      setActiveCitationIdx(0);
      return;
    }
    if (citations.length > 0) {
      setActiveCitationIdx(0);
      const c0 = citations[0]!;
      const target = papers.find((p) => p.id === c0.paperId);
      if (target) onPickPaper(target);
      setPage(c0.pageNumber);
      setQuote(c0.exactQuote ?? '');
    } else {
      const target = papers.find((p) => p.id === highlight.paperId);
      if (target) {
        onPickPaper(target);
        setPage(highlight.pageNumber);
        setQuote(highlight.quote);
      }
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [highlight, claim?.id]);

  // 多引用切换：选中某条 citation 时，自动切换论文、页码、引文
  useEffect(() => {
    if (citations.length === 0) return;
    const idx = Math.min(Math.max(activeCitationIdx, 0), citations.length - 1);
    setActiveCitationIdx(idx);
    const c = citations[idx];
    if (!c) return;
    const target = papers.find((p) => p.id === c.paperId);
    if (target && target.id !== pickedPaper?.id) {
      onPickPaper(target);
    }
    if (c.pageNumber !== page) {
      setPage(c.pageNumber);
    }
    setQuote(c.exactQuote ?? '');
    setVerifyResult(null);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [activeCitationIdx]);

  const [reloadPage, setReloadPage] = useState(0);
  const [pageError, setPageError] = useState('');
  useEffect(() => {
    let active = true;
    setPageData(null); setPageError('');
    if (!pickedPaper) { setLoading(false); return; }
    setLoading(true);
    papersApi.getPage(pickedPaper.id, page)
      .then(value => { if (active) setPageData(value); })
      .catch(err => { if (active) setPageError(connectionMessage(err)); })
      .finally(() => { if (active) setLoading(false); });
    return () => { active = false; };
  }, [pickedPaper?.id, page, reloadPage]);

  const phrase = useMemo(
    () => (keyword.trim() || quote.trim() || null),
    [keyword, quote],
  );

  // 修改页码后自动重新核验（防抖 300ms，有 quote 才触发）
  useEffect(() => {
    if (!pickedPaper || !quote.trim()) return;
    const t = window.setTimeout(() => {
      void doVerifySilent();
    }, 300);
    return () => window.clearTimeout(t);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [page]);

  const [translationAttempt, retryTranslation] = useState(0);
  useEffect(() => {
    let active = true;
    setTranslateResp(null); setTranslateError(null);
    if (!translateAutoFollow || !pickedPaper) { setTranslateLoading(false); return; }
    setTranslateLoading(true);
    translationApi.translatePage(pickedPaper.id, page)
      .then(value => { if (active) setTranslateResp(value); })
      .catch(err => { if (active) setTranslateError(connectionMessage(err)); })
      .finally(() => { if (active) setTranslateLoading(false); });
    return () => { active = false; };
  }, [pickedPaper?.id, page, translateAutoFollow, translationAttempt]);

  async function doVerifySilent() {
    if (!pickedPaper || !quote.trim()) return;
    setVerifying(true);
    try {
      const r = await evidenceApi.verify(
        pickedPaper.projectId,
        pickedPaper.id,
        page,
        quote.trim(),
      );
      setVerifyResult(r);
    } finally {
      setVerifying(false);
    }
  }

  async function doVerify() {
    await doVerifySilent();
  }

  const activeCitation: Citation | null = citations[activeCitationIdx] ?? null;
  const activePaper: Paper | null =
    activeCitation != null ? papers.find((p) => p.id === activeCitation.paperId) ?? null : pickedPaper;

  return (
    <section className={`panel panel-right${isBilingualFullscreen ? ' is-reading-bilingual' : ''}`}>
      {isBilingualFullscreen && translateOpen && (
        <div className="page-col-head" style={{ justifyContent: 'flex-end', padding: '4px 12px' }}>
          <button
            className="btn-ghost-sm"
            onClick={() => setIsBilingualFullscreen(false)}
            title="退出全屏对读"
          >退出全屏 ✕</button>
        </div>
      )}
      <header className="panel-head">
        <h4>原文证据</h4>
        {activePaper && (
          <span className="muted small">
            P {page} / {activePaper.pageCount}
          </span>
        )}
      </header>

      {claim && (
        <div className="claim-quick">
          <b>结论</b>
          <p>{claim.claimText}</p>
        </div>
      )}

      {missingEvidence && (
        <div className="evidence-banner evidence-missing">
          ⚠️ 证据不足：当前结论没有任何可追溯的引文或页码，请先让阅读任务重新收集证据。
        </div>
      )}

      {citations.length > 0 && (
        <div className="citation-switcher">
          <span className="muted small">本条结论引用（{citations.length}）：</span>
          <div className="citation-tabs">
            {citations.map((c, i) => {
              const paper = papers.find((p) => p.id === c.paperId);
              return (
                <button
                  key={c.id ?? i}
                  className={i === activeCitationIdx ? 'is-active' : ''}
                  onClick={() => setActiveCitationIdx(i)}
                  title={c.exactQuote ?? ''}
                >
                  #{i + 1} {(paper?.title ?? c.paperTitle ?? `论文#${c.paperId}`).slice(0, 20)} · P
                  {c.pageNumber}
                  {c.verifyStatus && <em className={`status-${c.verifyStatus.toLowerCase()}`}>{c.verifyStatus}</em>}
                </button>
              );
            })}
          </div>
        </div>
      )}

      {activeCitation && (
        <div className="citation-meta">
          <div><b>论文：</b>{activePaper?.title ?? activeCitation.paperTitle ?? `#${activeCitation.paperId}`}</div>
          <div><b>PDF 物理页：</b>{activeCitation.pageNumber}</div>
          <div><b>逐字引文：</b><blockquote>{activeCitation.exactQuote ?? '（空）'}</blockquote></div>
        </div>
      )}

      <div className="paper-picker">
        <select
          value={pickedPaper?.id ?? ''}
          onChange={(e) => {
            const id = Number(e.target.value);
            const p = papers.find((x) => x.id === id) ?? null;
            if (p) onPickPaper(p);
          }}
        >
          <option value="">选择文献…</option>
          {papers.map((p) => (
            <option key={p.id} value={p.id}>
              {p.title} ({p.pageCount}p)
            </option>
          ))}
        </select>
      </div>

      {pickedPaper && (
        <div className="page-toolbar">
          <button
            className="btn-ghost-sm"
            disabled={page <= 1}
            onClick={() => setPage((p) => Math.max(1, p - 1))}
          >
            ← 上一页
          </button>
          <input
            type="number"
            min={1}
            max={pickedPaper.pageCount}
            value={page}
            onChange={(e) => {
              const v = Number(e.target.value);
              if (!Number.isNaN(v) && v >= 1 && v <= pickedPaper.pageCount) setPage(v);
            }}
            style={{ width: 60 }}
          />
          <button
            className="btn-ghost-sm"
            disabled={page >= pickedPaper.pageCount}
            onClick={() => setPage((p) => Math.min(pickedPaper.pageCount, p + 1))}
          >
            下一页 →
          </button>
          <button
            className="btn-ghost-sm btn-translate"
            disabled={translateLoading}
            onClick={() => {
              if (!translateOpen) setTranslateOpen(true);
              setTranslateAutoFollow(true);
              if (pageError) setReloadPage(n => n + 1);
              retryTranslation(n => n + 1);
            }}
            title="将当前页译成中文并排展示"
          >
            {translateLoading ? '翻译中…' : '译成中文'}
          </button>
          <input
            placeholder="页内高亮关键词"
            value={keyword}
            onChange={(e) => setKeyword(e.target.value)}
          />
        </div>
      )}

      <div className={`page-view${translateOpen ? ' is-bilingual' : ''}`}>
        <div className="page-col page-col-original">
          <div className="page-col-head">
            <b>外文原文</b>
            {pickedPaper && <span className="muted small">P {page}</span>}
          </div>
          {loading && <p className="muted">加载原文页…</p>}
          {pageError && <p role="alert">{pageError} <button onClick={()=>setReloadPage(n=>n+1)}>重试原文</button></p>}
          {!loading && pageData && (
            <pre className="page-text">{highlightText(pageData.text, phrase)}</pre>
          )}
          {!loading && !pageData && !pickedPaper && (
            <p className="muted">从左侧文献库选一篇，或点结论的「跳原文核验」。</p>
          )}
        </div>

        {translateOpen && (
          <div className="page-col page-col-zh">
            <div className="page-col-head">
              <b>中文译文</b>
              {!isBilingualFullscreen && (
                <button
                  className="btn-ghost-sm"
                  style={{ marginLeft: 8 }}
                  onClick={() => setIsBilingualFullscreen(true)}
                  title="进入全屏对读模式"
                >
                  全屏对读 ⤢
                </button>
              )}
              <button
                className="btn-ghost-sm"
                style={{ marginLeft: 'auto' }}
                onClick={() => {
                  setTranslateOpen(false);
                  setTranslateAutoFollow(false);
                  setIsBilingualFullscreen(false);
                }}
                title="关闭并排译文"
              >
                ×
              </button>
            </div>
            {translateLoading && <p className="muted">翻译中（LLM 或预置双语库）…</p>}
            {!translateLoading && translateResp && (
              <>
                <div className="translate-meta muted small">
                  来源：{translateResp.source}
                  {translateResp.llmAvailable
                    ? ' · 模型译文'
                    : ' · LLM 未就绪，已退回预置双语库'}
                  {translateResp.preservedTerms && translateResp.preservedTerms.length > 0 && (
                    <> · 保留词：{translateResp.preservedTerms.slice(0, 8).join(', ')}</>
                  )}
                </div>
                <pre className="page-text page-text-zh">{translateResp.zh}</pre>
              </>
            )}
            {!translateLoading && translateError && (
              <div className="translate-error">❌ 翻译失败：{translateError}</div>
            )}
            {!translateLoading && !translateResp && !translateError && (
              <p className="muted">点上方「译成中文」按钮生成当前页译文。</p>
            )}
          </div>
        )}
      </div>

        {pickedPaper && (
          <div className="verify-box">
          <h6>引用核验（修改页码或引文会自动重验）</h6>
          <textarea
            rows={3}
            placeholder="粘贴要核验的精确引文"
            value={quote}
            onChange={(e) => {
              setQuote(e.target.value);
              setVerifyResult(null);
            }}
          />
          <div className="verify-actions">
            <button
              className="btn-primary-sm"
              disabled={verifying || !quote.trim()}
              onClick={() => void doVerify()}
            >
              {verifying ? '核验中…' : '核验当前页'}
            </button>
          </div>
          {verifyResult && <VerifyResultCard result={verifyResult} pageOnVerify={page} />}
        </div>
      )}
    </section>
  );
}

function VerifyResultCard({ result, pageOnVerify }: { result: CitationVerifyResult; pageOnVerify: number }) {
  const cls = `verify-result verify-${result.status.toLowerCase()}`;
  const statusLabel = (
    <b>
      核验状态：{result.status}
    </b>
  );

  if (result.status === 'WRONG_PAGE') {
    return (
      <div className={`${cls} is-wrong-page`}>
        {statusLabel}
        <div className="wrong-page-hint">
          ⚠️ 页码错误！你填的是 <b>P{pageOnVerify}</b>，Java 核验接口返回正确页码为{' '}
          <b>P{result.correctPage ?? '—'}</b>。
        </div>
        {result.message && <small>{result.message}</small>}
      </div>
    );
  }

  if (result.status === 'CONFIRMED') {
    return (
      <div className={`${cls} is-confirmed`}>
        {statusLabel}
        <div>✅ 引文在当前论文的物理页 P{pageOnVerify} 逐字匹配。</div>
        {result.context && <blockquote>{result.context}</blockquote>}
      </div>
    );
  }

  return (
    <div className={cls}>
      {statusLabel}
      {result.message && <div>{result.message}</div>}
      {result.correctPage != null && <div>参考正确页：P{result.correctPage}</div>}
      {result.context && <blockquote>{result.context}</blockquote>}
    </div>
  );
}

function connectionMessage(error: unknown): string {
  if (error instanceof TypeError) return '工作台连接中断。离线版请重新运行 launcher.bat，待工作台打开后重试。';
  return error instanceof Error ? error.message : String(error);
}
