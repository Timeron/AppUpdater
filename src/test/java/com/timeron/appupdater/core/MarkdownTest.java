package com.timeron.appupdater.core;

import com.timeron.appupdater.core.Markdown.Block;
import com.timeron.appupdater.core.Markdown.CodeBlock;
import com.timeron.appupdater.core.Markdown.Heading;
import com.timeron.appupdater.core.Markdown.Image;
import com.timeron.appupdater.core.Markdown.Inline;
import com.timeron.appupdater.core.Markdown.ListBlock;
import com.timeron.appupdater.core.Markdown.Paragraph;
import com.timeron.appupdater.core.Markdown.Quote;
import com.timeron.appupdater.core.Markdown.Rule;
import com.timeron.appupdater.core.Markdown.Span;
import com.timeron.appupdater.core.Markdown.Table;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MarkdownTest {

    /** Tekst z fragmentów z oznaczeniem stylu: **b**, *i*, `c`, [l](url). */
    private static String show(List<Inline> inlines) {
        StringBuilder sb = new StringBuilder();
        for (Inline in : inlines) {
            if (in instanceof Image img) {
                sb.append("![").append(img.alt()).append("](").append(img.src()).append(')');
                continue;
            }
            Span s = (Span) in;
            String t = s.text();
            if (s.code()) t = "`" + t + "`";
            if (s.italic()) t = "*" + t + "*";
            if (s.bold()) t = "**" + t + "**";
            if (s.link() != null) t = "[" + t + "](" + s.link() + ")";
            sb.append(t);
        }
        return sb.toString();
    }

    private static String inline(String md) {
        return show(Markdown.parseInline(md));
    }

    @Test
    void inlineStyles() {
        assertEquals("zwykły **gruby** i *pochyły*", inline("zwykły **gruby** i *pochyły*"));
        assertEquals("**gruby**", inline("__gruby__"));
        assertEquals("*a *" + "***b***", inline("*a **b***")); // "a " kursywa, "b" kursywa + pogrubienie
        assertEquals("***oba***", inline("***oba***"));
        assertEquals("kod `a*b*c` tu", inline("kod `a*b*c` tu"));
        assertEquals(List.of(new Span("a`b", false, false, true, null)), Markdown.parseInline("`` a`b ``"));
        assertEquals("snake_case_name", inline("snake_case_name"));
        assertEquals("2 * 3 * 4", inline("2 * 3 * 4"));
        assertEquals("*nie kursywa*", inline("\\*nie kursywa\\*"));
        assertEquals("niezamknięte **pogrubienie", inline("niezamknięte **pogrubienie"));
    }

    @Test
    void linksAndImages() {
        assertEquals("zobacz [strona](https://example.com)", inline("zobacz [strona](https://example.com \"tytuł\")"));
        assertEquals("[**gruby link**](https://a.b)", inline("[**gruby link**](https://a.b)"));
        assertEquals("![zrzut](img/okno.png)", inline("![zrzut](img/okno.png)"));
        assertEquals("[https://a.b/c](https://a.b/c)", inline("<https://a.b/c>"));
        assertEquals("[tekst] bez celu", inline("[tekst] bez celu"));
        assertEquals("<b>html</b>", inline("<b>html</b>"));
    }

    @Test
    void headingsParagraphsAndBreaks() {
        List<Block> b = Markdown.parse("""
                # Tytuł #
                Pierwszy wiersz
                ciąg dalszy\s\s
                po złamaniu

                Podkreślony
                ===========
                ## Sekcja
                """);
        assertEquals(4, b.size());
        assertEquals(1, ((Heading) b.get(0)).level());
        assertEquals("Tytuł", show(((Heading) b.get(0)).content()));
        assertEquals("Pierwszy wiersz ciąg dalszy\npo złamaniu", show(((Paragraph) b.get(1)).content()));
        assertEquals(1, ((Heading) b.get(2)).level());
        assertEquals("Podkreślony", show(((Heading) b.get(2)).content()));
        assertEquals(2, ((Heading) b.get(3)).level());
    }

    @Test
    void lists() {
        List<Block> b = Markdown.parse("""
                - pierwszy
                - drugi
                  ciąg drugiego
                  - zagnieżdżony
                - trzeci

                3. trzy
                4. cztery
                """);
        assertEquals(2, b.size());
        ListBlock bullets = (ListBlock) b.get(0);
        assertFalse(bullets.ordered());
        assertEquals(3, bullets.items().size());
        List<Block> second = bullets.items().get(1);
        assertEquals("drugi ciąg drugiego", show(((Paragraph) second.get(0)).content()));
        assertInstanceOf(ListBlock.class, second.get(1));
        ListBlock numbers = (ListBlock) b.get(1);
        assertTrue(numbers.ordered());
        assertEquals(3, numbers.start());
        assertEquals(2, numbers.items().size());
    }

    @Test
    void codeQuoteRuleTable() {
        List<Block> b = Markdown.parse("""
                ```powershell
                Get-Item *.md
                  # **nie** formatowane
                ```
                > Uwaga: **ważne**
                kontynuacja

                ---

                | Opcja | Opis |
                |:------|-----:|
                | `a`   | x \\| y |
                | b |
                """);
        assertEquals(4, b.size());
        CodeBlock code = (CodeBlock) b.get(0);
        assertEquals("powershell", code.language());
        assertEquals("Get-Item *.md\n  # **nie** formatowane", code.code());
        Quote quote = (Quote) b.get(1);
        assertEquals("Uwaga: **ważne** kontynuacja", show(((Paragraph) quote.content().get(0)).content()));
        assertInstanceOf(Rule.class, b.get(2));
        Table table = (Table) b.get(3);
        assertEquals(List.of(Markdown.Align.LEFT, Markdown.Align.RIGHT), table.align());
        assertEquals(2, table.rows().size());
        assertEquals("`a`", show(table.rows().get(0).get(0)));
        assertEquals("x | y", show(table.rows().get(0).get(1)));
        assertEquals("", show(table.rows().get(1).get(1))); // brakująca komórka
    }

    @Test
    void unclosedFenceAndWindowsNewlines() {
        List<Block> b = Markdown.parse("﻿Tekst\r\n\r\n```\r\nkod bez końca");
        assertEquals(2, b.size());
        assertEquals("kod bez końca", ((CodeBlock) b.get(1)).code());
    }

    @Test
    void manualPathFromDescriptor() throws Exception {
        AppDescriptor d = AppDescriptor.parse(new java.io.StringReader(
                "name=A\nversion=1.0.0\nmanual=appupdater/instrukcja.md\n"));
        assertEquals("appupdater/instrukcja.md", d.manual());
        AppDescriptor bad = AppDescriptor.parse(new java.io.StringReader("manual=../../x.md\n"));
        assertEquals(null, bad.manual());
    }
}
