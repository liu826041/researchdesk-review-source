package com.medevidence.service;

import com.medevidence.model.EvidenceChunk;
import com.medevidence.model.Paper;
import com.medevidence.model.ScoredChunk;
import com.medevidence.repository.EvidenceChunkRepository;
import com.medevidence.repository.PaperRepository;
import org.springframework.stereotype.Service;

import java.util.*;

/**
 * 轻量 BM25 检索：原生 Java 实现，中英混合分词 + 医学别名扩展，
 * scope 可限定在项目全量或所选文献子集，返回带归一化分数与高亮片段的 ScoredChunk。
 * k1 = 1.2，b = 0.75，avgdl 每次从候选集实时估计。
 */
@Service
public class Bm25Service {

    /** BM25 参数 k1，控制词频影响，典型值 1.2~2.0。 */
    private static final double K1 = 1.2;
    /** BM25 参数 b，控制文档长度归一化，0 = 不归一化，1 = 完全归一化。 */
    private static final double B = 0.75;
    /** 默认返回前 50 条。 */
    private static final int DEFAULT_TOPK = 50;
    /** snippet 窗口半径（字符数）。 */
    private static final int SNIPPET_RADIUS = 80;
    /** BM25 打分下限阈值，低于此值视为零结果（去除噪声）。 */
    private static final double MIN_SCORE_THRESHOLD = 0.01;

    private final EvidenceChunkRepository chunkRepo;
    private final PaperRepository paperRepo;

    public Bm25Service(EvidenceChunkRepository chunkRepo,
                       PaperRepository paperRepo) {
        this.chunkRepo = chunkRepo;
        this.paperRepo = paperRepo;
    }

    /**
     * 项目内 BM25 检索，不限定文献范围。
     */
    public List<ScoredChunk> search(long projectId, String query) {
        return search(projectId, query, null, DEFAULT_TOPK);
    }

    /**
     * scope 感知的 BM25 检索。
     *
     * @param projectId     必须存在
     * @param query         用户查询（可为中/英/混排）
     * @param scopePaperIds 可选：限定在这些 paperId 子集内（必须属于该 project）；null 或空则退回项目全量
     * @param topK          最多返回条数
     */
    public List<ScoredChunk> search(long projectId, String query,
                                     List<Long> scopePaperIds, int topK) {
        // 拉取候选集合（scope 感知，但不做关键词过滤）
        List<Long> candidatePaperIds = getCandidatePaperIds(projectId, scopePaperIds);
        if (candidatePaperIds.isEmpty()) {
            return List.of();
        }

        // 加载候选 paper 的所有 chunk
        List<EvidenceChunk> candidates = chunkRepo.findByPaperIds(candidatePaperIds);
        if (candidates.isEmpty()) return List.of();

        // 空查询兜底：直接按 paperId, pageNumber, startOffset 顺序返回前 topK 个 chunk，
        // score = 0，matched 空。这样「未指定问题」的场景仍能让下游 ClaimAgent 正常运行
        // （例如单元测试里 question=null 时，模板化 claim 依然可以逐 chunk 生成）。
        if (query == null || query.isBlank()) {
            List<EvidenceChunk> sorted = new ArrayList<>(candidates);
            sorted.sort(Comparator
                    .comparingLong(EvidenceChunk::paperId)
                    .thenComparingInt(EvidenceChunk::pageNumber)
                    .thenComparingInt(EvidenceChunk::startOffset));
            int limit = Math.min(topK, sorted.size());
            List<ScoredChunk> result = new ArrayList<>(limit);
            Map<Long, String> titleCache = new HashMap<>();
            for (int i = 0; i < limit; i++) {
                EvidenceChunk chunk = sorted.get(i);
                String paperTitle = titleCache.computeIfAbsent(chunk.paperId(), id -> {
                    Paper p = paperRepo.findById(id);
                    return p == null ? "未知文献 (ID=" + id + ")" : p.title();
                });
                result.add(new ScoredChunk(
                        chunk.id(), chunk.paperId(), paperTitle,
                        chunk.pageNumber(), chunk.section(),
                        chunk.text(), chunk.normalizedText(),
                        chunk.startOffset(), chunk.endOffset(),
                        0.0, Map.of(), ""));
            }
            return result;
        }

        // 处理 query：分词 → 停用词过滤 → 别名扩展 → 去重
        List<String> queryTokens = expandQueryTokens(query);
        if (queryTokens.isEmpty()) return List.of();

        // 预计算每个 chunk 的词频（TF）+ 全局文档长度 + DF
        //    chunkTfs.get(i) -> (term -> freq)
        List<Map<String, Integer>> chunkTfs = new ArrayList<>(candidates.size());
        // 每个 chunk 对应一个仅包含 query term 的 matched map
        List<Map<String, Integer>> chunkMatchedList = new ArrayList<>(candidates.size());
        long totalLen = 0;
        Map<String, Integer> df = new HashMap<>();

        for (EvidenceChunk chunk : candidates) {
            List<String> tokens = MixedLanguageTokenizer.tokenizeForScore(chunk.text());
            totalLen += tokens.size();

            Map<String, Integer> tfMap = new HashMap<>();
            for (String t : tokens) {
                tfMap.merge(t, 1, Integer::sum);
            }
            chunkTfs.add(tfMap);

            // 收集 matched term（仅 query tokens）
            Map<String, Integer> matched = new HashMap<>();
            for (String qt : queryTokens) {
                if (tfMap.containsKey(qt)) {
                    int freq = tfMap.get(qt);
                    matched.put(qt, freq);
                    df.merge(qt, 1, Integer::sum);
                }
            }
            chunkMatchedList.add(matched);
        }

        // 计算 avgdl + IDF
        int N = candidates.size();
        double avgdl = N == 0 ? 0 : (double) totalLen / N;
        Map<String, Double> idf = new HashMap<>(queryTokens.size());
        for (String qt : queryTokens) {
            int dft = df.getOrDefault(qt, 0);
            // 经典 BM25 IDF：log((N - df + 0.5) / (df + 0.5) + 1)
            double idfVal = Math.log(((double) N - dft + 0.5) / (dft + 0.5) + 1.0);
            idf.put(qt, idfVal);
        }

        // 计算每个 chunk 的 BM25 分数
        List<double[]> scores = new ArrayList<>(N);
        for (int i = 0; i < N; i++) {
            Map<String, Integer> tfMap = chunkTfs.get(i);
            int dl = tfMap.values().stream().mapToInt(Integer::intValue).sum();
            double denom = K1 * (1 - B + B * (avgdl == 0 ? 1.0 : (double) dl / avgdl));

            double score = 0.0;
            // chunkMatchedList.get(i) 就是 matched 结果
            for (Map.Entry<String, Integer> entry : chunkMatchedList.get(i).entrySet()) {
                String qt = entry.getKey();
                int tf = entry.getValue();
                double numerator = tf * (K1 + 1);
                score += idf.getOrDefault(qt, 0.0) * numerator / (tf + denom);
            }
            scores.add(new double[]{i, score});
        }

        // 排序 + 截断 TopK
        //    先按 score 降序，同分时保持 paper_id, page_number, start_offset 自然顺序
        //    但因 scores 是按 candidates 顺序排的，用稳定排序时同分会保留原相对顺序
        Integer[] order = new Integer[N];
        for (int i = 0; i < N; i++) order[i] = i;
        final List<double[]> finalScores = scores;
        Arrays.sort(order, (a, b) -> Double.compare(finalScores.get(b)[1], finalScores.get(a)[1]));

        int limit = Math.min(topK, N);
        List<ScoredChunk> result = new ArrayList<>(limit);
        // paper title 缓存，避免重复查库
        Map<Long, String> titleCache = new HashMap<>();

        for (int idx = 0; idx < limit; idx++) {
            int i = order[idx];
            double score = finalScores.get(i)[1];
            if (score < MIN_SCORE_THRESHOLD) break;

            EvidenceChunk chunk = candidates.get(i);
            String paperTitle = titleCache.computeIfAbsent(chunk.paperId(), id -> {
                Paper p = paperRepo.findById(id);
                return p == null ? "未知文献 (ID=" + id + ")" : p.title();
            });

            Map<String, Integer> matched = chunkMatchedList.get(i);
            result.add(new ScoredChunk(
                    chunk.id(), chunk.paperId(), paperTitle,
                    chunk.pageNumber(), chunk.section(),
                    chunk.text(), chunk.normalizedText(),
                    chunk.startOffset(), chunk.endOffset(),
                    score, matched == null ? Map.of() : matched,
                    makeSnippet(chunk.text(), matched == null ? Set.of() : matched.keySet(), SNIPPET_RADIUS)
            ));
        }
        return result;
    }

    /** 处理候选 paperId 范围：取 project 下所有 paper，若传 scope 则与之取交集。 */
    List<Long> getCandidatePaperIds(long projectId, List<Long> scopePaperIds) {
        List<Long> projectPapers = paperRepo.findByProjectId(projectId)
                .stream().map(Paper::id).toList();
        if (projectPapers.isEmpty()) return List.of();
        if (scopePaperIds == null || scopePaperIds.isEmpty()) return projectPapers;
        // 交叉取交集 + 合法性校验
        List<Long> cross = new ArrayList<>();
        Set<Long> projectSet = new HashSet<>(projectPapers);
        for (Long id : scopePaperIds) {
            if (id != null && projectSet.contains(id)) cross.add(id);
        }
        return cross;
    }

    /**
     * 完整中文术语先扩别名，再做细粒度分词覆盖；英文按单词边界，每个英文词扩别名。
     * 用 LinkedHashSet 保证原序，别名集合优先。
     *
     * 关键设计：例如中文查询 "糖化血红蛋白" 分词后变成 "糖化/血红/红蛋/蛋白"
     * 等 2-gram 片段，这些片段单独在别名表里命中不到 HbA1c/glycated hemoglobin。
     * 因此先拿完整规范化查询体查别名，命中则直接并入所有别名，同时保留分词
     * 片段做补充覆盖。
     */
    private List<String> expandQueryTokens(String query) {
        Set<String> out = new LinkedHashSet<>();
        String whole = NormalizeUtil.normalize(query);
        if (!whole.isEmpty()) {
            // 完整查询体查别名（跨语言主通道）
            out.addAll(AliasDictionary.expand(whole));
        }
        // 再跑分词：英文按单词边界、中文 2-gram + 单字兜底
        List<String> base = MixedLanguageTokenizer.tokenizeForScore(query);
        for (String t : base) {
            if (MixedLanguageTokenizer.STOPWORDS.contains(t)) continue;
            out.addAll(AliasDictionary.expand(t));
        }
        return new ArrayList<>(out);
    }

    /**
     * 在 chunk.text 里找第一个命中的 term（子串匹配，不区分大小写/全半角），
     * 取前后 SNIPPET_RADIUS 字符作为高亮片段；若没有命中则直接截前若干字符兜底。
     */
    private String makeSnippet(String text, Set<String> matchedTerms, int radius) {
        if (text == null || text.isEmpty()) return "";
        String norm = NormalizeUtil.normalize(text);
        int center = -1;
        for (String term : matchedTerms) {
            int idx = norm.indexOf(term);
            if (idx >= 0) { center = idx; break; }
        }
        if (center < 0) {
            // 兜底：前 160 字符
            return text.length() > 160 ? text.substring(0, 160) + "..." : text;
        }
        int start = Math.max(0, center - radius);
        int end = Math.min(text.length(), center + radius);
        String snippet = text.substring(start, end);
        StringBuilder sb = new StringBuilder();
        if (start > 0) sb.append("...");
        sb.append(snippet);
        if (end < text.length()) sb.append("...");
        return sb.toString();
    }
}
