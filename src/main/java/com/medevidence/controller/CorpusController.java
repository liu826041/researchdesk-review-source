package com.medevidence.controller;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.medevidence.service.LlmGateway;
import com.medevidence.service.MethodComparisonService;
import com.medevidence.service.CorpusFiles;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import java.io.IOException;
import java.util.*;
import java.util.regex.Pattern;

@RestController
@RequestMapping("/api/corpus")
public class CorpusController {
    public record Paper(String id,String title,String year,List<String> types,List<String> terms,String journal) {}
    public record Finding(String term,int count) {}
    public record Results(int total,int matched,int offset,List<Paper> papers,List<Finding> concepts,List<Finding> designs) {}
    public record Guide(String question,List<String> ids) {}
    private final Map<String,Paper> papers=new LinkedHashMap<>();
    private final Map<String,Set<String>> subjects=new HashMap<>();
    private static final Set<String> GENERIC=Set.of("Humans","Female","Male","Adult","Aged","Middle Aged","Animals");
    private final Map<String,Set<String>> index=new HashMap<>();
    private final Map<String,String> titles=new HashMap<>();
    private final Map<String,Set<String>> titleTokens = new HashMap<>();
    private final LlmGateway llm;
    private final MethodComparisonService methods;
    private static final Pattern WORD=Pattern.compile("[a-z0-9]+");
    private static final Map<String,String> ALIASES=Map.of("奥希替尼","osimertinib","吉非替尼","gefitinib","耐药","resistance","肺癌","lung","脑转移","brain metastases","随机","randomized","生存","survival","厄洛替尼","erlotinib","阿法替尼","afatinib");

    public CorpusController(ObjectMapper mapper,LlmGateway llm) throws IOException {
        this(mapper,llm,null);
    }
    @org.springframework.beans.factory.annotation.Autowired
    public CorpusController(ObjectMapper mapper,LlmGateway llm,MethodComparisonService methods) throws IOException {
        this.methods=methods;
        this.llm=llm;
        try(var input=CorpusFiles.open("oncology.json")){
            List<Paper> rows=mapper.readValue(input,new TypeReference<>(){});
            for(Paper p:rows){
                papers.put(p.id,p);
                titles.put(p.id,p.title);
                titleTokens.put(p.id,tokens(p.title));
                for(String subject:p.terms)subjects.computeIfAbsent(subject,k->new LinkedHashSet<>()).add(p.id);
                for(String token:tokens(p.title+" "+String.join(" ",p.terms)+" "+String.join(" ",p.types)+" "+p.id))
                    index.computeIfAbsent(token,k->new LinkedHashSet<>()).add(p.id);
            }
        }
    }
    private Set<String> tokens(String text){
        Set<String> out=new LinkedHashSet<>();var m=WORD.matcher(text.toLowerCase(Locale.ROOT));while(m.find())out.add(m.group());return out;
    }
    private List<Finding> counts(Map<String,Integer> m,int limit){
        return m.entrySet().stream().sorted(Map.Entry.<String,Integer>comparingByValue().reversed().thenComparing(Map.Entry.comparingByKey())).limit(limit).map(e->new Finding(e.getKey(),e.getValue())).toList();
    }
    @GetMapping
    public Results search(@RequestParam(defaultValue="")String q,@RequestParam(defaultValue="")String design,@RequestParam(defaultValue="")String concept,@RequestParam(defaultValue="0")int offset){
        String query=q;for(var e:ALIASES.entrySet())query=query.replace(e.getKey()," "+e.getValue()+" ");
        Set<String> ids=new LinkedHashSet<>(papers.keySet());
        if(!query.isBlank() && (tokens(query).isEmpty() || query.matches(".*[\\p{IsHan}].*")))ids.clear();
        for(String token:tokens(query))ids.retainAll(index.getOrDefault(token,Set.of()));
        Map<String,Integer> terms=new HashMap<>(),types=new HashMap<>();List<Paper> hits=new ArrayList<>();
        for(String id:ids){Paper p=papers.get(id);if(!design.isBlank()&&!p.types.contains(design)||!concept.isBlank()&&!p.terms.contains(concept))continue;
            hits.add(p);p.terms.forEach(t->terms.merge(t,1,Integer::sum));p.types.forEach(t->types.merge(t,1,Integer::sum));}
        Set<String> requested = tokens(query);
        if (!requested.isEmpty()) {
            Map<String,Double> weights = new HashMap<>();
            for (String term : requested)
                weights.put(term, Math.log1p((double) papers.size() / Math.max(1,index.getOrDefault(term,Set.of()).size())));
            Map<String,Double> relevance = new HashMap<>();
            for (Paper hit : hits) {
                double score = 0;
                for (String term : requested)
                    if (titleTokens.get(hit.id).contains(term)) score += weights.get(term);
                relevance.put(hit.id,score);
            }
            hits.sort(Comparator.comparingDouble((Paper p) -> relevance.get(p.id)).reversed());
        }
        int start=Math.min(Math.max(0,offset),hits.size());return new Results(papers.size(),hits.size(),start,hits.subList(start,Math.min(start+20,hits.size())),counts(terms,12),counts(types,12));
    }
    public MethodComparisonService.Report compareMethods(String question,Long project,int offset){
        return compareMethods(question,project,offset,"");
    }
    @GetMapping("/methods")
    public MethodComparisonService.Report compareMethods(@RequestParam String question,
            @RequestParam(required=false) Long project, @RequestParam(defaultValue="0") int offset, @RequestParam(defaultValue="") String entity) {
        if(question==null || question.isBlank() || question.length()>240 || offset<0)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"请输入 1 至 240 字的研究问题");
        var terms=MethodComparisonService.terms(question);
        Set<String> candidates=new LinkedHashSet<>(papers.keySet());
        for(String term:terms)candidates.retainAll(index.getOrDefault(term,Set.of()));
        return methods.compare(question,entity,terms,papers.size(),titles,candidates,project,offset);
    }
    public record MethodGuideRequest(String question, Long project, int offset, String entity) {}
    @PostMapping("/methods/guide")
    public Map<String,String> methodGuide(@RequestBody MethodGuideRequest request) throws Exception {
        var report=compareMethods(request.question,request.project,request.offset,Objects.toString(request.entity,""));
        if(report.studies().isEmpty())return Map.of("text","当前范围内缺少可定位的方法证据。","mode","local");
        Map<String,List<String>> groups=new LinkedHashMap<>();
        StringBuilder context=new StringBuilder();
        for(var study:report.studies()){
            for(var cell:study.cells().values()){
                groups.computeIfAbsent(cell.cue(),key->new ArrayList<>()).add(study.id()+" ["+cell.locator()+"]");
                context.append(study.id()).append(" | ").append(cell.cue()).append(" | ")
                    .append(cell.quote(),0,Math.min(160,cell.quote().length())).append("\n");
            }
        }
        List<String> order=new ArrayList<>(groups.keySet());
        String mode="local";
        if(llm.comparisonConfigured()){
            String ranking=null;
            try { ranking=llm.chatForComparison("根据问题和证据，按阅读优先级返回最多三个已有中文线索标签。只输出标签。",request.question+"\n"+context); } catch (java.io.IOException unavailable) { mode="fallback"; }
            final String ranks=ranking;
            if(ranks!=null && order.stream().anyMatch(ranks::contains)){
                order.sort(Comparator.comparingInt(tag->ranks.contains(tag)?ranks.indexOf(tag):Integer.MAX_VALUE));
                mode="llm";
            }
        }
        StringBuilder text=new StringBuilder("本组 "+report.studies().size()+" 篇研究的方法对照\n");
        for(String tag:order){
            var refs=groups.get(tag);
            text.append(refs.size()>1?"共同提及":"本组仅一篇定位到").append(" · ").append(tag).append("：")
                .append(String.join("；",refs)).append("\n");
        }
        return Map.of("text",text.toString(),"mode",mode);
    }

    public record RelatedStudy(Paper paper, List<String> sharedTerms, double score) {}

    @GetMapping("/related")
    public List<RelatedStudy> related(@RequestParam String id) {
        Paper seed = papers.get(id);
        if (seed == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "题录不存在");
        Map<String, Double> scores = new HashMap<>();
        Map<String, List<String>> reasons = new HashMap<>();
        for (String term : new TreeSet<>(seed.terms())) {
            if (GENERIC.contains(term)) continue;
            Set<String> peers = subjects.get(term);
            double weight = Math.log1p((double) papers.size() / peers.size());
            for (String peer : peers) {
                if (peer.equals(id)) continue;
                scores.merge(peer, weight, Double::sum);
                reasons.computeIfAbsent(peer, k -> new ArrayList<>()).add(term);
            }
        }
        return scores.entrySet().stream()
            .sorted(Map.Entry.<String, Double>comparingByValue().reversed().thenComparing(Map.Entry.comparingByKey()))
            .limit(5).map(e -> new RelatedStudy(papers.get(e.getKey()), reasons.get(e.getKey()), e.getValue())).toList();
    }

    public record Edge(String term,int shared,List<String> pmids) {}
    @GetMapping("/neighbors")
    public List<Edge> neighbors(@RequestParam String id){
        Paper seed=papers.get(id);
        if(seed==null)throw new ResponseStatusException(HttpStatus.NOT_FOUND,"题录不存在");
        Map<String,List<String>> support=new HashMap<>();
        Set<String> related=new LinkedHashSet<>();
        for(String subject:seed.terms)if(!GENERIC.contains(subject))related.addAll(subjects.get(subject));
        for(String relatedId:related){
            Paper p=papers.get(relatedId);
            if(p.id.equals(id))continue;
            // Expand only across a shared indexed subject; keep supporting PMIDs for every edge.

            for(String term:p.terms){
                if(seed.terms.contains(term)||GENERIC.contains(term))continue;
                support.computeIfAbsent(term,k->new ArrayList<>()).add(p.id);
            }
        }
        return support.entrySet().stream().sorted(Comparator.<Map.Entry<String,List<String>>>comparingInt(e->e.getValue().size()).reversed().thenComparing(Map.Entry.comparingByKey())).limit(8)
                .map(e->new Edge(e.getKey(),e.getValue().size(),e.getValue().stream().limit(3).toList())).toList();
    }
    @PostMapping("/guide")
    public Map<String,String> guide(@RequestBody Guide request) throws Exception {
        if(request.ids==null||request.ids.isEmpty()||request.ids.size()>12||request.question==null||request.question.length()>300)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"请选择 1 至 12 篇记录");
        StringBuilder context=new StringBuilder();
        for(String id:new LinkedHashSet<>(request.ids)){Paper p=papers.get(id);if(p==null)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"未知 PMID");
            context.append("PMID ").append(id).append(" | ").append(p.title).append(" | ").append(p.year).append(" | ").append(p.types).append("\n");}
        if(!llm.isConfigured())throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"生成导读需要语言模型；仍可筛选和查看全部题录");
        String ranking = llm.chat("按与研究问题的相关性排列给定题录。只输出给定的 PMID，以空格分隔。", request.question+"\n"+context);
        Set<String> ordered = new LinkedHashSet<>();
        var identifiers = Pattern.compile("\\b[0-9]+\\b").matcher(Objects.toString(ranking, ""));
        while (identifiers.find()) {
            if (request.ids.contains(identifiers.group())) ordered.add(identifiers.group());
        }
        ordered.addAll(request.ids);
        StringBuilder plan = new StringBuilder("专题精读顺序\n");
        for (String id : ordered) {
            Paper paper = papers.get(id);
            plan.append("\nPMID ").append(id).append(" · ").append(paper.year())
                .append("\n").append(paper.title()).append("\n");
            if (!paper.types().isEmpty()) plan.append("来源标注：").append(String.join(" / ", paper.types())).append("\n");
        }
        plan.append("\n逐篇核对：研究对象是谁？对照条件是什么？终点和随访时间是否一致？请在摘要或全文中记录原句，再比较结果。");
        return Map.of("summary",plan.toString());
    }
}
