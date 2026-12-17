// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.core.util;

import java.util.ArrayList;
import java.util.List;

public final class NameSkeleton {
    private NameSkeleton() {
    }

    public static String of(String name) {
        StringBuilder sb = new StringBuilder(name.length());
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (c == 'I' || c == 'l' || c == '1') sb.append('l');
            else if (c == 'O' || c == 'o' || c == '0') sb.append('o');
            else if (c == 'L') sb.append('L');
            else sb.append(Character.toLowerCase(c));
        }
        return sb.toString();
    }

    public static List<String> lowerCandidates(String name, int cap) {
        List<String> out = new ArrayList<>();
        out.add("");
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            String options;
            if (c == 'I' || c == 'l' || c == '1') options = "il1";
            else if (c == 'O' || c == 'o' || c == '0') options = "o0";
            else options = String.valueOf(Character.toLowerCase(c));
            if ((long) out.size() * options.length() > cap) return null;
            List<String> next = new ArrayList<>(out.size() * options.length());
            for (String prefix : out) {
                for (int k = 0; k < options.length(); k++) next.add(prefix + options.charAt(k));
            }
            out = next;
        }
        return out;
    }
}
