package com.hex.coder;

import java.util.ArrayList;
import java.util.List;

/** Line diff used to show what an AI-written file would change before it is saved. */
final class DiffUtil {

    /** Each line starts with ' ' (same), '+' (added), '-' (removed) or '~' (skipped lines). */
    static final class Result {
        final List<String> lines = new ArrayList<>();
        int added;
        int removed;
    }

    private static final int CONTEXT = 2;
    private static final long MAX_CELLS = 4_000_000L;

    private DiffUtil() {
    }

    static Result diff(String oldText, String newText) {
        String[] a = oldText.split("\n", -1);
        String[] b = newText.split("\n", -1);

        int start = 0;
        while (start < a.length && start < b.length && a[start].equals(b[start])) start++;
        int endA = a.length;
        int endB = b.length;
        while (endA > start && endB > start && a[endA - 1].equals(b[endB - 1])) {
            endA--;
            endB--;
        }

        List<String> ops = new ArrayList<>();
        for (int i = 0; i < start; i++) ops.add(" " + a[i]);

        int n = endA - start;
        int m = endB - start;
        if ((long) n * m <= MAX_CELLS) {
            int[][] dp = new int[n + 1][m + 1];
            for (int i = n - 1; i >= 0; i--) {
                for (int j = m - 1; j >= 0; j--) {
                    dp[i][j] = a[start + i].equals(b[start + j])
                            ? dp[i + 1][j + 1] + 1
                            : Math.max(dp[i + 1][j], dp[i][j + 1]);
                }
            }
            int i = 0;
            int j = 0;
            while (i < n && j < m) {
                if (a[start + i].equals(b[start + j])) {
                    ops.add(" " + a[start + i]);
                    i++;
                    j++;
                } else if (dp[i + 1][j] >= dp[i][j + 1]) {
                    ops.add("-" + a[start + i]);
                    i++;
                } else {
                    ops.add("+" + b[start + j]);
                    j++;
                }
            }
            while (i < n) ops.add("-" + a[start + i++]);
            while (j < m) ops.add("+" + b[start + j++]);
        } else {
            for (int i = 0; i < n; i++) ops.add("-" + a[start + i]);
            for (int j = 0; j < m; j++) ops.add("+" + b[start + j]);
        }

        for (int i = endA; i < a.length; i++) ops.add(" " + a[i]);
        return compress(ops);
    }

    /** Keeps changed lines plus a little context; collapses the rest into '~' markers. */
    private static Result compress(List<String> ops) {
        Result result = new Result();
        boolean[] keep = new boolean[ops.size()];
        for (int i = 0; i < ops.size(); i++) {
            char kind = ops.get(i).charAt(0);
            if (kind == '+') result.added++;
            if (kind == '-') result.removed++;
            if (kind != ' ') {
                for (int k = Math.max(0, i - CONTEXT); k <= Math.min(ops.size() - 1, i + CONTEXT); k++) {
                    keep[k] = true;
                }
            }
        }
        boolean skipping = false;
        for (int i = 0; i < ops.size(); i++) {
            if (keep[i]) {
                result.lines.add(ops.get(i));
                skipping = false;
            } else if (!skipping) {
                result.lines.add("~");
                skipping = true;
            }
        }
        return result;
    }
}
