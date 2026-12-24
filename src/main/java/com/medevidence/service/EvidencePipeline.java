package com.medevidence.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import java.time.Instant;
import java.util.*;
import java.util.regex.Pattern;

@Service
public class EvidencePipeline {
    public record Source(long paper,int page,String quote,String status) {}
    public record Event(String step,String detail,String at) {}
    public record Snapshot(String id,String question,List<Source> sources,List<Event> events,String restoredFrom) {}
    private final JdbcTemplate db;
    private final ObjectMapper json;
    private final HybridRetriever search;
    private final CitationVerifyService verifier;
    private static final Pattern INTERVAL=Pattern.compile("(?i)\\b(HR|OR)\\s*[=:]?\\s*\\d+(?:\\.\\d+)?\\s*[(,; ]+95\\s*%\\s*CI\\s*[:=,]?\\s*(\\d+(?:\\.\\d+)?)\\s*(?:[-–—]|to)\\s*(\\d+(?:\\.\\d+)?)");
    public EvidencePipeline(JdbcTemplate db,ObjectMapper json,HybridRetriever search,CitationVerifyService verifier){
        this.db=db;this.json=json;this.search=search;this.verifier=verifier;
    }
    private Event event(String step,String detail){return new Event(step,detail,Instant.now().toString());}
    static String review(List<Source> sources){
        record Estimate(long paper,String type,int direction){}
        List<Estimate> estimates=new ArrayList<>();
        for(var s:sources){
            if(!s.status.equals("CONFIRMED"))continue;
            var m=INTERVAL.matcher(s.quote);
            while(m.find()){
                double lo=Double.parseDouble(m.group(2)),hi=Double.parseDouble(m.group(3));
                if(lo<=0||lo>hi)continue;
                int direction=hi<1?-1:lo>1?1:0;
                for(var prev:estimates)if(prev.paper!=s.paper && prev.type.equalsIgnoreCase(m.group(1)) && direction*prev.direction<0)
                    return "跨论文同类指标的区间分居 1 两侧，请人工核对人群、对照方向、终点和随访时间。";
                estimates.add(new Estimate(s.paper,m.group(1),direction));
            }
        }
        return "当前已核验片段未检出跨论文同类 HR / OR 区间反向信号。";
    }
    private Snapshot save(long project,Snapshot snap)throws Exception{
        db.update("INSERT INTO evidence_snapshot(id,project_id,payload) VALUES (?,?,?)",snap.id,project,json.writeValueAsString(snap));return snap;
    }
    @Transactional
    public Snapshot run(long project,String question)throws Exception{
        if(question==null||question.isBlank()||question.length()>240)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"请输入 1 至 240 字的问题");
        List<Event> events=new ArrayList<>();List<Source> sources=new ArrayList<>();
        var hits=search.search(project,question,List.of(),8);
        events.add(event("检索",hits.mode()+" · "+hits.chunks().size()+" 段"));
        for(var hit:hits.chunks()){
            String quote=hit.text().substring(0,Math.min(600,hit.text().length()));
            var result=verifier.verify(project,hit.paperId(),hit.pageNumber(),quote);
            sources.add(new Source(hit.paperId(),hit.pageNumber(),quote,result.status().name()));
        }
        events.add(event("回原文","保留 "+sources.size()+" 个片段的论文、物理页与引文"));
        long count=sources.stream().filter(s->s.status.equals("CONFIRMED")).count();
        events.add(event("核验",count+" 段逐字匹配"));
        events.add(event("冲突复核",count==0?"证据不足":review(sources)));
        events.add(event("入专题","保存此次问题、核验结果及出处"));
        return save(project,new Snapshot(UUID.randomUUID().toString(),question,sources,events,null));
    }
    public List<Snapshot> history(long project)throws Exception{
        List<Snapshot> out=new ArrayList<>();
        for(String row:db.queryForList("SELECT payload FROM evidence_snapshot WHERE project_id=? ORDER BY seq DESC LIMIT 50",String.class,project))out.add(json.readValue(row,Snapshot.class));
        return out;
    }
    @Transactional
    public Snapshot restore(long project,String id)throws Exception{
        var rows=db.queryForList("SELECT payload FROM evidence_snapshot WHERE project_id=? AND id=?",String.class,project,id);
        if(rows.isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        var old=json.readValue(rows.get(0),Snapshot.class);
        var events=new ArrayList<>(old.events);events.add(event("回退","恢复快照 "+id));
        return save(project,new Snapshot(UUID.randomUUID().toString(),old.question,old.sources,events,id));
    }
}
