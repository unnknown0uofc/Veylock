// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.velocity;

import com.unknownofc.veylock.common.Text;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.util.ServerLink;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.logging.Logger;

final class ProxyLinks {
    private static final Map<String, ServerLink.Type> KNOWN = Map.of(
            "website", ServerLink.Type.WEBSITE, "community", ServerLink.Type.COMMUNITY, "support", ServerLink.Type.SUPPORT,
            "forums", ServerLink.Type.FORUMS, "news", ServerLink.Type.NEWS, "announcements", ServerLink.Type.ANNOUNCEMENTS,
            "status", ServerLink.Type.STATUS, "feedback", ServerLink.Type.FEEDBACK, "bug-report", ServerLink.Type.BUG_REPORT,
            "guidelines", ServerLink.Type.COMMUNITY_GUIDELINES);

    private ProxyLinks() {
    }

    static void send(Player player, Map<String, String> links, Logger log) {
        List<ServerLink> out = new ArrayList<>();
        for (Map.Entry<String, String> e : links.entrySet()) {
            String url = e.getValue().trim();
            if (!url.startsWith("https://") && !url.startsWith("http://")) {
                log.fine("links." + e.getKey() + " is not a web address (https://...): skipped");
                continue;
            }
            ServerLink.Type type = KNOWN.get(e.getKey().toLowerCase(Locale.ROOT));
            out.add(type != null ? ServerLink.serverLink(type, url) : ServerLink.serverLink(Text.parse(e.getKey()), url));
        }
        if (!out.isEmpty()) player.setServerLinks(out);
    }
}
