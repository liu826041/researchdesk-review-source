package com.medevidence.service;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.List;

@Service
public class EvidenceWiki {
    private final JdbcTemplate jdbc;
    public EvidenceWiki(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public record Topic(long id, String title) {}
    public record Entry(long citationId, String statement, String question, long paperId,
                        String paperTitle, int page, String quote) {}

    public List<Topic> topics(long project) {
        return jdbc.query("SELECT id,title FROM wiki_topic WHERE project_id=? ORDER BY title",
                (rs,n)->new Topic(rs.getLong(1),rs.getString(2)),project);
    }

    @Transactional
    public Topic save(long project, String title) {
        if (title == null || title.isBlank() || title.strip().length() > 120)
            throw new IllegalArgumentException("请输入 1 至 120 字的专题名");
        String key = title.strip();
        jdbc.update("MERGE INTO wiki_topic(project_id,title) KEY(project_id,title) VALUES(?,?)", project,key);
        return jdbc.queryForObject("SELECT id,title FROM wiki_topic WHERE project_id=? AND title=?",
                (rs,n)->new Topic(rs.getLong(1),rs.getString(2)),project,key);
    }

    public List<Entry> entries(long project,long topic) {
        return jdbc.query("""
            SELECT v.id,c.statement,t.question,p.id,p.title,v.page_number,v.exact_quote
            FROM wiki_topic w JOIN reading_task t ON t.project_id=w.project_id
            JOIN claim c ON c.task_id=t.id JOIN citation v ON v.claim_id=c.id
            JOIN paper p ON p.id=v.paper_id AND p.project_id=w.project_id
            WHERE w.project_id=? AND w.id=? AND v.verify_status='verified' AND t.status='succeeded'
              AND (LOCATE(LOWER(w.title),LOWER(c.statement))>0 OR LOCATE(LOWER(w.title),LOWER(v.exact_quote))>0
                OR LOCATE(LOWER(w.title),LOWER(t.question))>0 OR LOCATE(LOWER(w.title),LOWER(p.title))>0)
            ORDER BY p.title,v.page_number,v.id
            """,(rs,n)->new Entry(rs.getLong(1),rs.getString(2),rs.getString(3),rs.getLong(4),
                rs.getString(5),rs.getInt(6),rs.getString(7)),project,topic);
    }
}
