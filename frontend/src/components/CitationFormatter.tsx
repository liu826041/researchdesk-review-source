import { useMemo, useState } from 'react';
import { formatCitation, parseBibTeXLike } from '../api';
import type { CitationEntry, CitationStyle, Paper } from '../types';

const STYLES: { key: CitationStyle; label: string; desc: string }[] = [
  { key: 'gb-t7714', label: 'GB/T 7714', desc: '中文核心 & 学位论文' },
  { key: 'apa-7', label: 'APA 7th', desc: '社会医学、公共卫生' },
  { key: 'mla-9', label: 'MLA 9th', desc: '人文医学' },
];

function emptyEntry(): CitationEntry {
  return {
    authors: '',
    year: '',
    title: '',
    journal: '',
    volume: '',
    issue: '',
    pages: '',
    doi: '',
  };
}

/**
 * 将后端 formatCitation 返回的字符串中的 <i>...</i> 格式标记
 * 转成 React <em> 节点，其余作为纯文本节点。
 * 彻底移除 dangerouslySetInnerHTML。
 */
function renderFormatted(line: string) {
  const parts: React.ReactNode[] = [];
  // 支持 <i>...</i> / <em>...</em> 两种标记
  const re = /<(?:i|em)>([\s\S]*?)<\/(?:i|em)>/g;
  let last = 0;
  let m: RegExpExecArray | null;
  let idx = 0;
  while ((m = re.exec(line)) !== null) {
    if (m.index > last) parts.push(line.slice(last, m.index));
    parts.push(<em key={`em-${idx++}`}>{m[1]}</em>);
    last = m.index + m[0].length;
  }
  if (last < line.length) parts.push(line.slice(last));
  if (parts.length === 0) return line;
  return parts;
}

function Row({
  label,
  value,
  onChange,
  placeholder,
  wide,
}: {
  label: string;
  value: string;
  onChange: (v: string) => void;
  placeholder?: string;
  wide?: boolean;
}) {
  return (
    <label className={`form-row ${wide ? 'wide' : ''}`}>
      <span className="form-label">{label}</span>
      <input
        className="form-input"
        value={value}
        placeholder={placeholder}
        onChange={(e) => onChange(e.target.value)}
      />
    </label>
  );
}

type PrefillState = {
  paperId: number;
  paperTitle: string;
  missing: string[];
} | null;

export function CitationFormatter({ papers = [] }: { papers?: Paper[] }) {
  const [style, setStyle] = useState<CitationStyle>('gb-t7714');
  const [entries, setEntries] = useState<CitationEntry[]>([emptyEntry()]);
  const [bib, setBib] = useState('');
  const [copiedAt, setCopiedAt] = useState<string | null>(null);
  const [prefill, setPrefill] = useState<PrefillState>(null);

  const formatted = useMemo(
    () =>
      entries
        .filter((e) => e.title || e.authors || e.year)
        .map((e, i) => `${i + 1}. ${formatCitation(e, style)}`),
    [entries, style],
  );

  function addEntry() {
    setEntries((prev) => [...prev, emptyEntry()]);
  }
  function update(i: number, patch: Partial<CitationEntry>) {
    setEntries((prev) => prev.map((e, idx) => (idx === i ? { ...e, ...patch } : e)));
  }
  function remove(i: number) {
    setEntries((prev) => prev.filter((_, idx) => idx !== i));
  }
  function parseBib() {
    if (!bib.trim()) return;
    const parsed = parseBibTeXLike(bib);
    if (Object.keys(parsed).length === 0) {
      alert('未从 BibTeX 文本中解析到任何字段，请检查格式');
      return;
    }
    setEntries((prev) => {
      const next = [...prev];
      const idx = next.findIndex(
        (e) => !e.title && !e.authors && !e.year && !e.journal,
      );
      const target = idx >= 0 ? idx : next.length - 1;
      next[target] = { ...emptyEntry(), ...parsed } as CitationEntry;
      return next;
    });
  }
  function copyAll() {
    const text = formatted.join('\n');
    navigator.clipboard.writeText(text).then(() => {
      setCopiedAt(new Date().toISOString());
      setTimeout(() => setCopiedAt(null), 1200);
    });
  }
  function downloadTxt() {
    const text = formatted.join('\n\n');
    const blob = new Blob([text], { type: 'text/plain;charset=utf-8' });
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = `references-${style}.txt`;
    a.click();
    URL.revokeObjectURL(url);
  }

  /** 从论文预填：题名、年份、DOI（若后端 Paper 元数据不含 DOI 则只填题名/年份） */
  function prefillFromPaper(paper: Paper) {
    const missing: string[] = [];
    if (!paper.title?.trim()) missing.push('题名');
    if (!paper.year) missing.push('年份');
    // Paper 类型里暂没有 DOI 字段，这里保守处理：始终提示 DOI 缺项，
    // 用户可手动补充；若以后 Paper 扩展 doi 字段可自动填入。
    missing.push('DOI');

    setEntries((prev) => {
      const next = [...prev];
      const idx = next.findIndex(
        (e) => !e.title && !e.authors && !e.year && !e.journal,
      );
      // 找不到空条目时追加新条目（而非覆盖最后一条已录入的书目）
      let target: number;
      if (idx >= 0) {
        target = idx;
      } else {
        next.push(emptyEntry());
        target = next.length - 1;
      }
      next[target] = {
        ...emptyEntry(),
        title: paper.title ?? '',
        year: paper.year ? String(paper.year) : '',
        authors: paper.authors ?? '',
      };
      return next;
    });

    setPrefill({
      paperId: paper.id,
      paperTitle: paper.title || `#${paper.id}`,
      missing,
    });
  }

  function confirmPrefillAndCopy() {
    setPrefill(null);
    copyAll();
  }

  return (
    <div className="panel-body citation-formatter">
      <div className="sub-section">
        <h4 className="sub-title">引用格式</h4>
        <div className="style-picker">
          {STYLES.map((s) => (
            <button
              key={s.key}
              type="button"
              className={`style-chip ${style === s.key ? 'active' : ''}`}
              onClick={() => setStyle(s.key)}
              title={s.desc}
            >
              {s.label}
            </button>
          ))}
        </div>
      </div>

      {/* 从论文预填 */}
      {papers.length > 0 && (
        <div className="sub-section">
          <h4 className="sub-title">从论文预填</h4>
          <div className="paper-prefill-row">
            <select
              className="form-input"
              onChange={(e) => {
                const id = Number(e.target.value);
                if (!id) return;
                const p = papers.find((x) => x.id === id);
                if (p) prefillFromPaper(p);
                e.target.value = '';
              }}
              defaultValue=""
            >
              <option value="">选择一篇论文…</option>
              {papers.map((p) => (
                <option key={p.id} value={p.id}>
                  {p.title || `#${p.id}`}
                  {p.year ? ` (${p.year})` : ''}
                </option>
              ))}
            </select>
            <span className="muted small">自动填充题名 / 年份 / 作者（若元数据有），DOI 请手动补全</span>
          </div>

          {prefill && (
            <div className="prefill-confirm alert alert-info">
              <div>
                已从 <b>{prefill.paperTitle}</b> 预填到下一个空条目。
                {prefill.missing.length > 0 && (
                  <span className="prefill-missing">
                    {' '}待补：{prefill.missing.join('、')}
                  </span>
                )}
              </div>
              <div className="inline-actions">
                <button className="btn btn-primary" onClick={confirmPrefillAndCopy}>
                  确认并复制
                </button>
                <button className="btn btn-secondary" onClick={() => setPrefill(null)}>
                  继续编辑
                </button>
              </div>
            </div>
          )}
        </div>
      )}

      <div className="sub-section">
        <h4 className="sub-title">文献条目（可新增多条）</h4>
        <div className="citation-list">
          {entries.map((e, i) => (
            <div key={i} className="citation-entry-card">
              <div className="entry-head">
                <span className="entry-index">#{i + 1}</span>
                <div className="entry-actions">
                  <button
                    className="btn-plain btn-danger"
                    onClick={() => remove(i)}
                    disabled={entries.length === 1}
                  >
                    删除
                  </button>
                </div>
              </div>
              <div className="form-grid">
                <Row
                  wide
                  label="作者（逗号/分号分隔）"
                  value={e.authors}
                  onChange={(v) => update(i, { authors: v })}
                  placeholder="张三, 李四; John Smith, Jane Doe"
                />
                <Row label="年份" value={e.year} onChange={(v) => update(i, { year: v })} placeholder="2024" />
                <Row wide label="题名" value={e.title} onChange={(v) => update(i, { title: v })} />
                <Row wide label="期刊/会议名" value={e.journal} onChange={(v) => update(i, { journal: v })} />
                <Row label="卷" value={e.volume ?? ''} onChange={(v) => update(i, { volume: v })} />
                <Row label="期" value={e.issue ?? ''} onChange={(v) => update(i, { issue: v })} />
                <Row label="页码" value={e.pages ?? ''} onChange={(v) => update(i, { pages: v })} placeholder="12-34" />
                <Row wide label="DOI" value={e.doi ?? ''} onChange={(v) => update(i, { doi: v })} placeholder="10.1234/xxx" />
              </div>
            </div>
          ))}
        </div>
        <button className="btn btn-secondary" onClick={addEntry}>+ 新增文献</button>
      </div>

      <div className="sub-section">
        <h4 className="sub-title">BibTeX 粘贴（可选）</h4>
        <textarea
          className="form-input bib-textarea"
          value={bib}
          placeholder={
            '@article{smith2024,\n  author = {John Smith and Jane Doe},\n  year   = {2024},\n  title  = {...},\n  journal= {...}\n}'
          }
          onChange={(e) => setBib(e.target.value)}
          rows={6}
        />
        <div className="inline-actions">
          <button className="btn btn-secondary" onClick={parseBib}>解析并填入</button>
          <span className="muted">支持 @article / @inproceedings 中常见字段</span>
        </div>
      </div>

      <div className="sub-section">
        <h4 className="sub-title">格式化结果</h4>
        {formatted.length === 0 ? (
          <div className="empty-hint">请至少填写作者、年份、题名、期刊</div>
        ) : (
          <>
            <div className="result-list">
              {formatted.map((line, i) => (
                <p key={i} className="result-line">
                  {renderFormatted(line)}
                </p>
              ))}
            </div>
            <div className="inline-actions">
              <button className="btn btn-primary" onClick={copyAll}>
                {copiedAt ? '✓ 已复制' : '复制全部'}
              </button>
              <button className="btn btn-secondary" onClick={downloadTxt}>导出 .txt</button>
            </div>
          </>
        )}
      </div>
    </div>
  );
}