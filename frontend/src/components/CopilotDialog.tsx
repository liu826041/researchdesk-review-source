/**
 * 小迹 对话框。
 * - 弹出浮层、可 ESC 关闭、Enter 发送、Shift+Enter 换行
 * - 输入后实时给出字段建议（本地规则 / 真实模型）
 * - 所有可编辑字段都显示「来自哪句话」，用户可改条件再点「开始阅读」
 */
import { useEffect, useMemo, useRef, useState } from 'react';
import { XiaoJi } from './XiaoJi';
import { copilotApi, parseCopilotMessage } from '../api';
import type { CopilotParsedTask, Paper } from '../types';

type Props = {
  onTranslate: (paper: Paper | null, page: number) => void;
  open: boolean;
  onClose: () => void;
  availablePapers: Paper[];
  currentProjectId: number | null;
  llmConfigured: boolean;
  onSubmit: (payload: {
    question: string;
    intent: CopilotParsedTask['intent'];
    selectedPaperIds: number[];
    population?: string | null | undefined;
    dimensions?: string[] | undefined;
    format?: CopilotParsedTask['format'] | undefined;
  }) => Promise<void> | void;
};

const INTENT_LABELS: Record<CopilotParsedTask['intent'], string> = {
  compare: '对比多篇',
  search: '检索',
  verify: '引文核验',
  extract: '信息提取',
};

function sourceHints(text: string): Record<string, string> {
  const hints: Record<string, string> = {};
  const trimmed = text.trim();
  const find = (pat: RegExp, key: string) => {
    const m = trimmed.match(pat);
    if (m) hints[key] = m[0]!;
  };
  find(/(成人|儿童|老年|青少年|孕妇|婴儿|健康人|患者)/, '研究人群');
  find(/(随访[时间期]?|样本量|例数|主要终点|风险比?|RR|OR|HR)/, '维度');
  find(/(表格|叙述文本|都)/, '输出格式');
  find(/(这两|这三|两篇|三篇|)/, '选中文献');
  return hints;
}

export function CopilotDialog({
  onTranslate,
  open,
  onClose,
  availablePapers,
  currentProjectId,
  llmConfigured,
  onSubmit,
}: Props) {
  const [messages, setMessages] = useState<Array<{ role: 'user' | 'assistant'; text: string }>>([
    {
      role: 'assistant',
      text:
        llmConfigured
          ? '你好，我是小迹。可以直接说你的任务，我帮你拆解并自动填表。'
          : '你好，我是小迹（本地规则模式）。告诉我你的任务，我会用显式规则给你建议字段，确认后再执行。',
    },
  ]);
  const [translation, setTranslation] = useState<{ paperId: number; page: number } | null>(null);
  const [draft, setDraft] = useState('');
  const [parsed, setParsed] = useState<CopilotParsedTask | null>(null);
  const [submitting, setSubmitting] = useState(false);
  const [sendingParsing, setSendingParsing] = useState(false);
  const textareaRef = useRef<HTMLTextAreaElement>(null);

  useEffect(() => {
    if (open) {
      textareaRef.current?.focus();
    }
  }, [open]);

  useEffect(() => {
    const h = (e: KeyboardEvent) => {
      if (!open) return;
      if (e.key === 'Escape') onClose();
    };
    window.addEventListener('keydown', h);
    return () => window.removeEventListener('keydown', h);
  }, [open, onClose]);

  const hints = useMemo(
    () => (parsed && parsed.question ? sourceHints(parsed.question) : {}),
    [parsed],
  );

  const missingOk =
    !parsed ||
    (parsed.selectedPaperIds.length > 0 && !parsed.missingPapers?.length) ||
    availablePapers.length > 0;

  async function handleSend() {
    if (!draft.trim() || sendingParsing) return;
    setSendingParsing(true);
    const userText = draft;
    setDraft('');
    setMessages((m) => [...m, { role: 'user', text: userText }]);

    if (/翻译|译成中文|译为中文|翻成中文|translate/i.test(userText)) {
      const named = availablePapers.find(p => userText.toLowerCase().includes(p.title.toLowerCase()));
      const only = availablePapers.length === 1 ? availablePapers[0] : undefined;
      const page = Number(userText.match(/第\s*(\d+)\s*页/)?.[1] ?? 1);
      setTranslation({ paperId: named?.id ?? only?.id ?? 0, page });
      setParsed(null);
      setMessages(m => [...m, { role: 'assistant', text: '请确认论文和物理页。我会调出原文，并把这一页译成中文。' }]);
      setSendingParsing(false);
      return;
    }
    setTranslation(null);
    let next: CopilotParsedTask | null = null;
    let mode = llmConfigured ? 'llm' : 'local';
    let errText = '';

    if (currentProjectId) {
      try {
        const res = await copilotApi.createDraft(currentProjectId, {
          message: userText,
          ...(parsed ? { existingDraft: JSON.stringify(parsed) } : {}),
          ...(parsed?.selectedPaperIds ? { selectedPaperIds: parsed.selectedPaperIds } : {}),
        });
        if (res.status !== 'ok' && res.error) errText = res.error;
        if (res.patch) {
          const p = res.patch;
          const population = p.population !== undefined
            ? p.population
            : parsed?.population;
          const format = (p.format as CopilotParsedTask['format']) !== undefined
            ? (p.format as CopilotParsedTask['format'])
            : parsed?.format;
          const dimensions = p.dimensions !== undefined ? p.dimensions : parsed?.dimensions;
          const missingPapers = p.missingPapers !== undefined ? p.missingPapers : parsed?.missingPapers;
          next = {
            projectId: currentProjectId,
            question: p.question ?? (parsed?.question ?? userText),
            ...(population !== undefined ? { population } : {}),
            ...(format !== undefined ? { format } : {}),
            ...(dimensions !== undefined ? { dimensions } : {}),
            ...(missingPapers !== undefined ? { missingPapers } : {}),
            selectedPaperIds:
              p.selectedPaperIds && p.selectedPaperIds.length > 0
                ? p.selectedPaperIds
                : parsed?.selectedPaperIds ?? [],
            intent: (res.intent as CopilotParsedTask['intent']) ?? parsed?.intent ?? 'search',
          };
          mode = res.mode;
        }
      } catch (e) {
        errText = String(e);
      }
    }

    if (!next) {
      next = parseCopilotMessage(userText, availablePapers, currentProjectId);
      mode = currentProjectId ? 'local-fallback' : 'local';
    }
    setParsed(next);

    const assistText =
      `${errText ? '⚠️ ' + errText + '。' : ''}已识别（${mode}）：` +
      `意图=${INTENT_LABELS[next.intent]}，选中 ${next.selectedPaperIds.length} 篇文献。` +
      `${next.missingPapers?.length ? `缺失：${next.missingPapers.join('、')}。` : ''} ` +
      `${next.population ? `人群=${next.population}。` : ''}` +
      `请确认后点「开始阅读」。`;
    setMessages((m) => [...m, { role: 'assistant', text: assistText }]);
    setSendingParsing(false);
  }

  async function handleSubmit() {
    if (!parsed) return;
    setSubmitting(true);
    try {
      await onSubmit({
        question: parsed.question,
        intent: parsed.intent,
        selectedPaperIds: parsed.selectedPaperIds,
        population: parsed.population,
        dimensions: parsed.dimensions,
        format: parsed.format,
      });
      onClose();
    } finally {
      setSubmitting(false);
    }
  }

  function togglePaper(id: number) {
    if (!parsed) return;
    const ids = parsed.selectedPaperIds.includes(id)
      ? parsed.selectedPaperIds.filter((x) => x !== id)
      : [...parsed.selectedPaperIds, id];
    setParsed({ ...parsed, selectedPaperIds: ids });
  }

  if (!open) return null;

  return (
    <div className="cx-mask" onClick={onClose} role="dialog" aria-modal="true">
      <div className="cx-panel" onClick={(e) => e.stopPropagation()}>
        <header className="cx-head">
          <XiaoJi size={56} state={parsed ? 'speaking' : 'thinking'} />
          <div className="cx-title">
            <h3>小迹 · 阅读助理</h3>
            <span className={`cx-mode${llmConfigured ? ' is-llm' : ' is-local'}`}>
              {llmConfigured ? 'LLM 已配置' : '本地规则模式'}
            </span>
          </div>
          <button className="btn-ghost" onClick={onClose} aria-label="关闭">
            ✕
          </button>
        </header>

        <section className="cx-log">
          {messages.map((m, i) => (
            <div key={i} className={`cx-msg cx-msg-${m.role}`}>
              {m.role === 'assistant' && <XiaoJi size={28} />}
              <p>{m.text}</p>
            </div>
          ))}
        </section>

        {translation && <section className="cx-form">
          <h4>逐页翻译 · 外文 → 中文</h4>
          <label>论文 <select value={translation.paperId} onChange={e=>setTranslation({...translation,paperId:Number(e.target.value)})}>
            <option value={0}>上传自己的 PDF</option>
            {availablePapers.map(p=><option key={p.id} value={p.id}>{p.title}</option>)}
          </select></label>
          <label>物理页 <input type="number" min={1} value={translation.page} onChange={e=>setTranslation({...translation,page:Number(e.target.value)})}/></label>
          <button className="btn-primary" disabled={!Number.isInteger(translation.page)||translation.page<1||translation.page>(availablePapers.find(p=>p.id===translation.paperId)?.pageCount??Infinity)} onClick={()=>{
            onTranslate(availablePapers.find(p=>p.id===translation.paperId)??null,translation.page); onClose();
          }}>{translation.paperId ? '确认并翻译' : '选择要翻译的 PDF'}</button>
        </section>}
        {parsed && (
          <section className="cx-form">
            <div className="cx-row">
              <label>阅读问题</label>
              <textarea
                rows={2}
                value={parsed.question}
                onChange={(e) => setParsed({ ...parsed, question: e.target.value })}
              />
              <small>「{hints['研究人群'] ?? hints['维度'] ?? '问题描述'}」</small>
            </div>
            <div className="cx-grid">
              <div>
                <label>意图</label>
                <select
                  value={parsed.intent}
                  onChange={(e) =>
                    setParsed({ ...parsed, intent: e.target.value as CopilotParsedTask['intent'] })
                  }
                >
                  {Object.entries(INTENT_LABELS).map(([k, v]) => (
                    <option key={k} value={k}>
                      {v}
                    </option>
                  ))}
                </select>
              </div>
              <div>
                <label>研究人群</label>
                <input
                  value={parsed.population ?? ''}
                  placeholder="可选"
                  onChange={(e) => setParsed({ ...parsed, population: e.target.value || null })}
                />
              </div>
              <div>
                <label>输出格式</label>
                <select
                  value={parsed.format ?? 'table'}
                  onChange={(e) =>
                    setParsed({
                      ...parsed,
                      format: e.target.value as NonNullable<CopilotParsedTask['format']>,
                    })
                  }
                >
                  <option value="table">表格</option>
                  <option value="narrative">叙述文本</option>
                  <option value="both">都要</option>
                </select>
              </div>
              <div>
                <label>比较维度</label>
                <input
                  value={(parsed.dimensions ?? []).join('，')}
                  onChange={(e) =>
                    setParsed({
                      ...parsed,
                      dimensions: e.target.value
                        .split(/[，,、]/)
                        .map((s) => s.trim())
                        .filter(Boolean),
                    })
                  }
                />
              </div>
            </div>

            <div className="cx-pick">
              <label>选中文献（可改）</label>
              {availablePapers.length === 0 ? (
                <p className="cx-warn">当前项目下还没有文献。请先上传 PDF，或点击「一键生成演示数据」。</p>
              ) : (
                <ul>
                  {availablePapers.map((p) => (
                    <li key={p.id}>
                      <label>
                        <input
                          type="checkbox"
                          checked={parsed.selectedPaperIds.includes(p.id)}
                          onChange={() => togglePaper(p.id)}
                        />
                        <span>
                          <b>{p.title}</b>
                          {p.year ? ` · ${p.year}` : ''} · {p.pageCount} 页
                        </span>
                      </label>
                    </li>
                  ))}
                </ul>
              )}
            </div>

            {parsed.missingPapers && parsed.missingPapers.length > 0 && (
              <p className="cx-missing">
                检测到疑似缺失文献：{parsed.missingPapers.join('、')}。我不会假装已上传，请在项目中上传后再继续。
              </p>
            )}
          </section>
        )}

        <footer className="cx-input">
          <textarea
            ref={textareaRef}
            rows={2}
            placeholder="例如：把这篇论文第 2 页翻译成中文。"
            value={draft}
            onChange={(e) => setDraft(e.target.value)}
            onKeyDown={(e) => {
              if (e.key === 'Enter' && !e.shiftKey) {
                e.preventDefault();
                void handleSend();
              }
            }}
          />
          <div className="cx-actions">
            <button className="btn-primary" onClick={() => void handleSend()} disabled={!draft.trim()}>
              解析 ↵
            </button>
            <button
              className="btn-success"
              disabled={!parsed || !missingOk || submitting}
              onClick={() => void handleSubmit()}
            >
              {submitting ? '提交中…' : '开始阅读'}
            </button>
          </div>
        </footer>
      </div>
    </div>
  );
}