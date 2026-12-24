// 统一对齐后端 record/DTO。字段可选表示当前实例尚未完整。
export type Project = {
  id: number;
  name: string;
  description?: string | null;
  createdAt?: string;
};

export type Paper = {
  id: number;
  projectId: number;
  title: string;
  authors?: string | null;
  year?: number | null;
  pageCount: number;
  storedName?: string | null;
  createdAt?: string;
};

export type PaperPage = {
  paperId: number;
  pageNumber: number;
  text: string;
};

export type EvidenceChunk = {
  id: number;
  paperId: number;
  pageNumber: number;
  startOffset: number;
  endOffset: number;
  text: string;
};

/** BM25 检索结果 —— 带归一化分数、命中词频、高亮片段。与后端 ScoredChunk record 对齐。 */
export type ScoredChunk = {
  id: number;
  paperId: number;
  pageNumber: number;
  startOffset: number;
  endOffset: number;
  text: string;
  /** BM25 原始分数。 */
  score: number;
  /** 0~1 区间归一化分数（后端按 top1 做 max 归一化）。 */
  normalizedScore: number;
  /** 该 chunk 中命中的词（lowercase）及其出现频次。 */
  matchedTerms: Record<string, number>;
  /** 基于 hit span 构造的高亮摘要，空表示未生成。 */
  snippet: string | null;
};

export type CitationVerifyStatus =
  | 'CONFIRMED'
  | 'WRONG_PAGE'
  | 'WRONG_PAPER'
  | 'OUT_OF_RANGE'
  | 'EMPTY_QUOTE'
  | 'MISSING'
  | 'INVALID_CHARS'
  | 'EXACT_SAME_PAGE'
  | 'EXACT_OTHER_PAGE'
  | 'EXACT_OTHER_PAPER'
  | 'PARAPHRASED'
  | 'NO_MATCH';

export type CitationVerifyResult = {
  status: CitationVerifyStatus;
  correctPage?: number | null;
  message?: string;
  context?: string | null;
  quote: string;
  matchPaperId?: number | null;
  matchPageNumber?: number | null;
  matchedText?: string | null;
  similarity?: number | null;
  note?: string | null;
};

export type ReadingStatus =
  | 'queued'
  | 'running'
  | 'succeeded'
  | 'done'
  | 'failed';

export type ReadingTask = {
  id: number;
  projectId: number;
  question: string;
  mode?: string;
  status: ReadingStatus;
  startedAt?: string | null;
  finishedAt?: string | null;
  errorMessage?: string | null;
  createdAt?: string;
};

export type Citation = {
  id: number;
  claimId: number;
  chunkId?: number | null;
  paperId: number;
  paperTitle?: string | null;
  pageNumber: number;
  exactQuote: string;
  verifyStatus?: CitationVerifyStatus | null;
  verifyMessage?: string | null;
};

export type Claim = {
  id: number;
  taskId: number;
  statement?: string | null;
  claimText: string;
  normalizedText?: string | null;
  category?: string | null;
  supportStatus?: string | null;
  paperId?: number | null;
  pageNumber?: number | null;
  isSupporting?: boolean | null;
  createdAt?: string;
  citations?: Citation[];
};

export type AgentRun = {
  id: number;
  taskId: number;
  agentName: string;
  outputText?: string | null;
  errorMessage?: string | null;
  status: string;
  stepOrder?: number | null;
  startedAt?: string | null;
  finishedAt?: string | null;
  message?: string | null;
};

export type TaskView = {
  task: ReadingTask;
  claims: Claim[];
  runs: AgentRun[];
};

export type CompareGroup = {
  representativeClaim: Claim;
  memberCount: number;
  members: Array<{
    claim: Claim;
    paperId: number;
    pageNumber: number;
  }>;
};

export type ComparisonResult = {
  groupCount: number;
  claimCount: number;
  groups: CompareGroup[];
};

export type AgentsStatus = {
  llmConfigured: boolean;
  mode: 'llm' | 'local-retrieve';
};

// === 小迹 解析产物 ===
export type CopilotParsedTask = {
  projectId: number | null;
  question: string;
  selectedPaperIds: number[];
  population?: string | null;
  dimensions?: string[];
  format?: 'table' | 'narrative' | 'both';
  missingPapers?: string[];
  intent: 'compare' | 'search' | 'verify' | 'extract';
};

// === 统计核读 ===
export type StatsHit = {
  metric: 'OR' | 'HR' | 'RR' | 'β' | 'CI' | 'P';
  metricLabel: string;
  valueRaw?: string | null;
  ciRaw?: string | null;
  pRaw?: string | null;
  snippet: string;
  paperId: number;
  paperTitle: string;
  pageNumber: number;
};

export type StatsExtractResponse = {
  paperCount: number;
  hitCount: number;
  hits: StatsHit[];
  missingReasons: string[];
};

// === 引文格式 ===
export type CitationEntry = {
  authors: string;
  year: string;
  title: string;
  journal: string;
  volume?: string;
  issue?: string;
  pages?: string;
  doi?: string;
};

export type CitationStyle = 'gb-t7714' | 'apa-7' | 'mla-9';