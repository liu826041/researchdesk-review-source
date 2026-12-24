import type {
  AgentRun,
  AgentsStatus,
  CitationEntry,
  CitationStyle,
  CitationVerifyResult,
  Claim,
  ComparisonResult,
  CopilotParsedTask,
  EvidenceChunk,
  Paper,
  PaperPage,
  Project,
  ReadingTask,
  ScoredChunk,
  StatsExtractResponse,
  TaskView,
} from './types';

export class ApiError extends Error {
  constructor(
    message: string,
    public readonly status: number,
    public readonly body?: unknown,
  ) {
    super(message);
    this.name = 'ApiError';
  }
}

const API_BASE = (() => {
  const env = (import.meta as unknown as { env?: Record<string, string> }).env;
  return env?.VITE_API_BASE ?? '';
})();

async function request<T>(path: string, init?: RequestInit): Promise<T> {
  const res = await fetch(`${API_BASE}${path}`, {
    ...init,
    headers: {
      Accept: 'application/json',
      ...(init?.body instanceof FormData
        ? {}
        : { 'Content-Type': 'application/json' }),
      ...(init?.headers ?? {}),
    },
  });

  if (!res.ok) {
    let detail: unknown = null;
    try {
      detail = await res.json();
    } catch {
      detail = await res.text().catch(() => null);
    }
    const msg =
      (detail && typeof detail === 'object' && 'error' in (detail as object)
        ? (detail as { error: string }).error
        : null) ?? `HTTP ${res.status}`;
    throw new ApiError(msg, res.status, detail);
  }

  if (res.status === 204) return undefined as T;
  const ct = res.headers.get('content-type') ?? '';
  if (ct.includes('application/json')) return (await res.json()) as T;
  return (await res.text()) as unknown as T;
}

// ===== Projects =====
export const projectsApi = {
  list: () => request<Project[]>('/api/projects'),
  create: (name: string, description?: string | null) =>
    request<Project>('/api/projects', {
      method: 'POST',
      body: JSON.stringify({ name, description: description ?? null }),
    }),
  get: (id: number) => request<Project>(`/api/projects/${id}`),
};

// ===== Translation =====
export type TranslateResponse = {
  paperId: number;
  pageNumber: number;
  zh: string;
  source: 'LLM' | 'MANUAL_FIXTURE' | 'RULE_FALLBACK';
  llmAvailable: boolean;
  preservedTerms?: string[] | null;
};
export const translationApi = {
  translatePage: (paperId: number, page: number) =>
    request<TranslateResponse>(`/api/papers/${paperId}/pages/${page}/translate`),
};

// ===== Papers =====
export const papersApi = {
  list: (projectId: number) =>
    request<Paper[]>(`/api/projects/${projectId}/papers`),
  upload: (projectId: number, file: File) => {
    const fd = new FormData();
    fd.append('file', file);
    return request<Paper>(`/api/projects/${projectId}/papers`, {
      method: 'POST',
      body: fd,
    });
  },
  getPage: (paperId: number, page: number) =>
    request<PaperPage>(`/api/papers/${paperId}/pages/${page}`),
  reChunk: (paperId: number) =>
    request<EvidenceChunk[]>(`/api/papers/${paperId}/chunks`, { method: 'POST' }),
};

// ===== Evidence =====
export const evidenceApi = {
  search: (projectId: number, keyword: string) => {
    const q = encodeURIComponent(keyword);
    return request<EvidenceChunk[]>(`/api/projects/${projectId}/search?keyword=${q}`);
  },
  verify: (projectId: number, paperId: number, pageNumber: number, exactQuote: string) =>
    request<CitationVerifyResult>(`/api/projects/${projectId}/verify`, {
      method: 'POST',
      body: JSON.stringify({ paperId, pageNumber, exactQuote }),
    }),
  /** BM25 检索（带别名扩展、归一化分数、snippet）。paperIds 可选。 */
  related: (projectId: number, chunkId: number) =>
    request<Array<{chunkId:number; paperId:number; title:string; page:number; text:string; similarity:number}>>(
      `/api/projects/${projectId}/chunks/${chunkId}/related`),
  bm25Search: (
    projectId: number,
    query: string,
    opts?: { paperIds?: number[]; topK?: number },
  ) => {
    const params = new URLSearchParams();
    params.set('q', query);
    if (opts?.topK) params.set('topK', String(opts.topK));
    if (opts?.paperIds && opts.paperIds.length > 0) {
      params.set('paperIds', '[' + opts.paperIds.join(',') + ']');
    }
    return request<ScoredChunk[]>(`/api/projects/${projectId}/bm25-search?${params.toString()}`);
  },
};

// ===== Agents / Tasks =====
export interface CreateTaskOptions {
  population?: string | null;
  dimensions?: string[] | null;
  format?: string | null;
  selectedPaperIds?: number[] | null;
}
export const agentsApi = {
  status: () => request<AgentsStatus>('/api/agents/status'),
  createTask: (projectId: number, question: string, opts?: CreateTaskOptions) =>
    request<TaskView>('/api/agents/tasks', {
      method: 'POST',
      body: JSON.stringify({
        projectId,
        question,
        population: opts?.population ?? null,
        dimensions: opts?.dimensions ?? [],
        format: opts?.format ?? null,
        selectedPaperIds: opts?.selectedPaperIds ?? [],
      }),
    }),
  listTasks: (projectId?: number | null) => {
    const q = projectId != null ? `?projectId=${encodeURIComponent(String(projectId))}` : '';
    return request<ReadingTask[]>(`/api/agents/tasks${q}`);
  },
  getTask: (id: number) => request<TaskView>(`/api/agents/tasks/${id}`),
  listClaims: (taskId: number) => request<Claim[]>(`/api/agents/tasks/${taskId}/claims`),
  listRuns: (taskId: number) =>
    request<AgentRun[]>(`/api/agents/tasks/${taskId}/runs`),
  compareByProject: (projectId: number) =>
    request<ComparisonResult>(`/api/agents/projects/${projectId}/compare`),
  compareByTasks: (taskIds: number[]) =>
    request<ComparisonResult>('/api/agents/compare-by-tasks', {
      method: 'POST',
      body: JSON.stringify({ taskIds }),
    }),
  exportUrl: (taskId: number, format: 'json' | 'csv' | 'md' = 'json') =>
    `${API_BASE}/api/agents/tasks/${taskId}/export?format=${format}`,
};

// Copilot 草稿 API（项目内）
export interface CopilotDraftRequest {
  message?: string;
  existingDraft?: string;
  selectedPaperIds?: number[];
}
export interface CopilotFieldPatch {
  question?: string;
  population?: string | null;
  format?: string | null;
  dimensions?: string[];
  missingPapers?: string[];
  selectedPaperIds?: number[];
}
export interface CopilotDraftResponse {
  mode: 'local' | 'llm' | 'local-fallback';
  intent: string;
  patch: CopilotFieldPatch | null;
  questions: string[];
  sources: string[];
  status: 'ok' | string;
  error?: string | null;
}
export const copilotApi = {
  createDraft: (projectId: number, body: CopilotDraftRequest) =>
    request<CopilotDraftResponse>(`/api/projects/${projectId}/copilot/drafts`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(body),
    }),
};

// ===== 统计核读 =====
export const statsApi = {
  extract: (opts: { paperIds?: number[]; projectId?: number }) => {
    const p = new URLSearchParams();
    if (opts.projectId != null) p.set('projectId', String(opts.projectId));
    if (opts.paperIds && opts.paperIds.length > 0) {
      p.set('paperIds', opts.paperIds.join(','));
    }
    const qs = p.toString();
    return request<StatsExtractResponse>(
      `/api/stats/extract${qs ? '?' + qs : ''}`,
    );
  },
};

// ===== 引文格式化（纯前端，覆盖 GB/T 7714、APA 7、MLA 9） =====
function splitAuthors(raw: string): string[] {
  if (!raw) return [];
  // 兼容英文逗号、分号、顿号
  const sep = raw.includes(';') ? /[;；]/ : /[,，、]/;
  return raw.split(sep).map((a) => a.trim()).filter(Boolean);
}
function lastFirstName(firstLast: string): [string, string] {
  const parts = firstLast.trim().split(/\s+/);
  if (parts.length <= 1) return [firstLast.trim(), ''];
  const last = parts.pop()!;
  return [last, parts.join(' ')];
}
function abbrFirst(first: string): string {
  if (!first) return '';
  return first
    .split(/\s+/)
    .map((w) => w.charAt(0).toUpperCase() + '.')
    .join(' ');
}
function trimEndPunct(s: string): string {
  return s.replace(/[\.。\)）\]】\}]+$/, '');
}
function sentenceCase(s: string): string {
  if (!s) return s;
  const t = trimEndPunct(s).trim();
  return t.charAt(0).toUpperCase() + t.slice(1);
}
function titleCase(s: string): string {
  if (!s) return s;
  const stop = new Set([
    'a','an','the','and','or','nor','but','for','so','yet',
    'in','on','at','to','of','for','with','by','from','as','is',
    'be','are','was','were','if','than','that','which','who','whom',
    'how','when','where','why','this','these','those','also','about',
    'between','into','through','during','before','after','above','below','out','up','down',
  ]);
  const t = trimEndPunct(s);
  return t
    .split(/\s+/)
    .map((w, i) => {
      const lw = w.toLowerCase();
      if (i === 0 || i === t.split(/\s+/).length - 1) {
        return lw.charAt(0).toUpperCase() + lw.slice(1);
      }
      if (stop.has(lw)) return lw;
      return lw.charAt(0).toUpperCase() + lw.slice(1);
    })
    .join(' ');
}

function gbT7714(entry: CitationEntry): string {
  const a = splitAuthors(entry.authors);
  const authors =
    a.length <= 3
      ? a.map((x) => {
          const [last, first] = lastFirstName(x);
          const i = abbrFirst(first).replace(/\./g, '');
          return `${last}${i}`.trim();
        }).join(', ')
      : `${(() => {
          const [last, first] = lastFirstName(a[0]!);
          const i = abbrFirst(first).replace(/\./g, '');
          return `${last}${i}`.trim();
        })()} et al`;
  const year = entry.year;
  const title = trimEndPunct(entry.title);
  const journal = trimEndPunct(entry.journal);
  const volIss2 =
    entry.volume && entry.issue ? `${entry.volume}(${entry.issue})` : (entry.volume ?? '');
  const pages = entry.pages ? `: ${entry.pages}` : '';
  const doi = entry.doi ? `. DOI: ${entry.doi}` : '';
  return `${authors}. ${year}. ${title}[J]. ${journal}, ${volIss2}${pages}${doi}.`;
}

function apa7(entry: CitationEntry): string {
  const a = splitAuthors(entry.authors);
  let authors = '';
  if (a.length === 0) authors = '';
  else if (a.length === 1) {
    const [last, first] = lastFirstName(a[0]!);
    authors = `${last}, ${abbrFirst(first)}`.replace(/, ,/, ',');
  } else if (a.length <= 20) {
    authors =
      a.slice(0, -1).map((x) => {
        const [last, first] = lastFirstName(x);
        return `${last}, ${abbrFirst(first)}`;
      }).join(', ') +
      `, & ${(() => {
        const [last, first] = lastFirstName(a[a.length - 1]!);
        return `${last}, ${abbrFirst(first)}`.replace(/, ,/, ',');
      })()}`;
  } else {
    authors =
      a.slice(0, 19).map((x) => {
        const [last, first] = lastFirstName(x);
        return `${last}, ${abbrFirst(first)}`;
      }).join(', ') +
      `, ... ${(() => {
        const [last, first] = lastFirstName(a[a.length - 1]!);
        return `${last}, ${abbrFirst(first)}`.replace(/, ,/, ',');
      })()}`;
  }
  const year = `(${entry.year || 'n.d.'})`;
  const title = sentenceCase(entry.title) + '.';
  const journal = sentenceCase(entry.journal);
  const volIss = entry.volume
    ? `${entry.volume}${entry.issue ? `(${entry.issue})` : ''}`
    : '';
  const pages = entry.pages ? (volIss ? `, ${entry.pages}` : ` ${entry.pages}`) : '';
  const doi = entry.doi
    ? (entry.doi.toLowerCase().startsWith('http')
        ? entry.doi
        : `https://doi.org/${entry.doi}`)
    : '';
  const base = `${authors} ${year}. ${title} ${journal}`;
  return [base.trim(), volIss, pages, doi].filter(Boolean).join(', ') + '.';
}

function mla9(entry: CitationEntry): string {
  const a = splitAuthors(entry.authors);
  let authors = '';
  if (a.length === 0) authors = '';
  else if (a.length === 1) {
    const [last, first] = lastFirstName(a[0]!);
    authors = `${last}, ${first}`.replace(/, $/, '');
  } else if (a.length === 2) {
    const [l1, f1] = lastFirstName(a[0]!);
    const [l2, f2] = lastFirstName(a[1]!);
    authors = `${l1}, ${f1}, and ${l2} ${f2}`.replace(/ , /g, ', ').replace(/ and /g, ', and ');
  } else {
    const [l1, f1] = lastFirstName(a[0]!);
    authors = `${l1}, ${f1}, et al`.replace(/ , /g, ', ');
  }
  const title = `"${sentenceCase(entry.title)}."`;
  const journal = `<i>${titleCase(entry.journal)}</i>`;
  const volIss = [entry.volume, entry.issue].filter(Boolean).join('. ');
  const year = entry.year ?? '';
  const pages = entry.pages ? `pp. ${entry.pages}` : '';
  const parts = [authors, year, title, journal, volIss, pages, entry.doi ? `DOI ${entry.doi}` : ''].filter(Boolean);
  return parts.join(', ') + '.';
}

export function formatCitation(
  entry: CitationEntry,
  style: CitationStyle,
): string {
  try {
    if (style === 'gb-t7714') return gbT7714(entry);
    if (style === 'apa-7') return apa7(entry);
    if (style === 'mla-9') return mla9(entry);
  } catch {
    // 任何异常回退到通用格式
  }
  return `${entry.authors}. ${entry.year}. ${entry.title}. ${entry.journal}.`;
}

export function parseBibTeXLike(raw: string): Partial<CitationEntry> {
  // 极简 BibTeX 解析：@xxx { key = {value} }
  const out: Partial<CitationEntry> = {};
  const m = raw.match(/@\w+\s*\{([\s\S]*?)\,\s*\n\s*\}/);
  const body = m ? m[1]! : raw;
  const kv = body.matchAll(/(\w+)\s*=\s*[{"]([\s\S]*?)[}"]/g);
  for (const [, k, v] of kv) {
    const key = String(k).toLowerCase();
    const val = String(v).trim().replace(/\n+/g, ' ');
    if (key === 'author' || key === 'authors') out.authors = val;
    else if (key === 'year') out.year = val;
    else if (key === 'title') out.title = val;
    else if (key === 'journal') out.journal = val;
    else if (key === 'volume') out.volume = val;
    else if (key === 'number' || key === 'issue') out.issue = val;
    else if (key === 'pages') out.pages = val;
    else if (key === 'doi') out.doi = val;
  }
  return out;
}

// ===== Demo =====
export const demoApi = {
  seed: () =>
    request<{
      projectId: number;
      papers: { paperA: Paper; paperB: Paper };
      message: string;
    }>('/api/demo/seed', { method: 'POST' }),
};

// ===== 小迹本地意图解析（无 key 模式） =====
// 与文档要求一致：在无真实模型时，用显式规则给出字段建议，并明确标识来源。
export function parseCopilotMessage(
  text: string,
  availablePapers: Paper[],
  currentProjectId: number | null,
): CopilotParsedTask {
  const trimmed = text.trim();
  const task: CopilotParsedTask = {
    projectId: currentProjectId,
    question: trimmed,
    selectedPaperIds: [],
    intent: 'search',
  };

  // 识别意图
  if (/比较|对比|差异|随访|对比/i.test(trimmed)) task.intent = 'compare';
  else if (/核验|验证|引用|引文|原文|第几页/i.test(trimmed)) task.intent = 'verify';
  else if (/提取|抽取|汇总|列出|给我/i.test(trimmed)) task.intent = 'extract';

  // 从文本提取可能的文献编号/标题片段
  const picked: Paper[] = [];
  const lower = trimmed.toLowerCase();
  for (const p of availablePapers) {
    if (!p.title) continue;
    if (lower.includes(p.title.toLowerCase())) picked.push(p);
  }
  if (picked.length === 0 && availablePapers.length >= 2 && /这两|这三|两篇|三篇/i.test(trimmed)) {
    picked.push(availablePapers[0]!, availablePapers[1]!);
  }
  task.selectedPaperIds = picked.map((p) => p.id);

  // 缺失检测
  task.missingPapers = [];
  const missingMatch = trimmed.match(/(.{2,20})(?:未上传|没上传|缺失|不在列表)/g);
  if (missingMatch) {
    for (const m of missingMatch) {
      const name = m.replace(/(未上传|没上传|缺失|不在列表)$/, '').trim();
      task.missingPapers.push(name);
    }
  }

  // 研究人群
  const pop = trimmed.match(/(成人|儿童|老年|青少年|孕妇|婴儿|患者|健康人)/);
  task.population = pop?.[1] ?? null;

  // 比较维度
  const dims: string[] = [];
  if (/随访|follow-?up/i.test(trimmed)) dims.push('随访时间');
  if (/样本量|人数|例数/i.test(trimmed)) dims.push('样本量');
  if (/终点|primary|主要终点/i.test(trimmed)) dims.push('主要终点');
  if (/风险|hazard|HR|RR|OR/i.test(trimmed)) dims.push('效应量');
  if (/结论|发现|结果/i.test(trimmed)) dims.push('结论');
  task.dimensions = dims;

  // 输出格式
  if (/表格|表/i.test(trimmed)) task.format = 'table';
  else if (/叙述|文本|paragraph/i.test(trimmed)) task.format = 'narrative';
  else if (/都|两种|均可/i.test(trimmed)) task.format = 'both';

  return task;
}
export interface WikiTopic { id: number; title: string }
export interface WikiEntry { citationId:number; statement:string; question:string; paperId:number; paperTitle:string; page:number; quote:string }
export interface TopicBrief {
  summary: string;
  sources: {paperId:number; title:string; page:number; text:string; path:string}[];
}
export const wikiApi = {
  brief:(project:number,topic:number)=>request<TopicBrief>(`/api/projects/${project}/wiki/${topic}/brief`,{method:'POST'}),
  topics:(project:number)=>request<WikiTopic[]>(`/api/projects/${project}/wiki`),
  save:(project:number,title:string)=>request<WikiTopic>(`/api/projects/${project}/wiki`,{method:'POST',body:JSON.stringify({title})}),
  entries:(project:number,topic:number)=>request<WikiEntry[]>(`/api/projects/${project}/wiki/${topic}`),
};

export type ReviewPage = { paper: number; page: number };
export type MedicalAssessment = {
  evidence: {source: ReviewPage; quote: string; gene: string; drug: string; result: string; box: number[]}[];
  assessment: string;
  rationale: string;
};
export const medicalReview = {
  image: (project: number, ref: ReviewPage) =>
    `${API_BASE}/api/projects/${project}/medical-review/${ref.paper}/${ref.page}`,
  assess: (project: number, question: string, pages: ReviewPage[]) =>
    request<MedicalAssessment>(`/api/projects/${project}/medical-review`, {
      method: 'POST', body: JSON.stringify({question,pages})
    })
};

export interface CorpusPaper {id:string;title:string;year:string;types:string[];terms:string[];journal:string}
interface CorpusCount {term:string;count:number}
export interface CorpusResults {total:number;matched:number;offset:number;papers:CorpusPaper[];concepts:CorpusCount[];designs:CorpusCount[]}
// Bibliographic fields may contain both raw and entity-encoded inline markup.
// Decode only formatting syntax; React still renders the result as text.
function plainPaper(p: CorpusPaper): CorpusPaper {
  const title = p.title.replace(/&amp;/gi, '&').replace(/&lt;/gi, '<').replace(/&gt;/gi, '>')
    .replace(/<\/?(?:i|b|em|strong|sub|sup|italic|bold|inf|scp|u)>/gi, '');
  return {...p, title};
}
export const corpusApi = {
  related:(id:string)=>request<{paper:CorpusPaper; sharedTerms:string[]; score:number}[]>('/api/corpus/related?id='+encodeURIComponent(id)).then(rows=>rows.map(row=>({...row,paper:plainPaper(row.paper)}))),
  neighbors:(id:string)=>request<{term:string;shared:number;pmids:string[]}[]>('/api/corpus/neighbors?id='+encodeURIComponent(id)),
  search:(q:string,design:string,concept:string,offset:number)=>request<CorpusResults>('/api/corpus?'+new URLSearchParams({q,design,concept,offset:String(offset)})).then(data=>({...data,papers:data.papers.map(plainPaper)})),
  guide:(question:string,ids:string[])=>request<{summary:string}>('/api/corpus/guide',{method:'POST',body:JSON.stringify({question,ids})})
};

export interface MethodCell {entities:string[];dimension:string; cue:string; quote:string; locator:string; url:string; page:number}
export interface MethodStudy {id:string;title:string;author:string;license:string;paperId:number|null;cells:Record<string,MethodCell>}
export interface MethodReport {entityCounts:Record<string,number>;terms:string[];indexed:number;matchingRecords:number;openStudies:number;matchedUploads:number;withEvidence:number;cueCounts:Record<string,number>;studies:MethodStudy[];offset:number}
export function compareMethods(question:string,project:number|null,offset:number,entity="") {
  const query=new URLSearchParams({question,entity,offset:String(offset)});
  if(project!==null)query.set('project',String(project));
  return request<MethodReport>('/api/corpus/methods?'+query);
}

export function methodGuide(question:string,project:number|null,offset:number,entity=""){
  return request<{text:string;mode:string}>('/api/corpus/methods/guide',{method:'POST',body:JSON.stringify({question,project,offset,entity})});
}
export type PipelineSnapshot = {
  id:string;question:string;restoredFrom:string|null;
  sources:{paper:number;page:number;quote:string;status:string}[];
  events:{step:string;detail:string;at:string}[];
};
export const pipelineApi = {
  history:(project:number)=>request<PipelineSnapshot[]>(`/api/projects/${project}/evidence-pipeline`),
  run:(project:number,question:string)=>request<PipelineSnapshot>(`/api/projects/${project}/evidence-pipeline`,{method:'POST',body:JSON.stringify({question})}),
  restore:(project:number,id:string)=>request<PipelineSnapshot>(`/api/projects/${project}/evidence-pipeline/${id}/restore`,{method:'POST'})
};
