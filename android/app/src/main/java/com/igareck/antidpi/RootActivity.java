/* Copyright (C) 2026 Igor Krauch. SPDX-License-Identifier: GPL-3.0-or-later */
package com.igareck.antidpi;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputFilter;
import android.text.InputType;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

public final class RootActivity extends ModeActivationActivity {
    private static final String ACTIVATE = "root_activation";
    private static final String INTERFACE_SELECTION = "interface_selection";
    private static final String UDP_PORTS = "udp_ports";
    private final Handler main = new Handler(Looper.getMainLooper());
    private ScreenUi ui;
    private EditText ports, udpPorts;
    private ScreenUi.Dropdown mode;
    private Button activate, deactivate, selectApps;
    private TextView appSelectionSummary;
    private TextView status, details, strategy;
    private final Runnable refresh = new Runnable() {
        @Override public void run() {
            drawStatus();
            main.postDelayed(this, 500);
        }
    };

    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        ui = new ScreenUi(this);
        LinearLayout page = ui.page(ui.t("Root режим", "Root mode"));
        ui.add(page, ui.center(ui.t("Работает аналогично версиям на ПК",
                "Works like the desktop versions"), 14, ScreenUi.ACCENT, false), 4);
        ui.add(page, ui.center(ui.t("Необходим предварительно настроенный Root доступ на устройстве, смотрите раздел «Инструкции»",
                "Root access must be set up on the device. See Instructions."), 14, ScreenUi.ACCENT, false), 14);
        LinearLayout info = ui.card(page);
        status = ui.center("", 20, ScreenUi.INK, true);
        details = ui.center("", 14, ScreenUi.MUTED, false);
        ui.add(info, status, 8);
        ui.add(info, details, 0);

        LinearLayout settings = ui.card(page);
        strategy = ui.text("", 14, ScreenUi.INK);
        ui.add(settings, strategy, 10);
        ui.note(settings, ui.t(
                "В режиме Root выберите в VPN-клиенте подписку с конфигурациями, сделайте тест реальной задержки и подключитесь. "
                        + "Локальный SOCKS5 не требуется для этого режима. Работа аналогична компьютерной версии Windows/Linux. Работает фоном.",
                "In Root mode, select a subscription with configurations in your VPN client, run a real latency test, and connect. "
                        + "This mode works without local SOCKS5. The workflow is the same as in the Windows/Linux desktop version. Runs in the background."));
        String interfaceLabel = ui.t("Сетевой интерфейс", "Network interface");
        ui.add(settings, ui.heading(interfaceLabel, 14), 6);
        mode = ui.new Dropdown(interfaceLabel, ui.t("Авто", "Auto"), "Wi-Fi",
                ui.t("Мобильная сеть", "Mobile network"));
        mode.setId(0x1560);
        ui.add(settings, mode, 10);

        String portHelp = ui.t(
                "Введите all/все, один порт (например, 443) или диапазон (например, 1000-2000).",
                "Enter all, a single port (for example, 443), or a range (for example, 1000-2000).");
        ports = addPortField(settings, ui.t("Порты назначения TCP", "TCP destination ports"), portHelp, 0x1561);
        String udpHelp = portHelp + " " + ui.t(
                "По умолчанию стоит all.\nНе меняйте без надобности.\n"
                        + "Применимо для работы стратегий \"UDP\" и \"Discord/STUN\", когда их галочки активированы на главной странице.",
                "The default is all.\nChange this only if needed.\n"
                        + "Applies to the \"UDP\" and \"Discord/STUN\" strategies when their checkboxes are enabled on the main screen.");
        udpPorts = addPortField(settings, ui.t("Порты назначения UDP", "UDP destination ports"), udpHelp, 0x1562);

        selectApps = ui.button(ui.t("Выбрать приложения", "Choose apps"),
                view -> startActivity(new Intent(this, RootAppsActivity.class)));
        ui.add(settings, selectApps, 4);
        appSelectionSummary = ui.text("", 13, ScreenUi.MUTED);
        ui.add(settings, appSelectionSummary, 12);

        activate = ui.button(ui.t("Активировать", "Activate"), true, view -> applySettings(true));
        deactivate = ui.button(ui.t("Отключить Root режим", "Turn off Root mode"), view -> {
            RootPacketService.requestDeactivation(this);
            drawStatus();
        });
        LinearLayout actions = ui.row();
        ui.weight(actions, activate, 1, 8);
        ui.weight(actions, deactivate, 1, 0);
        ui.add(settings, actions, 0);
        ui.back(page);

        RootPacketService.Status current = RootPacketService.status();
        boolean active = RootPacketService.busy();
        SharedPreferences preferences = settings(this);
        int savedMode = preferences.getInt("mode", RootInterface.AUTO);
        if (saved != null) savedMode = saved.getInt(INTERFACE_SELECTION, savedMode);
        mode.setSelection(active ? current.mode : savedMode);
        ports.setText(active ? current.ports.toString() : savedPorts(preferences));
        udpPorts.setText(active ? current.udpPorts.toString() : savedUdpPorts(preferences));
        drawStatus();
    }

    private EditText addPortField(LinearLayout settings, String label, String help, int id) {
        ui.add(settings, ui.heading(label, 14), 6);
        EditText field = ui.field(ui.t("443, 1000-2000 или all/все", "443, 1000-2000, or all"),
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(24)});
        field.setContentDescription(label);
        field.setId(id);
        ui.add(settings, field, 6);
        ui.add(settings, ui.text(help, 12, ScreenUi.MUTED), 10);
        return field;
    }

    static SharedPreferences settings(Context context) {
        return context.getSharedPreferences("root_settings", MODE_PRIVATE);
    }

    static String savedPorts(SharedPreferences preferences) {
        String saved = preferences.getString("ports", null);
        if (saved != null) return saved;
        int legacyPort = preferences.getInt("port", 0);
        return legacyPort > 0 ? Integer.toString(legacyPort) : RootPorts.DEFAULT.toString();
    }

    static String savedUdpPorts(SharedPreferences preferences) {
        return preferences.getString(UDP_PORTS, RootPorts.DEFAULT.toString());
    }

    private void applySettings(boolean offerBatteryExemption) {
        if (RootPacketService.busy()) return;
        RootPorts selection = readPorts(ports);
        RootPorts udpSelection = readPorts(udpPorts);
        if (selection == null || udpSelection == null) return;
        if (offerBatteryExemption && !ModeSelection.rootActivated() && deferForBatteryOffer(ACTIVATE)) return;
        int interfaceMode = mode.getSelectedItemPosition();
        try {
            if (!ModeSelection.rootActivated()
                    && !RootPacketService.requestActivation(this, selection, udpSelection, interfaceMode)) {
                ui.toast(ui.t(ModeSelection.STOP_ORDINARY, ModeSelection.STOP_ORDINARY_EN));
                return;
            }
        } catch (RuntimeException e) {
            AppLog.error("Root activation", e);
            ui.toast(ui.t("Не удалось активировать Root режим", "Could not activate Root mode"));
            return;
        }
        SharedPreferences preferences = settings(this);
        String value = selection.toString();
        String udpValue = udpSelection.toString();
        preferences.edit().putString("ports", value).putString(UDP_PORTS, udpValue).putInt("mode", interfaceMode).apply();
        ports.setText(value);
        udpPorts.setText(udpValue);
        drawStatus();
    }

    @Override void completeActivation(String activation) {
        if (ACTIVATE.equals(activation)) applySettings(false);
    }

    private RootPorts readPorts(EditText field) {
        try {
            return RootPorts.parse(field.getText().toString());
        } catch (IllegalArgumentException e) {
            field.setError(ui.t("Укажите порт от 1 до 65535, диапазон или all/все",
                    "Enter a port from 1 to 65535, a range, or all"));
            return null;
        }
    }

    private void drawStatus() {
        RootPacketService.Status value = RootPacketService.status();
        boolean busy = RootPacketService.busy(), active = ModeSelection.rootActivated();
        Catalogue.Recipe recipe = busy ? value.recipe : null;
        String label = ui.t("Примените стратегии круглой кнопкой на главном экране.",
                "Use the round button on the main screen to apply strategies.");
        if (recipe != null) {
            String name = UiLanguage.english(this) ? StrategyText.english(recipe.name) : recipe.name;
            label = value.appliedLabel() + " · " + name;
        }
        strategy.setText(label);
        status.setText(phase(this, value));
        status.setTextColor(ui.color(value.phase == RootPacketService.ERROR ? ScreenUi.ERROR
                : value.phase == RootPacketService.ROOT_REQUIRED || value.websiteTarget != null ? ScreenUi.AMBER
                : active ? ScreenUi.GREEN : ScreenUi.INK));
        String text = !active || value.selinux.isEmpty() ? "" : "Root · UID 0 · SELinux " + value.selinux;
        if (value.phase == RootPacketService.RUNNING) {
            text += "\n" + value.iface + " · IPv4/TCP " + value.ports
                    + (value.usesUdp() ? " · UDP" : "") + "\n" + packetCounter(this, value);
        } else if (!value.error.isEmpty()) {
            text += (text.isEmpty() ? "" : "\n") + explanation(value.error);
            if (value.phase != RootPacketService.ROOT_REQUIRED) text += " (" + value.error + ")";
        }
        details.setText(text);
        details.setVisibility(text.isEmpty() ? android.view.View.GONE : android.view.View.VISIBLE);
        ports.setEnabled(!busy);
        udpPorts.setEnabled(!busy);
        mode.setEnabled(!busy);
        selectApps.setEnabled(!busy);
        if (busy) mode.dismiss();
        activate.setEnabled(!busy);
        activate.setText(active ? ui.t("Сохранить настройки", "Save settings") : ui.t("Активировать", "Activate"));
        deactivate.setEnabled(active && (!busy || RootPacketService.canStop()));
    }

    static String activationLabel(Context context) {
        return ModeSelection.rootActivated()
                ? UiLanguage.choose(context, "Root режим активен", "Root mode is active")
                : UiLanguage.choose(context, "Root режим отключён", "Root mode is off");
    }

    static String packetCounter(Context context, RootPacketService.Status value) {
        return UiLanguage.choose(context, "Пакеты в NFQUEUE", "Packets in NFQUEUE") + " · " + value.count;
    }

    static String phase(Context context, RootPacketService.Status value) {
        if (value.websiteTarget != null) {
            return UiLanguage.choose(context, "Идёт проверка доступа к ", "Checking access to ")
                    + value.websiteTarget.label + ".com";
        }
        switch (value.phase) {
            case RootPacketService.ACTIVATING: return UiLanguage.choose(context, "Проверка доступа Root", "Checking root access");
            case RootPacketService.CHECKING: return UiLanguage.choose(context, "Проверка Root и NFQUEUE", "Checking Root and NFQUEUE");
            case RootPacketService.WAITING: return UiLanguage.choose(context, "Ожидается интерфейс с IPv4", "Waiting for an IPv4 interface");
            case RootPacketService.FIREWALL_WAIT: return UiLanguage.choose(context,
                    "Ожидается доступ к сетевым правилам", "Waiting for firewall access");
            case RootPacketService.RUNNING: return UiLanguage.choose(context, "Стратегии работают", "Strategies are running");
            case RootPacketService.APPLYING: return UiLanguage.choose(context, "Применяется стратегия", "Applying strategy");
            case RootPacketService.STOPPING: return UiLanguage.choose(context, "Останавливается", "Stopping");
            case RootPacketService.ROOT_REQUIRED:
                return UiLanguage.choose(context, "Отсутствует Root доступ на устройстве", "Root access is missing on this device");
            case RootPacketService.ERROR: return UiLanguage.choose(context, "Ошибка Root режима", "Root mode error");
            default: return activationLabel(context);
        }
    }

    private String explanation(String code) {
        switch (code) {
            case "CONFIG":
                return ui.t("Проверьте TCP-стратегию и порты", "Check the TCP strategy and ports");
            case "SU_REQUIRED":
            case "SU_DENIED":
            case "SU_UNAVAILABLE":
            case "SU_TIMEOUT":
                return ui.t("Предоставьте приложению доступ через su в менеджере Root",
                        "Grant the app su access in your root manager");
            case "NFQUEUE":
            case "QUEUE_FLAGS":
                return ui.t("Проверьте поддержку NFQUEUE в ядре и разрешения SELinux",
                        "Check kernel NFQUEUE support and SELinux permissions");
            case "FIREWALL":
                return ui.t("Ошибка записи или чтения сетевых правил. Сохраните логи",
                        "Could not write or read firewall rules. Export the logs");
            case "SOCKS_ACTIVE":
            case "CLEANUP":
            case RootAccess.SU_MISSING:
            case "APP_FILTER":
            case "APP_SELECTION_EMPTY":
            case "APP_SELECTION_CHANGED":
                return statusHint(this, code);
            case "QUEUE_BUSY":
                return ui.t("Номер очереди занят. Сохраните логи", "The queue number is occupied. Save the logs");
            default:
                return ui.t("Сохраните логи через «Логи и лицензии»", "Export a log from Logs and licenses");
        }
    }

    static String statusHint(Context context, String code) {
        if ("APP_SELECTION_EMPTY".equals(code)) {
            return UiLanguage.choose(context, RootAppSelection.EMPTY_MESSAGE, RootAppSelection.EMPTY_MESSAGE_EN);
        }
        if ("APP_SELECTION_CHANGED".equals(code)) {
            return UiLanguage.choose(context, "Список приложений изменился. Проверьте выбор и запустите стратегию снова",
                    "The app list changed. Review your selection and restart the strategy");
        }
        if ("APP_FILTER".equals(code)) {
            return UiLanguage.choose(context, "Не удалось установить правила выбора приложений. Сохраните логи",
                    "Could not install the per-app rules. Export the logs");
        }
        if ("SOCKS_ACTIVE".equals(code)) {
            return UiLanguage.choose(context, ModeSelection.STOP_ORDINARY, ModeSelection.STOP_ORDINARY_EN);
        }
        if ("CLEANUP".equals(code)) {
            return UiLanguage.choose(context, "Очистка правил Root не подтверждена. Перезапустите Android перед сменой режима",
                    "Root rule cleanup is unconfirmed. Restart Android before switching modes");
        }
        if (RootAccess.SU_MISSING.equals(code)) {
            return UiLanguage.choose(context, "Смотрите раздел «Инструкции», чтобы настроить Root доступ",
                    "See Instructions to set up root access");
        }
        return code;
    }

    @Override protected void onResume() {
        super.onResume();
        RootAppSelection apps = RootAppSelection.read(this);
        appSelectionSummary.setText(apps.enabled
                ? ui.t("Выбрано приложений ", "Apps selected ") + apps.resolve(getPackageManager()).size()
                : ui.t("Системная обработка", "System-wide processing"));
        main.post(refresh);
    }

    @Override protected void onPause() {
        main.removeCallbacks(refresh);
        mode.dismiss();
        super.onPause();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putInt(INTERFACE_SELECTION, mode.getSelectedItemPosition());
    }
}
