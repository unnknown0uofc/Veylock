// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.common;

import com.unknownofc.veylock.api.AuthState;
import com.unknownofc.veylock.core.auth.AuthResult;
import com.unknownofc.veylock.core.auth.AuthSession;
import com.unknownofc.veylock.core.auth.TwoFactorService;
import com.unknownofc.veylock.core.auth.TwoFactorService.Method;
import com.unknownofc.veylock.core.config.Settings;
import com.unknownofc.veylock.core.storage.Account;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Level;

public final class Windows {
    public interface View {
        void show(Window window);

        void close();

        void finished(AuthResult result);
    }

    private static final int CODE_LENGTH = 12;
    private static final java.util.Set<String> NEEDS_PASSWORD = java.util.Set.of("app", "app-confirm", "discord-on", "email-on", "discord");

    private final AuthRuntime runtime;

    Windows(AuthRuntime runtime) {
        this.runtime = runtime;
    }

    private Settings settings() {
        return runtime.core().settings();
    }

    private String text(AuthSession s, String key, Object... args) {
        return runtime.plain(s, key, args);
    }

    private Window.Button button(AuthSession s, String key, String action) {
        return new Window.Button(text(s, "window-button-" + key), null, action);
    }

    private Window.Input password(AuthSession s, String key, String label) {
        return new Window.Input(key, text(s, "window-field-" + label), 128, null);
    }

    private Window.Input code(AuthSession s) {
        return new Window.Input("code", text(s, "window-field-code"), CODE_LENGTH, null);
    }

    private static List<String> lines(String... lines) {
        List<String> out = new ArrayList<>();
        for (String l : lines) if (l != null && !l.isEmpty()) out.add(l);
        return out;
    }

    private List<String> body(AuthSession s, String first, String note) {
        List<String> out = lines(first);
        for (String n : s.notices()) out.add(runtime.notice(s, n));
        s.noticesShown(true);
        if (note != null && !note.isEmpty()) out.add(note);
        return out;
    }

    public void open(AuthSession s, View view) {
        next(s, view, null);
    }

    private void next(AuthSession s, View view, String note) {
        switch (s.state()) {
            case NEED_LOGIN -> login(s, view, note);
            case NEED_REGISTER -> view.show(register(s, note));
            case NEED_SECOND_FACTOR -> {
                if (s.startSecondFactor()) ask(s, view);
                else view.show(secondFactor(s, note == null ? text(s, "2fa-prompt-app") : note));
            }
            case NEED_SECOND_FACTOR_SETUP -> appSetup(s, view, text(s, "2fa-required"));
            default -> view.finished(AuthResult.authenticated("login-success"));
        }
    }

    private void login(AuthSession s, View view, String note) {
        CompletableFuture<Boolean> recoverable = runtime.core().email().enabled() && s.accountId() != null
                ? runtime.auth().findAccount("#" + s.accountId()).thenApply(a -> a != null && a.email != null).exceptionally(t -> false)
                : CompletableFuture.completedFuture(false);
        recoverable.thenAccept(can -> {
            List<Window.Button> buttons = new ArrayList<>(List.of(button(s, "login", "login")));
            if (can) buttons.add(button(s, "forgot", "recover"));
            buttons.add(button(s, "leave", "leave"));
            view.show(new Window(text(s, "window-login-title"), body(s, text(s, "window-login-body"), note),
                    List.of(password(s, "password", "password")), buttons, false));
        });
    }

    private Window register(AuthSession s, String note) {
        Settings st = settings();
        List<Window.Input> inputs = new ArrayList<>(List.of(password(s, "password", "new-password")));
        if (st.confirmPassword) inputs.add(password(s, "repeat", "repeat"));
        return new Window(text(s, "window-register-title"), body(s, text(s, "window-register-body", "min", st.minPasswordLength), note), inputs, List.of(button(s, "register", "register"), button(s, "leave", "leave")), false);
    }

    private Window secondFactor(AuthSession s, String note) {
        return new Window(text(s, "window-2fa-title"), lines(note), List.of(code(s)),
                List.of(button(s, "continue", "code"), button(s, "resend", "resend"), button(s, "leave", "leave")), false);
    }

    private void ask(AuthSession s, View view) {
        run(s, view, runtime.core().twoFactor().begin(s), r -> {
            if (r.action() == AuthResult.Action.AUTHENTICATED || r.action() == AuthResult.Action.KICK) view.finished(r);
            else view.show(secondFactor(s, text(s, r.key(), r.args())));
        });
    }

    private Window reset(AuthSession s, String note) {
        List<Window.Input> inputs = new ArrayList<>(List.of(code(s), password(s, "password", "new-password")));
        if (settings().confirmPassword) inputs.add(password(s, "repeat", "repeat"));
        return new Window(text(s, "window-reset-title"), lines(note), inputs,
                List.of(button(s, "change", "recover-reset"), button(s, "back", "back")), false);
    }

    private interface Then {
        void accept(AuthResult result);
    }

    private void run(AuthSession s, View view, CompletableFuture<AuthResult> f, Then then) {
        f.whenComplete((r, err) -> {
            try {
                if (err != null || r == null) {
                    runtime.core().log().log(Level.WARNING, "Login window failed for " + s.name, err);
                    next(s, view, text(s, "error-storage"));
                } else then.accept(r);
            } catch (RuntimeException e) {
                runtime.core().log().log(Level.WARNING, "Login window failed for " + s.name, e);
                view.finished(AuthResult.kick("kick-internal"));
            }
        });
    }

    private void entry(AuthSession s, View view, CompletableFuture<AuthResult> f) {
        run(s, view, f, r -> {
            switch (r.action()) {
                case AUTHENTICATED, KICK -> view.finished(r);
                case STEP -> next(s, view, null);
                default -> next(s, view, text(s, r.key(), r.args()));
            }
        });
    }

    public void click(AuthSession s, String action, Map<String, String> values, View view) {
        if (s.isAuthenticated()) account(s, action, values, view);
        else if (s.state() == AuthState.NEED_SECOND_FACTOR_SETUP) setup(s, action, values, view);
        else enter(s, action, values, view);
    }

    private void enter(AuthSession s, String action, Map<String, String> values, View view) {
        String password = values.getOrDefault("password", "");
        String repeat = values.getOrDefault("repeat", "");
        String code = values.getOrDefault("code", "");
        switch (action) {
            case "login" -> {
                if (password.isEmpty()) next(s, view, null);
                else entry(s, view, runtime.auth().login(s, password));
            }
            case "register" -> {
                if (password.isEmpty()) next(s, view, null);
                else entry(s, view, runtime.auth().register(s, password, settings().confirmPassword ? repeat : password));
            }
            case "code" -> {
                if (code.isBlank()) next(s, view, null);
                else entry(s, view, runtime.core().twoFactor().verify(s, code));
            }
            case "resend" -> {
                if (s.state() == AuthState.NEED_SECOND_FACTOR) ask(s, view);
                else next(s, view, null);
            }
            case "recover" -> run(s, view, runtime.core().email().recover(s), r -> {
                if (r.success()) view.show(reset(s, text(s, "window-reset-sent", r.args())));
                else if (r.action() == AuthResult.Action.KICK) view.finished(r);
                else next(s, view, text(s, r.key(), r.args()));
            });
            case "recover-reset" -> run(s, view, runtime.core().email().reset(s, code, password, settings().confirmPassword ? repeat : password), r -> {
                if (r.action() == AuthResult.Action.AUTHENTICATED || r.action() == AuthResult.Action.KICK) view.finished(r);
                else if (r.action() == AuthResult.Action.STEP) next(s, view, null);
                else if (r.key().equals("email-code-expired")) next(s, view, text(s, r.key(), r.args()));
                else view.show(reset(s, text(s, r.key(), r.args())));
            });
            case "leave" -> view.finished(AuthResult.kick("kick-left"));
            default -> next(s, view, null);
        }
    }

    private void setup(AuthSession s, String action, Map<String, String> values, View view) {
        if (action.equals("leave")) {
            view.finished(AuthResult.kick("kick-left"));
            return;
        }
        if (!action.equals("app-confirm")) {
            next(s, view, null);
            return;
        }
        run(s, view, runtime.core().twoFactor().confirmApp(s, values.getOrDefault("code", "")), r -> {
            if (r.action() == AuthResult.Action.AUTHENTICATED) {
                view.finished(r);
                codes(s, view, r);
            } else if (r.action() == AuthResult.Action.KICK) view.finished(r);
            else appSetup(s, view, text(s, r.key(), r.args()));
        });
    }

    private void codes(AuthSession s, View view, AuthResult r) {
        view.show(new Window(text(s, "window-2fa-title"), lines(text(s, r.key(), r.args())), List.of(), List.of(button(s, "close", "close")), true));
    }

    private void appSetup(AuthSession s, View view, String note) {
        runtime.core().twoFactor().prepareApp(s).whenComplete((p, err) -> {
            if (err != null || p == null) {
                if (s.isAuthenticated()) twoFactor(s, view, note);
                else view.close();
                return;
            }
            boolean forced = !s.isAuthenticated();
            view.show(new Window(text(s, "window-app-title"),
                    lines(text(s, "window-app-body", "secret", TwoFactorService.grouped(p.secret()), "raw", p.secret()), note), List.of(code(s)),
                    List.of(button(s, "turn-on", "app-confirm"), forced ? button(s, "leave", "leave") : button(s, "back", "twofactor")), !forced));
        });
    }

    private void confirm(AuthSession s, View view, String note) {
        view.show(new Window(text(s, "window-confirm-title"), lines(text(s, "window-confirm-body"), note), List.of(password(s, "password", "password")),
                List.of(button(s, "continue", "confirm"), button(s, "back", "account")), true));
    }

    private void account(AuthSession s, String action, Map<String, String> values, View view) {
        TwoFactorService tf = runtime.core().twoFactor();
        String proof = values.getOrDefault("proof", "");
        if (s.automatic() && NEEDS_PASSWORD.contains(action)) {
            confirm(s, view, null);
            return;
        }
        switch (action) {
            case "confirm" -> run(s, view, runtime.auth().login(s, values.getOrDefault("password", "")), r -> {
                if (r.action() == AuthResult.Action.KICK) view.finished(r);
                else if (r.success() || !s.automatic()) menu(s, view, r.success() ? text(s, r.key()) : null);
                else confirm(s, view, text(s, r.key(), r.args()));
            });
            case "password" -> passwordWindow(s, view, null);
            case "password-save" -> run(s, view, !settings().confirmPassword || values.getOrDefault("repeat", "").equals(values.getOrDefault("password", ""))
                    ? runtime.auth().changePassword(s, values.getOrDefault("old", ""), values.getOrDefault("password", ""))
                    : CompletableFuture.completedFuture(AuthResult.fail("password-mismatch")), r -> {
                if (r.action() == AuthResult.Action.KICK) view.finished(r);
                else if (r.success()) menu(s, view, text(s, r.key(), r.args()));
                else passwordWindow(s, view, text(s, r.key(), r.args()));
            });
            case "twofactor" -> twoFactor(s, view, null);
            case "app" -> appSetup(s, view, null);
            case "app-confirm" -> run(s, view, tf.confirmApp(s, values.getOrDefault("code", "")), r -> {
                if (r.success()) codes(s, view, r);
                else appSetup(s, view, text(s, r.key(), r.args()));
            });
            case "discord-on" -> toggled(s, view, tf.enableDiscord(s, proof));
            case "email-on" -> toggled(s, view, tf.enableEmail(s, proof));
            case "app-off" -> toggled(s, view, tf.disable(s, Method.APP, proof));
            case "discord-off" -> toggled(s, view, tf.disable(s, Method.DISCORD, proof));
            case "email-off" -> toggled(s, view, tf.disable(s, Method.EMAIL, proof));
            case "new-codes" -> toggled(s, view, tf.newRecoveryCodes(s, proof));
            case "discord" -> run(s, view, runtime.core().discordLinks().createCode(s), r ->
                    menu(s, view, text(s, r.key().equals("discord-code") ? "window-discord-code" : r.key(), r.args())));
            case "logout" -> view.finished(runtime.auth().logout(s));
            case "close" -> view.close();
            default -> menu(s, view, null);
        }
    }

    private void toggled(AuthSession s, View view, CompletableFuture<AuthResult> f) {
        run(s, view, f, r -> {
            if (r.action() == AuthResult.Action.KICK) view.finished(r);
            else if (r.success() && (r.key().endsWith("-codes"))) codes(s, view, r);
            else twoFactor(s, view, text(s, r.key(), r.args()));
        });
    }

    public void menu(AuthSession s, View view, String note) {
        Long id = s.accountId();
        CompletableFuture<Account> f = id == null ? CompletableFuture.completedFuture(null) : runtime.auth().findAccount("#" + id);
        f.whenComplete((a, err) -> {
            if (err != null || a == null) {
                view.close();
                return;
            }
            List<Window.Button> buttons = new ArrayList<>();
            if (a.hasPassword()) buttons.add(button(s, "password", "password"));
            if (settings().twoFactorEnabled) buttons.add(button(s, "twofactor", "twofactor"));
            if (runtime.core().discordLinks().available() && a.discordId == null) buttons.add(button(s, "discord", "discord"));
            if (a.type == com.unknownofc.veylock.api.AccountType.CRACKED) buttons.add(button(s, "logout", "logout"));
            buttons.add(button(s, "close", "close"));
            view.show(new Window(text(s, "window-account-title"), lines(text(s, "window-account-body",
                    "type", text(s, "window-type-" + a.type.name().toLowerCase(java.util.Locale.ROOT)),
                    "twofactor", text(s, runtime.core().twoFactor().on(a) ? "window-on" : "window-off"),
                    "email", a.email == null ? "-" : com.unknownofc.veylock.core.auth.EmailService.mask(a.email),
                    "discord", text(s, a.discordId == null ? "window-off" : "window-on")), note), List.of(), buttons, true));
        });
    }

    private void passwordWindow(AuthSession s, View view, String note) {
        List<Window.Input> inputs = new ArrayList<>(List.of(password(s, "old", "old-password"), password(s, "password", "new-password")));
        if (settings().confirmPassword) inputs.add(password(s, "repeat", "repeat"));
        view.show(new Window(text(s, "window-password-title"), lines(note), inputs,
                List.of(button(s, "change", "password-save"), button(s, "back", "account")), true));
    }

    private void twoFactor(AuthSession s, View view, String note) {
        runtime.core().twoFactor().status(s).whenComplete((st, err) -> {
            if (err != null || !st.available()) {
                menu(s, view, text(s, err != null ? "error-storage" : "2fa-disabled"));
                return;
            }
            List<Window.Button> buttons = new ArrayList<>();
            for (Method m : Method.values()) {
                String n = m.name().toLowerCase(java.util.Locale.ROOT);
                if (st.enabled().contains(m)) buttons.add(button(s, n + "-off", n + "-off"));
                else if (st.offered().contains(m)) buttons.add(button(s, n + "-on", m == Method.APP ? "app" : n + "-on"));
            }
            boolean on = !st.enabled().isEmpty();
            if (on) buttons.add(button(s, "new-codes", "new-codes"));
            buttons.add(button(s, "back", "account"));
            view.show(new Window(text(s, "window-2fa-title"),
                    lines(text(s, on ? "window-2fa-on" : "window-2fa-off", "codes", st.recoveryCodes()), note),
                    on ? List.of(new Window.Input("proof", text(s, "window-field-proof"), 128, null)) : List.of(), buttons, true));
        });
    }
}
