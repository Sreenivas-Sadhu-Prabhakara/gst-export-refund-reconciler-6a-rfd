package openmsme.refund.domain;

import java.util.ArrayList;
import java.util.List;

/** RFC 4180 CSV reading (quoted fields, doubled quotes, CRLF) and field quoting for writing. */
public final class Csv {

    private Csv() {
    }

    /** Splits text into records of fields. Blank lines are dropped. A tab-separated paste is accepted too. */
    public static List<List<String>> read(String text) {
        String s = text == null ? "" : text.replace("﻿", "");
        char sep = s.lines().findFirst().map(l -> l.indexOf('\t') >= 0 && l.indexOf(',') < 0 ? '\t' : ',').orElse(',');
        List<List<String>> rows = new ArrayList<>();
        List<String> row = new ArrayList<>();
        StringBuilder f = new StringBuilder();
        boolean quoted = false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (quoted) {
                if (c == '"') {
                    if (i + 1 < s.length() && s.charAt(i + 1) == '"') {
                        f.append('"');
                        i++;
                    } else {
                        quoted = false;
                    }
                } else {
                    f.append(c);
                }
            } else if (c == '"' && f.length() == 0) {
                quoted = true;
            } else if (c == sep) {
                row.add(f.toString());
                f.setLength(0);
            } else if (c == '\n' || c == '\r') {
                if (c == '\r' && i + 1 < s.length() && s.charAt(i + 1) == '\n') {
                    i++;
                }
                row.add(f.toString());
                f.setLength(0);
                addIfNotBlank(rows, row);
                row = new ArrayList<>();
            } else {
                f.append(c);
            }
        }
        if (quoted) {
            throw new IllegalArgumentException("the CSV has an unclosed quote");
        }
        row.add(f.toString());
        addIfNotBlank(rows, row);
        return rows;
    }

    private static void addIfNotBlank(List<List<String>> rows, List<String> row) {
        for (String v : row) {
            if (!v.isBlank()) {
                rows.add(row);
                return;
            }
        }
    }

    /** Quotes a field when it holds a comma, quote or line break; neutralises spreadsheet formulas. */
    public static String field(String v) {
        String s = v == null ? "" : v;
        if (!s.isEmpty() && "=+-@".indexOf(s.charAt(0)) >= 0 && !s.matches("-?[0-9.]+")) {
            s = "'" + s;
        }
        if (s.contains(",") || s.contains("\"") || s.contains("\n") || s.contains("\r")) {
            return "\"" + s.replace("\"", "\"\"") + "\"";
        }
        return s;
    }

    public static String line(List<String> fields) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < fields.size(); i++) {
            if (i > 0) {
                b.append(',');
            }
            b.append(field(fields.get(i)));
        }
        return b.append("\r\n").toString();
    }
}
