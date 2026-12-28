// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.common;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class MiniText {
    public record Click(String action, String value) {
    }

    public static final class Run {
        public String text;
        public String color;
        public final Boolean[] style = new Boolean[5];
        public Click click;
        public List<Run> hover;
        public String translate;

        private Run copy(String newText) {
            Run r = new Run();
            r.text = newText;
            r.color = color;
            System.arraycopy(style, 0, r.style, 0, style.length);
            r.click = click;
            r.hover = hover;
            r.translate = translate;
            return r;
        }
    }

    private static final String[] STYLES = {"bold", "italic", "underlined", "strikethrough", "obfuscated"};
    private static final char[] STYLE_CODES = {'l', 'o', 'n', 'm', 'k'};
    private static final Map<String, Integer> STYLE_NAMES = new HashMap<>();
    private static final Map<String, Integer> COLORS = new LinkedHashMap<>();

    static {
        String[] names = {"black", "dark_blue", "dark_green", "dark_aqua", "dark_red", "dark_purple", "gold", "gray",
                "dark_gray", "blue", "green", "aqua", "red", "light_purple", "yellow", "white"};
        int[] rgb = {0x000000, 0x0000AA, 0x00AA00, 0x00AAAA, 0xAA0000, 0xAA00AA, 0xFFAA00, 0xAAAAAA,
                0x555555, 0x5555FF, 0x55FF55, 0x55FFFF, 0xFF5555, 0xFF55FF, 0xFFFF55, 0xFFFFFF};
        for (int i = 0; i < names.length; i++) COLORS.put(names[i], rgb[i]);
        String[][] styleNames = {{"bold", "b"}, {"italic", "i", "em"}, {"underlined", "u"}, {"strikethrough", "st"}, {"obfuscated", "obf"}};
        for (int i = 0; i < styleNames.length; i++) for (String n : styleNames[i]) STYLE_NAMES.put(n, i);
    }

    private static final class Open {
        String name;
        int firstRun;
        Run saved;
        List<Integer> gradient;
    }

    private MiniText() {
    }

    private static String color(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        if (n.equals("grey")) n = "gray";
        if (n.equals("dark_grey")) n = "dark_gray";
        if (COLORS.containsKey(n)) return n;
        return n.matches("#[0-9a-f]{6}") ? n : null;
    }

    private static int rgb(String color) {
        Integer named = COLORS.get(color);
        return named != null ? named : Integer.parseInt(color.substring(1), 16);
    }

    public static List<Run> parse(String mini) {
        List<Run> runs = new ArrayList<>();
        List<Open> stack = new ArrayList<>();
        Run style = new Run();
        StringBuilder text = new StringBuilder();
        int n = mini.length();
        for (int i = 0; i < n; i++) {
            char c = mini.charAt(i);
            if (c == '\\' && i + 1 < n && (mini.charAt(i + 1) == '<' || mini.charAt(i + 1) == '\\')) {
                text.append(mini.charAt(++i));
                continue;
            }
            int end = c == '<' ? tagEnd(mini, i) : -1;
            if (end < 0) {
                text.append(c);
                continue;
            }
            List<String> args = split(mini.substring(i + 1, end));
            boolean closing = args.get(0).startsWith("/");
            String name = (closing ? args.get(0).substring(1) : args.get(0)).toLowerCase(Locale.ROOT);
            Run next = closing ? null : apply(name, args, style);
            boolean single = name.equals("newline") || name.equals("br") || name.equals("reset") || name.equals("lang") || name.equals("tr") || name.equals("translate");
            if (closing ? find(stack, name) < 0 : next == null && !single) {
                text.append(c);
                continue;
            }
            if (name.equals("newline") || name.equals("br")) {
                text.append('\n');
                i = end;
                continue;
            }
            flush(runs, text, style);
            if (name.equals("reset")) {
                while (!stack.isEmpty()) style = close(runs, stack);
                style = new Run();
            } else if (single) {
                Run r = style.copy("");
                r.translate = args.size() > 1 ? args.get(1) : "";
                runs.add(r);
            } else if (closing) {
                int from = find(stack, name);
                while (stack.size() > from) style = close(runs, stack);
            } else {
                Open o = new Open();
                o.name = name;
                o.firstRun = runs.size();
                o.saved = style;
                if (name.equals("gradient") || name.equals("rainbow")) o.gradient = stops(name, args);
                stack.add(o);
                style = next;
            }
            i = end;
        }
        flush(runs, text, style);
        while (!stack.isEmpty()) close(runs, stack);
        return runs;
    }

    private static List<Integer> stops(String name, List<String> args) {
        List<Integer> out = new ArrayList<>();
        if (name.equals("rainbow")) return new ArrayList<>(List.of(0xFF5555, 0xFFFF55, 0x55FF55, 0x55FFFF, 0x5555FF, 0xFF55FF));
        for (int i = 1; i < args.size(); i++) {
            String c = color(args.get(i));
            if (c != null) out.add(rgb(c));
        }
        if (out.isEmpty()) out.add(0xFFFFFF);
        if (out.size() == 1) out.add(out.get(0));
        return out;
    }

    private static int find(List<Open> stack, String name) {
        for (int i = stack.size() - 1; i >= 0; i--) {
            String o = stack.get(i).name;
            if (o.equals(name)) return i;
            Integer a = STYLE_NAMES.get(o), b = STYLE_NAMES.get(name);
            if (a != null && a.equals(b)) return i;
            if ((name.equals("color") || name.equals("c") || name.equals("colour")) && (o.equals("color") || o.equals("c") || o.equals("colour"))) return i;
        }
        return -1;
    }

    private static Run close(List<Run> runs, List<Open> stack) {
        Open o = stack.remove(stack.size() - 1);
        if (o.gradient != null) {
            int total = 0;
            for (int i = o.firstRun; i < runs.size(); i++) total += runs.get(i).text.length();
            List<Run> tail = new ArrayList<>(runs.subList(o.firstRun, runs.size()));
            runs.subList(o.firstRun, runs.size()).clear();
            int at = 0;
            for (Run r : tail) {
                if (r.color != null && !r.color.equals("*") || r.text.isEmpty()) {
                    runs.add(r);
                    at += r.text.length();
                    continue;
                }
                for (int i = 0; i < r.text.length(); i++, at++) {
                    Run one = r.copy(String.valueOf(r.text.charAt(i)));
                    one.color = String.format("#%06x", mix(o.gradient, total <= 1 ? 0 : at / (double) (total - 1)));
                    runs.add(one);
                }
            }
        }
        return o.saved;
    }

    private static int mix(List<Integer> stops, double t) {
        double p = t * (stops.size() - 1);
        int i = Math.min((int) p, stops.size() - 2);
        double f = p - i;
        int a = stops.get(i), b = stops.get(i + 1), out = 0;
        for (int shift = 16; shift >= 0; shift -= 8) {
            int x = a >> shift & 255, y = b >> shift & 255;
            out |= (int) Math.round(x + (y - x) * f) << shift;
        }
        return out;
    }

    private static Run apply(String name, List<String> args, Run now) {
        String c = name.equals("color") || name.equals("c") || name.equals("colour") ? args.size() > 1 ? color(args.get(1)) : null : color(name);
        Run r = now.copy("");
        if (c != null) {
            r.color = c;
            return r;
        }
        boolean off = name.startsWith("!");
        Integer s = STYLE_NAMES.get(off ? name.substring(1) : name);
        if (s != null) {
            r.style[s] = off || args.size() > 1 && args.get(1).equals("false") ? Boolean.FALSE : Boolean.TRUE;
            return r;
        }
        switch (name) {
            case "gradient", "rainbow" -> r.color = "*";
            case "click" -> {
                if (args.size() < 3) return null;
                r.click = new Click(args.get(1).toLowerCase(Locale.ROOT), String.join(":", args.subList(2, args.size())));
            }
            case "hover" -> {
                if (args.size() > 2 && args.get(1).equalsIgnoreCase("show_text")) r.hover = parse(args.get(2));
            }
            case "insertion", "insert", "font", "transition", "shadow" -> {
            }
            default -> {
                return null;
            }
        }
        return r;
    }

    private static void flush(List<Run> runs, StringBuilder text, Run style) {
        if (text.length() == 0) return;
        runs.add(style.copy(text.toString()));
        text.setLength(0);
    }

    private static int tagEnd(String s, int start) {
        if (start + 1 >= s.length()) return -1;
        char first = s.charAt(start + 1);
        if (first != '/' && first != '!' && first != '#' && !Character.isLetter(first)) return -1;
        char quote = 0;
        for (int i = start + 1; i < s.length(); i++) {
            char c = s.charAt(i);
            if (quote != 0) {
                if (c == '\\') i++;
                else if (c == quote) quote = 0;
            } else if ((c == '\'' || c == '"') && s.charAt(i - 1) == ':') quote = c;
            else if (c == '<') return -1;
            else if (c == '>') return i;
        }
        return -1;
    }

    private static List<String> split(String tag) {
        List<String> out = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        char quote = 0;
        for (int i = 0; i < tag.length(); i++) {
            char c = tag.charAt(i);
            if (quote != 0) {
                if (c == '\\' && i + 1 < tag.length() && (tag.charAt(i + 1) == quote || tag.charAt(i + 1) == '\\')) cur.append(tag.charAt(++i));
                else if (c == quote) quote = 0;
                else cur.append(c);
            } else if ((c == '\'' || c == '"') && cur.length() == 0 && !out.isEmpty()) quote = c;
            else if (c == ':') {
                out.add(cur.toString());
                cur.setLength(0);
            } else cur.append(c);
        }
        out.add(cur.toString());
        return out;
    }

    public static Map<String, Object> json(List<Run> runs, boolean modernEvents) {
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("text", "");
        List<Object> extra = new ArrayList<>();
        for (Run r : runs) {
            Map<String, Object> m = new LinkedHashMap<>();
            if (r.translate != null) m.put("translate", r.translate);
            else m.put("text", r.text);
            if (r.color != null && !r.color.equals("*")) m.put("color", r.color);
            for (int i = 0; i < STYLES.length; i++) if (r.style[i] != null) m.put(STYLES[i], r.style[i]);
            if (r.click != null) m.put(modernEvents ? "click_event" : "clickEvent", clickJson(r.click, modernEvents));
            if (r.hover != null) {
                Map<String, Object> h = new LinkedHashMap<>();
                h.put("action", "show_text");
                h.put(modernEvents ? "value" : "contents", json(r.hover, modernEvents));
                m.put(modernEvents ? "hover_event" : "hoverEvent", h);
            }
            extra.add(m);
        }
        if (!extra.isEmpty()) root.put("extra", extra);
        return root;
    }

    private static Map<String, Object> clickJson(Click c, boolean modern) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("action", c.action());
        String key = !modern ? "value" : switch (c.action()) {
            case "open_url" -> "url";
            case "run_command", "suggest_command" -> "command";
            default -> "value";
        };
        m.put(key, c.value());
        return m;
    }

    public static Map<String, Object> json(String mini) {
        return json(parse(mini), true);
    }

    public static String legacy(String mini) {
        StringBuilder sb = new StringBuilder();
        String last = "";
        for (Run r : parse(mini)) {
            StringBuilder codes = new StringBuilder();
            if (r.color != null && !r.color.equals("*")) codes.append('§').append(Character.forDigit(nearest(rgb(r.color)), 16));
            for (int i = 0; i < STYLES.length; i++) if (Boolean.TRUE.equals(r.style[i])) codes.append('§').append(STYLE_CODES[i]);
            String now = codes.toString();
            if (!now.equals(last)) {
                if (!last.isEmpty() && (now.isEmpty() || now.charAt(1) >= 'k')) sb.append("§r");
                sb.append(now);
                last = now;
            }
            sb.append(r.text);
        }
        return sb.toString();
    }

    static int nearest(int rgb) {
        int best = 15, i = 0;
        long bestDistance = Long.MAX_VALUE;
        for (int c : COLORS.values()) {
            long dr = (rgb >> 16 & 255) - (c >> 16 & 255), dg = (rgb >> 8 & 255) - (c >> 8 & 255), db = (rgb & 255) - (c & 255);
            long d = 2 * dr * dr + 4 * dg * dg + 3 * db * db;
            if (d < bestDistance) {
                bestDistance = d;
                best = i;
            }
            i++;
        }
        return best;
    }

    public static String plain(String mini) {
        StringBuilder sb = new StringBuilder();
        for (Run r : parse(mini)) sb.append(r.translate != null ? r.translate : r.text);
        return sb.toString();
    }
}
