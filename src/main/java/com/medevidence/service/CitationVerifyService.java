package com.medevidence.service;

import com.medevidence.model.EvidenceChunk;
import com.medevidence.model.Paper;
import com.medevidence.model.PaperPage;
import com.medevidence.repository.EvidenceChunkRepository;
import com.medevidence.repository.PaperPageRepository;
import com.medevidence.repository.PaperRepository;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 引用逐字核验：严格检查 citation 的 paperId / pageNumber / exactQuote
 * 是否真的出现在该页的规范化文本中。
 *
 * 返回值的 verifyStatus：
 *   verified  —— 匹配成功
 *   failed    —— 明确失败（附 verifyMessage 说明失败原因）
 */
@Service
public class CitationVerifyService {

    private final PaperRepository paperRepository;
    private final PaperPageRepository pageRepository;
    private final EvidenceChunkRepository chunkRepository;

    public CitationVerifyService(PaperRepository paperRepository,
                                 PaperPageRepository pageRepository,
                                 EvidenceChunkRepository chunkRepository) {
        this.paperRepository = paperRepository;
        this.pageRepository = pageRepository;
        this.chunkRepository = chunkRepository;
    }

    /**
     * 对一条引用做逐字核验。
     * @param projectId 所属项目，用来隔离不同库
     * @param paperId 声明的论文
     * @param pageNumber 声明的物理页码
     * @param exactQuote 用户（或模型）给出的精确引文
     * @return VerifyResult，永远非 null
     */
    public VerifyResult verify(long projectId, long paperId, int pageNumber, String exactQuote) {
        // 论文是否存在、是否属于本项目
        Paper paper = paperRepository.findById(paperId);
        if (paper == null || paper.projectId() != projectId) {
            String quoteNorm = exactQuote == null ? "" : NormalizeUtil.normalize(exactQuote);
            return VerifyResult.wrongPaper(quoteNorm);
        }
        if (!"succeeded".equals(paper.parseStatus())) {
            String quoteNorm = exactQuote == null ? "" : NormalizeUtil.normalize(exactQuote);
            return VerifyResult.missing(quoteNorm);
        }

        // 引文空检查
        if (exactQuote == null || exactQuote.isBlank()) {
            return VerifyResult.emptyQuote();
        }
        String quoteNorm = NormalizeUtil.normalize(exactQuote);
        if (quoteNorm.length() < 4) {
            return VerifyResult.emptyQuote();
        }

        // 页码是否越界
        if (pageNumber < 1 || pageNumber > paper.pageCount()) {
            return VerifyResult.outOfRange(paper.pageCount());
        }

        // 查该页原文
        PaperPage page = pageRepository.findByPaperAndPage(paperId, pageNumber);
        if (page == null) {
            return VerifyResult.missing(quoteNorm);
        }
        String pageNorm = page.normalizedText();

        // 当前页精确规范化子串匹配 → CONFIRMED
        int idx = pageNorm.indexOf(quoteNorm);
        if (idx >= 0) {
            EvidenceChunk matched = findChunkContaining(paperId, pageNumber, quoteNorm);
            return VerifyResult.confirmed(
                    matched == null ? null : matched.id(),
                    quoteNorm,
                    contextAround(exactQuote, page.text())
            );
        }

        // 同论文其他页精确 → WRONG_PAGE
        Integer otherPage = findQuoteAnyPage(paperId, quoteNorm);
        if (otherPage != null && otherPage != pageNumber) {
            return VerifyResult.wrongPage(otherPage, quoteNorm);
        }

        // 同项目其他论文精确 → WRONG_PAPER
        Long otherPaperId = findQuoteAnyPaper(projectId, quoteNorm);
        if (otherPaperId != null) {
            return VerifyResult.wrongPaper(quoteNorm);
        }

        // 最后模糊兜底：当前页改写检测 → PARAPHRASED
        if (isLikelyRewritten(pageNorm, quoteNorm)) {
            return VerifyResult.paraphrased(quoteNorm, contextAround(exactQuote, page.text()));
        }

        // 完全找不到 → MISSING
        return VerifyResult.missing(quoteNorm);
    }

    /** 返回引文附近的原文上下文（前后各若干字符）。 */
    private String contextAround(String quote, String pageText) {
        if (pageText == null || quote == null) return null;
        int idx = pageText.indexOf(quote);
        if (idx < 0) {
            // 去掉多余空格再试
            idx = pageText.replaceAll("\\s+", " ").indexOf(quote.replaceAll("\\s+", " "));
        }
        if (idx < 0) return null;
        int start = Math.max(0, idx - 60);
        int end = Math.min(pageText.length(), idx + quote.length() + 60);
        String ctx = pageText.substring(start, end);
        if (start > 0) ctx = "..." + ctx;
        if (end < pageText.length()) ctx = ctx + "...";
        return ctx;
    }

    /** 在同项目的其他论文任意页找引文，用于识别 WRONG_PAPER。 */
    private Long findQuoteAnyPaper(long projectId, String quoteNorm) {
        List<Paper> papers = paperRepository.findByProjectId(projectId);
        for (Paper p : papers) {
            if (!"succeeded".equals(p.parseStatus())) continue;
            List<PaperPage> pages = pageRepository.findByPaperId(p.id());
            for (PaperPage pp : pages) {
                if (pp.normalizedText() != null && pp.normalizedText().contains(quoteNorm)) {
                    return p.id();
                }
            }
        }
        return null;
    }

    /** 在某页的 chunk 中定位包含该规范化引文的那条。 */
    private EvidenceChunk findChunkContaining(long paperId, int pageNumber, String quoteNorm) {
        List<EvidenceChunk> chunks = chunkRepository.findByPaperId(paperId);
        for (EvidenceChunk c : chunks) {
            if (c.pageNumber() != pageNumber) continue;
            if (c.normalizedText() == null) continue;
            if (c.normalizedText().contains(quoteNorm)) return c;
        }
        return null;
    }

    /** 在同一篇论文的任意页找规范化引文，用于定位错误页码。 */
    private Integer findQuoteAnyPage(long paperId, String quoteNorm) {
        List<PaperPage> pages = pageRepository.findByPaperId(paperId);
        for (PaperPage p : pages) {
            if (p.normalizedText() != null && p.normalizedText().contains(quoteNorm)) {
                return p.pageNumber();
            }
        }
        return null;
    }

    /**
     * 非常轻量的相似度检查：算最长公共子序列长度与 quote 长度之比。
     * 大于 0.8 认为疑似改写。O(n*m) 对医学引文几十上百字符够用。
     */
    private boolean isLikelyRewritten(String pageNorm, String quoteNorm) {
        if (pageNorm.isEmpty() || quoteNorm.isEmpty()) return false;
        int m = quoteNorm.length(), n = pageNorm.length();
        if (m > n) return false;
        // 滑动窗口：只要有任何一个窗口的 LCS/m 超过阈值就返回 true
        // 为简单起见，这里直接按 quoteNorm 全量做 LCS
        int[][] dp = new int[2][n + 1];
        for (int i = 1; i <= m; i++) {
            int cur = i & 1, prev = 1 - cur;
            for (int j = 1; j <= n; j++) {
                if (quoteNorm.charAt(i - 1) == pageNorm.charAt(j - 1)) {
                    dp[cur][j] = dp[prev][j - 1] + 1;
                } else {
                    dp[cur][j] = Math.max(dp[cur][j - 1], dp[prev][j]);
                }
            }
        }
        int lcs = dp[m & 1][n];
        return (double) lcs / m >= 0.8;
    }

    public enum VerifyStatus {
        CONFIRMED,       // 逐字匹配成功
        WRONG_PAGE,      // 引文在同论文其他页
        PARAPHRASED,     // 页码正确且有改写嫌疑（相似度 ≥ 0.8）
        WRONG_PAPER,     // 引文来自另一篇文献（或根本不在本论文）
        MISSING,         // 页码正确但找不到任何相似片段
        OUT_OF_RANGE,    // 页码越界
        EMPTY_QUOTE,     // 引文为空
        INVALID_CHARS    // 引文不可打印字符过多
    }

    public record VerifyResult(
            VerifyStatus status,
            Long chunkId,
            String message,
            String normalizedQuote,
            String context,
            Integer correctPage,
            Long correctPaperId
    ) {
        public static VerifyResult confirmed(Long chunkId, String normalizedQuote, String context) {
            return new VerifyResult(VerifyStatus.CONFIRMED, chunkId,
                    "引用核验通过：引文已在指定页码逐字匹配",
                    normalizedQuote, context, null, null);
        }
        public static VerifyResult wrongPage(int correctPage, String normalizedQuote) {
            return new VerifyResult(VerifyStatus.WRONG_PAGE, null,
                    "引用失败：页码错误。该引文实际出现在第 " + correctPage + " 页",
                    normalizedQuote, null, correctPage, null);
        }
        public static VerifyResult paraphrased(String normalizedQuote, String context) {
            return new VerifyResult(VerifyStatus.PARAPHRASED, null,
                    "引用失败：引文与指定页原文不逐字一致，疑似被改写",
                    normalizedQuote, context, null, null);
        }
        public static VerifyResult wrongPaper(String normalizedQuote) {
            return new VerifyResult(VerifyStatus.WRONG_PAPER, null,
                    "引用失败：引文来自另一篇文献（内容不存在于当前论文的任何页）",
                    normalizedQuote, null, null, null);
        }
        public static VerifyResult missing(String normalizedQuote) {
            return new VerifyResult(VerifyStatus.MISSING, null,
                    "引用失败：引文在指定页码找不到",
                    normalizedQuote, null, null, null);
        }
        public static VerifyResult outOfRange(int pageCount) {
            return new VerifyResult(VerifyStatus.OUT_OF_RANGE, null,
                    "引用失败：页码超出论文范围（共 " + pageCount + " 页）",
                    null, null, null, null);
        }
        public static VerifyResult emptyQuote() {
            return new VerifyResult(VerifyStatus.EMPTY_QUOTE, null,
                    "引用失败：引文为空或过短",
                    null, null, null, null);
        }
    }
}