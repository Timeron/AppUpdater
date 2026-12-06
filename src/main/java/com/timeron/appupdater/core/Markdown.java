package com.timeron.appupdater.core;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Prosty parser Markdown (podzbiór CommonMark/GFM) do wyświetlania instrukcji aplikacji.
 * Obsługuje: nagłówki (# i podkreślane), akapity, twarde złamania wiersza, listy (także zagnieżdżone
 * i numerowane), bloki kodu ```, cytaty &gt;, linie poziome, tabele | a | b |, oraz w tekście:
 * **pogrubienie**, *kursywę*, `kod`, [linki](url), &lt;http://autolinki&gt; i ![obrazki](plik.png).
 * Surowy HTML nie jest interpretowany - wyświetla się jako zwykły tekst.
 */
public final class Markdown {

    // ===== model =====

    public sealed interface Block permits Heading, Paragraph, ListBlock, CodeBlock, Quote, Rule, Table {
    }

    public record Heading(int level, List<Inline> content) implements Block {
    }

    public record Paragraph(List<Inline> content) implements Block {
    }

    /** @param start numer pierwszego elementu listy numerowanej */
    public record ListBlock(boolean ordered, int start, List<List<Block>> items) implements Block {
    }

    public record CodeBlock(String language, String code) implements Block {
    }

    public record Quote(List<Block> content) implements Block {
    }

    public record Rule() implements Block {
    }

    public enum Align { LEFT, CENTER, RIGHT }

    public record Table(List<Align> align, List<List<Inline>> header, List<List<List<Inline>>> rows) implements Block {
    }

    public sealed interface Inline permits Span, Image {
    }

    /** Fragment tekstu; {@code "\n"} w tekście to twarde złamanie wiersza. {@code link} albo {@code null}. */
    public record Span(String text, boolean bold, boolean italic, boolean code, String link) implements Inline {
    }

    public record Image(String alt, String src) implements Inline {
    }

    private Markdown() {
    }

    // ===== bloki =====

    private static final Pattern HEADING = Pattern.compile("^ {0,3}(#{1,6})(?:[ \\t]+(.*?))?(?:[ \\t]+#+)?[ \\t]*$");
    private static final Pattern RULE = Pattern.compile("^ {0,3}([-*_])(?:[ \\t]*\\1){2,}[ \\t]*$");
    private static final Pattern FENCE = Pattern.compile("^( {0,3})(`{3,}|~{3,})[ \\t]*([^`\\s]*).*$");
    private static final Pattern LIST_ITEM = Pattern.compile("^( {0,3})([-*+]|(\\d{1,9})[.)])([ \\t]+|$)(.*)$");
    private static final Pattern QUOTE = Pattern.compile("^ {0,3}> ?(.*)$");
    private static final Pattern TABLE_DELIMITER =
            Pattern.compile("^ {0,3}\\|?[ \\t]*:?-+:?[ \\t]*(\\|[ \\t]*:?-+:?[ \\t]*)*\\|?[ \\t]*$");
    private static final Pattern SETEXT = Pattern.compile("^ {0,3}(=+|-+)[ \\t]*$");

    public static List<Block> parse(String markdown) {
        String text = markdown.replace("\r\n", "\n").replace('\r', '\n').replace("\t", "    ");
        if (text.startsWith("﻿")) {
            text = text.substring(1);
        }
        return parseBlocks(List.of(text.split("\n", -1)));
    }

    private static List<Block> parseBlocks(List<String> lines) {
        List<Block> blocks = new ArrayList<>();
        int i = 0;
        while (i < lines.size()) {
            String line = lines.get(i);
            if (line.isBlank()) {
                i++;
                continue;
            }
            Matcher m;
            if ((m = FENCE.matcher(line)).matches()) {
                String fence = m.group(2);
                int indent = m.group(1).length();
                List<String> code = new ArrayList<>();
                i++;
                while (i < lines.size() && !isClosingFence(lines.get(i), fence)) {
                    code.add(stripIndent(lines.get(i), indent));
                    i++;
                }
                i++; // zamykający płot (albo koniec pliku)
                blocks.add(new CodeBlock(m.group(3), String.join("\n", code)));
            } else if ((m = HEADING.matcher(line)).matches()) {
                blocks.add(new Heading(m.group(1).length(), parseInline(m.group(2) == null ? "" : m.group(2))));
                i++;
            } else if (RULE.matcher(line).matches()) {
                blocks.add(new Rule());
                i++;
            } else if (QUOTE.matcher(line).matches()) {
                List<String> quoted = new ArrayList<>();
                while (i < lines.size() && !lines.get(i).isBlank()) {
                    Matcher q = QUOTE.matcher(lines.get(i));
                    if (q.matches()) {
                        quoted.add(q.group(1));
                    } else if (startsBlock(lines, i)) {
                        break;
                    } else {
                        quoted.add(lines.get(i)); // leniwa kontynuacja akapitu w cytacie
                    }
                    i++;
                }
                blocks.add(new Quote(parseBlocks(quoted)));
            } else if (LIST_ITEM.matcher(line).matches()) {
                i = parseList(lines, i, blocks);
            } else if (isTableStart(lines, i)) {
                i = parseTable(lines, i, blocks);
            } else {
                // akapit (ew. nagłówek podkreślany === / ---)
                List<String> para = new ArrayList<>();
                para.add(line.strip());
                i++;
                int level = 0;
                while (i < lines.size() && !lines.get(i).isBlank()) {
                    Matcher s = SETEXT.matcher(lines.get(i));
                    if (s.matches()) {
                        level = s.group(1).charAt(0) == '=' ? 1 : 2;
                        i++;
                        break;
                    }
                    if (startsBlock(lines, i)) {
                        break;
                    }
                    para.add(lines.get(i));
                    i++;
                }
                String joined = joinParagraph(para);
                blocks.add(level > 0 ? new Heading(level, parseInline(joined)) : new Paragraph(parseInline(joined)));
            }
        }
        return blocks;
    }

    /** Czy wiersz zaczyna nowy blok (przerywa akapit). */
    private static boolean startsBlock(List<String> lines, int i) {
        String line = lines.get(i);
        if (FENCE.matcher(line).matches() || HEADING.matcher(line).matches() || RULE.matcher(line).matches()
                || QUOTE.matcher(line).matches() || isTableStart(lines, i)) {
            return true;
        }
        Matcher m = LIST_ITEM.matcher(line);
        // lista numerowana przerywa akapit tylko od 1 (jak w CommonMark), pusty punkt nie przerywa
        return m.matches() && !m.group(5).isBlank() && (m.group(3) == null || m.group(3).equals("1"));
    }

    private static boolean isClosingFence(String line, String fence) {
        String t = line.strip();
        return t.length() >= fence.length() && t.chars().allMatch(c -> c == fence.charAt(0));
    }

    private static String stripIndent(String line, int indent) {
        int n = 0;
        while (n < indent && n < line.length() && line.charAt(n) == ' ') {
            n++;
        }
        return line.substring(n);
    }

    /** Łączy wiersze akapitu; dwie spacje albo \ na końcu wiersza to twarde złamanie. */
    private static String joinParagraph(List<String> lines) {
        StringBuilder sb = new StringBuilder();
        for (int k = 0; k < lines.size(); k++) {
            String l = lines.get(k).stripLeading();
            boolean last = k == lines.size() - 1;
            if (!last && l.endsWith("  ")) {
                sb.append(l.stripTrailing()).append('\n');
            } else if (!last && l.endsWith("\\") && !l.endsWith("\\\\")) {
                sb.append(l, 0, l.length() - 1).append('\n');
            } else {
                sb.append(l.stripTrailing());
                if (!last) {
                    sb.append(' ');
                }
            }
        }
        return sb.toString();
    }

    private static int parseList(List<String> lines, int i, List<Block> out) {
        Matcher first = LIST_ITEM.matcher(lines.get(i));
        first.matches();
        boolean ordered = first.group(3) != null;
        char marker = ordered ? first.group(2).charAt(first.group(2).length() - 1) : first.group(2).charAt(0);
        int start = ordered ? Integer.parseInt(first.group(3)) : 1;
        List<List<Block>> items = new ArrayList<>();

        while (i < lines.size()) {
            Matcher m = LIST_ITEM.matcher(lines.get(i));
            if (!m.matches() || !sameListMarker(m, ordered, marker)) {
                break;
            }
            int contentIndent = m.group(1).length() + m.group(2).length()
                    + (m.group(5).isEmpty() ? 1 : Math.min(m.group(4).length(), 4));
            List<String> itemLines = new ArrayList<>();
            itemLines.add(m.group(5));
            i++;
            boolean blankBefore = false;
            while (i < lines.size()) {
                String line = lines.get(i);
                if (line.isBlank()) {
                    blankBefore = true;
                    itemLines.add("");
                    i++;
                    continue;
                }
                int indent = leadingSpaces(line);
                if (indent >= contentIndent) {
                    itemLines.add(line.substring(contentIndent));
                } else if (!blankBefore && !startsBlock(lines, i) && !LIST_ITEM.matcher(line).matches()) {
                    itemLines.add(line); // leniwa kontynuacja akapitu
                } else {
                    break;
                }
                blankBefore = false;
                i++;
            }
            items.add(parseBlocks(itemLines));
            // pusty wiersz po ostatnim punkcie i coś innego niż punkt listy -> koniec listy
            if (blankBefore && (i >= lines.size() || !LIST_ITEM.matcher(lines.get(i)).matches())) {
                break;
            }
        }
        out.add(new ListBlock(ordered, start, items));
        return i;
    }

    private static boolean sameListMarker(Matcher m, boolean ordered, char marker) {
        if (ordered != (m.group(3) != null)) {
            return false;
        }
        String g = m.group(2);
        return ordered ? g.charAt(g.length() - 1) == marker : g.charAt(0) == marker;
    }

    private static int leadingSpaces(String line) {
        int n = 0;
        while (n < line.length() && line.charAt(n) == ' ') {
            n++;
        }
        return n;
    }

    private static boolean isTableStart(List<String> lines, int i) {
        return lines.get(i).contains("|") && i + 1 < lines.size()
                && TABLE_DELIMITER.matcher(lines.get(i + 1)).matches()
                && lines.get(i + 1).contains("-")
                && splitRow(lines.get(i)).size() == splitRow(lines.get(i + 1)).size();
    }

    private static int parseTable(List<String> lines, int i, List<Block> out) {
        List<String> headerCells = splitRow(lines.get(i));
        List<Align> align = new ArrayList<>();
        for (String d : splitRow(lines.get(i + 1))) {
            boolean left = d.startsWith(":");
            boolean right = d.endsWith(":");
            align.add(left && right ? Align.CENTER : right ? Align.RIGHT : Align.LEFT);
        }
        List<List<Inline>> header = headerCells.stream().map(Markdown::parseInline).toList();
        i += 2;
        List<List<List<Inline>>> rows = new ArrayList<>();
        while (i < lines.size() && !lines.get(i).isBlank() && lines.get(i).contains("|")) {
            List<String> cells = new ArrayList<>(splitRow(lines.get(i)));
            while (cells.size() < header.size()) {
                cells.add("");
            }
            rows.add(cells.subList(0, header.size()).stream().map(Markdown::parseInline).toList());
            i++;
        }
        out.add(new Table(align, header, rows));
        return i;
    }

    /** Komórki wiersza tabeli; {@code \|} to znak | w komórce. */
    static List<String> splitRow(String line) {
        String t = line.strip();
        if (t.startsWith("|")) {
            t = t.substring(1);
        }
        if (t.endsWith("|") && !t.endsWith("\\|")) {
            t = t.substring(0, t.length() - 1);
        }
        List<String> cells = new ArrayList<>();
        StringBuilder cell = new StringBuilder();
        for (int k = 0; k < t.length(); k++) {
            char c = t.charAt(k);
            if (c == '\\' && k + 1 < t.length() && t.charAt(k + 1) == '|') {
                cell.append('|');
                k++;
            } else if (c == '|') {
                cells.add(cell.toString().strip());
                cell.setLength(0);
            } else {
                cell.append(c);
            }
        }
        cells.add(cell.toString().strip());
        return cells;
    }

    // ===== tekst w bloku =====

    public static List<Inline> parseInline(String text) {
        List<Inline> out = new ArrayList<>();
        parseInline(text, false, false, null, out);
        return mergeSpans(out);
    }

    private static final String ESCAPABLE = "\\`*_{}[]()#+-.!|<>~";

    private static void parseInline(String s, boolean bold, boolean italic, String link, List<Inline> out) {
        StringBuilder plain = new StringBuilder();
        int i = 0;
        while (i < s.length()) {
            char c = s.charAt(i);
            if (c == '\\' && i + 1 < s.length() && ESCAPABLE.indexOf(s.charAt(i + 1)) >= 0) {
                plain.append(s.charAt(i + 1));
                i += 2;
                continue;
            }
            if (c == '`') {
                int run = runLength(s, i, '`');
                int close = findRun(s, i + run, '`', run);
                if (close >= 0) {
                    flush(plain, bold, italic, link, out);
                    String code = s.substring(i + run, close);
                    if (code.length() > 2 && code.startsWith(" ") && code.endsWith(" ")) {
                        code = code.substring(1, code.length() - 1);
                    }
                    out.add(new Span(code, bold, italic, true, link));
                    i = close + run;
                    continue;
                }
                plain.append(s, i, i + run);
                i += run;
                continue;
            }
            if (c == '!' && i + 1 < s.length() && s.charAt(i + 1) == '[') {
                int[] l = linkAt(s, i + 1);
                if (l != null) {
                    flush(plain, bold, italic, link, out);
                    out.add(new Image(s.substring(i + 2, l[0]), linkTarget(s.substring(l[0] + 2, l[1]))));
                    i = l[1] + 1;
                    continue;
                }
            }
            if (c == '[' && link == null) {
                int[] l = linkAt(s, i);
                if (l != null) {
                    flush(plain, bold, italic, link, out);
                    parseInline(s.substring(i + 1, l[0]), bold, italic,
                            linkTarget(s.substring(l[0] + 2, l[1])), out);
                    i = l[1] + 1;
                    continue;
                }
            }
            if (c == '<' && link == null) {
                int close = s.indexOf('>', i);
                if (close > 0) {
                    String url = s.substring(i + 1, close);
                    if (url.matches("(?i)(https?://|mailto:)\\S+")) {
                        flush(plain, bold, italic, link, out);
                        out.add(new Span(url.replaceFirst("(?i)^mailto:", ""), bold, italic, false, url));
                        i = close + 1;
                        continue;
                    }
                }
            }
            if (c == '*' || c == '_') {
                int run = Math.min(runLength(s, i, c), 3);
                boolean canOpen = i + run < s.length() && !Character.isWhitespace(s.charAt(i + run))
                        && (c == '*' || i == 0 || !Character.isLetterOrDigit(s.charAt(i - 1)));
                if (canOpen) {
                    int close = findClosingEmphasis(s, i + run, c, run);
                    if (close > i + run) {
                        flush(plain, bold, italic, link, out);
                        boolean b = bold || run >= 2;
                        boolean it = italic || run != 2;
                        parseInline(s.substring(i + run, close), b, it, link, out);
                        i = close + run;
                        continue;
                    }
                }
                plain.append(s, i, i + run);
                i += run;
                continue;
            }
            plain.append(c);
            i++;
        }
        flush(plain, bold, italic, link, out);
    }

    private static void flush(StringBuilder plain, boolean bold, boolean italic, String link, List<Inline> out) {
        if (!plain.isEmpty()) {
            out.add(new Span(plain.toString(), bold, italic, false, link));
            plain.setLength(0);
        }
    }

    private static int runLength(String s, int i, char c) {
        int n = 0;
        while (i + n < s.length() && s.charAt(i + n) == c) {
            n++;
        }
        return n;
    }

    /** Pozycja ciągu dokładnie {@code len} znaków {@code c} od {@code from} albo -1. */
    private static int findRun(String s, int from, char c, int len) {
        int i = from;
        while (i < s.length()) {
            if (s.charAt(i) == c) {
                int run = runLength(s, i, c);
                if (run == len) {
                    return i;
                }
                i += run;
            } else {
                i++;
            }
        }
        return -1;
    }

    private static int findClosingEmphasis(String s, int from, char c, int len) {
        int i = from;
        while (i < s.length()) {
            char ch = s.charAt(i);
            if (ch == '\\') {
                i += 2;
                continue;
            }
            if (ch == '`') {
                int run = runLength(s, i, '`');
                int close = findRun(s, i + run, '`', run);
                i = close >= 0 ? close + run : i + run;
                continue;
            }
            if (ch == c) {
                int run = runLength(s, i, c);
                boolean afterNonSpace = !Character.isWhitespace(s.charAt(i - 1));
                boolean wordEnd = c == '*' || i + run >= s.length() || !Character.isLetterOrDigit(s.charAt(i + run));
                if ((run == len || run == 3) && afterNonSpace && wordEnd) {
                    return i + (run - len); // przy *** zamykającym ** zostaw nadmiar wewnątrz
                }
                i += run;
                continue;
            }
            i++;
        }
        return -1;
    }

    /** Dla {@code [tekst](cel)} od pozycji '[': indeks ']' i indeks ')' albo {@code null}. */
    private static int[] linkAt(String s, int open) {
        int depth = 0;
        int close = -1;
        for (int k = open; k < s.length(); k++) {
            char c = s.charAt(k);
            if (c == '\\') {
                k++;
            } else if (c == '[') {
                depth++;
            } else if (c == ']' && --depth == 0) {
                close = k;
                break;
            }
        }
        if (close < 0 || close + 1 >= s.length() || s.charAt(close + 1) != '(') {
            return null;
        }
        int parens = 0;
        for (int k = close + 1; k < s.length(); k++) {
            char c = s.charAt(k);
            if (c == '(') {
                parens++;
            } else if (c == ')' && --parens == 0) {
                return new int[]{close, k};
            }
        }
        return null;
    }

    /** Cel linku bez ewentualnego tytułu: {@code url "tytuł"} -> {@code url}; {@code <url>} -> {@code url}. */
    private static String linkTarget(String raw) {
        String t = raw.strip();
        if (t.startsWith("<") && t.contains(">")) {
            return t.substring(1, t.indexOf('>'));
        }
        int space = t.indexOf(' ');
        return space > 0 ? t.substring(0, space) : t;
    }

    /** Łączy sąsiednie fragmenty o tym samym stylu (mniej węzłów do wyświetlenia). */
    private static List<Inline> mergeSpans(List<Inline> in) {
        List<Inline> out = new ArrayList<>();
        for (Inline x : in) {
            if (!out.isEmpty() && x instanceof Span b && out.getLast() instanceof Span a
                    && a.bold() == b.bold() && a.italic() == b.italic() && a.code() == b.code()
                    && java.util.Objects.equals(a.link(), b.link()) && !a.code()) {
                out.set(out.size() - 1, new Span(a.text() + b.text(), a.bold(), a.italic(), false, a.link()));
            } else {
                out.add(x);
            }
        }
        return out;
    }
}
