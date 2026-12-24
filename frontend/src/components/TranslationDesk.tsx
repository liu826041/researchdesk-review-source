import { useEffect, useRef, useState } from 'react';
import { demoApi, papersApi, projectsApi, translationApi } from '../api';
import type { Paper } from '../types';

type Props = {
  projectId: number | null;
  papers: Paper[];
  request?: { paper: Paper | null; page: number } | null;
  onLibraryChange: (id: number) => Promise<void>;
};

const EXAMPLES = [
  ['肿瘤免疫', 'TUMOR_IMMUNOLOGY'],
  ['食管癌', 'ESOPHAGEAL'],
  ['乳腺癌', 'BREAST'],
  ['肺癌', 'LUNG'],
] as const;

export function TranslationDesk({ projectId, papers, request, onLibraryChange }: Props) {
  const [paper, setPaper] = useState<Paper | null>(null);
  const [page, setPage] = useState(1);
  const [original, setOriginal] = useState('');
  const [translation, setTranslation] = useState('');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const [view, setView] = useState<'both' | 'original' | 'chinese'>('both');
  const picker = useRef<HTMLInputElement>(null);

  async function load(resolve: () => Promise<Paper>, targetPage = 1) {
    setBusy(true);
    setError('');
    setOriginal('');
    setTranslation('');
    try {
      const selected = await resolve();
      if (targetPage > selected.pageCount) {
        throw new Error(`页码超出论文范围，共 ${selected.pageCount} 页。`);
      }
      setPaper(selected);
      setPage(targetPage);
      setOriginal((await papersApi.getPage(selected.id, targetPage)).text);
      const response = await translationApi.translatePage(selected.id, targetPage);
      setTranslation(response.zh || '本页暂无译文');
    } catch (e) {
      setError(e instanceof Error ? e.message : '读取失败，请重试');
    } finally {
      setBusy(false);
    }
  }

  const started = useRef<Props['request']>(null);
  useEffect(() => {
    if (!request || started.current === request) return;
    started.current = request;
    if (request.paper) {
      const target = request.paper;
      void load(async () => target, request.page);
    }
  }, [request]);

  async function example(key: string) {
    const existing = papers.find(
      (p) => p.title.includes('SYNTHETIC_PAPER_') && p.title.includes(key),
    );
    if (existing) return existing;
    const demo = await demoApi.seed();
    const selected = (await papersApi.list(demo.projectId)).find((p) => p.title.includes(key));
    if (!selected) throw new Error('示例论文加载失败');
    await onLibraryChange(demo.projectId);
    return selected;
  }

  async function uploadAndRead(file: File) {
    const id = projectId ?? (await projectsApi.create('外文论文阅读')).id;
    const selected = await papersApi.upload(id, file);
    await onLibraryChange(id);
    return selected;
  }

  return (
    <section className="translation-desk" aria-label="医学文献翻译">
      <header className="reading-intro">
        <div>
          <h2>医学文献翻译</h2>
          <p>逐页读原文，对照中文译文核对数字、术语和研究结论。</p>
        </div>
      </header>

      <div className="reading-actions">
        <button className="btn-primary" disabled={busy} onClick={() => picker.current?.click()}>
          上传 PDF 并翻译
        </button>
        <input
          ref={picker}
          type="file"
          hidden
          accept=".pdf,application/pdf"
          onChange={(e) => {
            const file = e.target.files?.[0];
            e.target.value = '';
            if (!file) return;
            void load(() => uploadAndRead(file), request?.paper == null ? (request?.page ?? 1) : 1);
          }}
        />
        {papers.length > 0 && (
          <select
            aria-label="翻译文献库论文"
            disabled={busy}
            value=""
            onChange={(e) => {
              const p = papers.find((v) => v.id === Number(e.target.value));
              if (p) void load(async () => p);
            }}
          >
            <option value="">选择文献库中的论文</option>
            {papers.map((p) => (
              <option key={p.id} value={p.id}>
                {p.title}
              </option>
            ))}
          </select>
        )}
      </div>

      <div className="example-row">
        <b>合成教学示例</b>
        {EXAMPLES.map(([name, key]) => (
          <button
            className="btn-ghost"
            key={key}
            disabled={busy}
            onClick={() => void load(() => example(key))}
          >
            {name}
          </button>
        ))}
      </div>

      {busy && <p role="status">正在读取并翻译当前页…</p>}
      {error && <p role="alert">{error}</p>}

      {paper && (
        <>
          <h3>{paper.title}</h3>
          <div className="example-row">
            <button
              disabled={busy || page === 1}
              onClick={() => void load(async () => paper, page - 1)}
            >
              上一页
            </button>
            <span>
              物理页 {page} / {paper.pageCount}
            </span>
            <button
              disabled={busy || page >= paper.pageCount}
              onClick={() => void load(async () => paper, page + 1)}
            >
              下一页
            </button>
          </div>

          <details>
            <summary>怎样判断这项结果能否支持结论？</summary>
            <p>
              先核对研究对象、对照组和随访时间，再查看效应量及置信区间。区分研究报告的相关性与因果结论；翻译保留原文的否定和不确定语气。可在工作台打开「研究质量核读单」记录判断与出处。
            </p>
          </details>

          <div className="reading-switch" role="group" aria-label="阅读布局">
            {(
              [
                ['both', '双语对照'],
                ['original', '只读原文'],
                ['chinese', '只读译文'],
              ] as const
            ).map(([id, label]) => (
              <button key={id} aria-pressed={view === id} onClick={() => setView(id)}>
                {label}
              </button>
            ))}
          </div>

          <div className="translation-columns" data-layout={view}>
            <article hidden={view === 'chinese'}>
              <h3>外文原文</h3>
              <p>{original}</p>
            </article>
            <article hidden={view === 'original'}>
              <h3>中文译文</h3>
              <p>{translation}</p>
            </article>
          </div>
        </>
      )}
    </section>
  );
}
