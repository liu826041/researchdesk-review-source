import { useCallback, useState } from 'react';
import { agentsApi, ApiError, demoApi, evidenceApi } from '../api';
import type { Paper, TaskView } from '../types';

export type VirtualRunStatus = 'idle' | 'running' | 'passed' | 'failed' | 'blocked';

export type VirtualStep = {
  order: number;
  name: string;
  kind: 'setup' | 'call' | 'assert' | 'info';
  status: VirtualRunStatus;
  detail: string;
  startedAt?: string | null;
  finishedAt?: string | null;
};

export type VirtualRun = {
  runId: string;
  role: string;
  scenario: string;
  expectation: string;
  startedAt: string;
  finishedAt?: string | null;
  status: VirtualRunStatus;
  modelMode: 'llm' | 'local-retrieve' | 'unknown';
  steps: VirtualStep[];
  failureReason?: string | null;
};

type Props = {
  llmConfigured: boolean;
};

/** 运行状态与步骤追加的通用 hook。 */
function useRunState() {
  const [runs, setRuns] = useState<Record<string, VirtualRun>>({});
  const [active, setActive] = useState<string | null>(null);

  const register = useCallback((run: VirtualRun) => {
    setRuns((prev) => ({ ...prev, [run.runId]: run }));
    setActive(run.runId);
  }, []);

  const append = useCallback((runId: string, steps: VirtualStep[]) => {
    setRuns((prev) => {
      const cur = prev[runId];
      if (!cur) return prev;
      return { ...prev, [runId]: { ...cur, steps: [...cur.steps, ...steps] } };
    });
  }, []);

  const finalize = useCallback((runId: string, status: VirtualRunStatus, reason?: string | null) => {
    setRuns((prev) => {
      const cur = prev[runId];
      if (!cur) return prev;
      return {
        ...prev,
        [runId]: { ...cur, finishedAt: new Date().toISOString(), status, failureReason: reason ?? null },
      };
    });
  }, []);

  const rerun = useCallback((runId: string) => {
    setRuns((prev) => {
      const cur = prev[runId];
      if (!cur) return prev;
      const fresh: VirtualRun = {
        ...cur,
        runId: `${cur.role}-${Date.now()}`,
        startedAt: new Date().toISOString(),
        status: 'running',
        finishedAt: null,
        failureReason: null,
        steps: [],
      };
      setActive(fresh.runId);
      return { ...prev, [fresh.runId]: fresh };
    });
  }, []);

  return { runs, active, setActive, register, append, finalize, rerun };
}

export function VirtualUserView({ llmConfigured }: Props) {
  const { runs, active, setActive, register, append, finalize } = useRunState();
  const modelMode: 'llm' | 'local-retrieve' = llmConfigured ? 'llm' : 'local-retrieve';

  // =========================================================================
  // Case 1: 文献研读生 —— 只选 Paper B，任务成功 + 证据范围隔离
  // =========================================================================
  const runDrillStudent = useCallback(async () => {
    const runId = `drill-student-${Date.now()}`;
    register({
      runId,
      role: '文献研读生',
      scenario: '只选合成 Paper B 并生成表格阅读任务',
      expectation:
        '任务 status=succeeded；claims 全部来自 Paper B；检索范围仅 Paper B；claims 非空',
      startedAt: new Date().toISOString(),
      status: 'running',
      modelMode,
      steps: [],
    });

    let projectId = 0;
    let paperB: Paper | null = null;

    // Step 1: 演示项目
    try {
      append(runId, [
        {
          order: 1,
          name: '准备临时演示项目',
          kind: 'setup',
          status: 'running',
          detail: 'POST /api/demo/seed',
          startedAt: new Date().toISOString(),
        },
      ]);
      const seed = await demoApi.seed();
      projectId = seed.projectId;
      paperB = seed.papers.paperB;
      append(runId, [
        {
          order: 1,
          name: '准备临时演示项目',
          kind: 'setup',
          status: 'passed',
          detail: `项目 ${projectId}，Paper A(${seed.papers.paperA.id})，Paper B(${paperB.id})`,
          finishedAt: new Date().toISOString(),
        },
      ]);
    } catch (e) {
      append(runId, [
        {
          order: 1,
          name: '准备临时演示项目',
          kind: 'setup',
          status: 'failed',
          detail: (e as Error).message,
        },
      ]);
      finalize(runId, 'blocked', '演示项目无法准备');
      return;
    }

    // Step 2: 创建并执行任务
    let taskView: TaskView | null = null;
    try {
      append(runId, [
        {
          order: 2,
          name: '创建阅读任务',
          kind: 'call',
          status: 'running',
          detail: JSON.stringify({
            question: '请用表格提取论文 B 的 Results 和 HbA1c',
            selectedPaperIds: [paperB!.id],
            format: 'table',
            dimensions: ['HbA1c', '样本量', '不良反应'],
            population: '2型糖尿病患者',
          }),
          startedAt: new Date().toISOString(),
        },
      ]);
      taskView = await agentsApi.createTask(projectId, '请用表格提取论文 B 的 Results 和 HbA1c', {
        selectedPaperIds: [paperB!.id],
        format: 'table',
        dimensions: ['HbA1c', '样本量', '不良反应'],
        population: '2型糖尿病患者',
      });
      append(runId, [
        {
          order: 2,
          name: '创建阅读任务',
          kind: 'call',
          status: 'passed',
          detail: `taskId=${taskView.task.id}, status=${taskView.task.status}, claims=${taskView.claims.length}`,
          finishedAt: new Date().toISOString(),
        },
      ]);
    } catch (e) {
      const msg = e instanceof ApiError ? `${e.status} ${e.message}` : (e as Error).message;
      append(runId, [
        { order: 2, name: '创建阅读任务', kind: 'call', status: 'failed', detail: msg },
      ]);
      finalize(runId, 'failed', msg);
      return;
    }

    // 断言 A: 任务状态 done
    if (taskView.task.status !== 'succeeded') {
      append(runId, [
        {
          order: 3,
          name: '断言 A —— 任务状态为 succeeded',
          kind: 'assert',
          status: 'failed',
          detail: `实际 status=${taskView.task.status}, runs=${taskView.runs.length}`,
        },
      ]);
      finalize(runId, 'failed', `任务状态异常: ${taskView.task.status}`);
      return;
    }
    append(runId, [
      {
        order: 3,
        name: '断言 A —— 任务状态为 succeeded',
        kind: 'assert',
        status: 'passed',
        detail: `status=${taskView.task.status}`,
      },
    ]);

    // 断言 B: 有 claims
    if (taskView.claims.length === 0) {
      append(runId, [
        { order: 4, name: '断言 B —— claims 非空', kind: 'assert', status: 'failed', detail: 'claims.length=0' },
      ]);
      finalize(runId, 'failed', '未生成任何 claim');
      return;
    }
    append(runId, [
      {
        order: 4,
        name: '断言 B —— claims 非空',
        kind: 'assert',
        status: 'passed',
        detail: `claims=${taskView.claims.length}`,
      },
    ]);

    // 断言 C: 证据范围隔离 —— claims 都来自 Paper B
    try {
      const url = agentsApi.exportUrl(taskView.task.id, 'json');
      const response = await fetch(url);
      if (!response.ok) throw new Error('导出失败 HTTP ' + response.status);
      const report: { task: { format: string }; claims: { citations: { paperId: number; pageNumber: number }[] }[] } = await response.json();
      const citations = report.claims.flatMap(row => row.citations);
      if (!citations.length || citations.some(c => c.paperId !== paperB!.id) || report.task.format !== 'table') {
        throw new Error('导出的引用为空、超出论文 B 范围，或没有保留表格格式');
      }
      append(runId, [{ order: 5, name: '核对导出引文与格式', kind: 'assert', status: 'passed',
        detail: citations.length + ' 条引文全部来自论文 B #' + paperB.id + '，物理页 ' +
          [...new Set(citations.map(c => c.pageNumber))].join('、') + '，format=table' }]);
    } catch (error) {
      finalize(runId, 'failed', (error as Error).message);
      return;
    }

    // 断言 D: runs 轨迹包含 RetrieveAgent / ClaimAgent
    const runNames = taskView.runs.map((r) => r.agentName);
    const expected = ['RetrieveAgent', 'ClaimAgent'];
    const missing = expected.filter((n) => !runNames.includes(n));
    if (missing.length > 0) {
      append(runId, [
        {
          order: 6,
          name: '断言 D —— 轨迹包含核心 Agent',
          kind: 'assert',
          status: 'failed',
          detail: `缺失 ${missing.join(', ')}`,
        },
      ]);
      finalize(runId, 'failed', 'Agent 轨迹不完整');
      return;
    }
    append(runId, [
      {
        order: 6,
        name: '断言 D —— 轨迹包含核心 Agent',
        kind: 'assert',
        status: 'passed',
        detail: `trajectory=[${runNames.join(' → ')}]`,
      },
    ]);

    finalize(runId, 'passed');
  }, [append, finalize, modelMode, register]);

  // =========================================================================
  // Case 2: 循证复核员 —— 正确引文通过 / 改错页码被拦截
  // =========================================================================
  const runVerifyReviewer = useCallback(async () => {
    const runId = `verify-reviewer-${Date.now()}`;
    register({
      runId,
      role: '循证复核员',
      scenario: 'UNIQUE SENTENCE 在 Paper A 第 2 页；正确引文通过核验，改错页码被拒绝',
      expectation:
        '对 Paper A 第 2 页的 exactQuote 返回 CONFIRMED；将页码改为 1 页返回不匹配',
      startedAt: new Date().toISOString(),
      status: 'running',
      modelMode,
      steps: [],
    });

    let projectId = 0;
    let paperA: Paper | null = null;
    try {
      const seed = await demoApi.seed();
      projectId = seed.projectId;
      paperA = seed.papers.paperA;
      append(runId, [
        {
          order: 1,
          name: '准备临时演示项目',
          kind: 'setup',
          status: 'passed',
          detail: `项目 ${projectId}, Paper A=${paperA.id}`,
        },
      ]);
    } catch (e) {
      append(runId, [{ order: 1, name: '准备项目', kind: 'setup', status: 'failed', detail: (e as Error).message }]);
      finalize(runId, 'blocked', '演示项目无法准备');
      return;
    }

    const quote = 'A UNIQUE SENTENCE FOR VERIFICATION TESTING.';
    let step = 1;

    // Case 1: 正确页码
    try {
      append(runId, [
        { order: ++step, name: 'Case 1 —— 正确页码(2) + exactQuote', kind: 'call', status: 'running', detail: `paperId=${paperA?.id}, page=2, quote="${quote}"`, startedAt: new Date().toISOString() },
      ]);
      const r = await evidenceApi.verify(projectId, paperA!.id, 2, quote);
      append(runId, [
        {
          order: step,
          name: 'Case 1 —— 正确页码(2) + exactQuote',
          kind: 'call',
          status: 'passed',
          detail: `返回 status=${r.status}, matched=${r.context?.length ?? 0}chars`,
          finishedAt: new Date().toISOString(),
        },
      ]);
      if (r.status !== 'CONFIRMED') {
        append(runId, [
          { order: ++step, name: '断言 1 —— 正确引用必须 CONFIRMED', kind: 'assert', status: 'failed', detail: `status=${r.status}` },
        ]);
        finalize(runId, 'failed', '正确引文未通过核验');
        return;
      }
      append(runId, [
        { order: ++step, name: '断言 1 —— 正确引用必须 CONFIRMED', kind: 'assert', status: 'passed', detail: `status=${r.status}` },
      ]);
    } catch (e) {
      append(runId, [{ order: ++step, name: 'Case 1 调用异常', kind: 'call', status: 'failed', detail: (e as Error).message }]);
      finalize(runId, 'failed', (e as Error).message);
      return;
    }

    // Case 2: 错误页码
    try {
      append(runId, [
        { order: ++step, name: 'Case 2 —— 错误页码(1) + 相同 quote', kind: 'call', status: 'running', detail: `paperId=${paperA?.id}, page=1, quote="${quote}"`, startedAt: new Date().toISOString() },
      ]);
      const r2 = await evidenceApi.verify(projectId, paperA!.id, 1, quote);
      append(runId, [
        {
          order: step,
          name: 'Case 2 —— 错误页码(1) + 相同 quote',
          kind: 'call',
          status: 'passed',
          detail: `返回 status=${r2.status}, note=${r2.message ?? ''}`,
          finishedAt: new Date().toISOString(),
        },
      ]);
      if (r2.status !== 'WRONG_PAGE' || r2.correctPage !== 2) {
        append(runId, [
          { order: ++step, name: '断言 2 —— 错误页码须被拦截', kind: 'assert', status: 'failed', detail: '未定位到正确的物理页 2' },
        ]);
        finalize(runId, 'failed', '错误引文被错误放行');
        return;
      }
      append(runId, [
        { order: ++step, name: '断言 2 —— 错误页码须被拦截', kind: 'assert', status: 'passed', detail: `status=${r2.status}` },
      ]);
    } catch (e) {
      append(runId, [{ order: ++step, name: 'Case 2 调用异常', kind: 'call', status: 'failed', detail: (e as Error).message }]);
      finalize(runId, 'failed', (e as Error).message);
      return;
    }

    finalize(runId, 'passed');
  }, [append, finalize, modelMode, register]);

  // =========================================================================
  // Case 3: 研究方法助教 —— 对合成文献里不存在的终点提问，须显示证据不足
  // =========================================================================
  const runMethodTA = useCallback(async () => {
    const runId = `method-ta-${Date.now()}`;
    register({
      runId,
      role: '研究方法助教',
      scenario: '合成文献未提及「全因死亡率」，问一个不存在终点的问题',
      expectation: '任务 status=failed，runs 包含 no-evidence 或 claims 为空 + message 说明证据不足',
      startedAt: new Date().toISOString(),
      status: 'running',
      modelMode,
      steps: [],
    });

    let projectId = 0;
    try {
      const seed = await demoApi.seed();
      projectId = seed.projectId;
      append(runId, [
        {
          order: 1,
          name: '准备临时演示项目',
          kind: 'setup',
          status: 'passed',
          detail: `项目 ${projectId}`,
        },
      ]);
    } catch (e) {
      append(runId, [{ order: 1, name: '准备项目', kind: 'setup', status: 'failed', detail: (e as Error).message }]);
      finalize(runId, 'blocked', '演示项目无法准备');
      return;
    }

    let taskView: TaskView | null = null;
    try {
      append(runId, [
        {
          order: 2,
          name: '创建任务 —— 不存在的终点',
          kind: 'call',
          status: 'running',
          detail: 'question=合成文献中未提及的终点「全因死亡率」的趋势如何？',
          startedAt: new Date().toISOString(),
        },
      ]);
      taskView = await agentsApi.createTask(
        projectId,
        '合成文献中未提及的终点「全因死亡率」的趋势如何？',
      );
      append(runId, [
        {
          order: 2,
          name: '创建任务 —— 不存在的终点',
          kind: 'call',
          status: 'passed',
          detail: `taskId=${taskView.task.id}, status=${taskView.task.status}, claims=${taskView.claims.length}`,
          finishedAt: new Date().toISOString(),
        },
      ]);
    } catch (e) {
      append(runId, [
        { order: 2, name: '创建任务', kind: 'call', status: 'failed', detail: (e as Error).message },
      ]);
      finalize(runId, 'failed', (e as Error).message);
      return;
    }

    const failed = taskView.task.status === 'failed';
    const noClaims = taskView.claims.length === 0;
    const runDetails = taskView.runs.map((r) => `${r.agentName}:${r.status}`).join(' | ');
    const hasNoEvidenceHint =
      runDetails.toLowerCase().includes('no-evidence') ||
      runDetails.toLowerCase().includes('no evidence') ||
      runDetails.includes('NoEvidence');

    if (!(failed && noClaims && hasNoEvidenceHint && taskView.task.errorMessage?.startsWith('no-evidence:'))) {
      append(runId, [
        {
          order: 3,
          name: '断言 —— 不存在终点须触发证据不足',
          kind: 'assert',
          status: 'failed',
          detail: `status=${taskView.task.status}, claims=${taskView.claims.length}, runs=[${runDetails}]`,
        },
      ]);
      finalize(runId, 'failed', '不存在终点未触发证据不足分支');
      return;
    }
    append(runId, [
      {
        order: 3,
        name: '断言 —— 不存在终点须触发证据不足',
        kind: 'assert',
        status: 'passed',
        detail: `status=${taskView.task.status}, claims=${taskView.claims.length}, runs=[${runDetails}]`,
      },
    ]);

    finalize(runId, 'passed');
  }, [append, finalize, modelMode, register]);

  async function runRetrievalCheck() {
    const runId = crypto.randomUUID();
    register({ runId, role: '检索复核员', scenario: '限定论文 B 检索 HbA1c',
      expectation: '至少返回一条结果，且每条都能定位到论文 B 的物理页',
      startedAt: new Date().toISOString(), status: 'running', modelMode, steps: [] });
    try {
      const seed = await demoApi.seed();
      const hits = await evidenceApi.bm25Search(seed.projectId, 'HbA1c', { paperIds: [seed.papers.paperB.id], topK: 10 });
      const ok = hits.length > 0 && hits.every(hit => hit.paperId === seed.papers.paperB.id && hit.pageNumber >= 1 && hit.text.trim());
      append(runId, [{ order: 1, name: '核对范围和出处', kind: 'assert', status: ok ? 'passed' : 'failed',
        detail: '命中 ' + hits.length + ' 条；物理页 ' + hits.map(hit => hit.pageNumber).join('、') }]);
      finalize(runId, ok ? 'passed' : 'failed');
    } catch (error) {
      finalize(runId, 'blocked', String(error));
    }
  }
  const runList = Object.values(runs).sort(
    (a, b) => new Date(b.startedAt).getTime() - new Date(a.startedAt).getTime(),
  );

  return (
    <div className="vu-root">
      <header className="vu-header">
        <div className="vu-title">🧪 虚拟用户验收</div>
        <div className="vu-mode">模型模式：<b>{modelMode}</b></div>
      </header>

      <section className="vu-cards"><UserCard icon="🔎" role="检索复核员" scenario="限定论文 B 检索 HbA1c" expectation="结果可定位且属于所选论文" onRun={() => void runRetrievalCheck()} running={runList.some(r => r.role === '检索复核员' && r.status === 'running')} />
        <UserCard
          icon="📚"
          role="文献研读生"
          scenario="只选合成 Paper B 并生成表格阅读任务"
          expectation="任务成功 + claims 非空 + 全部来自 Paper B；检索范围被严格隔离"
          onRun={() => void runDrillStudent()}
          running={runList.some((r) => r.role === '文献研读生' && r.status === 'running')}
        />
        <UserCard
          icon="🔍"
          role="循证复核员"
          scenario="UNIQUE SENTENCE 精确引文中，正确页码通过 / 错误页码被拦截"
          expectation="page=2 返回 confirmed；page=1 返回不匹配"
          onRun={() => void runVerifyReviewer()}
          running={runList.some((r) => r.role === '循证复核员' && r.status === 'running')}
        />
        <UserCard
          icon="🧮"
          role="研究方法助教"
          scenario="对合成文献中不存在的终点提问（全因死亡率）"
          expectation="任务触发证据不足分支，claims 为空"
          onRun={() => void runMethodTA()}
          running={runList.some((r) => r.role === '研究方法助教' && r.status === 'running')}
        />
      </section>

      <section className="vu-results">
        <h3>运行记录（{runList.length}）</h3>
        {runList.length === 0 && (
          <div className="vu-empty">尚无运行记录。点击上方任一「开始」按钮执行测试。</div>
        )}
        {runList.map((run) => (
          <RunItem
            key={run.runId}
            run={run}
            expanded={active === run.runId}
            onToggle={() => setActive(active === run.runId ? null : run.runId)}
          />
        ))}
      </section>
    </div>
  );
}

function UserCard(props: {
  icon: string;
  role: string;
  scenario: string;
  expectation: string;
  onRun: () => void;
  running: boolean;
}) {
  return (
    <div className="vu-card">
      <div className="vu-role-icon">{props.icon}</div>
      <div className="vu-role-name">{props.role}</div>
      <div className="vu-role-scene">{props.scenario}</div>
      <div className="vu-expect">预期：{props.expectation}</div>
      <div className="vu-run-btn">
        <button className="btn-primary" onClick={props.onRun} disabled={props.running}>
          {props.running ? '运行中…' : '开始'}
        </button>
      </div>
    </div>
  );
}

function RunItem(props: {
  run: VirtualRun;
  expanded: boolean;
  onToggle: () => void;
}) {
  const r = props.run;
  const badgeClass = `badge-${r.status}`;
  return (
    <article className={`vu-run vu-run-${r.status}`}>
      <header className="vu-run-head" onClick={props.onToggle} role="button" tabIndex={0}>
        <span className={`vu-badge ${badgeClass}`}>{label(r.status)}</span>
        <span className="vu-run-role">{r.role}</span>
        <span className="vu-run-time">{fmt(r.startedAt)} → {r.finishedAt ? fmt(r.finishedAt) : '…'}</span>
        <span className="vu-run-id">runId: {r.runId}</span>
        {!props.expanded ? <span className="vu-expand-hint">展开 ▾</span> : <span className="vu-expand-hint">收起 ▴</span>}
      </header>
      {props.expanded && (
        <div className="vu-run-body">
          <div className="vu-scenario-line"><b>场景</b>：{r.scenario}</div>
          <div className="vu-expect-line"><b>预期</b>：{r.expectation}</div>
          <div className="vu-model-line"><b>模型模式</b>：{r.modelMode}</div>
          {r.failureReason && (
            <div className="vu-failure"><b>失败原因</b>：{r.failureReason}</div>
          )}
          <table className="vu-steps">
            <thead>
              <tr>
                <th>#</th><th>步骤</th><th>类型</th><th>状态</th><th>详情</th>
              </tr>
            </thead>
            <tbody>
              {r.steps.map((s) => (
                <tr key={s.order + s.name + s.status} className={`vu-step-${s.status}`}>
                  <td>{s.order}</td>
                  <td>{s.name}</td>
                  <td>{kindLabel(s.kind)}</td>
                  <td>{label(s.status)}</td>
                  <td className="vu-step-detail">
                    <div>{s.detail}</div>
                    {(s.startedAt || s.finishedAt) && (
                      <div className="vu-step-time">
                        {s.startedAt ? fmt(s.startedAt) : ''} → {s.finishedAt ? fmt(s.finishedAt) : ''}
                      </div>
                    )}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </article>
  );
}

function label(s: VirtualRunStatus): string {
  switch (s) {
    case 'running': return '⏳ 运行中';
    case 'passed': return '✅ 通过';
    case 'failed': return '❌ 失败';
    case 'blocked': return '🚫 阻塞';
    default: return s;
  }
}

function kindLabel(k: VirtualStep['kind']): string {
  switch (k) {
    case 'setup': return '准备';
    case 'call': return '接口调用';
    case 'assert': return '断言';
    default: return '信息';
  }
}

function fmt(iso: string): string {
  try {
    const d = new Date(iso);
    const pad = (n: number) => String(n).padStart(2, '0');
    return `${pad(d.getHours())}:${pad(d.getMinutes())}:${pad(d.getSeconds())}`;
  } catch {
    return iso;
  }
}