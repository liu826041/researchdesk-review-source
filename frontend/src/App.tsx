/**
 * 研迹 ResearchDesk 主工作台。三栏 + 顶部运行模式 + 小迹。
 */
import { useCallback, useEffect, useRef, useState } from 'react';
import { LibraryPanel } from './components/LibraryPanel';
import { ReaderPanel } from './components/ReaderPanel';
import { EvidencePanel } from './components/EvidencePanel';
import { Bm25SearchPanel } from './components/Bm25SearchPanel';
import { CopilotDialog } from './components/CopilotDialog';
import { TranslationDesk } from './components/TranslationDesk';
import { VirtualUserView } from './components/VirtualUserView';
import './virtual-users.css';
import { XiaoJi } from './components/XiaoJi';
import {
  ApiError,
  agentsApi,
  demoApi,
  papersApi,
  projectsApi,
} from './api';
import type {
  AgentsStatus,
  Claim,
  ComparisonResult,
  CopilotParsedTask,
  Paper,
  Project,
  ReadingTask,
  TaskView,
} from './types';

function useToast() {
  const [msg, setMsg] = useState<string | null>(null);
  useEffect(() => {
    if (!msg) return;
    const id = window.setTimeout(() => setMsg(null), 3500);
    return () => window.clearTimeout(id);
  }, [msg]);
  const show = useCallback((text: string) => setMsg(text), []);
  return { msg, show };
}

export default function App() {
  const [translationRequest, setTranslationRequest] = useState<{ paper: Paper | null; page: number } | null>(null);
  const [translationView, setTranslationView] = useState(window.location.hash === '#translate');
  const [mobileTab, setMobileTab] = useState("library");
  const [showVirtualUsers, setShowVirtualUsers] = useState(false);
  const [projects, setProjects] = useState<Project[]>([]);
  const [currentProjectId, setCurrentProjectId] = useState<number | null>(null);
  const [papers, setPapers] = useState<Paper[]>([]);
  const [pickedPaper, setPickedPaper] = useState<Paper | null>(null);
  const [pickedPaperIds, setPickedPaperIds] = useState<number[]>([]);

  const [tasks, setTasks] = useState<ReadingTask[]>([]);
  const [currentTask, setCurrentTask] = useState<ReadingTask | null>(null);
  const [claims, setClaims] = useState<Claim[]>([]);
  const [runs, setRuns] = useState<TaskView['runs']>([]);
  const [comparison, setComparison] = useState<ComparisonResult | null>(null);

  const [status, setStatus] = useState<AgentsStatus | null>(null);
  const [copilotOpen, setCopilotOpen] = useState(false);
  const [loading, setLoading] = useState(false);
  const [evidenceHighlight, setEvidenceHighlight] = useState<{
    paperId: number;
    pageNumber: number;
    quote: string;
    claim?: Claim | null;
  } | null>(null);

  const { msg, show } = useToast();

  const loadProjects = useCallback(async () => {
    try {
      const ps = await projectsApi.list();
      setProjects(ps);
      if (ps.length > 0 && currentProjectId == null) {
        setCurrentProjectId(ps[0]!.id);
      }
    } catch (e) {
      show(`加载项目失败：${(e as Error).message}`);
    }
  }, [currentProjectId, show]);

  // 项目 epoch：每次切换项目递增，所有异步请求发起时捕获，
  // 响应回来时若 epoch 已变，说明用户已切到别的项目，丢弃结果。
  const projectEpochRef = useRef(0);
  const loadPapersReqIdRef = useRef(0);
  const loadTasksReqIdRef = useRef(0);
  const pickTaskReqIdRef = useRef(0);
  const copilotReqIdRef = useRef(0);

  const loadPapers = useCallback(async (projectId: number) => {
    const epoch = projectEpochRef.current;
    const reqId = ++loadPapersReqIdRef.current;
    setLoading(true);
    try {
      const ps = await papersApi.list(projectId);
      if (epoch !== projectEpochRef.current) return;
      if (reqId !== loadPapersReqIdRef.current) return;
      setPapers(ps);
      setPickedPaperIds([]);
    } catch (e) {
      if (epoch !== projectEpochRef.current) return;
      if (reqId !== loadPapersReqIdRef.current) return;
      show(`加载文献失败：${(e as Error).message}`);
    } finally {
      if (epoch === projectEpochRef.current) {
        setLoading(false);
      }
    }
  }, [show]);

  const loadTasks = useCallback(async () => {
    const epoch = projectEpochRef.current;
    const reqId = ++loadTasksReqIdRef.current;
    if (!currentProjectId) {
      setTasks([]);
      return;
    }
    try {
      const list = await agentsApi.listTasks(currentProjectId);
      // 跨项目隔离：epoch 已变，丢弃旧项目响应
      if (epoch !== projectEpochRef.current) return;
      // 同项目乱序：只采纳最新一次请求
      if (reqId !== loadTasksReqIdRef.current) return;
      setTasks(list);
    } catch (e) {
      if (epoch !== projectEpochRef.current) return;
      if (reqId !== loadTasksReqIdRef.current) return;
      show(`加载任务失败：${(e as Error).message}`);
    }
  }, [currentProjectId, show]);

  async function refreshStatus() {
    try {
      const s = await agentsApi.status();
      setStatus(s);
    } catch (e) {
      show(`查询模式失败：${(e as Error).message}`);
    }
  }

  useEffect(() => {
    void loadProjects();
    void refreshStatus();
  }, [loadProjects]);

  useEffect(() => {
    // 每次 currentProjectId 变化，epoch 递增 → 此前所有在途请求即使晚到也会被丢弃
    projectEpochRef.current++;
    if (currentProjectId != null) {
      void loadPapers(currentProjectId);
      // 切换项目时立即清空旧项目 UI 状态
      setPapers([]);
      setPickedPaper(null);
      setPickedPaperIds([]);
      setTasks([]);
      setCurrentTask(null);
      setClaims([]);
      setRuns([]);
      setComparison(null);
      setEvidenceHighlight(null);
    } else {
      setPapers([]);
      setPickedPaper(null);
      setPickedPaperIds([]);
      setTasks([]);
      setCurrentTask(null);
      setClaims([]);
      setRuns([]);
      setComparison(null);
      setEvidenceHighlight(null);
    }
  }, [currentProjectId, loadPapers]);

  useEffect(() => {
    void loadTasks();
  }, [loadTasks]);

  async function handleCreateProject(name: string, description?: string) {
    try {
      const p = await projectsApi.create(name, description);
      setProjects((prev) => [...prev, p]);
      setCurrentProjectId(p.id);
      show(`项目「${p.name}」已创建`);
    } catch (e) {
      show(`创建项目失败：${(e as Error).message}`);
    }
  }

  async function handleUploadPdf(file: File) {
    if (!currentProjectId) {
      show('请先选择或创建一个项目');
      return;
    }
    try {
      const p = await papersApi.upload(currentProjectId, file);
      setPapers((prev) => [...prev, p]);
      show(`已上传「${p.title}」(${p.pageCount} 页)`);
    } catch (e) {
      show(`上传失败：${(e as Error).message}`);
    }
  }

  async function handleSeed() {
    try {
      const r = await demoApi.seed();
      setProjects((prev) => {
        if (prev.some((p) => p.id === r.projectId)) return prev;
        return [...prev, { id: r.projectId, name: '合成演示项目', description: '一键生成' }];
      });
      setCurrentProjectId(r.projectId);
      show(r.message);
    } catch (e) {
      show(`一键生成失败：${(e as Error).message}`);
    }
  }

  async function handlePickTask(id: number) {
    const epoch = projectEpochRef.current;
    const reqId = ++pickTaskReqIdRef.current;
    try {
      const view = await agentsApi.getTask(id);
      // 跨项目隔离：点击 A 项目任务后切到 B，A 的响应晚到必须丢弃
      if (epoch !== projectEpochRef.current) return;
      // 同项目连续点击多条任务：只采纳最后一次
      if (reqId !== pickTaskReqIdRef.current) return;
      setEvidenceHighlight(null);
      setPickedPaper(null);
      setCurrentTask(view.task);
      setClaims(view.claims);
      setRuns(view.runs);
      setTasks((prev) => {
        if (prev.some((t) => t.id === view.task.id)) {
          return prev.map((t) => (t.id === view.task.id ? view.task : t));
        }
        return [...prev, view.task];
      });
    } catch (e) {
      if (epoch !== projectEpochRef.current) return;
      if (reqId !== pickTaskReqIdRef.current) return;
      show(`读取任务失败：${(e as Error).message}`);
    }
  }

  async function handleCompare() {
    if (!currentProjectId) return;
    try {
      const c = await agentsApi.compareByProject(currentProjectId);
      setComparison(c);
      show(`比较完成：${c.groupCount} 组 / ${c.claimCount} 条 claim`);
    } catch (e) {
      show(`比较失败：${(e as Error).message}`);
    }
  }

  async function handleExport(taskId: number, format: 'json' | 'csv' | 'md') {
    try {
      const url = agentsApi.exportUrl(taskId, format);
      const res = await fetch(url);
      if (!res.ok) throw new ApiError(`HTTP ${res.status}`, res.status);
      const blob = await res.blob();
      const a = document.createElement('a');
      a.href = URL.createObjectURL(blob);
      a.download = `task-${taskId}.${format}`;
      a.click();
      URL.revokeObjectURL(a.href);
    } catch (e) {
      show(`导出失败：${(e as Error).message}`);
    }
  }

  async function handleCopilotSubmit(payload: {
    question: string;
    intent: CopilotParsedTask['intent'];
    selectedPaperIds: number[];
    population?: string | null | undefined;
    dimensions?: string[] | undefined;
    format?: CopilotParsedTask['format'] | undefined;
  }) {
    const epoch = projectEpochRef.current;
    const reqId = ++copilotReqIdRef.current;
    // 文档要求：字段校验 + 项目归属校验；无 key 用本地规则，这里显式限制 tools 只有启动任务
    if (!currentProjectId) {
      show('必须先选项目');
      return;
    }
    // 发起前二次检查：如果用户在点击提交后立刻切了项目，拒绝写入新项目
    if (epoch !== projectEpochRef.current) {
      show('项目已切换，请在当前项目下重新创建');
      return;
    }
    // 项目归属校验：选中的论文都必须属于当前项目
    const bad = payload.selectedPaperIds.filter(
      (id) => !papers.some((p) => p.id === id && p.projectId === currentProjectId),
    );
    if (bad.length > 0) {
      show(`论文 ${bad.join(', ')} 不属于当前项目，拒绝提交`);
      return;
    }
    try {
      const view = await agentsApi.createTask(currentProjectId, payload.question, {
        selectedPaperIds: payload.selectedPaperIds,
        population: payload.population ?? null,
        dimensions: payload.dimensions ?? null,
        format: payload.format ?? null,
      });
      // 响应回来时再次检查：切了项目就丢弃
      if (epoch !== projectEpochRef.current) return;
      // 同项目快速连点两次提交：只采纳最后一次
      if (reqId !== copilotReqIdRef.current) return;
      setEvidenceHighlight(null);
      setPickedPaper(null);
      setCurrentTask(view.task);
      setClaims(view.claims);
      setRuns(view.runs);
      setTasks((prev) => {
        // 去重：防止并发轮询/重建导致的重复条目
        const without = prev.filter((t) => t.id !== view.task.id);
        return [view.task, ...without];
      });
      show(`已创建任务 #${view.task.id}：${view.task.status}`);
    } catch (e) {
      if (epoch !== projectEpochRef.current) return;
      if (reqId !== copilotReqIdRef.current) return;
      show(`创建任务失败：${(e as Error).message}`);
    }
  }

  return (
    <div className="app-root">
      <nav className="topbar">
        <div className="brand">
          <XiaoJi size={36} />
          <div>
            <b>研迹 ResearchDesk</b>
            <small>医学循证知识引擎 · 文献索引与研究对照</small>
          </div>
        </div>
        <div className="top-actions">
          {status && (
            <span className={`mode-pill ${status.llmConfigured ? 'is-llm' : 'is-local'}`}>
              运行模式：{status.llmConfigured ? 'LLM' : '本地检索'}
            </span>
          )}
          {currentProjectId != null && (
            <span className="muted">
              当前项目：
              {projects.find((p) => p.id === currentProjectId)?.name ?? '—'}
            </span>
          )}
          <button
            className="btn-primary"
            aria-pressed={translationView}
            onClick={() => {
              setShowVirtualUsers(false);
              setTranslationRequest(null);
              setTranslationView(!translationView);
            }}
          >
            {translationView ? '返回工作台' : '医学文献翻译'}
          </button>
          <button
            className="btn-ghost"
            aria-pressed={showVirtualUsers}
            onClick={() => setShowVirtualUsers(!showVirtualUsers)}
          >
            {showVirtualUsers ? '返回阅读工作台' : '虚拟用户测试'}
          </button>
          <button className="btn-ghost" onClick={() => void handleSeed()}>
            一键生成演示数据
          </button>
          <button className="btn-ghost" onClick={() => void handleCompare()} disabled={!currentProjectId}>
            刷新跨文献比较
          </button>
          <button className="btn-primary" onClick={() => setCopilotOpen(true)}>
            新建任务（小迹）
          </button>
        </div>
      </nav>

      {translationView && !showVirtualUsers && (
        <TranslationDesk
          request={translationRequest}
          projectId={currentProjectId}
          papers={papers}
          onLibraryChange={async (id) => {
            setProjects(await projectsApi.list());
            setCurrentProjectId(id);
            setPapers(await papersApi.list(id));
          }}
        />
      )}
      {showVirtualUsers && <VirtualUserView llmConfigured={!!status?.llmConfigured} />}
      {!translationView && !showVirtualUsers && <nav className="mobile-nav" aria-label="阅读视图">
        {Object.entries({library:"文献",result:"结果",source:"原文"}).map(([id,label]) =>
          <button key={id} aria-pressed={mobileTab === id} onClick={() => setMobileTab(id)}>{label}</button>)}
      </nav>}
      <main data-view={mobileTab} className="workspace" style={translationView || showVirtualUsers ? { display: "none" } : undefined}>
        <LibraryPanel
          projects={projects}
          currentProjectId={currentProjectId}
          papers={papers}
          loading={loading}
          onSelectProject={setCurrentProjectId}
          onCreateProject={handleCreateProject}
          onUploadPdf={handleUploadPdf}
          onPickPaper={setPickedPaper}
          pickedPaperIds={pickedPaperIds}
          onTogglePick={(id) =>
            setPickedPaperIds((prev) =>
              prev.includes(id) ? prev.filter((x) => x !== id) : [...prev, id],
            )
          }
        />
        <ReaderPanel
          tasks={tasks}
          currentTask={currentTask}
          claims={claims}
          runs={runs}
          comparison={comparison}
          loading={loading}
          papers={papers}
          currentProjectId={currentProjectId}
          onPickTask={(id) => void handlePickTask(id)}
          onExport={handleExport}
          onJumpToEvidence={(jump) => {
            if (jump.paperId != null && jump.pageNumber != null) {
              setMobileTab("source");
              setEvidenceHighlight({
                paperId: jump.paperId,
                pageNumber: jump.pageNumber,
                quote: jump.snippet ?? '',
                claim: claims.find((c) => c.id === jump.claimId) ?? null,
              });
            }
          }}
        />
        <Bm25SearchPanel key={String(currentProjectId) + ': ' + pickedPaperIds.join(',')}
          projectId={currentProjectId}
          papers={papers}
          pickedPaperIds={pickedPaperIds}
          onLocate={(t) => {
            setMobileTab("source");
            setEvidenceHighlight({
              paperId: t.paperId,
              pageNumber: t.pageNumber,
              quote: t.quote,
              claim: null,
            });
          }}
        />
        <EvidencePanel
          papers={papers}
          pickedPaper={pickedPaper}
          onPickPaper={setPickedPaper}
          highlight={evidenceHighlight}
        />
      </main>

      {msg && (
        <div className="toast" role="status">
          {msg}
        </div>
      )}

      {copilotOpen && (
        <CopilotDialog
          onTranslate={(paper, page) => {
            setTranslationRequest({ paper, page });
            setShowVirtualUsers(false);
            setTranslationView(true);
          }}
          open={copilotOpen}
          onClose={() => setCopilotOpen(false)}
          availablePapers={papers}
          currentProjectId={currentProjectId}
          llmConfigured={!!status?.llmConfigured}
          onSubmit={(p) => {
            setMobileTab('result');
            return handleCopilotSubmit(p);
          }}
        />
      )}
    </div>
  );
}
