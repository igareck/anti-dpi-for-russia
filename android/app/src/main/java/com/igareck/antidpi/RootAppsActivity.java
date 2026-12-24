/* Copyright (C) 2026 Igor Krauch. SPDX-License-Identifier: GPL-3.0-or-later */
package com.igareck.antidpi;

import android.app.Activity;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.text.Editable;
import android.text.SpannableString;
import android.text.TextWatcher;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.CheckedTextView;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.Switch;
import android.widget.TextView;
import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public final class RootAppsActivity extends Activity {
    private final ScreenUi ui = new ScreenUi(this);
    private final Set<String> selected = new HashSet<>();
    private final List<Entry> visibleApps = new ArrayList<>();
    private List<Entry> availableApps = Collections.emptyList();
    private boolean loaded, loading, loadFailed;
    private Switch enable;
    private Button invert;
    private EditText search;
    private TextView summary;
    private ListView list;
    private AppAdapter adapter;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        RootAppSelection savedSelection = RootAppSelection.read(this);
        ArrayList<String> draft = saved == null ? null : saved.getStringArrayList("packages");
        selected.addAll(draft == null ? savedSelection.packages : draft);

        LinearLayout page = ui.listPage(ui.t("Выбор приложений", "App selection"));
        LinearLayout card = ui.card(page);
        LinearLayout row = ui.row();
        enable = new Switch(this);
        enable.setTextSize(14);
        enable.setTextColor(ui.color(ScreenUi.INK));
        enable.setMinHeight(ui.dp(48));
        enable.setSwitchPadding(ui.dp(6));
        enable.setThumbTintList(new ColorStateList(new int[][]{
                {android.R.attr.state_checked}, {}
        }, new int[]{ui.color(ScreenUi.ACCENT), ui.color(ScreenUi.MUTED)}));
        enable.setTrackTintList(ColorStateList.valueOf(ui.color(ScreenUi.BORDER)));
        enable.setChecked(saved == null ? savedSelection.enabled : saved.getBoolean("enabled"));
        invert = ui.button(ui.t("Инвертировать выбор", "Invert selection"), view -> {
            for (Entry app : availableApps) {
                String name = app.info.packageName;
                if (!selected.remove(name)) selected.add(name);
            }
            refresh();
        });
        ui.weight(row, enable, 1, 8);
        ui.weight(row, invert, 1.3f, 0);
        ui.add(card, row, 8);
        summary = ui.text("", 13, ScreenUi.MUTED);
        summary.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        ui.add(card, summary, 0);
        search = ui.field(ui.t("Поиск приложений", "Search apps"), android.text.InputType.TYPE_CLASS_TEXT);
        if (saved != null) search.setText(saved.getString("query", ""));
        ui.add(page, search, 6);
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { refresh(); }
            @Override public void afterTextChanged(Editable s) {}
        });

        list = new ListView(this);
        list.setDividerHeight(0);
        adapter = new AppAdapter();
        list.setAdapter(adapter);
        list.setOnItemClickListener((parent, view, position, id) -> {
            String name = visibleApps.get(position).info.packageName;
            if (!selected.remove(name)) selected.add(name);
            refresh();
        });
        page.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));
        Button back = ui.button(ui.t("Вернуться в Root режим", "Back to Root mode"), view -> saveAndClose());
        ui.styleButton(back, false, true);
        ui.add(page, back, 0);
        enable.setOnCheckedChangeListener((button, checked) -> {
            if (checked) loadApps();
            else if (search.hasFocus()) {
                getSystemService(InputMethodManager.class).hideSoftInputFromWindow(search.getWindowToken(), 0);
                search.clearFocus();
            }
            refresh();
        });
        if (enable.isChecked()) loadApps();
        refresh();
    }

    private void loadApps() {
        if (loaded || loading) return;
        loading = true;
        loadFailed = false;
        new Thread(() -> {
            List<Entry> entries = new ArrayList<>();
            boolean success = false;
            try {
                PackageManager manager = getPackageManager();
                for (ApplicationInfo app : RootAppSelection.availableApps(manager)) {
                    entries.add(new Entry(app, app.loadLabel(manager).toString()));
                }
                Collator collator = Collator.getInstance();
                entries.sort((left, right) -> {
                    int comparison = collator.compare(left.label, right.label);
                    return comparison != 0 ? comparison : left.info.packageName.compareTo(right.info.packageName);
                });
                success = true;
            } catch (RuntimeException e) {
                AppLog.error("Root app list", e);
            }
            boolean ready = success;
            runOnUiThread(() -> {
                if (isDestroyed() || isFinishing()) return;
                loading = false;
                loaded = ready;
                loadFailed = !ready;
                availableApps = ready ? entries : Collections.emptyList();
                refresh();
            });
        }, "igareck-root-apps").start();
    }

    private void refresh() {
        boolean enabled = enable.isChecked();
        enable.setText(enabled ? ui.t("Включено", "Enabled") : ui.t("Выключено", "Disabled"));
        invert.setEnabled(enabled && !availableApps.isEmpty());
        invert.setAlpha(invert.isEnabled() ? 1f : 0.55f);
        search.setVisibility(enabled ? View.VISIBLE : View.GONE);
        list.setVisibility(enabled ? View.VISIBLE : View.GONE);
        summary.setTextColor(ui.color(ScreenUi.MUTED));
        if (!enabled) {
            summary.setText(ui.t("Системная обработка", "System-wide processing"));
            return;
        }

        String query = search.getText().toString().trim().toLowerCase(Locale.ROOT);
        visibleApps.clear();
        int count = 0;
        for (Entry app : availableApps) {
            if (selected.contains(app.info.packageName)) count++;
            if (app.searchText.contains(query)) visibleApps.add(app);
        }
        visibleApps.sort(Comparator.comparing(app -> !selected.contains(app.info.packageName)));
        adapter.notifyDataSetChanged();
        if (loading) summary.setText(ui.t("Загружаются приложения", "Loading apps"));
        else if (loadFailed) summary.setText(ui.t("Не удалось загрузить приложения", "Could not load apps"));
        else if (availableApps.isEmpty()) summary.setText(ui.t("Нет доступных приложений", "No selectable apps"));
        else if (visibleApps.isEmpty()) summary.setText(ui.t("Приложения не найдены", "No matching apps"));
        else summary.setText(ui.t("Выбрано приложений ", "Apps selected ") + count);
    }

    private void saveAndClose() {
        boolean enabled = enable.isChecked();
        Set<String> packages = selected;
        if (enabled) {
            packages = new RootAppSelection(true, selected).resolve(getPackageManager()).keySet();
            if (packages.isEmpty()) {
                summary.setTextColor(ui.color(ScreenUi.ERROR));
                summary.setText(ui.t(RootAppSelection.EMPTY_MESSAGE, RootAppSelection.EMPTY_MESSAGE_EN));
                return;
            }
        }
        if (RootPacketService.busy()) {
            ui.toast(ui.t("Остановите стратегии Root, чтобы сохранить выбор",
                    "Stop Root strategies to save the selection"));
            return;
        }
        RootAppSelection.save(this, enabled, packages);
        finish();
    }

    @Override public void onBackPressed() {
        saveAndClose();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putBoolean("enabled", enable.isChecked());
        state.putStringArrayList("packages", new ArrayList<>(selected));
        state.putString("query", search.getText().toString());
    }

    private static final class Entry {
        final ApplicationInfo info;
        final String label, searchText;

        Entry(ApplicationInfo info, String label) {
            this.info = info;
            this.label = label;
            this.searchText = (label + "\n" + info.packageName).toLowerCase(Locale.ROOT);
        }
    }

    private final class AppAdapter extends BaseAdapter {
        @Override public int getCount() { return visibleApps.size(); }
        @Override public Entry getItem(int position) { return visibleApps.get(position); }
        @Override public long getItemId(int position) { return position; }

        @Override public View getView(int position, View recycled, ViewGroup parent) {
            CheckedTextView view = (CheckedTextView) recycled;
            if (view == null) {
                view = new CheckedTextView(RootAppsActivity.this);
                view.setTextColor(ui.color(ScreenUi.INK));
                view.setTextSize(15);
                view.setMinHeight(ui.dp(62));
                view.setGravity(Gravity.CENTER_VERTICAL);
                view.setPaddingRelative(ui.dp(8), ui.dp(6), ui.dp(8), ui.dp(6));
                view.setCompoundDrawablePadding(ui.dp(10));
                TypedValue mark = new TypedValue();
                getTheme().resolveAttribute(android.R.attr.listChoiceIndicatorMultiple, mark, true);
                view.setCheckMarkDrawable(mark.resourceId);
                view.setCheckMarkTintList(ColorStateList.valueOf(ui.color(ScreenUi.ACCENT)));
            }
            Entry app = getItem(position);
            String name = app.info.packageName;
            SpannableString label = new SpannableString(app.label + "\n" + name);
            int packageStart = app.label.length() + 1;
            label.setSpan(new RelativeSizeSpan(0.82f), packageStart, label.length(), 0);
            label.setSpan(new ForegroundColorSpan(ui.color(ScreenUi.MUTED)), packageStart, label.length(), 0);
            view.setText(label);
            Drawable icon = app.info.loadIcon(getPackageManager());
            icon.setBounds(0, 0, ui.dp(32), ui.dp(32));
            view.setCompoundDrawablesRelative(icon, null, null, null);
            view.setChecked(selected.contains(name));
            return view;
        }
    }
}
