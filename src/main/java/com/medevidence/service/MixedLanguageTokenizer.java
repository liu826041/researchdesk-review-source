package com.medevidence.service;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 中英混合文本分词：
 *  - 英文：小写化、保留字母数字连字符组成的完整 token（hba1c、type-2 等）；
 *  - 中文：按 2-gram 滑动窗口 + 单字做兜底（字太少时），兼顾单字信息；
 *  - 数字/小数点：保留为独立 token（用于 7.0、6.5 等指标值匹配）；
 *  - 同时去除极长 token（>40 字符）和纯标点/空白。
 *
 * 该分词器专为医学文本设计，不依赖 Lucene/IK 等重型库，避免引入额外依赖。
 */
public final class MixedLanguageTokenizer {
    private MixedLanguageTokenizer() {}

    /** 停用词（英+中）。停用词不参与 BM25 打分，但仍然出现在高亮里。 */
    public static final Set<String> STOPWORDS = Set.of(
            // 英文常见停用词
            "the", "a", "an", "is", "are", "was", "were", "be", "been", "being",
            "have", "has", "had", "do", "does", "did", "will", "would", "shall", "should",
            "can", "could", "may", "might", "must", "need", "dare", "ought", "used",
            "to", "of", "in", "for", "on", "with", "at", "by", "from", "as",
            "into", "through", "during", "before", "after", "above", "below", "between",
            "out", "off", "over", "under", "again", "further", "then", "once", "here",
            "there", "when", "where", "why", "how", "all", "any", "both", "each",
            "few", "more", "most", "other", "some", "such", "no", "nor", "not",
            "only", "own", "same", "so", "than", "too", "very", "just", "about",
            "up", "down", "that", "this", "these", "those", "and", "but", "or",
            "if", "because", "while", "although", "however", "also",
            "patients", "patient", "study", "group", "groups",
            // 中文常见停用词
            "的", "了", "和", "与", "或", "在", "是", "对", "于", "及",
            "等", "其中", "为", "及其", "以及", "通过", "进行", "采用",
            "表示", "说明", "结果", "显示", "可见", "表明", "同时", "方面", "可以",
            "一个", "一些", "一种", "一类", "一项", "本", "该", "此", "中",
            "后", "前", "以上", "以下", "以内", "以外", "之后", "之前",
            "但", "并且", "而且", "然而", "虽然", "如果", "因此", "所以", "从而",
            "我们", "他们", "研究", "患者", "病例", "治疗", "对照组", "实验组"
    );

    /**
     * 英文单词 / 连续数字 token。
     * 字符类内 '-' 放在末尾无需转义（避免 Java 字符串 "\-" 非法转义警告）；
     * '.' 在字符类里默认是字面量，匹配诸如 type-2、hba1c、6.5 等。
     */
    private static final Pattern ENGLISH_OR_NUMBER = Pattern.compile(
            "[a-z][a-z0-9.-]*|[0-9][0-9.]*"
    );

    /**
     * 将原始文本切成 token 序列（保留顺序、会有重复，供词频统计）。
     * 返回已做 normalize 的 token。
     */
    public static List<String> tokenize(String raw) {
        if (raw == null) return List.of();
        // 轻量规范化：全角→半角 + 小写化 + 保留英文词间空白（这一点是 NormalizeUtil.normalize 做不到的）
        String normalized = normalizeKeepSpaces(raw);
        List<String> tokens = new ArrayList<>();

        // 英文 + 数字 token（空格已保留，matcher 可以正确切出独立单词）
        Matcher en = ENGLISH_OR_NUMBER.matcher(normalized);
        while (en.find()) {
            String t = en.group();
            if (t.length() >= 2) tokens.add(t);
        }

        // 中文 token：2-gram 滑动 + 单字兜底（如果连续中文少于 2 字）
        String onlyCn = normalized.replaceAll("[^\u4e00-\u9fa5]+", " ").trim();
        if (!onlyCn.isEmpty()) {
            for (String seg : onlyCn.split("\\s+")) {
                if (seg.isEmpty()) continue;
                if (seg.length() == 1) {
                    tokens.add(seg);
                } else {
                    for (int i = 0; i + 2 <= seg.length(); i++) {
                        tokens.add(seg.substring(i, i + 2));
                    }
                    // 若段长 >2，再追加最后一个单字，保证边界不丢
                    tokens.add(String.valueOf(seg.charAt(seg.length() - 1)));
                }
            }
        }
        return tokens;
    }

    /**
     * 轻量 normalize：只做全角→半角 + 小写化 + 保留英文词间空白。
     * 与 {@link NormalizeUtil#normalize(String)} 的区别：后者会把所有空白删掉，
     * 用于逐字子串匹配；但分词器需要保留空白才能正确切出英文单词。
     * 所有非中英数字标点（包括多语言标点、emoji）都替换为单空格，作为天然分隔符。
     */
    private static String normalizeKeepSpaces(String raw) {
        if (raw == null) return "";
        StringBuilder sb = new StringBuilder(raw.length());
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (c == '\u3000') sb.append(' ');               // 全角空格 → 半角
            else if (c >= 0xFF01 && c <= 0xFF5E) sb.append((char) (c - 0xFEE0));  // 全角 ASCII → 半角
            else sb.append(c);
        }
        String s = sb.toString().toLowerCase();
        // 保留：字母、数字、中文、空白；把其余全部替换为单空格（作为英文/数字/中文的天然分隔符）
        s = s.replaceAll("[^a-z0-9\u4e00-\u9fa5\\s]+", " ");
        // 连续空白合并为单空格
        s = s.replaceAll("\\s+", " ").trim();
        return s;
    }

    /** 过滤掉停用词后的 token 列表（用于 BM25 打分）。 */
    public static List<String> tokenizeForScore(String raw) {
        List<String> all = tokenize(raw);
        List<String> out = new ArrayList<>(all.size());
        for (String t : all) {
            if (!STOPWORDS.contains(t) && t.length() <= 40) out.add(t);
        }
        return out;
    }
}