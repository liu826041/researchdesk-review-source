import { TableCopilot } from './TableCopilot';
import { useEffect, useMemo, useState } from 'react';
import { statsApi, ApiError } from '../api';
import type { StatsHit, StatsExtractResponse, Paper } from '../types';

export type StatsJump = { paperId: number; pageNumber: number; snippet?: string };

const METRIC_ORDER: StatsHit['metric'][] = ['OR', 'HR', 'RR', 'β', 'CI', 'P'];
const METRIC_COLORS: Record<StatsHit['metric'], string> = {
  OR: '#1f77b4',
  HR: '#16a085',
  RR: '#8e44ad',
  'β': '#d35400',
  CI: '#2c3e50',
  P: '#c0392b',
};

function csvEscape(v: string): string {
  const s = String(v ?? '');
  if (/[",\r\n]/.test(s)) {
    return '"' + s.replace(/"/g, '""') + '"';
  }
  return s;
}

export function StatsReviewer({
  projectId,
  papers,
  onJump,
}: {
  projectId: number | null;
  papers: Paper[];
  onJump?: (j: StatsJump) => void;
}) {
  const [mode, setMode] = useState<'project' | 'selected'>('project');
  const [selected, setSelected] = useState<Set<number>>(new Set());
  const [loading, setLoading] = useState(false);
  const [resp, setResp] = useState<StatsExtractResponse | null>(null);
  const [error, setError] = useState<string | null>(null);

  function togglePaper(id: number) {
    setSelected((prev) => {
      const next = new Set(prev);
      if (next.has(id)) next.delete(id); else next.add(id);
      return next;
    });
  }

  async function run() {
    if (mode === 'project' && !projectId) {
      setError('请先创建/选择一个项目');
      return;
    }
    if (mode === 'selected' && selected.size === 0) {
      setError('请至少勾选一篇论文');
      return;
    }
    setLoading(true);
    setError(null);
    try {
      const r = await statsApi.extract(
        mode === 'project'
          ? { projectId: projectId! }
          : { paperIds: Array.from(selected) },
      );
      setResp(r);
    } catch (e) {
      const msg =
        e instanceof ApiError
          ? e.message
          : e instanceof Error
            ? e.message
            : '未知错误';
      setError(msg);
    } finally {
      setLoading(false);
    }
  }

  useEffect(() => {
    setResp(null);
  }, [projectId, papers.length]);

  const grouped = useMemo(() => {
    if (!resp) return {} as Record<StatsHit['metric'], StatsHit[]>;
    const g: Record<string, StatsHit[]> = {};
    for (const h of resp.hits) {
      (g[h.metric] ??= []).push(h);
    }
    return g as Record<StatsHit['metric'], StatsHit[]>;
  }, [resp]);

  function exportCsv() {
    if (!resp) return;
    const header = ['指标', '原文值', '95%CI', 'P值', '原文片段', '论文ID', '论文', '页码'];
    const rows = resp.hits.map((h) => [
      h.metricLabel,
      h.valueRaw ?? '',
      h.ciRaw ?? '',
      h.pRaw ?? '',
      h.snippet ?? '',
      String(h.paperId),
      h.paperTitle ?? '',
      String(h.pageNumber),
    ]);
    const lines = [header, ...rows].map((r) => r.map(csvEscape).join(','));
    const csv = '\ufeff' + lines.join('\n');
    const blob = new Blob([csv], { type: 'text/csv;charset=utf-8' });
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = `stats-review-${Date.now()}.csv`;
    a.click();
    URL.revokeObjectURL(url);
  }

  return (
    <div className="panel-body stats-reviewer">{projectId && <TableCopilot key={projectId} project={projectId} papers={papers}/>}
      <div className="sub-section">
        <h4 className="sub-title">抽取范围</h4>
        <div className="mode-toggle">
          <label>
            <input
              type="radio"
              checked={mode === 'project'}
              onChange={() => setMode('project')}
            />
            当前项目全部论文（{papers.length}）
          </label>
          <label>
            <input
              type="radio"
              checked={mode === 'selected'}
              onChange={() => setMode('selected')}
            />
            仅勾选
          </label>
        </div>
        {mode === 'selected' && papers.length > 0 && (
          <div className="paper-picker">
            {papers.map((p) => (
              <label key={p.id} className="paper-pick-item">
                <input
                  type="checkbox"
                  checked={selected.has(p.id)}
                  onChange={() => togglePaper(p.id)}
                />
                <span title={p.title}>{p.title || `#${p.id}`}</span>
                {p.year ? <small className="muted"> ({p.year})</small> : null}
                {p.pageCount === 0 ? (
                  <small className="warn-chip">未解析</small>
                ) : null}
              </label>
            ))}
          </div>
        )}
        {mode === 'project' && papers.length === 0 && (
          <div className="empty-hint">当前项目还没有上传论文</div>
        )}
        <div className="inline-actions">
          <button className="btn btn-primary" onClick={run} disabled={loading}>
            {loading ? '抽取中…' : '抽取统计量'}
          </button>
          {resp && (
            <button className="btn btn-secondary" onClick={exportCsv}>
              导出 CSV
            </button>
          )}
        </div>
      </div>

      {error && <div className="alert alert-error">{error}</div>}

      {resp && (
        <>
          <div className="summary-card">
            扫描 <b>{resp.paperCount}</b> 篇论文，命中 <b>{resp.hitCount}</b> 条统计指标
          </div>
          {resp.missingReasons && resp.missingReasons.length > 0 && (
            <div className="alert alert-info">
              {resp.missingReasons.map((r, i) => (
                <div key={i}>• {r}</div>
              ))}
            </div>
          )}
          {resp.hitCount === 0 ? (
            <div className="empty-hint">
              未在已解析文本中找到明确的 OR / HR / β / CI / P 值。若论文是扫描件或未解析，请先重新上传。
            </div>
          ) : (
            <div className="hit-groups">
              {METRIC_ORDER.map((key) => {
                const list = grouped[key];
                if (!list || list.length === 0) return null;
                return (
                  <div key={key} className="hit-group">
                    <div
                      className="group-title"
                      style={{ borderLeftColor: METRIC_COLORS[key] }}
                    >
                      <span
                        className="metric-tag"
                        style={{ background: METRIC_COLORS[key] }}
                      >
                        {key}
                      </span>
                      <span>{list[0]!.metricLabel}</span>
                      <span className="muted">（{list.length}）</span>
                    </div>
                    <div className="hit-list">
                      {list.map((h, i) => (
                        <div key={i} className="hit-card">
                          <div className="hit-meta">
                            <span
                              className="metric-pill"
                              style={{
                                color: METRIC_COLORS[key],
                                borderColor: METRIC_COLORS[key],
                              }}
                            >
                              {h.metricLabel}
                            </span>
                            <span className="paper-ref" title={h.paperTitle}>
                              {h.paperTitle || `#${h.paperId}`}
                            </span>
                            <span className="page-ref">p.{h.pageNumber}</span>
                            <button
                              className="btn-plain btn-jump"
                              title="在原文中定位"
                              onClick={() =>
                                onJump?.({ paperId: h.paperId, pageNumber: h.pageNumber, snippet: h.snippet })
                              }
                            >
                              ⇢ 跳原文
                            </button>
                          </div>
                          <div className="hit-values">
                            {h.valueRaw && <div><b>值：</b>{h.valueRaw}</div>}
                            {h.ciRaw && <div><b>95%CI：</b>{h.ciRaw}</div>}
                            {h.pRaw && <div><b>P：</b>{h.pRaw}</div>}
                          </div>
                          <div className="hit-snippet" title={h.snippet}>
                            {h.snippet}
                          </div>
                        </div>
                      ))}
                    </div>
                  </div>
                );
              })}
            </div>
          )}
        </>
      )}
    </div>
  );
}
