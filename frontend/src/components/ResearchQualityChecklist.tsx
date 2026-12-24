import { useEffect, useMemo, useState } from 'react';
import type { Citation, Claim } from '../types';

type Props = {
  claim: Claim;
  /** 跳原文核验：沿用 ReaderPanel 里 onJumpToEvidence 的逻辑——选中第一条 citation 对应的论文与页。 */
  onJumpToEvidence: (claim: Claim) => void;
};

// ===== 四维度领域关键词词典 =====
// 只用作"从逐字引文里抓研究设计原始描述的线索"，绝不用来判定研究真假或疗效。
// - 英文纯字母关键词做词界匹配（\b），避免 arm 命中 harm、participant 命中 participation；
// - 短语（含空格/连字符/非字母字符）与中文保留子串匹配；
// - 移除 or / rr / hr / ci / ae 等无上下文歧义短词，保留 hazard ratio / adverse event 等短语。
type Dimension = {
  key: 'population' | 'control' | 'followup' | 'coi';
  label: string;
  hint: string;
  keywords: string[];
};

const DIMENSIONS: Dimension[] = [
  {
    key: 'population',
    label: '研究人群',
    hint: '纳入/排除标准、样本量、年龄/性别/基础疾病等原始描述',
    keywords: [
      'patient', 'patients', 'participant', 'participants', 'subject', 'subjects',
      'cohort', 'enrolled', 'recruit', 'recruited',
      '纳入', '排除', '样本', '病例', '受试者', '研究对象', '入选',
      'n=', 'n =', 'n＝',
    ],
  },
  {
    key: 'control',
    label: '对照',
    hint: '对照组、安慰剂、随机/非随机、双臂/多臂等原始描述',
    keywords: [
      'control', 'controls', 'placebo', 'randomized', 'randomised', 'arm', 'arms',
      'sham', 'comparator', 'cross-over', 'crossover',
      '对照', '安慰剂', '随机', '盲法', '双臂', '试验组', '对照组', '干预组',
    ],
  },
  {
    key: 'followup',
    label: '结局 / 随访',
    hint: '主要终点、随访时长、不良事件、缓解/复发/死亡等原始描述',
    keywords: [
      'follow-up', 'follow up', 'followup', 'endpoint', 'end point', 'outcome',
      'primary outcome', 'secondary outcome', 'adverse event', 'hazard ratio',
      'median os', 'median pfs', '95% ci',
      '随访', '结局', '终点', '不良事件', '缓解', '复发', '死亡', '生存',
      '无进展', '总生存', '客观缓解', '完全缓解', '部分缓解',
    ],
  },
  {
    key: 'coi',
    label: '利益冲突',
    hint: 'Conflict of Interest / 利益冲突声明',
    keywords: [
      'conflict of interest', 'conflicts of interest', 'disclosure',
      'declaration of interest', 'disclaimer', 'competing interest',
      '利益冲突', '声明', '披露',
    ],
  },
];

type Clue = {
  dimensionKey: Dimension['key'];
  keyword: string;
  /** 命中的引文片段（最多 radius 字符窗口） */
  snippet: string;
  citation: Citation;
};

const SNIPPET_RADIUS = 60;

/** 判断关键词是否为"纯字母英文" — 用 \b 做词界匹配；否则用子串匹配。 */
function isPureAlphaEnglish(kw: string): boolean {
  // 只包含 ASCII 字母的英文单词（不含符号、空格、数字、非 ASCII）
  return /^[A-Za-z]+$/.test(kw);
}

/** 在 citation.exactQuote 里按维度关键词抓命中的原文窗口。
 * 规则：每条 (citation, dimension) 最多产出 1 条线索 —— 取该维度关键词中最先匹配到的那个。 */
function extractClues(claim: Claim): Clue[] {
  const out: Clue[] = [];

  for (const cit of claim.citations ?? []) {
    if (!cit.exactQuote) continue;
    const source = cit.exactQuote;
    const norm = source.toLowerCase();

    for (const dim of DIMENSIONS) {
      let picked: { kw: string; idx: number; k: string } | null = null;
      for (const kw of dim.keywords) {
        const k = kw.toLowerCase();
        let idx = -1;
        if (isPureAlphaEnglish(kw)) {
          // 纯字母英文关键词：做词界匹配，避免 arm 匹配 harm 等误伤
          const re = new RegExp(`\\b${k.replace(/[.*+?^${}()|[\\]\\]/g, '\\$&')}\\b`);
          const m = re.exec(norm);
          if (m) idx = m.index;
        } else {
          idx = norm.indexOf(k);
        }
        if (idx >= 0) {
          picked = { kw, k, idx };
          break; // 该维度命中一个即可，同一 (cit, dim) 不再往下找其他关键词
        }
      }
      if (!picked) continue;

      const { kw, k, idx } = picked;
      const start = Math.max(0, idx - SNIPPET_RADIUS);
      const end = Math.min(source.length, idx + k.length + SNIPPET_RADIUS);
      let snippet = source.slice(start, end);
      if (start > 0) snippet = '…' + snippet;
      if (end < source.length) snippet = snippet + '…';

      out.push({
        dimensionKey: dim.key,
        keyword: kw,
        snippet,
        citation: cit,
      });
    }
  }
  return out;
}

// ===== 备注持久化（localStorage 暂存，后端 review_note 列待接入） =====
const NOTES_PREFIX = 'rqc-note-';

function loadNote(claimId: number): string {
  try {
    return localStorage.getItem(NOTES_PREFIX + claimId) ?? '';
  } catch {
    return '';
  }
}

function saveNote(claimId: number, value: string) {
  try {
    localStorage.setItem(NOTES_PREFIX + claimId, value);
  } catch {
    // ignore
  }
}

export function ResearchQualityChecklist({ claim, onJumpToEvidence }: Props) {
  const [collapsed, setCollapsed] = useState(true);
  const [note, setNote] = useState<string>(() => loadNote(claim.id));

  // 切换 claim 时重新加载备注
  useEffect(() => {
    setNote(loadNote(claim.id));
  }, [claim.id]);

  // 自动保存备注（300ms 防抖）
  useEffect(() => {
    const t = window.setTimeout(() => saveNote(claim.id, note), 300);
    return () => window.clearTimeout(t);
  }, [claim.id, note]);

  const clues = useMemo(() => extractClues(claim), [claim.id, claim.citations]);

  const byDimension = useMemo(() => {
    const map = new Map<Dimension['key'], Clue[]>();
    for (const c of DIMENSIONS) map.set(c.key, []);
    for (const clue of clues) {
      map.get(clue.dimensionKey)!.push(clue);
    }
    return map;
  }, [clues]);

  const totalCits = claim.citations?.length ?? 0;

  return (
    <div className="rqc">
      <button
        type="button"
        className="rqc-toggle"
        onClick={() => setCollapsed((v) => !v)}
        aria-expanded={!collapsed}
      >
        <span className="rqc-toggle-mark" aria-hidden="true">
          {collapsed ? '▶' : '▼'}
        </span>
        研究质量核读单
        <span className="rqc-toggle-hint muted small">
          （基于 {totalCits} 条逐字引文的设计要素线索；<em>不</em>用期刊分区/影响因子判真假）
        </span>
      </button>

      {!collapsed && (
        <div className="rqc-body">
          <div className="rqc-dimensions">
            {DIMENSIONS.map((dim) => {
              const items = byDimension.get(dim.key) ?? [];
              return (
                <section key={dim.key} className="rqc-dim">
                  <header>
                    <b>{dim.label}</b>
                    <small className="muted"> — {dim.hint}</small>
                  </header>
                  {items.length === 0 ? (
                    <p className="rqc-none muted">本次引文未提及</p>
                  ) : (
                    <ul className="rqc-clues">
                      {items.map((clue, idx) => (
                        <li key={idx} className="rqc-clue">
                          <blockquote>{clue.snippet}</blockquote>
                          <div className="rqc-clue-meta muted small">
                            论文 #{clue.citation.paperId} · P{clue.citation.pageNumber}
                            <span className="rqc-kw-tag">命中关键词：{clue.keyword}</span>
                            <button
                              type="button"
                              className="btn-ghost-sm"
                              onClick={() =>
                                onJumpToEvidence({
                                  ...claim,
                                  // App.tsx 的 handler 固定取 citations[0]，塞单元素数组即可精准跳到这条线索对应的论文/页码
                                  citations: [clue.citation],
                                })
                              }
                              title="跳到此线索的原文页核验"
                            >
                              回原文
                            </button>
                          </div>
                        </li>
                      ))}
                    </ul>
                  )}
                </section>
              );
            })}
          </div>

          <div className="rqc-note">
            <label htmlFor={`rqc-note-${claim.id}`}>复核备注</label>
            <textarea
              id={`rqc-note-${claim.id}`}
              rows={3}
              placeholder="此处记录您对本条结论研究设计的复核意见，自动保存……"
              value={note}
              onChange={(e) => setNote(e.target.value)}
            />
          </div>
        </div>
      )}
    </div>
  );
}