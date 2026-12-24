package com.medevidence.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.util.*;
import java.util.regex.Pattern;

/** One evidence cell retains its source passage and either a JATS locator or PDF page. */
@Service
public class MethodComparisonService {
    public record Passage(String section, int paragraph, String anchor, String quote) {}
    public record OpenStudy(String id, String pmc, String author, String license, List<Passage> passages) {}
    public record Cell(String dimension, String cue, String quote, String locator, String url, int page) {
        @com.fasterxml.jackson.annotation.JsonProperty("entities")
        public Set<String> entities(){return ClinicalEntityIndex.mentions(quote);}
    }
    public record Study(String id, String title, String author, String license, Long paperId, Map<String,Cell> cells) {}
    public record Report(List<String> terms, int indexed, int matchingRecords, int openStudies, int matchedUploads,
                         int withEvidence, Map<String,Integer> entityCounts, Map<String,Integer> cueCounts, List<Study> studies, int offset) {}
    private record Rule(String dimension, String cue, Pattern pattern) {
        Rule(String dimension, String cue, String pattern) {
            this(dimension, cue, Pattern.compile(pattern, Pattern.CASE_INSENSITIVE));
        }
    }
    private static final List<Rule> RULES = List.of(
        new Rule("设计","回顾性","retrospectiv|回顾性"), new Rule("设计","前瞻性","prospectiv|前瞻性"),
        new Rule("设计","随机分配","randomi[sz](?:ed|ation)|随机分配|随机对照"),
        new Rule("人群","入组条件","eligib|inclusion criteria|patients were enrolled|入组|纳入标准"),
        new Rule("对照","分组或对照","control (?:group|arm)|placebo|versus|randomly assigned|对照组|安慰剂"),
        new Rule("终点","无进展生存期","progression.free survival|\\bPFS\\b|无进展生存"),
        new Rule("终点","总生存期","overall survival|总生存"),
        new Rule("分析","生存曲线估计","kaplan.meier"),
        new Rule("分析","比例风险模型","cox.{0,22}(?:regression|hazard|model)|比例风险")
    );
    private static final Map<String,String> TOPICS=Map.ofEntries(
        Map.entry("奥希替尼","osimertinib"), Map.entry("吉非替尼","gefitinib"),Map.entry("阿法替尼","afatinib"),
        Map.entry("厄洛替尼","erlotinib"), Map.entry("非小细胞肺癌","nsclc"), Map.entry("肺癌","lung"),
        Map.entry("耐药","resistance"), Map.entry("化疗","chemotherapy"),Map.entry("乳腺癌","breast"),
        Map.entry("食管癌","esophageal"),Map.entry("免疫治疗","immunotherapy"),Map.entry("脑转移","brain"));
    private static final Set<String> STOP=Set.of("how","what","did","does","do","which","in","of","the","and","a","an","was","were","is","are","for","to","study","studies","compare","methods","method","with","research","use","used");
    private final List<OpenStudy> open;
    private final JdbcTemplate jdbc;
    public MethodComparisonService(ObjectMapper mapper, JdbcTemplate jdbc) throws IOException {
        this.jdbc=jdbc;
        try(var in=CorpusFiles.open("clinical-methods.json")){
            open=mapper.readValue(in,new TypeReference<>(){});
        }
    }
    public static List<String> terms(String question){
        String remaining=question.toLowerCase(Locale.ROOT);
        Set<String> out=new LinkedHashSet<>();
        for(String key:TOPICS.keySet().stream().sorted(Comparator.comparingInt(String::length).reversed()).toList()){
            if(remaining.contains(key)){out.add(TOPICS.get(key));remaining=remaining.replace(key," ");}
        }
        var words=Pattern.compile("[a-z][a-z0-9-]*|[0-9]{6,9}").matcher(remaining);
        while(words.find())if(!STOP.contains(words.group()))out.add(words.group());
        if(out.isEmpty() && !remaining.isBlank())out.add(remaining.trim());
        return List.copyOf(out);
    }
    private static boolean contains(String text,String term){
        if(text.contains(term)) return true;
        if(term.equals("nsclc") && text.contains("non-small cell lung"))return true;
        return TOPICS.entrySet().stream().anyMatch(e->e.getValue().equals(term)&&text.contains(e.getKey()));
    }
    private static void addCells(Map<String,Cell> cells,String quote,String locator,String url,int page){
        for(Rule rule:RULES){
            if(!cells.containsKey(rule.cue)&&rule.pattern.matcher(quote).find())
                cells.put(rule.cue,new Cell(rule.dimension,rule.cue,quote,locator,url,page));
        }
    }
    public Report compare(String question,String entity,List<String> terms,int indexed,Map<String,String> catalog,Set<String> candidates,Long project,int offset){
        List<Study> evidence=new ArrayList<>();
        for(OpenStudy study:open){
            String title=catalog.get(study.id);
            if(title==null)continue;
            String text=(title+" "+study.passages.stream().map(Passage::quote).collect(java.util.stream.Collectors.joining(" "))).toLowerCase(Locale.ROOT);
            if(!candidates.contains(study.id)&&!terms.stream().allMatch(term->contains(text,term)))continue;
            candidates.add(study.id);
            Map<String,Cell> cells=new LinkedHashMap<>();
            for(Passage p:study.passages){
                String url="https://pmc.ncbi.nlm.nih.gov/articles/"+study.pmc+"/"+(p.anchor.isBlank()?"":"#"+p.anchor);
                addCells(cells,p.quote,p.section+" · 段 "+p.paragraph,url,0);
            }
            if(!cells.isEmpty())evidence.add(new Study(study.id,title,study.author,study.license,null,cells));
        }
        int uploads=0;
        if(project!=null){
            Map<Long,Study> studies=new LinkedHashMap<>();
            Map<Long,Set<String>> hits=new HashMap<>();
            jdbc.query("SELECT p.id,p.title,c.id AS chunk_id,c.text,c.page_number FROM paper p JOIN evidence_chunk c ON p.id=c.paper_id WHERE p.project_id=? ORDER BY p.id,c.page_number,c.id",
                (RowCallbackHandler)rs->{
                    long id=rs.getLong("id");String title=rs.getString("title"),quote=rs.getString("text");
                    Study s=studies.computeIfAbsent(id,k->new Study("PDF-"+id,title,"","",id,new LinkedHashMap<>()));
                    String text=(title+" "+quote).toLowerCase(Locale.ROOT);
                    var matched=hits.computeIfAbsent(id,k->new HashSet<>());
                    terms.stream().filter(t->contains(text,t)).forEach(matched::add);
                    int page=rs.getInt("page_number");
                    addCells(s.cells,quote,"物理页 "+page+" · 片段 "+rs.getLong("chunk_id"),"",page);
                },project);
            for(Study s:studies.values())if(hits.get(s.paperId).containsAll(terms)){
                uploads++;if(!s.cells.isEmpty())evidence.add(s);
            }
        }
        Map<String,Integer> entityCounts=new TreeMap<>();
        evidence.removeIf(study->{
            Set<String> labels=new LinkedHashSet<>();
            study.cells.values().forEach(cell->labels.addAll(ClinicalEntityIndex.mentions(cell.quote)));
            labels.forEach(label->entityCounts.merge(label,1,Integer::sum));
            return !entity.isBlank() && !labels.contains(entity);
        });
        evidence.sort(Comparator.comparingInt((Study study)->ClinicalEntityIndex.rank(question,study.cells.values()))
            .reversed().thenComparing(Study::id));
        Map<String,Integer> counts=new LinkedHashMap<>();
        for(Study study:evidence)study.cells.keySet().forEach(cue->counts.merge(cue,1,Integer::sum));
        int start=Math.min(Math.max(offset,0),evidence.size());
        return new Report(terms,indexed,candidates.size(),open.size(),uploads,evidence.size(),entityCounts,counts,
            evidence.subList(start,Math.min(start+8,evidence.size())),start);
    }
}
