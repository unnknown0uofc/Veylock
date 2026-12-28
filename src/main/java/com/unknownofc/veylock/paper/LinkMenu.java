// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.paper;

import com.unknownofc.veylock.common.Text;
import com.unknownofc.veylock.core.config.Settings;
import org.bukkit.Bukkit;
import org.bukkit.ServerLinks;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.logging.Logger;

final class LinkMenu {
    private static final Map<String, ServerLinks.Type> KNOWN = Map.of(
            "website", ServerLinks.Type.WEBSITE, "community", ServerLinks.Type.COMMUNITY, "support", ServerLinks.Type.SUPPORT,
            "forums", ServerLinks.Type.FORUMS, "news", ServerLinks.Type.NEWS, "announcements", ServerLinks.Type.ANNOUNCEMENTS,
            "status", ServerLinks.Type.STATUS, "feedback", ServerLinks.Type.FEEDBACK, "bug-report", ServerLinks.Type.REPORT_BUG,
            "guidelines", ServerLinks.Type.COMMUNITY_GUIDELINES);

    private static final List<ServerLinks.ServerLink> ADDED = new ArrayList<>();

    private LinkMenu() {
    }

    static synchronized void apply(Settings settings, Logger log) {
        ServerLinks links = Bukkit.getServerLinks();
        for (ServerLinks.ServerLink l : ADDED) links.removeLink(l);
        ADDED.clear();
        for (Map.Entry<String, String> e : settings.serverLinks.entrySet()) {
            URI uri;
            try {
                uri = new URI(e.getValue().trim());
            } catch (URISyntaxException ex) {
                uri = null;
            }
            if (uri == null || uri.getHost() == null || !"https".equalsIgnoreCase(uri.getScheme()) && !"http".equalsIgnoreCase(uri.getScheme())) {
                log.warning("links." + e.getKey() + " is not a web address (https://...): skipped");
                continue;
            }
            ServerLinks.Type type = KNOWN.get(e.getKey().toLowerCase(Locale.ROOT));
            ADDED.add(type != null ? links.addLink(type, uri) : links.addLink(Text.parse(e.getKey()), uri));
        }
    }
}
