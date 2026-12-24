package com.medevidence.service;

import java.util.*;
import java.util.regex.Pattern;

/** A graph edge denotes co-mention in a retrievable method passage. */
public final class ClinicalEntityIndex {
    private record Entity(String label, Pattern pattern) {
        Entity(String label, String expression) {
            this(label, Pattern.compile(expression, Pattern.CASE_INSENSITIVE));
        }
    }
    private static final List<Entity> ENTITIES = List.of(
        new Entity("奥希替尼", "\\bosimertinib\\b|奥希替尼"),
        new Entity("吉非替尼", "\\bgefitinib\\b|吉非替尼"),
        new Entity("厄洛替尼", "\\berlotinib\\b|厄洛替尼"),
        new Entity("EGFR", "\\bEGFR\\b|epidermal growth factor receptor|表皮生长因子受体"),
        new Entity("非小细胞肺癌", "\\bNSCLC\\b|non.small.cell lung|非小细胞肺癌"),
        new Entity("T790M", "\\bT790M\\b"),
        new Entity("L858R", "\\bL858R\\b")
    );
    public static Set<String> mentions(String quote) {
        Set<String> labels = new LinkedHashSet<>();
        for (var entity : ENTITIES)
            if (entity.pattern.matcher(quote).find()) labels.add(entity.label);
        return labels;
    }
    public static int rank(String question, Collection<MethodComparisonService.Cell> cells) {
        var requested = mentions(question);
        Set<String> matches = new HashSet<>();
        for (var cell : cells) {
            if (question.contains(cell.cue())) matches.add(cell.cue());
            for (String label : mentions(cell.quote()))
                if (requested.contains(label)) matches.add(label);
        }
        return matches.size();
    }
    private ClinicalEntityIndex() {}
}
