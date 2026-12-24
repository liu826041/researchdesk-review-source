import { useRef, useState } from 'react';
import type { Paper, Project } from '../types';

type Props = {
  projects: Project[];
  currentProjectId: number | null;
  papers: Paper[];
  loading: boolean;
  onSelectProject: (id: number) => void;
  onCreateProject: (name: string, description?: string) => Promise<void>;
  onUploadPdf: (file: File) => Promise<void>;
  onPickPaper: (paper: Paper) => void;
  pickedPaperIds: number[];
  onTogglePick: (id: number) => void;
};

export function LibraryPanel({
  projects,
  currentProjectId,
  papers,
  loading,
  onSelectProject,
  onCreateProject,
  onUploadPdf,
  onPickPaper,
  pickedPaperIds,
  onTogglePick,
}: Props) {
  const fileRef = useRef<HTMLInputElement>(null);
  const [showCreate, setShowCreate] = useState(false);
  const [newName, setNewName] = useState('');
  const [newDesc, setNewDesc] = useState('');

  async function submitCreate() {
    if (!newName.trim()) return;
    await onCreateProject(newName.trim(), newDesc.trim() || undefined);
    setNewName('');
    setNewDesc('');
    setShowCreate(false);
  }

  return (
    <section className="panel panel-left">
      <header className="panel-head">
        <h4>项目 / 文献库</h4>
        <button className="btn-ghost" onClick={() => setShowCreate((v) => !v)}>
          + 新建
        </button>
      </header>

      {showCreate && (
        <div className="panel-create">
          <input
            placeholder="项目名称"
            value={newName}
            onChange={(e) => setNewName(e.target.value)}
          />
          <input
            placeholder="描述（可选）"
            value={newDesc}
            onChange={(e) => setNewDesc(e.target.value)}
          />
          <div className="panel-create-actions">
            <button className="btn-primary" onClick={() => void submitCreate()}>
              创建
            </button>
            <button className="btn-ghost" onClick={() => setShowCreate(false)}>
              取消
            </button>
          </div>
        </div>
      )}

      <div className="proj-list">
        {projects.map((p) => (
          <button
            key={p.id}
            className={`proj-item${p.id === currentProjectId ? ' is-active' : ''}`}
            onClick={() => onSelectProject(p.id)}
          >
            <b>{p.name}</b>
            {p.description ? <small>{p.description}</small> : null}
          </button>
        ))}
        {projects.length === 0 && <p className="muted">还没有项目。</p>}
      </div>

      <div className="panel-section">
        <div className="section-head">
          <h5>文献（{papers.length}）</h5>
          <input
            ref={fileRef}
            type="file"
            accept="application/pdf"
            hidden
            onChange={(e) => {
              const f = e.target.files?.[0];
              if (f) void onUploadPdf(f);
              e.target.value = '';
            }}
          />
          <button
            className="btn-primary-sm"
            disabled={!currentProjectId}
            onClick={() => fileRef.current?.click()}
          >
            上传 PDF
          </button>
        </div>

        {loading && <p className="muted">加载中…</p>}

        <ul className="paper-list">
          {papers.map((paper) => (
            <li key={paper.id} className="paper-item">
              <input
                type="checkbox"
                checked={pickedPaperIds.includes(paper.id)}
                onChange={() => onTogglePick(paper.id)}
                aria-label={`选择 ${paper.title}`}
              />
              <button
                type="button"
                className="paper-meta-btn"
                aria-label={`选择文献 ${paper.title}`}
                onClick={() => onPickPaper(paper)}
              >
                <b>{paper.title}</b>
                <small>
                  {paper.authors ? `${paper.authors} · ` : ''}
                  {paper.year ? `${paper.year} · ` : ''}
                  {paper.pageCount} 页
                </small>
              </button>
            </li>
          ))}
          {!loading && papers.length === 0 && (
            <p className="muted">该项目下尚无文献。上传 PDF 或使用「一键生成演示数据」。</p>
          )}
        </ul>
      </div>
    </section>
  );
}