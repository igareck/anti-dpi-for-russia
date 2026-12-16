/* Copyright (C) 2026 Igor Krauch. SPDX-License-Identifier: GPL-3.0-or-later */
package com.igareck.antidpi;

import android.content.Context;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.TextView;

/** The same temporary USB preference on the wireless and wired activation screens. */
final class UsbModeOptions {
    private final ScreenUi ui;
    private final Context context;
    private final CheckBox change;
    private final Button restart;
    private final TextView restartHint, result;
    private boolean updating;

    UsbModeOptions(ScreenUi ui, Context context, LinearLayout card, Runnable restartAction) {
        this.ui = ui;
        this.context = context;
        change = ui.check(ui.t("Менять системный режим USB при активации",
            "Change the system USB mode on activation"), UsbModeChange.enabled(context));
        ui.add(card, change, 6);
        ui.add(card, ui.text(ui.t(
            "USB-отладка должна быть включена. При выборе этого пункта применяется Конфигурация USB без передачи файлов: "
                + "\"Только зарядка\" или \"Только отладка\" (в зависимости от версии Android). При остановке сетевого модуля "
                + "Конфигурация USB возвращается прежний режим, который был до активации сетевого модуля. Чтобы вручную изменить "
                + "\"Конфигурацию USB\", перейдите в меню \"Параметры разработчика\" и найдите пункт \"Конфигурация USB по умолчанию\".",
            "USB debugging must be on. This option applies a USB configuration without file transfer, either "
                + "\"Charging only\" or \"Debugging only\", depending on the Android version. Stopping the network module "
                + "restores the USB configuration in use before activation. To change it manually, go to Developer options "
                + "and find \"Default USB configuration\"."),
            12, ScreenUi.MUTED), 7);
        restart = ui.button(ui.t("Перезапустить Сетевой Модуль", "Restart network module"), true, view -> {
            view.setEnabled(false);
            restartAction.run();
        });
        ui.add(card, restart, 6);
        restartHint = ui.text(ui.t("Для применения изменений необходим перезапуск Сетевого модуля, нажмите кнопку",
            "Press the button to restart the network module and apply the changes"), 12, ScreenUi.ERROR);
        restartHint.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        ui.add(card, restartHint, 6);
        result = ui.text("", 12, ScreenUi.MUTED);
        result.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        ui.add(card, result, 0);
        change.setOnCheckedChangeListener((view, enabled) -> {
            if (!updating) {
                UsbModeChange.enable(context, enabled);
                drawRestartHint();
            }
        });
        draw(false);
    }

    void draw(boolean busy) {
        updating = true;
        change.setChecked(UsbModeChange.enabled(context));
        updating = false;
        change.setEnabled(!busy);
        restart.setEnabled(!busy);
        drawRestartHint();
        String message = message();
        if (!message.contentEquals(result.getText())) result.setText(message);
        result.setVisibility(message.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private void drawRestartHint() {
        restartHint.setVisibility(UsbModeChange.restartRequired(context) ? View.VISIBLE : View.GONE);
    }

    private String message() {
        if (UsbModeChange.returnPending(context)) {
            return ui.t("Возврат прежнего режима USB ожидает доступного ADB.",
                "Restoring the previous USB mode is waiting for an ADB connection.");
        }
        switch (UsbModeChange.result(context)) {
            case UsbModeChange.APPLIED:
                return ui.t("Режим USB без передачи файлов применён.", "USB mode without file transfer is applied.");
            case UsbModeChange.ALREADY_SELECTED:
                return ui.t("В Android уже выбран режим USB без передачи файлов.",
                    "Android is already using a USB mode without file transfer.");
            case UsbModeChange.SAMSUNG_ADB_ONLY:
                return ui.t("One UI использует режим «Только отладка». Передача файлов отключена.",
                    "One UI is using Debugging only. File transfer is off.");
            case UsbModeChange.RESTORED:
                return ui.t("Прежний режим USB восстановлен.", "The previous USB mode was restored.");
            case UsbModeChange.DEBUG_DISABLED:
                return ui.t("Для смены режима включите «Отладка по USB».", "Turn on USB debugging before changing the USB mode.");
            case UsbModeChange.UNAVAILABLE:
                return ui.t("Android не поддерживает автоматическую смену режима USB.",
                    "Android does not support changing the USB mode automatically.");
            case UsbModeChange.UNVERIFIED:
                return ui.t("Применение режима USB не подтверждено. Проверьте конфигурацию USB по умолчанию.",
                    "The USB mode could not be verified. Check the default USB configuration.");
            default: return "";
        }
    }
}
