package com.medevidence.service;

import com.medevidence.model.*;
import com.medevidence.repository.*;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.stream.Collectors;

/**
 * 跨 claim / 跨任务 比较与分析。
 *
 * 精确引用策略：任何两个 exactQuote 的比较都通过严格字符匹配完成。
 * 不做数值舍入、大小写归一（除非双方都来自同一 page），不做正负号反转；
 * 小数点、比较符、空格数量全部敏感。
 */
@Service
public class ComparisonService {

    private final ClaimRepository claimRepo;
    private final CitationRepository citationRepo;
    private final ReadingTaskRepository taskRepo;

    public ComparisonService(ClaimRepository claimRepo,
                             CitationRepository citationRepo,
                             ReadingTaskRepository taskRepo) {
        this.claimRepo = claimRepo;
        this.citationRepo = citationRepo;
        this.taskRepo = taskRepo;
    }

    /**
     * 给定 claim 列表，按 statement 归一化后分组，返回组内成员与支撑证据差异。
     */
    public List<ClaimCompareGroup> compare(List<Claim> claims) {
        Map<String, List<Claim>> groups = claims.stream()
                .collect(Collectors.groupingBy(c -> normalize(c.statement()),
                        LinkedHashMap::new, Collectors.toList()));
        List<ClaimCompareGroup> result = new ArrayList<>();
        for (var e : groups.entrySet()) {
            String key = e.getKey();
            List<Claim> members = e.getValue();
            List<ClaimMemberDetail> details = new ArrayList<>();
            Set<String> evidenceKeys = new LinkedHashSet<>();
            for (Claim c : members) {
                ReadingTask t = taskRepo.findById(c.taskId()).orElse(null);
                List<Citation> cites = citationRepo.findByClaimId(c.id());
                for (Citation ci : cites) {
                    evidenceKeys.add(ci.paperId() + "#" + ci.pageNumber() + "#" + ci.exactQuote());
                }
                details.add(new ClaimMemberDetail(
                        c.id(), c.statement(), c.category(), c.supportStatus(),
                        t == null ? null : t.projectId(), c.taskId(), cites.size()
                ));
            }
            result.add(new ClaimCompareGroup(key, members.size(), details, List.copyOf(evidenceKeys)));
        }
        return result;
    }

    /** 读取多个任务的 claim 再比较。 */
    public List<ClaimCompareGroup> compareByTaskIds(List<Long> taskIds) {
        List<Claim> all = new ArrayList<>();
        for (Long id : taskIds) all.addAll(claimRepo.findByTaskId(id));
        return compare(all);
    }

    /** 项目内所有任务 claim 比较。 */
    public List<ClaimCompareGroup> compareByProject(long projectId) {
        List<ReadingTask> tasks = taskRepo.findByProjectId(projectId);
        List<Long> ids = tasks.stream().map(ReadingTask::id).toList();
        return compareByTaskIds(ids);
    }

    private String normalize(String s) {
        if (s == null) return "";
        return s.toLowerCase().replaceAll("\\s+", " ").trim();
    }

    public record ClaimCompareGroup(String normalizedStatement,
                                    int memberCount,
                                    List<ClaimMemberDetail> members,
                                    List<String> evidenceKeys) {}

    public record ClaimMemberDetail(long claimId, String statement, String category,
                                    String supportStatus, Long projectId, long taskId, int citationCount) {}
}