package com.toefly.assessment.domain.speaking;

import java.util.List;

/**
 * Word-level Levenshtein alignment of a reference against a hypothesis (docs/06 §5.5.2): matched share,
 * insertions, and form / function-word-only changes.
 */
public record RepeatAlignment(
        double wordAccuracy,
        int matched,
        int insertions,
        int substitutions,
        int formChanges,
        int functionWordChanges,
        int contentSubstitutions) {

    public static RepeatAlignment best(String reference, String firstHypothesis, String secondHypothesis) {
        RepeatAlignment a = align(reference, firstHypothesis);
        RepeatAlignment b = align(reference, secondHypothesis);
        if (b.wordAccuracy > a.wordAccuracy) {
            return b;
        }
        if (b.wordAccuracy < a.wordAccuracy) {
            return a;
        }
        return b.contentSubstitutions < a.contentSubstitutions ? b : a;
    }

    public static RepeatAlignment align(String reference, String hypothesis) {
        List<String> ref = TextNormalizer.tokens(reference);
        List<String> hyp = TextNormalizer.tokens(hypothesis);
        if (ref.isEmpty()) {
            return new RepeatAlignment(0, 0, hyp.size(), 0, 0, 0, 0);
        }
        int n = ref.size();
        int m = hyp.size();
        int[][] dist = new int[n + 1][m + 1];
        byte[][] op = new byte[n + 1][m + 1]; // 1=del, 2=ins, 3=sub/match
        for (int i = 0; i <= n; i++) {
            dist[i][0] = i;
            op[i][0] = 1;
        }
        for (int j = 0; j <= m; j++) {
            dist[0][j] = j;
            op[0][j] = 2;
        }
        for (int i = 1; i <= n; i++) {
            for (int j = 1; j <= m; j++) {
                boolean same = ref.get(i - 1).equals(hyp.get(j - 1));
                int del = dist[i - 1][j] + 1;
                int ins = dist[i][j - 1] + 1;
                int sub = dist[i - 1][j - 1] + (same ? 0 : 1);
                int best = Math.min(del, Math.min(ins, sub));
                dist[i][j] = best;
                if (best == sub) {
                    op[i][j] = 3;
                } else if (best == del) {
                    op[i][j] = 1;
                } else {
                    op[i][j] = 2;
                }
            }
        }
        int i = n;
        int j = m;
        int matched = 0;
        int insertions = 0;
        int substitutions = 0;
        int formChanges = 0;
        int functionWordChanges = 0;
        int contentSubstitutions = 0;
        while (i > 0 || j > 0) {
            byte code = op[i][j];
            if (i > 0 && j > 0 && code == 3) {
                String r = ref.get(i - 1);
                String h = hyp.get(j - 1);
                if (r.equals(h)) {
                    matched++;
                } else {
                    substitutions++;
                    boolean form = TextNormalizer.sameLemma(r, h);
                    boolean function = TextNormalizer.functionWord(r) && TextNormalizer.functionWord(h);
                    if (form) {
                        formChanges++;
                    } else if (function || TextNormalizer.functionWord(r) || TextNormalizer.functionWord(h)) {
                        functionWordChanges++;
                    } else {
                        contentSubstitutions++;
                    }
                }
                i--;
                j--;
            } else if (i > 0 && (j == 0 || code == 1)) {
                String r = ref.get(i - 1);
                substitutions++;
                if (TextNormalizer.functionWord(r)) {
                    functionWordChanges++;
                } else {
                    contentSubstitutions++;
                }
                i--;
            } else {
                insertions++;
                j--;
            }
        }
        return new RepeatAlignment(
                matched / (double) n,
                matched,
                insertions,
                substitutions,
                formChanges,
                functionWordChanges,
                contentSubstitutions);
    }

    /** True when every mismatch is a form or function-word change (score-4 path). */
    public boolean onlyFormOrFunctionChanges() {
        return contentSubstitutions == 0;
    }
}
