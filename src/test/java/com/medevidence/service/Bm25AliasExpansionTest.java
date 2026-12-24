package com.medevidence.service;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * BM25 跨语言别名扩展回归测试。
 *
 * 场景：仅选择论文 B（不含任何中文"糖化血红蛋白"文本，只有英文 HbA1c）
 *       搜索"糖化血红蛋白"必须返回结果。
 *
 * 根因历史：旧实现先分词（2-gram）再逐片段扩别名，"糖化血红蛋白"切成
 *           "糖化/血红/红蛋/蛋白"后任何片段单独都命不中别名表，
 *           最终 queryTokens 只含中文 2-gram，在只含英文的论文 B 里零匹配。
 *
 * 修复：expandQueryTokens 先拿完整规范化查询体查别名字典，命中则直接并入所有别名。
 */
public class Bm25AliasExpansionTest {

    @Test
    void wholeQueryAliasExpansion_shouldBridgeChineseToEnglishHbA1c() {
        Set<String> tokens = AliasDictionary.expand(NormalizeUtil.normalize("糖化血红蛋白"));
        assertTrue(tokens.contains("hba1c"),
                "完整中文术语应直接展开到英文 hba1c，实际：" + tokens);
        assertTrue(tokens.contains("糖化血红蛋白"),
                "应含中文原词，实际：" + tokens);
    }

    @Test
    void hb1acHistoricalMisspelling_shouldAlsoResolveToHbA1cFamily() {
        Set<String> tokens = AliasDictionary.expand(NormalizeUtil.normalize("hb1ac"));
        assertTrue(tokens.contains("hba1c"),
                "历史误拼 hb1ac 应 resolve 到 canonical hba1c，实际：" + tokens);
        assertTrue(tokens.contains("糖化血红蛋白"),
                "hb1ac 应能跨到中文别名，实际：" + tokens);
    }

    @Test
    void mixedEnglishWordBoundary_shouldPreserveHbA1cAsSingleToken() {
        List<String> tokens = MixedLanguageTokenizer.tokenize(
                "Primary outcome: HbA1c at 24 weeks.");
        assertTrue(tokens.contains("hba1c"),
                "HbA1c 应被识别为完整英文单词 token，实际：" + tokens);
    }

    @Test
    void chinese2gram_shouldStillWorkForPureChineseQueries() {
        List<String> tokens = MixedLanguageTokenizer.tokenize("收缩压水平");
        assertTrue(tokens.contains("收缩"), "应含 2-gram 收缩，实际：" + tokens);
        assertTrue(tokens.contains("缩压"), "应含 2-gram 缩压，实际：" + tokens);
        assertTrue(tokens.contains("压水"), "应含 2-gram 压水，实际：" + tokens);
        assertTrue(tokens.contains("水平"), "应含 2-gram 水平，实际：" + tokens);
    }

    @Test
    void stopwords_shouldNotClogQueryOrScoring() {
        List<String> tokens = MixedLanguageTokenizer.tokenizeForScore(
                "the study shows that patients with hypertension");
        assertTrue(tokens.stream().noneMatch(t ->
                MixedLanguageTokenizer.STOPWORDS.contains(t)),
                "停用词不应出现在 tokenizeForScore 结果里：" + tokens);
        assertTrue(tokens.contains("hypertension"),
                "有效英文词应保留：" + tokens);
    }
}