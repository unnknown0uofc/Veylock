// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.common;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public record Window(String title, List<String> body, List<Input> inputs, List<Button> buttons, boolean closable) {
    public static final String NAMESPACE = "veylock";
    public static final String PATH = "w/";
    public static final int BODY_WIDTH = 320;
    public static final int INPUT_WIDTH = 220;
    public static final int BUTTON_WIDTH = 160;

    public record Input(String key, String label, int maxLength, String initial) {
    }

    public record Button(String label, String hover, String action) {
    }

    public int columns() {
        return buttons.size() > 3 ? 2 : 1;
    }

    public static String actionOf(String id) {
        String prefix = NAMESPACE + ":" + PATH;
        return id != null && id.startsWith(prefix) ? id.substring(prefix.length()) : null;
    }

    public Map<String, Object> json() {
        Map<String, Object> d = new LinkedHashMap<>();
        d.put("type", "minecraft:multi_action");
        d.put("title", MiniText.json(title));
        d.put("can_close_with_escape", closable);
        d.put("pause", false);
        d.put("after_action", "wait_for_response");
        List<Object> b = new ArrayList<>();
        for (String line : body) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("type", "minecraft:plain_message");
            m.put("contents", MiniText.json(line));
            m.put("width", BODY_WIDTH);
            b.add(m);
        }
        if (!b.isEmpty()) d.put("body", b);
        List<Object> in = new ArrayList<>();
        for (Input i : inputs) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("type", "minecraft:text");
            m.put("key", i.key());
            m.put("label", MiniText.json(i.label()));
            m.put("width", INPUT_WIDTH);
            m.put("max_length", i.maxLength());
            if (i.initial() != null && !i.initial().isEmpty()) m.put("initial", i.initial());
            in.add(m);
        }
        if (!in.isEmpty()) d.put("inputs", in);
        List<Object> actions = new ArrayList<>();
        for (Button x : buttons) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("label", MiniText.json(x.label()));
            if (x.hover() != null && !x.hover().isEmpty()) m.put("tooltip", MiniText.json(x.hover()));
            m.put("width", BUTTON_WIDTH);
            Map<String, Object> a = new LinkedHashMap<>();
            a.put("type", "minecraft:dynamic/custom");
            a.put("id", NAMESPACE + ":" + PATH + x.action());
            m.put("action", a);
            actions.add(m);
        }
        d.put("actions", actions);
        d.put("columns", columns());
        return d;
    }
}
