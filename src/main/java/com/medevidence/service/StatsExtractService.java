package com.medevidence.service;

import com.medevidence.model.Paper;
import com.medevidence.model.PaperPage;
import com.medevidence.repository.PaperPageRepository;
import com.medevidence.repository.PaperRepository;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 统计结果核读：只从已解析成文本的 PDF 页面里正则提取 OR / HR / 回归系数 / 95% CI / P 值。
 * 不臆造结果；找不到明确文字就返回空并提示。
 */
@Service
public class StatsExtractService {

    private final PaperRepository paperRepo;
    private final PaperPageRepository pageRepo;

    public StatsExtractService(PaperRepository paperRepo, PaperPageRepository pageRepo) {
        this.paperRepo = paperRepo;
        this.pageRepo = pageRepo;
    }

    /** 一条匹配到的统计量，保留原文片段与物理页码，便于一键跳回原文。 */
    public record StatsHit(
            String metric,           // 指标分类：OR / HR / Beta / CI / P
            String metricLabel,      // 展示名：比值比 OR / 风险比 HR / 回归系数 β / 95% CI / P 值
            String valueRaw,         // 原始数值串，保留比较符号/小数/负号
            String ciRaw,            // 若同一行含 CI，则放这里；可空
            String pRaw,             // 若同一行含 P 值，可空
            String snippet,          // 原文片段（截 200 字）
            long paperId,
            String paperTitle,
            int pageNumber
    ) {}

    /**
     * 在指定论文范围（paperIds 为空则项目内全部）内抽取所有页面。
     */
    public Map<String, Object> extractByPapers(List<Long> paperIds) {
        List<StatsHit> hits = new ArrayList<>();
        List<String> missingReasons = new ArrayList<>();
        if (paperIds == null || paperIds.isEmpty()) {
            missingReasons.add("未指定任何论文，请先在文献栏选择");
            return response(hits, missingReasons, 0, 0);
        }
        for (Long pid : paperIds) {
            Paper p = paperRepo.findById(pid);
            if (p == null) {
                missingReasons.add("论文 #" + pid + " 不存在");
                continue;
            }
            List<PaperPage> pages = pageRepo.findByPaperId(pid);
            if (pages == null || pages.isEmpty()) {
                missingReasons.add(p.title() + " 尚未解析，请先重新上传或手动解析");
                continue;
            }
            for (PaperPage pp : pages) {
                hits.addAll(extractFromText(pp.text(), pid, p.title(), pp.pageNumber()));
            }
        }
        return response(hits, missingReasons, paperIds.size(), hits.size());
    }

    /**
     * 在指定项目下全部论文抽取。
     */
    public Map<String, Object> extractByProject(long projectId) {
        List<Paper> papers = paperRepo.findByProjectId(projectId);
        List<Long> ids = new ArrayList<>();
        for (Paper p : papers) ids.add(p.id());
        return extractByPapers(ids);
    }

    // ---- 正则规则 ----

    /** 数值（允许比较符 + 可选负号 + 小数）。 */
    private static final String NUM = "([<>≤≥=]\\s*[-+]?\\d+(?:\\.\\d+)?|[<>≤≥=]?\\s*[-+]?\\d+(?:\\.\\d+)?)";


    /**
     * 95% CI：必须有显式 "95% CI" / "95% confidence interval" 前缀。
     * 区间分隔符支持：括号内的逗号/分号，以及无括号的 'to'、'–'、'—'、'-'。
     * 保留原有 group 编号：CI 前缀在 group 1/4，下限在 2/5，上限在 3/6。
     */
    private static final Pattern CI = Pattern.compile(
            "(?i)(95\\%?\\s*(?:CI|confidence\\s*interval)\\s*[:：]?\\s*)"
          + "[\\(\\[\\{]\\s*([<>≤≥=]?\\s*[-+]?\\d+(?:\\.\\d+)?)\\s*[,;]\\s*([<>≤≥=]?\\s*[-+]?\\d+(?:\\.\\d+)?)\\s*[\\)\\]\\}]"
          + "|" + "(?i)(95\\%?\\s*(?:CI|confidence\\s*interval)\\s*[:：]?\\s*)"
          + "([<>≤≥=]?\\s*[-+]?\\d+(?:\\.\\d+)?)\\s*(?:\\bto\\b|[–—\\-])\\s*([<>≤≥=]?\\s*[-+]?\\d+(?:\\.\\d+)?)"
    );

    /** P 值（大小写 p）。优先匹配含比较符的完整形式。 */
    private static final Pattern P_VAL = Pattern.compile(
            "(?i)\\bP\\s*(?:value|val)?\\s*[:：]?\\s*" + NUM
          + "|" + "(?i)\\b(P)\\s*([<>≤≥=]\\s*\\d+(?:\\.\\d+)?)"
          + "|" + "(?i)\\bP\\s*=\\s*\\.(\\d+)"
    );

    /**
     * 合并指标正则：指标词后允许紧跟一个 "(...)" 形式的 CI（最多 80 字符），或者 1-4 个空白，再直接跟数值。
     * 避免贪婪跨距把 CI 里的最后一个数字当成指标值；同时用负向断言 "(?![a-zA-Z])" 排除 order / hazard（意外以 HR 开头的长词）等误匹配。
     */
    private static final String METRIC_GAP = "(?:\\([^)]{0,80}\\)\\s*|\\s{1,4})?";
    /**
     * OR（比值比）：缩写 "OR" 必须是大写（区分连词 or），
     * 但全名 "Odds Ratio(s)" 仍忽略大小写。
     */
    private static final Pattern OR = Pattern.compile(
            "\\b((?-i:OR)|(?i:Odds)\\s*(?i:Ratio[s]?))\\b(?![a-zA-Z])" + METRIC_GAP + NUM
    );
    private static final Pattern HR = Pattern.compile(
            "(?i)\\b(HR|Hazard\\s*Ratio[s]?)\\b(?![a-zA-Z])" + METRIC_GAP + NUM
    );
    private static final Pattern RR = Pattern.compile(
            "(?i)\\b(RR|Risk\\s*Ratio[s]?)\\b(?![a-zA-Z])" + METRIC_GAP + NUM
    );
    private static final Pattern BETA = Pattern.compile(
            "(?i)\\b(beta|β|coefficient|回归系数)\\b" + METRIC_GAP + NUM
    );
    /** 单独的 β 符号作为行首，也可能是系数 */
    private static final Pattern BETA_LINE = Pattern.compile(
            "^[\\s]*β\\s*" + NUM, Pattern.MULTILINE
    );

    private List<StatsHit> extractFromText(String text, long paperId, String paperTitle, int pageNumber) {
        List<StatsHit> pageHits = new ArrayList<>();
        if (text == null || text.isBlank()) return pageHits;
        String[] lines = text.split("\\r?\\n");
        for (String line : lines) {
            String trimmed = line.trim();
            if (trimmed.isEmpty()) continue;
            // 同一行内可能含 OR/HR + CI + P；以 OR/HR/RR/Beta 为主键，P/CI 作为附属
            List<MetricMatch> metrics = new ArrayList<>();
            collect(metrics, OR, "OR", trimLabel(trimmed));
            collect(metrics, HR, "HR", trimLabel(trimmed));
            collect(metrics, RR, "RR", trimLabel(trimmed));
            collect(metrics, BETA, "β", trimLabel(trimmed));
            collect(metrics, BETA_LINE, "β", trimLabel(trimmed));

            // 跳过年份区间、连词 or、Select one or 2 这类非统计行
            // （OR 缩写已改成大写敏感，连词 or 自然不会命中；此处保留为额外安全网）

            // 去重：重叠区间只保留先命中的
            List<MetricMatch> deduped = new ArrayList<>();
            List<int[]> usedRanges = new ArrayList<>();
            for (MetricMatch m : metrics) {
                if (overlapsAny(usedRanges, m.start(), m.end())) continue;
                usedRanges.add(new int[]{m.start(), m.end()});
                deduped.add(m);
            }
            metrics = deduped;

            // 即便该行没有主指标，也保留单独的 CI 与 P 值（它们是独立统计量）
            if (metrics.isEmpty()) {
                Matcher ciAll = CI.matcher(trimmed);
                int last = 0;
                while (ciAll.find()) {
                    last = ciAll.end();
                    String ciInterval = pickCiInterval(ciAll);
                    String p = findPAfter(trimmed, last);
                    pageHits.add(new StatsHit(
                            "CI", "95% 置信区间",
                            null, ciInterval, p,
                            snippet(trimmed), paperId, paperTitle, pageNumber));
                }
                if (!ciAll.find()) {
                    // 单独的 P
                    Matcher pm = P_VAL.matcher(trimmed);
                    while (pm.find()) {
                        pageHits.add(new StatsHit(
                                "P", "P 值",
                                null, null, pickP(pm),
                                snippet(trimmed), paperId, paperTitle, pageNumber));
                    }
                }
                continue;
            }

            // 每个主指标各自尝试吸收本行中的 CI 与 P
            for (MetricMatch m : metrics) {
                String ci = findNearestCi(trimmed, m);
                String p = findNearestP(trimmed, m);
                pageHits.add(new StatsHit(
                        m.type, m.label,
                        m.value, ci, p,
                        snippet(trimmed), paperId, paperTitle, pageNumber));
            }
        }
        return pageHits;
    }

    private void collect(List<MetricMatch> list, Pattern p, String type, String line) {
        Matcher m = p.matcher(line);
        while (m.find()) {
            list.add(new MetricMatch(type, labelFor(type), pickValue(m), m.start(), m.end()));
        }
    }

    private static final String[] METRIC_LABELS = {
            "OR", "比值比",
            "HR", "风险比",
            "RR", "相对风险",
            "β", "回归系数"
    };
    private static String labelFor(String type) {
        return switch (type) {
            case "OR" -> "比值比 OR";
            case "HR" -> "风险比 HR";
            case "RR" -> "相对风险 RR";
            case "β" -> "回归系数 β";
            default -> type;
        };
    }

    private String pickValue(Matcher m) {
        // 对 OR/HR/RR/Beta，我们匹配 group 里有两组捕获：一个是指标词本身，一个是 NUM
        // 为稳健，这里遍历 group 取第一个形如数字的非指标词分组
        for (int i = 2; i <= m.groupCount(); i++) {
            String v = m.group(i);
            if (v != null && !v.isBlank() && v.matches(".*\\d.*")) {
                return v.trim().replaceAll("\\s+", "");
            }
        }
        if (m.groupCount() >= 1) {
            String v = m.group(m.groupCount());
            if (v != null) return v.trim().replaceAll("\\s+", "");
        }
        return null;
    }

    private String pickCiInterval(Matcher ci) {
        if (ci.group(2) != null && ci.group(3) != null) {
            return ci.group(2).trim().replaceAll("\\s+", "") + "–" + ci.group(3).trim().replaceAll("\\s+", "");
        }
        if (ci.group(5) != null && ci.group(6) != null) {
            return ci.group(5).trim().replaceAll("\\s+", "") + "–" + ci.group(6).trim().replaceAll("\\s+", "");
        }
        return null;
    }

    private String pickP(Matcher pm) {
        // 组 2/3 优先（显式比较符），组 1 是纯 NUM；组 4 是 .xxx 形式
        for (int i = 2; i <= pm.groupCount(); i++) {
            String v = pm.group(i);
            if (v != null && !v.isBlank()) return "P" + v.trim().replaceAll("\\s+", "");
        }
        String g1 = pm.group(1);
        if (g1 != null) return "P" + g1.trim().replaceAll("\\s+", "");
        String g4 = pm.group(4);
        if (g4 != null) return "P=" + "." + g4;
        return null;
    }

    private String findNearestCi(String line, MetricMatch m) {
        Matcher ci = CI.matcher(line);
        String best = null;
        int bestDist = Integer.MAX_VALUE;
        while (ci.find()) {
            int d = Math.min(Math.abs(ci.start() - m.end), Math.abs(ci.end() - m.start));
            if (d < bestDist) {
                bestDist = d;
                best = pickCiInterval(ci);
            }
        }
        return best;
    }

    private String findNearestP(String line, MetricMatch m) {
        Matcher pm = P_VAL.matcher(line);
        String best = null;
        int bestDist = Integer.MAX_VALUE;
        while (pm.find()) {
            int d = Math.min(Math.abs(pm.start() - m.end), Math.abs(pm.end() - m.start));
            if (d < bestDist) {
                bestDist = d;
                best = pickP(pm);
            }
        }
        return best;
    }

    private String findPAfter(String line, int from) {
        String tail = from >= line.length() ? "" : line.substring(from);
        Matcher pm = P_VAL.matcher(tail);
        if (pm.find()) return pickP(pm);
        return null;
    }

    private String trimLabel(String s) { return s; }

    private String snippet(String line) {
        String t = line.trim().replaceAll("\\s+", " ");
        return t.length() > 220 ? t.substring(0, 220) + "…" : t;
    }

    private Map<String, Object> response(List<StatsHit> hits, List<String> reasons,
                                         int paperCount, int hitCount) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("paperCount", paperCount);
        r.put("hitCount", hitCount);
        r.put("hits", hits);
        r.put("missingReasons", reasons);
        return r;
    }

    /** 判断 [s, e] 是否与已有任何区间重叠。 */
    private static boolean overlapsAny(List<int[]> ranges, int s, int e) {
        for (int[] r : ranges) {
            if (s < r[1] && e > r[0]) return true;
        }
        return false;
    }

    private record MetricMatch(String type, String label, String value, int start, int end) {}
}