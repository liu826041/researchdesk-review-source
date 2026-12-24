import { PipelinePanel } from './PipelinePanel';
import { MethodsPanel } from './MethodsPanel';
import { CorpusPanel } from './CorpusPanel';
import { WikiPanel } from './WikiPanel';
import { useEffect, useState } from 'react';
import type { AgentRun, Claim, ComparisonResult, Paper, ReadingTask } from '../types';
import { ResearchQualityChecklist } from './ResearchQualityChecklist';
import { CitationFormatter } from './CitationFormatter';
import { StatsReviewer, type StatsJump } from './StatsReviewer';

export type EvidenceJump = {
  paperId: number;
  pageNumber: number;
  snippet?: string;
  claimId?: number;
};

type TabId = 'methods' | 'corpus' | 'wiki' | 'tasks' | 'compare' | 'citation' | 'stats';

type Props = {
  tasks: ReadingTask[];
  currentTask: ReadingTask | null;
  claims: Claim[];
  runs: AgentRun[];
  comparison: ComparisonResult | null;
  loading: boolean;
  papers: Paper[];
  currentProjectId: number | null;
  onPickTask: (id: number) => void;
  onExport: (taskId: number, format: 'json' | 'csv' | 'md') => void;
  onJumpToEvidence: (jump: EvidenceJump) => void;
};

export function ReaderPanel({
  tasks,
  currentTask,
  claims,
  runs,
  comparison,
  loading,
  papers,
  currentProjectId,
  onPickTask,
  onExport,
  onJumpToEvidence,
}: Props) {
  const [tab, setTab] = useState<TabId>('corpus');
  
  useEffect(()=>{if(currentTask?.id)setTab('tasks')},[currentTask?.id]);
  const [polling, setPolling] = useState(false);

  useEffect(() => {
    if (!currentTask) return;
    if (currentTask.status !== 'running' && currentTask.status !== 'queued') return;
    setPolling(true);
    const id = window.setInterval(() => {
      onPickTask(currentTask.id);
    }, 1500);
    return () => {
      window.clearInterval(id);
      setPolling(false);
    };
  }, [currentTask?.id, currentTask?.status, onPickTask]);

  function handleStatsJump(j: StatsJump) {
    onJumpToEvidence({
      paperId: j.paperId,
      pageNumber: j.pageNumber,
      ...(j.snippet != null ? { snippet: j.snippet } : {}),
    });
  }

  return (
    <section className="panel panel-center">
      <header className="panel-head">
        <div className="tab-bar" role="tablist"><button role="tab" aria-selected={tab === 'corpus'} className={tab === 'corpus' ? 'tab-active' : ''} onClick={()=>setTab('corpus')}>全库循证</button>
          <button role="tab" aria-selected={tab === 'methods'} onClick={() => setTab('methods')}>研究方法对照</button>
          <button
            role="tab"
            aria-selected={tab === 'tasks'}
            className={tab === 'tasks' ? 'tab-active' : ''}
            onClick={() => setTab('tasks')}
          >
            阅读任务
          </button>
          <button
            role="tab"
            aria-selected={tab === 'compare'}
            className={tab === 'compare' ? 'tab-active' : ''}
            onClick={() => setTab('compare')}
          >
            跨文献比较
          </button>
          <button
            role="tab"
            aria-selected={tab === 'citation'}
            className={tab === 'citation' ? 'tab-active' : ''}
            onClick={() => setTab('citation')}
          >
            引文排版
          </button>
          <button
            role="tab"
            aria-selected={tab === 'stats'}
            className={tab === 'stats' ? 'tab-active' : ''}
            onClick={() => setTab('stats')}
          >
            统计结果
          </button>
          <button
            role="tab"
            aria-selected={tab === 'wiki'}
            className={tab === 'wiki' ? 'tab-active' : ''}
            onClick={() => setTab('wiki')}
          >
            文献 Wiki
          </button>
        </div>
        {polling && <span className="muted small">正在刷新…</span>}
      </header>

      {tab === 'corpus' && <CorpusPanel/>}
      {tab === 'methods' && currentProjectId != null && <PipelinePanel key={'pipeline-'+currentProjectId} project={currentProjectId} onJump={onJumpToEvidence}/>}
      {tab === 'methods' && <MethodsPanel key={currentProjectId} project={currentProjectId} onJump={onJumpToEvidence}/>}
      {tab === 'tasks' && (
        <>
          <div className="task-list">
            {tasks.map((t) => (
              <button
                key={t.id}
                className={`task-item${t.id === currentTask?.id ? ' is-active' : ''}`}
                onClick={() => onPickTask(t.id)}
              >
                <b>#{t.id}</b>
                <span>{t.question.slice(0, 60)}{t.question.length > 60 ? '…' : ''}</span>
                <em className={`status-${t.status}`}>{t.status}</em>
              </button>
            ))}
            {tasks.length === 0 && <p className="muted">还没有任务。点「新建任务」让小迹开始吧。</p>}
          </div>

          {currentTask && (
            <article className="task-detail">
              <h5>当前任务 #{currentTask.id}</h5>
              <p className="task-q">{currentTask.question}</p>
              <div className="task-toolbar">
                <em className={`status-${currentTask.status}`}>{currentTask.status}</em>
                <button
                  className="btn-ghost-sm"
                  onClick={() => onExport(currentTask.id, 'json')}
                >
                  导出 JSON
                </button>
                <button
                  className="btn-ghost-sm"
                  onClick={() => onExport(currentTask.id, 'csv')}
                >
                  导出 CSV
                </button>
                <button
                  className="btn-ghost-sm"
                  onClick={() => onExport(currentTask.id, 'md')}
                >
                  导出 Markdown
                </button>
              </div>

              <section className="task-trace" aria-label="本次阅读的执行轨迹">
                <h5>本次阅读的执行轨迹</h5>
                {runs.length === 0 && <p>等待任务步骤。</p>}
                {runs.slice().sort((a,b)=>(a.stepOrder??0)-(b.stepOrder??0)).map(run=>
                  <details key={run.id}><summary><strong>{run.agentName}</strong> · {({succeeded:'完成',failed:'失败',skipped:'跳过',running:'运行中'} as Record<string,string>)[run.status]??run.status}</summary>
                    <p>{run.errorMessage || run.outputText || run.message || '暂时没有步骤输出。'}</p></details>)}
              </section>

              <h6>结论（{claims.length}）</h6>
              {loading && <p className="muted">加载中…</p>}
              <ul className="claim-list">
                {claims.map((c) => (
                  <li key={c.id} className="claim-item">
                    <p>{c.claimText}</p>
                    <div className="claim-foot">
                      {c.paperId ? (
                        <span>论文 #{c.paperId} · P{c.pageNumber ?? '?'}</span>
                      ) : (
                        <span className="muted">未绑定页码</span>
                      )}
                      {c.paperId && (
                        <button
                          className="btn-ghost-sm"
                          onClick={() => {
                            const cits = c.citations ?? [];
                            const first = cits[0];
                            const pid = first?.paperId ?? c.paperId;
                            const pn = first?.pageNumber ?? c.pageNumber ?? 1;
                            const q = first?.exactQuote ?? c.claimText;
                            if (pid != null && pn != null) {
                              onJumpToEvidence({
                                paperId: pid,
                                pageNumber: pn,
                                ...(q ? { snippet: q } : {}),
                                claimId: c.id,
                              });
                            }
                          }}
                        >
                          跳原文核验
                        </button>
                      )}
                    </div>
                    <ResearchQualityChecklist
                      claim={c}
                      onJumpToEvidence={(claim) => {
                        const cits = claim.citations ?? [];
                        const first = cits[0];
                        const pid = first?.paperId ?? claim.paperId;
                        const pn = first?.pageNumber ?? claim.pageNumber ?? 1;
                        const q = first?.exactQuote ?? claim.claimText;
                        if (pid != null && pn != null) {
                          onJumpToEvidence({
                            paperId: pid,
                            pageNumber: pn,
                            ...(q ? { snippet: q } : {}),
                            claimId: claim.id,
                          });
                        }
                      }}
                    />
                  </li>
                ))}
                {claims.length === 0 && !loading && (
                  <p className="muted">
                    {currentTask.errorMessage?.startsWith('no-evidence:')
                      ? '证据不足：所选文献未检索到支持该问题的引文，无法回答。'
                      : (currentTask.errorMessage ?? '当前任务暂无结论。')}
                  </p>
                )}
              </ul>
            </article>
          )}
        </>
      )}

      {tab === 'compare' && (
        <div className="compare-view">
          {comparison ? (
            comparison.groups.length > 0 ? (
              <table className="compare-table">
                <thead>
                  <tr>
                    <th>代表 claim</th>
                    <th>成员数</th>
                    <th>来自</th>
                  </tr>
                </thead>
                <tbody>
                  {comparison.groups.map((g, i) => (
                    <tr key={i}>
                      <td>{g.representativeClaim.claimText.slice(0, 80)}</td>
                      <td>{g.memberCount}</td>
                      <td>
                        {g.members
                          .map((m) => `#${m.paperId} P${m.pageNumber}`)
                          .join(' / ')}
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            ) : (
              <p className="muted">当前没有可比较的 claim 组。先执行几个阅读任务试试。</p>
            )
          ) : (
            <p className="muted">点击顶部「刷新跨文献比较」按钮后会在此展示。</p>
          )}
        </div>
      )}

      {tab === 'wiki' && (currentProjectId ? <WikiPanel key={currentProjectId} project={currentProjectId} onJump={onJumpToEvidence}/> : <p>请先新建或选择项目。</p>)}
      {tab === 'citation' && <CitationFormatter papers={papers} />}

      {tab === 'stats' && (
        <StatsReviewer
          projectId={currentProjectId}
          papers={papers}
          onJump={handleStatsJump}
        />
      )}
    </section>
  );
}
