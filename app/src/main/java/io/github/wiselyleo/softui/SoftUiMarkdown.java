/*
 * SoftUi - Android UI component library
 * Copyright (C)2026 wisely-leo
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.wiselyleo.softui;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextPaint;
import android.text.method.LinkMovementMethod;
import android.text.style.BackgroundColorSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StrikethroughSpan;
import android.text.style.StyleSpan;
import android.text.style.TypefaceSpan;
import android.text.style.UnderlineSpan;
import android.text.style.URLSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * GitHub 风格 Markdown 渲染器（零第三方依赖）。
 *
 * <p>支持 README / GitHub Release 更新日志常用的 GFM 子集：ATX / Setext 标题、段落、
 * 无序 / 有序列表（含缩进嵌套与任务列表）、粗体 / 斜体 / 删除线、行内代码、围栏代码块、
 * 引用、分隔线、链接与图片替代文字、自动链接、简单 HTML 标签与管道表格。</p>
 *
 * <p>返回的视图是一个纵向 {@link LinearLayout}，颜色与字号取自 {@link SoftUi} 当前主题 token，
 * 可直接放进 {@link SoftUi#infoDialog(View, String, String, View, String, String, Runnable)}
 * 的滚动内容区，或通过 {@link SoftUi#markdownDialog} 一键弹出。</p>
 */
public final class SoftUiMarkdown {
    private SoftUiMarkdown() {}

    private static final int STYLE_BOLD = 1;
    private static final int STYLE_ITALIC = 2;
    private static final int STYLE_STRIKE = 4;

    private static final Pattern LIST_PATTERN =
            Pattern.compile("^(\\s*)([-*+]|\\d{1,9}[.)])\\s+(.*)$");
    private static final Pattern TABLE_SEPARATOR_CELL =
            Pattern.compile("^:?-+:?$");

    /** Markdown 块级节点（纯数据，便于单元测试）。 */
    static final class Block {
        static final int HEADING = 0;
        static final int PARAGRAPH = 1;
        static final int LIST_ITEM = 2;
        static final int CODE = 3;
        static final int QUOTE = 4;
        static final int DIVIDER = 5;
        static final int TABLE = 6;

        final int type;
        int level;
        boolean ordered;
        int number;
        String text;
        String lang;
        final List<String[]> rows = new ArrayList<>();

        Block(int type) {
            this.type = type;
        }
    }

    /** 渲染 Markdown 为 SoftUi 风格的纵向视图。 */
    public static View render(Context ctx, String markdown) {
        LinearLayout root = new LinearLayout(ctx);
        root.setOrientation(LinearLayout.VERTICAL);
        List<Block> blocks = parse(markdown);
        int index = 0;
        for (Block block : blocks) {
            switch (block.type) {
                case Block.HEADING:
                    root.addView(renderHeading(ctx, block, index == 0));
                    break;
                case Block.LIST_ITEM:
                    root.addView(renderListItem(ctx, block));
                    break;
                case Block.CODE:
                    addWithMargins(root, renderCode(ctx, block), 8, 8);
                    break;
                case Block.QUOTE:
                    addWithMargins(root, renderQuote(ctx, block), 6, 6);
                    break;
                case Block.DIVIDER:
                    addWithMargins(root, renderDivider(ctx), 12, 12);
                    break;
                case Block.TABLE:
                    addWithMargins(root, renderTable(ctx, block), 8, 8);
                    break;
                case Block.PARAGRAPH:
                default:
                    addWithMargins(root, renderParagraph(ctx, block), 6, 2);
                    break;
            }
            index++;
        }
        return root;
    }

    // ------------------------------------------------------------------
    // 块级解析
    // ------------------------------------------------------------------

    static List<Block> parse(String markdown) {
        String src = markdown == null ? "" : markdown.replace("\r\n", "\n").replace('\r', '\n');
        String[] lines = src.split("\n", -1);
        List<Block> blocks = new ArrayList<>();
        int i = 0;
        while (i < lines.length) {
            String line = lines[i];
            String trimmed = line.trim();
            if (trimmed.isEmpty()) {
                i++;
                continue;
            }

            // 围栏代码块
            if (isFenceStart(trimmed)) {
                char fenceChar = trimmed.charAt(0);
                int fenceLen = 0;
                while (fenceLen < trimmed.length() && trimmed.charAt(fenceLen) == fenceChar) fenceLen++;
                Block block = new Block(Block.CODE);
                block.lang = trimmed.substring(fenceLen).trim();
                StringBuilder code = new StringBuilder();
                i++;
                while (i < lines.length) {
                    String current = lines[i];
                    if (isFenceClose(current.trim(), fenceChar, fenceLen)) {
                        i++;
                        break;
                    }
                    if (code.length() > 0) code.append('\n');
                    code.append(current);
                    i++;
                }
                // 未闭合的围栏也按代码块展示（CommonMark 行为）。
                block.text = code.toString();
                blocks.add(block);
                continue;
            }

            // ATX 标题
            int headingLevel = atxHeadingLevel(trimmed);
            if (headingLevel > 0) {
                Block block = new Block(Block.HEADING);
                block.level = headingLevel;
                block.text = stripClosingHashes(trimmed.substring(headingLevel).trim());
                blocks.add(block);
                i++;
                continue;
            }

            // 分隔线
            if (isHorizontalRule(trimmed)) {
                blocks.add(new Block(Block.DIVIDER));
                i++;
                continue;
            }

            // 引用
            if (trimmed.startsWith(">")) {
                StringBuilder quote = new StringBuilder();
                while (i < lines.length) {
                    String current = lines[i].trim();
                    if (!current.startsWith(">")) break;
                    String content = current.substring(1);
                    if (content.startsWith(" ")) content = content.substring(1);
                    if (quote.length() > 0) quote.append('\n');
                    quote.append(content);
                    i++;
                }
                Block block = new Block(Block.QUOTE);
                block.text = quote.toString();
                blocks.add(block);
                continue;
            }

            // 管道表格
            if (i + 1 < lines.length && line.contains("|")
                    && isTableSeparator(lines[i + 1].trim())) {
                Block block = new Block(Block.TABLE);
                String[] header = splitTableRow(line);
                String[] separator = splitTableRow(lines[i + 1].trim());
                int columns = Math.max(header.length, separator.length);
                block.rows.add(padRow(header, columns));
                i += 2;
                while (i < lines.length) {
                    String rowLine = lines[i];
                    if (rowLine.trim().isEmpty() || !rowLine.contains("|")) break;
                    if (isFenceStart(rowLine.trim()) || atxHeadingLevel(rowLine.trim()) > 0) break;
                    block.rows.add(padRow(splitTableRow(rowLine), columns));
                    i++;
                }
                blocks.add(block);
                continue;
            }

            // 无序 / 有序列表项
            Matcher list = LIST_PATTERN.matcher(line);
            if (list.matches()) {
                Block block = new Block(Block.LIST_ITEM);
                String indent = list.group(1);
                String marker = list.group(2);
                String text = list.group(3);
                block.level = Math.min(5, indentColumns(indent) / 2);
                block.ordered = Character.isDigit(marker.charAt(0));
                if (block.ordered) {
                    String digits = marker.substring(0, marker.length() - 1);
                    try {
                        block.number = Integer.parseInt(digits);
                    } catch (NumberFormatException ignored) {
                        block.number = 1;
                    }
                }
                if (text.startsWith("[ ] ")) {
                    text = "☐ " + text.substring(4);
                } else if (text.startsWith("[x] ") || text.startsWith("[X] ")) {
                    text = "☑ " + text.substring(4);
                }
                // 列表项的缩进续行（如 "- 第一行\n  第二行"）。
                StringBuilder itemText = new StringBuilder(text);
                while (i + 1 < lines.length) {
                    String next = lines[i + 1];
                    if (next.trim().isEmpty()) break;
                    if (indentColumns(leadingWhitespace(next)) < 2) break;
                    if (LIST_PATTERN.matcher(next).matches()) break;
                    if (isBlockStart(lines, i + 1)) break;
                    itemText.append(' ').append(next.trim());
                    i++;
                }
                block.text = itemText.toString();
                blocks.add(block);
                i++;
                continue;
            }

            // Setext 标题（下一行 === 或 ---）
            if (i + 1 < lines.length && !trimmed.isEmpty()) {
                String nextTrim = lines[i + 1].trim();
                int setext = setextHeadingLevel(nextTrim);
                if (setext > 0 && !isHorizontalRule(trimmed)) {
                    Block block = new Block(Block.HEADING);
                    block.level = setext;
                    block.text = trimmed;
                    blocks.add(block);
                    i += 2;
                    continue;
                }
            }

            // 普通段落：收集直到空行或下一个块级起始
            StringBuilder paragraph = new StringBuilder(trimmed);
            i++;
            while (i < lines.length) {
                String next = lines[i];
                if (next.trim().isEmpty()) break;
                if (isBlockStart(lines, i)) break;
                if (i + 1 < lines.length && setextHeadingLevel(lines[i + 1].trim()) > 0) break;
                paragraph.append('\n').append(next.trim());
                i++;
            }
            Block block = new Block(Block.PARAGRAPH);
            block.text = paragraph.toString();
            blocks.add(block);
        }
        return blocks;
    }

    private static boolean isBlockStart(String[] lines, int index) {
        String trimmed = lines[index].trim();
        if (trimmed.isEmpty()) return true;
        if (isFenceStart(trimmed)) return true;
        if (atxHeadingLevel(trimmed) > 0) return true;
        if (trimmed.startsWith(">")) return true;
        if (isHorizontalRule(trimmed)) return true;
        if (LIST_PATTERN.matcher(lines[index]).matches()) return true;
        if (trimmed.contains("|") && index + 1 < lines.length
                && isTableSeparator(lines[index + 1].trim())) return true;
        return false;
    }

    private static boolean isFenceStart(String trimmed) {
        if (trimmed.length() < 3) return false;
        char c = trimmed.charAt(0);
        if (c != '`' && c != '~') return false;
        int count = 0;
        while (count < trimmed.length() && trimmed.charAt(count) == c) count++;
        return count >= 3;
    }

    private static boolean isFenceClose(String trimmed, char fenceChar, int fenceLen) {
        if (trimmed.length() < fenceLen) return false;
        for (int i = 0; i < fenceLen; i++) {
            if (trimmed.charAt(i) != fenceChar) return false;
        }
        // 允许围栏后面只有空白
        for (int i = fenceLen; i < trimmed.length(); i++) {
            if (!Character.isWhitespace(trimmed.charAt(i))) return false;
        }
        return true;
    }

    private static int atxHeadingLevel(String trimmed) {
        int level = 0;
        while (level < trimmed.length() && level < 6 && trimmed.charAt(level) == '#') level++;
        if (level == 0) return 0;
        if (level < trimmed.length() && !Character.isWhitespace(trimmed.charAt(level))) return 0;
        return level;
    }

    private static String stripClosingHashes(String text) {
        int end = text.length();
        while (end > 0 && text.charAt(end - 1) == '#') end--;
        if (end < text.length()) {
            int spaceEnd = end;
            while (spaceEnd > 0 && Character.isWhitespace(text.charAt(spaceEnd - 1))) spaceEnd--;
            if (spaceEnd == 0 || spaceEnd < end) {
                return text.substring(0, spaceEnd).trim();
            }
        }
        return text;
    }

    private static boolean isHorizontalRule(String trimmed) {
        String compact = trimmed.replaceAll("\\s+", "");
        if (compact.length() < 3) return false;
        char c = compact.charAt(0);
        if (c != '*' && c != '-' && c != '_') return false;
        for (int i = 1; i < compact.length(); i++) {
            if (compact.charAt(i) != c) return false;
        }
        return true;
    }

    private static int setextHeadingLevel(String trimmed) {
        if (trimmed.isEmpty()) return 0;
        char c = trimmed.charAt(0);
        if (c != '=' && c != '-') return 0;
        for (int i = 1; i < trimmed.length(); i++) {
            if (trimmed.charAt(i) != c) return 0;
        }
        return c == '=' ? 1 : 2;
    }

    private static boolean isTableSeparator(String trimmed) {
        if (trimmed.isEmpty() || !trimmed.contains("-")) return false;
        String[] cells = splitTableRow(trimmed);
        if (cells.length == 0) return false;
        for (String cell : cells) {
            if (!TABLE_SEPARATOR_CELL.matcher(cell.trim()).matches()) return false;
        }
        return true;
    }

    private static String[] splitTableRow(String line) {
        String row = line.trim();
        if (row.startsWith("|")) row = row.substring(1);
        if (row.endsWith("|")) row = row.substring(0, row.length() - 1);
        List<String> cells = new ArrayList<>();
        StringBuilder cell = new StringBuilder();
        for (int i = 0; i < row.length(); i++) {
            char c = row.charAt(i);
            if (c == '\\' && i + 1 < row.length() && row.charAt(i + 1) == '|') {
                cell.append('|');
                i++;
            } else if (c == '|') {
                cells.add(cell.toString().trim());
                cell.setLength(0);
            } else {
                cell.append(c);
            }
        }
        cells.add(cell.toString().trim());
        return cells.toArray(new String[0]);
    }

    private static String[] padRow(String[] cells, int columns) {
        String[] result = new String[columns];
        for (int i = 0; i < columns; i++) {
            result[i] = i < cells.length ? cells[i] : "";
        }
        return result;
    }

    private static String leadingWhitespace(String line) {
        int end = 0;
        while (end < line.length() && Character.isWhitespace(line.charAt(end))) end++;
        return line.substring(0, end);
    }

    private static int indentColumns(String whitespace) {
        int columns = 0;
        for (int i = 0; i < whitespace.length(); i++) {
            columns += whitespace.charAt(i) == '\t' ? 4 : 1;
        }
        return columns;
    }

    // ------------------------------------------------------------------
    // 块级渲染
    // ------------------------------------------------------------------

    private static TextView renderHeading(Context ctx, Block block, boolean first) {
        float size;
        switch (block.level) {
            case 1: size = SoftUi.BODY_SIZE + 5f; break;
            case 2: size = SoftUi.BODY_SIZE + 3f; break;
            case 3: size = SoftUi.BODY_SIZE + 1f; break;
            case 4: size = SoftUi.BODY_SIZE; break;
            case 5: size = SoftUi.BODY_SIZE - 1f; break;
            default: size = SoftUi.BODY_SIZE - 2f; break;
        }
        TextView tv = SoftUi.text(ctx, "", size, SoftUi.TEXT_PRIMARY);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        setInlineText(ctx, tv, block.text);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = SoftUi.dp(ctx, first ? 0f : 14f);
        lp.bottomMargin = SoftUi.dp(ctx, 3f);
        tv.setLayoutParams(lp);
        return tv;
    }

    private static TextView renderParagraph(Context ctx, Block block) {
        TextView tv = SoftUi.text(ctx, "", SoftUi.SUB_SIZE + 2f, SoftUi.TEXT_SECONDARY);
        tv.setLineSpacing(SoftUi.dp(ctx, 4f), 1f);
        setInlineText(ctx, tv, block.text);
        return tv;
    }

    private static View renderListItem(Context ctx, Block block) {
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.TOP);

        TextView marker = SoftUi.text(ctx, block.ordered ? block.number + "." : "•",
                SoftUi.SUB_SIZE + 2f, block.ordered ? SoftUi.TEXT_SECONDARY : SoftUi.ACCENT);
        marker.setPadding(0, 0, SoftUi.dp(ctx, 8f), 0);
        marker.setGravity(Gravity.TOP);
        row.addView(marker, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView content = SoftUi.text(ctx, "", SoftUi.SUB_SIZE + 2f, SoftUi.TEXT_SECONDARY);
        content.setLineSpacing(SoftUi.dp(ctx, 4f), 1f);
        setInlineText(ctx, content, block.text);
        row.addView(content, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = SoftUi.dp(ctx, block.level * 16f);
        lp.topMargin = SoftUi.dp(ctx, 3f);
        lp.bottomMargin = SoftUi.dp(ctx, 3f);
        row.setLayoutParams(lp);
        return row;
    }

    private static View renderCode(Context ctx, Block block) {
        TextView tv = SoftUi.text(ctx, block.text == null ? "" : block.text,
                SoftUi.SUB_SIZE, SoftUi.TEXT_PRIMARY);
        tv.setTypeface(Typeface.MONOSPACE);
        tv.setLineSpacing(SoftUi.dp(ctx, 3f), 1f);
        int pad = SoftUi.dp(ctx, 12f);
        tv.setPadding(pad, pad, pad, pad);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.RECTANGLE);
        bg.setCornerRadius(SoftUi.dp(ctx, 12f));
        bg.setColor(SoftUi.INPUT_FILL);
        tv.setBackground(bg);
        return tv;
    }

    private static View renderQuote(Context ctx, Block block) {
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);

        View bar = new View(ctx);
        bar.setBackgroundColor(SoftUi.DIVIDER);
        row.addView(bar, new LinearLayout.LayoutParams(
                SoftUi.dp(ctx, 3f), ViewGroup.LayoutParams.MATCH_PARENT));

        TextView tv = SoftUi.text(ctx, "", SoftUi.SUB_SIZE + 2f, SoftUi.TEXT_SECONDARY);
        tv.setLineSpacing(SoftUi.dp(ctx, 4f), 1f);
        tv.setPadding(SoftUi.dp(ctx, 10f), 0, 0, 0);
        setInlineText(ctx, tv, block.text);
        row.addView(tv, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return row;
    }

    private static View renderDivider(Context ctx) {
        View divider = new View(ctx);
        divider.setBackgroundColor(SoftUi.DIVIDER);
        divider.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, SoftUi.dp(ctx, 1f))));
        return divider;
    }

    private static View renderTable(Context ctx, Block block) {
        LinearLayout table = new LinearLayout(ctx);
        table.setOrientation(LinearLayout.VERTICAL);
        if (block.rows.isEmpty()) return table;
        int columns = block.rows.get(0).length;
        for (int rowIndex = 0; rowIndex < block.rows.size(); rowIndex++) {
            String[] cells = block.rows.get(rowIndex);
            boolean header = rowIndex == 0;
            LinearLayout row = new LinearLayout(ctx);
            row.setOrientation(LinearLayout.HORIZONTAL);
            for (int col = 0; col < columns; col++) {
                TextView cell = SoftUi.text(ctx, "",
                        SoftUi.SUB_SIZE, header ? SoftUi.TEXT_PRIMARY : SoftUi.TEXT_SECONDARY);
                if (header) cell.setTypeface(Typeface.DEFAULT_BOLD);
                cell.setPadding(SoftUi.dp(ctx, 6f), SoftUi.dp(ctx, 5f),
                        SoftUi.dp(ctx, 6f), SoftUi.dp(ctx, 5f));
                setInlineText(ctx, cell, col < cells.length ? cells[col] : "");
                row.addView(cell, new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            }
            table.addView(row, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            if (rowIndex < block.rows.size() - 1) {
                View divider = new View(ctx);
                divider.setBackgroundColor(SoftUi.DIVIDER);
                table.addView(divider, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, SoftUi.dp(ctx, 1f))));
            }
        }
        return table;
    }

    private static void addWithMargins(LinearLayout root, View child, int topDp, int bottomDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = SoftUi.dp(root.getContext(), topDp);
        lp.bottomMargin = SoftUi.dp(root.getContext(), bottomDp);
        root.addView(child, lp);
    }

    // ------------------------------------------------------------------
    // 行内解析
    // ------------------------------------------------------------------

    private static void setInlineText(Context ctx, TextView tv, String text) {
        CharSequence styled = inline(ctx, text);
        tv.setText(styled);
        if (styled instanceof Spanned && ((Spanned) styled).getSpans(
                0, styled.length(), URLSpan.class).length > 0) {
            tv.setMovementMethod(LinkMovementMethod.getInstance());
        }
    }

    static CharSequence inline(Context ctx, String text) {
        SpannableStringBuilder out = new SpannableStringBuilder();
        appendInline(ctx, out, text == null ? "" : text, 0,
                text == null ? 0 : text.length(), 0);
        return out;
    }

    private static void appendInline(Context ctx, SpannableStringBuilder out, String s,
                                     int start, int end, int styleFlags) {
        StringBuilder plain = new StringBuilder();
        int i = start;
        while (i < end) {
            char c = s.charAt(i);

            // 反斜杠转义 ASCII 标点
            if (c == '\\' && i + 1 < end && isAsciiPunct(s.charAt(i + 1))) {
                plain.append(s.charAt(i + 1));
                i += 2;
                continue;
            }

            // 行内代码
            if (c == '`') {
                int run = countRun(s, i, end, '`');
                int close = findClosingTickRun(s, i + run, end, run);
                if (close >= 0) {
                    flushPlain(out, plain, styleFlags);
                    String code = normalizeCodeSpan(s.substring(i + run, close));
                    int st = out.length();
                    out.append(code);
                    out.setSpan(new TypefaceSpan("monospace"), st, out.length(),
                            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    out.setSpan(new BackgroundColorSpan(
                            SoftUi.DARK ? 0x33FFFFFF : 0x14000000), st, out.length(),
                            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    out.setSpan(new RelativeSizeSpan(0.92f), st, out.length(),
                            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    appendStyleSpans(out, st, out.length(), styleFlags);
                    i = close + run;
                    continue;
                }
            }

            // 图片 ![alt](url) → 显示替代文字；链接 [label](url)
            if (c == '!' && i + 1 < end && s.charAt(i + 1) == '[') {
                int bracket = findClosingBracket(s, i + 1, end);
                if (bracket > 0 && bracket + 1 < end && s.charAt(bracket + 1) == '(') {
                    int paren = findClosingParen(s, bracket + 1, end);
                    if (paren > 0) {
                        flushPlain(out, plain, styleFlags);
                        appendImageAlt(ctx, out, s.substring(i + 2, bracket), styleFlags);
                        i = paren + 1;
                        continue;
                    }
                }
            }
            if (c == '[') {
                int bracket = findClosingBracket(s, i, end);
                if (bracket > 0 && bracket + 1 < end && s.charAt(bracket + 1) == '(') {
                    int paren = findClosingParen(s, bracket + 1, end);
                    if (paren > 0) {
                        flushPlain(out, plain, styleFlags);
                        String label = s.substring(i + 1, bracket);
                        String url = cleanLinkUrl(s.substring(bracket + 2, paren));
                        appendLink(ctx, out, label, url, styleFlags);
                        i = paren + 1;
                        continue;
                    }
                }
            }

            // 自动链接
            if (c == 'h' && (startsWith(s, i, end, "http://")
                    || startsWith(s, i, end, "https://"))) {
                int urlEnd = i;
                while (urlEnd < end && !Character.isWhitespace(s.charAt(urlEnd))
                        && s.charAt(urlEnd) != ')' && s.charAt(urlEnd) != '>'
                        && s.charAt(urlEnd) != '"') {
                    urlEnd++;
                }
                while (urlEnd > i && isTrailingUrlPunct(s.charAt(urlEnd - 1))) urlEnd--;
                if (urlEnd > i + 8) {
                    flushPlain(out, plain, styleFlags);
                    String url = s.substring(i, urlEnd);
                    int st = out.length();
                    out.append(url);
                    appendStyleSpans(out, st, out.length(), styleFlags);
                    out.setSpan(new AccentUrlSpan(url), st, out.length(),
                            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    out.setSpan(new ForegroundColorSpan(SoftUi.ACCENT), st, out.length(),
                            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    i = urlEnd;
                    continue;
                }
            }

            // 删除线 ~~
            if (c == '~' && i + 1 < end && s.charAt(i + 1) == '~') {
                int close = s.indexOf("~~", i + 2);
                if (close > i + 2 && close < end) {
                    flushPlain(out, plain, styleFlags);
                    appendInline(ctx, out, s, i + 2, close, styleFlags | STYLE_STRIKE);
                    i = close + 2;
                    continue;
                }
            }

            // 粗体 / 斜体：* / **_ / ~~~ 组合
            if (c == '*' || c == '_') {
                int run = countRun(s, i, end, c);
                int use = Math.min(3, run);
                if (use > 0 && (c != '_' || canOpenUnderscore(s, i, end))) {
                    int close = findEmphasisClose(s, i, end, c, use);
                    if (close >= 0) {
                        flushPlain(out, plain, styleFlags);
                        int innerFlags = styleFlags;
                        if (use == 1) innerFlags |= STYLE_ITALIC;
                        else if (use == 2) innerFlags |= STYLE_BOLD;
                        else innerFlags |= STYLE_BOLD | STYLE_ITALIC;
                        appendInline(ctx, out, s, i + use, close, innerFlags);
                        i = close + use;
                        continue;
                    }
                }
            }

            // 简单 HTML：<br> 换行，其余标签忽略
            if (c == '<') {
                int gt = s.indexOf('>', i + 1);
                if (gt > i && gt - i <= 48) {
                    String tag = s.substring(i + 1, gt).trim();
                    String lower = tag.toLowerCase(Locale.ROOT);
                    if (lower.equals("br") || lower.equals("br/") || lower.equals("br /")) {
                        flushPlain(out, plain, styleFlags);
                        appendRun(out, "\n", styleFlags);
                        i = gt + 1;
                        continue;
                    }
                    if (isSimpleHtmlTag(lower)) {
                        flushPlain(out, plain, styleFlags);
                        i = gt + 1;
                        continue;
                    }
                }
            }

            plain.append(c);
            i++;
        }
        flushPlain(out, plain, styleFlags);
    }

    private static void flushPlain(SpannableStringBuilder out, StringBuilder plain, int styleFlags) {
        if (plain.length() == 0) return;
        appendRun(out, plain.toString(), styleFlags);
        plain.setLength(0);
    }

    private static void appendRun(SpannableStringBuilder out, String text, int styleFlags) {
        if (text.isEmpty()) return;
        int st = out.length();
        out.append(text);
        appendStyleSpans(out, st, out.length(), styleFlags);
    }

    private static void appendStyleSpans(SpannableStringBuilder out, int start, int end, int flags) {
        if (end <= start) return;
        int style = 0;
        if ((flags & STYLE_BOLD) != 0) style |= Typeface.BOLD;
        if ((flags & STYLE_ITALIC) != 0) style |= Typeface.ITALIC;
        if (style != 0) {
            out.setSpan(new StyleSpan(style), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        if ((flags & STYLE_STRIKE) != 0) {
            out.setSpan(new StrikethroughSpan(), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
    }

    private static void appendImageAlt(Context ctx, SpannableStringBuilder out, String alt,
                                       int styleFlags) {
        appendInline(ctx, out, alt, 0, alt.length(), styleFlags | STYLE_ITALIC);
    }

    private static void appendLink(Context ctx, SpannableStringBuilder out, String label,
                                   String url, int styleFlags) {
        int st = out.length();
        appendInline(ctx, out, label, 0, label.length(), styleFlags);
        if (out.length() <= st) {
            out.append(label);
        }
        int end = out.length();
        boolean clickable = url != null && (url.startsWith("http://")
                || url.startsWith("https://") || url.startsWith("mailto:"));
        if (clickable) {
            out.setSpan(new AccentUrlSpan(url), st, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        } else {
            out.setSpan(new UnderlineSpan(), st, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        out.setSpan(new ForegroundColorSpan(SoftUi.ACCENT), st, end,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }

    private static String cleanLinkUrl(String raw) {
        String url = raw.trim();
        // 去掉 Markdown 链接的可选标题：[text](url "title")
        int space = url.indexOf(' ');
        if (space > 0) url = url.substring(0, space);
        if (url.startsWith("<") && url.endsWith(">") && url.length() > 2) {
            url = url.substring(1, url.length() - 1);
        }
        return url;
    }

    private static boolean startsWith(String s, int start, int end, String prefix) {
        if (start + prefix.length() > end) return false;
        return s.regionMatches(true, start, prefix, 0, prefix.length());
    }

    private static boolean isTrailingUrlPunct(char c) {
        return c == '.' || c == ',' || c == ';' || c == ':' || c == '!' || c == '?'
                || c == '，' || c == '。' || c == '；' || c == '：' || c == '！' || c == '？';
    }

    private static boolean isSimpleHtmlTag(String lower) {
        if (lower.isEmpty()) return false;
        String name = lower;
        if (name.startsWith("/")) name = name.substring(1);
        int end = 0;
        while (end < name.length()
                && (Character.isLetterOrDigit(name.charAt(end)) || name.charAt(end) == '-')) {
            end++;
        }
        if (end == 0) return false;
        String tagName = name.substring(0, end);
        switch (tagName) {
            case "a": case "b": case "strong": case "i": case "em": case "u": case "s":
            case "del": case "code": case "pre": case "span": case "div": case "p":
            case "sub": case "sup": case "small": case "img": case "details":
            case "summary": case "kbd": case "hr":
                return true;
            default:
                return false;
        }
    }

    private static boolean isAsciiPunct(char c) {
        return (c >= '!' && c <= '/') || (c >= ':' && c <= '@')
                || (c >= '[' && c <= '`') || (c >= '{' && c <= '~');
    }

    private static int countRun(String s, int start, int end, char c) {
        int i = start;
        while (i < end && s.charAt(i) == c) i++;
        return i - start;
    }

    private static int findClosingTickRun(String s, int from, int end, int run) {
        int i = from;
        while (i < end) {
            if (s.charAt(i) == '`') {
                int closeRun = countRun(s, i, end, '`');
                if (closeRun == run) return i;
                i += closeRun;
            } else {
                i++;
            }
        }
        return -1;
    }

    private static int findClosingBracket(String s, int from, int end) {
        int depth = 0;
        for (int i = from; i < end; i++) {
            char c = s.charAt(i);
            if (c == '\\') { i++; continue; }
            if (c == '[') depth++;
            else if (c == ']') {
                depth--;
                if (depth == 0) return i;
            }
        }
        return -1;
    }

    private static int findClosingParen(String s, int from, int end) {
        int depth = 0;
        for (int i = from; i < end; i++) {
            char c = s.charAt(i);
            if (c == '\\') { i++; continue; }
            if (c == '(') depth++;
            else if (c == ')') {
                depth--;
                if (depth == 0) return i;
            }
        }
        return -1;
    }

    private static boolean canOpenUnderscore(String s, int start, int end) {
        if (start > 0) {
            char before = s.charAt(start - 1);
            if (Character.isLetterOrDigit(before)) return false;
        }
        return start < end;
    }

    private static int findEmphasisClose(String s, int start, int end, char c, int count) {
        int i = start + count;
        while (i < end) {
            if (s.charAt(i) == '\\') { i += 2; continue; }
            if (s.charAt(i) == c) {
                int run = countRun(s, i, end, c);
                if (run >= count && i > start + count) {
                    boolean valid = true;
                    if (c == '_' && i + count < end) {
                        char after = s.charAt(i + count);
                        if (Character.isLetterOrDigit(after)) valid = false;
                    }
                    if (valid) return i;
                }
                i += run;
            } else {
                i++;
            }
        }
        return -1;
    }

    private static String normalizeCodeSpan(String raw) {
        String code = raw.replace('\n', ' ');
        if (code.length() >= 2 && code.startsWith(" ") && code.endsWith(" ")
                && code.trim().length() > 0) {
            return code.substring(1, code.length() - 1);
        }
        return code;
    }

    /** 链接强调色（跟随 SoftUi.ACCENT，点击交给系统浏览器/处理应用）。 */
    private static final class AccentUrlSpan extends URLSpan {
        AccentUrlSpan(String url) {
            super(url);
        }

        @Override
        public void updateDrawState(TextPaint ds) {
            super.updateDrawState(ds);
            ds.setColor(SoftUi.ACCENT);
            ds.setUnderlineText(true);
        }
    }
}
