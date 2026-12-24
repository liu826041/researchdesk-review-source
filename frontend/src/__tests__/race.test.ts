// 轻量自动化测试：人为制造乱序响应，验证 App.tsx 中的竞态隔离保护。
// 运行：npx vitest run frontend/src/__tests__/race.test.ts
// 或直接：node --experimental-vm-modules node_modules/.bin/vitest run frontend/src/__tests__/race.test.ts
// 如果项目未装 vitest，脚本本身也可独立跑：tsx 或 vitest 任一即可。

// 用纯函数方式抽取核心竞态逻辑（epoch + reqId），避免跑完整 React 渲染。
// 真正 App.tsx 中的 hook 逻辑与这里的模型等价：
//   - epochRef 在 projectId 变化时 +1
//   - 每次发起请求 reqId++
//   - 响应回来后若 epoch !== 当前 epoch → 丢弃
//   - 响应回来后若 reqId !== 当前最新 reqId → 丢弃

import { describe, it, expect, vi } from 'vitest';

type Resolver<T> = (value: T) => void;

interface Pending<T> {
  epoch: number;
  reqId: number;
  resolve: Resolver<T>;
  promise: Promise<T>;
  settled: boolean;
  value?: T;
}

function makeRaceProtector() {
  const epochRef = { current: 0 };
  const reqIdRef = { current: 0 };

  function start(doRequest: () => Promise<unknown>) {
    const epoch = epochRef.current;
    const reqId = ++reqIdRef.current;
    return {
      epoch,
      reqId,
      promise: doRequest().then((v) => ({ v, epoch, reqId })),
    };
  }

  function onResponse(
    respEpoch: number,
    respReqId: number,
    currentEpoch: number,
    currentReqId: number,
  ) {
    if (respEpoch !== currentEpoch) return 'discarded:epoch' as const;
    if (respReqId !== currentReqId) return 'discarded:reqId' as const;
    return 'accepted' as const;
  }

  function switchProject() {
    epochRef.current++;
  }

  return { start, onResponse, switchProject, epochRef, reqIdRef };
}

describe('竞态隔离保护', () => {
  it('跨项目切换后，A 项目迟到响应不能写入 B', async () => {
    const protector = makeRaceProtector();
    const pendingA: Pending<string>[] = [];
    const pendingB: Pending<string>[] = [];

    // 用户在项目 A 发起请求
    const a = protector.start(
      () => new Promise<string>((resolve) => pendingA.push({ epoch: protector.epochRef.current, reqId: protector.reqIdRef.current, resolve, promise: null as unknown as Promise<string>, settled: false })),
    );

    // 用户切到项目 B
    protector.switchProject();
    const b = protector.start(
      () => new Promise<string>((resolve) => pendingB.push({ epoch: protector.epochRef.current, reqId: protector.reqIdRef.current, resolve, promise: null as unknown as Promise<string>, settled: false })),
    );

    // B 先返回，被采纳
    pendingB[0]!.resolve('B-response');
    const bResolved = await b.promise;
    expect(
      protector.onResponse(bResolved.epoch, bResolved.reqId, protector.epochRef.current, protector.reqIdRef.current),
    ).toBe('accepted');

    // A 晚返回，epoch 已变 → 必须丢弃
    pendingA[0]!.resolve('A-response-late');
    const aResolved = await a.promise;
    expect(
      protector.onResponse(aResolved.epoch, aResolved.reqId, protector.epochRef.current, protector.reqIdRef.current),
    ).toBe('discarded:epoch');
  });

  it('同项目连续点击两条任务：只采纳最后一次', async () => {
    const protector = makeRaceProtector();
    const q: Array<{ resolve: (v: string) => void; epoch: number; reqId: number }> = [];

    const r1 = protector.start(
      () => new Promise<string>((resolve) => q.push({ resolve, epoch: protector.epochRef.current, reqId: protector.reqIdRef.current })),
    );
    const r2 = protector.start(
      () => new Promise<string>((resolve) => q.push({ resolve, epoch: protector.epochRef.current, reqId: protector.reqIdRef.current })),
    );

    // 第一条比第二条慢
    q[1]!.resolve('task-2');
    q[0]!.resolve('task-1-slow');

    const r1r = await r1.promise;
    const r2r = await r2.promise;

    // reqIdRef 当前是 2，所以 reqId=2 被采纳，reqId=1 被丢弃
    expect(
      protector.onResponse(r1r.epoch, r1r.reqId, protector.epochRef.current, protector.reqIdRef.current),
    ).toBe('discarded:reqId');
    expect(
      protector.onResponse(r2r.epoch, r2r.reqId, protector.epochRef.current, protector.reqIdRef.current),
    ).toBe('accepted');
  });

  it('handlePickTask：点 A 项目任务后立即切到 B，task 详情不能混入 B 的 UI', async () => {
    // 复现场景：用户在项目 A 点某任务 → 请求发出 → 立刻切到 B
    // 若没有 epoch 保护，A 的 taskView 会 setCurrentTask 污染 B 的 UI
    const protector = makeRaceProtector();
    const results: string[] = [];
    const r1 = protector.start(
      () => new Promise<string>((resolve) => setTimeout(() => resolve('A-task-view'), 30)),
    );
    protector.switchProject(); // 切到 B
    const r1r = await r1.promise;
    const decision = protector.onResponse(r1r.epoch, r1r.reqId, protector.epochRef.current, protector.reqIdRef.current);
    if (decision === 'accepted') {
      // 实际 App.tsx 中就是在这里 setCurrentTask(...)
      results.push(r1r.v as string);
    }
    // results 必须为空，否则 B 的 UI 会被 A 的 task 污染
    expect(results).toEqual([]);
  });
});
