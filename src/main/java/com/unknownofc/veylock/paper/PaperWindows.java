// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.paper;

import com.destroystokyo.paper.ClientOption;
import com.unknownofc.veylock.common.AuthRuntime;
import com.unknownofc.veylock.common.ClientSupport;
import com.unknownofc.veylock.common.Text;
import com.unknownofc.veylock.common.Window;
import com.unknownofc.veylock.common.Windows;
import com.unknownofc.veylock.core.auth.AuthResult;
import com.unknownofc.veylock.core.auth.AuthSession;
import io.papermc.paper.connection.PlayerCommonConnection;
import io.papermc.paper.connection.PlayerConfigurationConnection;
import io.papermc.paper.connection.PlayerGameConnection;
import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.dialog.DialogResponseView;
import io.papermc.paper.event.connection.configuration.AsyncPlayerConnectionConfigureEvent;
import io.papermc.paper.event.player.PlayerCustomClickEvent;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import net.kyori.adventure.key.Key;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.logging.Level;

final class PaperWindows implements Listener, WindowSupport {
    private static final String[] FIELDS = {"password", "repeat", "code", "old", "proof"};

    private final VeylockPaper plugin;
    private final ClientSupport clients;
    private final Map<PlayerCommonConnection, Waiting> waiting = new ConcurrentHashMap<>();

    PaperWindows(VeylockPaper plugin, ClientSupport clients) {
        this.plugin = plugin;
        this.clients = clients;
        dialog(new Window("Veylock", List.of("test"), List.of(new Window.Input("code", "Code", 12, null)), List.of(new Window.Button("OK", null, "ok")), false));
    }

    private final class Waiting implements Windows.View {
        final PlayerConfigurationConnection connection;
        final AuthSession session;
        final CompletableFuture<AuthResult> done = new CompletableFuture<>();

        Waiting(PlayerConfigurationConnection connection, AuthSession session) {
            this.connection = connection;
            this.session = session;
        }

        @Override
        public void show(Window window) {
            if (!done.isDone() && connection.isConnected()) connection.getAudience().showDialog(dialog(window));
        }

        @Override
        public void close() {
            if (connection.isConnected()) connection.getAudience().closeDialog();
        }

        @Override
        public void finished(AuthResult result) {
            done.complete(result);
        }
    }

    private static Dialog dialog(Window w) {
        List<DialogBody> body = new ArrayList<>();
        for (String line : w.body()) body.add(DialogBody.plainMessage(Text.parse(line), Window.BODY_WIDTH));
        List<DialogInput> inputs = new ArrayList<>();
        for (Window.Input i : w.inputs()) {
            inputs.add(DialogInput.text(i.key(), Text.parse(i.label())).width(Window.INPUT_WIDTH).maxLength(i.maxLength())
                    .initial(i.initial() == null ? "" : i.initial()).build());
        }
        List<ActionButton> buttons = new ArrayList<>();
        for (Window.Button b : w.buttons()) {
            buttons.add(ActionButton.create(Text.parse(b.label()), b.hover() == null ? null : Text.parse(b.hover()), Window.BUTTON_WIDTH,
                    DialogAction.customClick(Key.key(Window.NAMESPACE, Window.PATH + b.action()), null)));
        }
        DialogBase base = DialogBase.builder(Text.parse(w.title())).canCloseWithEscape(w.closable()).pause(false)
                .afterAction(DialogBase.DialogAfterAction.WAIT_FOR_RESPONSE).body(body).inputs(inputs).build();
        return Dialog.create(f -> f.empty().base(base).type(DialogType.multiAction(buttons).columns(w.columns()).build()));
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onConfigure(AsyncPlayerConnectionConfigureEvent e) {
        PlayerConfigurationConnection c = e.getConnection();
        StandaloneListener logins = plugin.standalone();
        if (!plugin.ready() || logins == null || !plugin.settings().loginWindow) return;
        UUID id = c.getProfile().getId();
        StandaloneListener.Pending p = id == null ? null : logins.find(id, c.getAddress(), null);
        if (p == null || p.exact == null) return;
        AuthRuntime runtime = plugin.runtime();
        AuthSession s = p.session(runtime.auth());
        if (s.isAuthenticated() || s.bedrock || !clients.dialogs(id)) return;
        Locale locale = locale(c);
        if (locale != null) s.locale(locale);
        Waiting w = new Waiting(c, s);
        s.finisher(w::finished);
        waiting.put(c, w);
        try {
            AuthResult result = await(w);
            if (result == null) {
                logins.forget(p);
                return;
            }
            if (result.action() == AuthResult.Action.AUTHENTICATED && s.isAuthenticated()) {
                s.outcome(result);
                w.close();
            } else {
                String key = result.action() == AuthResult.Action.KICK ? result.key() : "kick-internal";
                c.disconnect(Text.parse(runtime.msg(s, key, result.args())));
                logins.forget(p);
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            c.disconnect(Text.parse(runtime.msg(s, "kick-internal")));
        } catch (ExecutionException | RuntimeException ex) {
            plugin.getLogger().log(Level.WARNING, "The login window failed for " + s.name, ex);
            c.disconnect(Text.parse(runtime.msg(s, "kick-internal")));
        } finally {
            waiting.remove(c);
            s.finisher(null);
        }
    }

    private AuthResult await(Waiting w) throws InterruptedException, ExecutionException {
        AuthSession s = w.session;
        plugin.runtime().windows().open(s, w);
        while (true) {
            try {
                return w.done.get(1, TimeUnit.SECONDS);
            } catch (TimeoutException ignored) {
                if (!w.connection.isConnected()) return null;
                if (!plugin.ready()) return AuthResult.kick("kick-restarting");
                if (s.secondsLeft(plugin.settings().loginTimeoutSeconds) <= 0) return AuthResult.kick("kick-timeout");
            }
        }
    }

    private static Locale locale(PlayerConfigurationConnection c) {
        try {
            String tag = c.getClientOption(ClientOption.LOCALE);
            return tag == null || tag.isEmpty() ? null : Locale.forLanguageTag(tag.replace('_', '-'));
        } catch (RuntimeException e) {
            return null;
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onClick(PlayerCustomClickEvent e) {
        Key id = e.getIdentifier();
        if (!id.namespace().equals(Window.NAMESPACE)) return;
        String action = Window.actionOf(id.asString());
        if (action == null || !plugin.ready()) return;
        PlayerCommonConnection c = e.getCommonConnection();
        AuthSession s;
        Windows.View view;
        if (c instanceof PlayerGameConnection game) {
            s = plugin.runtime() == null ? null : plugin.runtime().auth().session(game.getPlayer().getUniqueId());
            view = s == null ? null : view(s);
        } else {
            Waiting w = waiting.get(c);
            if (w == null || w.done.isDone()) return;
            s = w.session;
            view = w;
        }
        if (s == null || view == null) return;
        plugin.runtime().windows().click(s, action, values(e.getDialogResponseView()), view);
    }

    private static Map<String, String> values(DialogResponseView v) {
        Map<String, String> out = new HashMap<>();
        if (v == null) return out;
        for (String f : FIELDS) {
            String value = v.getText(f);
            if (value != null && value.length() <= 256) out.put(f, value);
        }
        return out;
    }

    @Override
    public Windows.View view(AuthSession s) {
        Player p = Bukkit.getPlayer(s.uuid);
        if (p == null || s.bedrock || !plugin.settings().loginWindow || !clients.dialogs(s.uuid)) return null;
        return new Windows.View() {
            @Override
            public void show(Window window) {
                if (p.isOnline()) p.showDialog(dialog(window));
            }

            @Override
            public void close() {
                if (p.isOnline()) p.closeDialog();
            }

            @Override
            public void finished(AuthResult result) {
                close();
                plugin.runtime().apply(s, result);
            }
        };
    }

    @Override
    public int open() {
        return waiting.size();
    }

    @Override
    public void shutdown() {
        for (Waiting w : waiting.values()) w.finished(AuthResult.kick("kick-restarting"));
    }
}
