/* Copyright (C) 2026 Igor Krauch. SPDX-License-Identifier: GPL-3.0-or-later */
package com.igareck.antidpi;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.text.Html;
import android.text.Spanned;
import android.text.method.LinkMovementMethod;
import android.text.style.URLSpan;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class InstructionsActivity extends Activity {
    private static final int SAVE_YAML=50;
    private static final long MODE_PRESS_FEEDBACK_MS = 150;
    private static final Pattern GUIDE_BLOCK = Pattern.compile(
        "<(p|h3)( class=\"note\")?>(.*?)</\\1>", Pattern.DOTALL);
    private static final Pattern KARING_OPTION = Pattern.compile(
        "<section>\\s*<h4>([^<]+)</h4>(.*?)</section>", Pattern.DOTALL);
    private static final Pattern ROOT_STEP = Pattern.compile("<section>(.*?)</section>", Pattern.DOTALL);
    private static final String TAG="Igareck_AntiDPI_Local";
    private enum Section { MODES, REGULAR, ROOT }
    private enum Client {
        KARING("Karing","karing","https://github.com/KaringX/karing/releases"),
        EXCLAVE("Exclave","exclave","https://github.com/ExclaveNetwork/Exclave/releases"),
        V2RAY_NG("v2rayNG","v2rayng","https://github.com/2dust/v2rayNG/releases"),
        FLCLASH("FlClash","flclash","https://github.com/chen08209/FlClash/releases"),
        ORBOT("Orbot","orbot","https://github.com/guardianproject/orbot-android/releases"),
        INVIZIBLE("InviZible Pro","invizible","https://github.com/Gedsh/InviZible/releases");
        final String label,asset,releases;
        Client(String label,String asset,String releases){
            this.label=label;
            this.asset=asset;
            this.releases=releases;
        }
    }
    private final ScreenUi ui=new ScreenUi(this);
    private final Button[] buttons=new Button[Client.values().length];
    private LinearLayout guide;
    private Section section = Section.MODES;
    private boolean openingSection;
    private Client selected=Client.KARING;
    private int port;
    private String pendingYaml;

    @Override public void onCreate(Bundle saved){
        super.onCreate(saved);
        if(saved!=null){
            int index=Math.max(0,Math.min(buttons.length-1,saved.getInt("client")));
            selected=Client.values()[index];
            pendingYaml=saved.getString("yaml");
            int sectionIndex = saved.getInt("section", Section.MODES.ordinal());
            if (sectionIndex >= 0 && sectionIndex < Section.values().length) {
                section = Section.values()[sectionIndex];
            }
        }
        openSection(section);
    }

    private void openSection(Section target) {
        section = target;
        LinearLayout page = ui.page("Инструкции");
        switch (target) {
            case MODES:
                modeChoices(page);
                return;
            case REGULAR:
                ui.add(page, ui.center(regularTitle(), 17, ScreenUi.ACCENT, true), 12);
                regularGuide(page);
                break;
            case ROOT:
                rootGuide(page);
                break;
        }
        ui.back(page);
    }

    private String regularTitle() {
        return ui.t("Обычный режим\nСетевой модуль", "Regular mode\nNetwork module");
    }

    private String rootTitle() {
        return ui.t("Root режим", "Root mode");
    }

    private void modeChoices(LinearLayout page) {
        TextView introduction = ui.center(ui.t(
                "Чтобы запустить AntiDPI-стратегии для работы VPN/Tor - необходимо активировать один из двух режимов работы: Обычный или Root.\n"
                + "Доступность каждого из режимов зависит от возможностей вашего устройства, версии Android и наличия Root-доступа.",
                "To run AntiDPI strategies for VPN/Tor, activate one of the two modes: regular mode or Root mode.\n"
                + "Each mode's availability depends on your device, Android version and access to root."),
                14, ScreenUi.INK, false);
        introduction.setTypeface(Typeface.DEFAULT_BOLD);
        ui.add(page, introduction, 22);
        connectionOrder(page);
        ui.add(page, ui.center(ui.t("Пошаговые инструкции", "Step-by-step instructions"),
                17, ScreenUi.INK, true), 0);
        ui.add(page, ui.center(ui.t("Зависят от выбранного режима", "Depend on the selected mode"),
                13, ScreenUi.INK, true), 18);

        ui.add(page, modeButton(regularTitle(), Section.REGULAR), 6);
        ui.add(page, ui.center(ui.t(
                "Обычный режим работает через Активацию Сетевого модуля аналогично Первым версиям AntiDPI "
                + "и требует включенные Wi-Fi/USB-отладки, активированный Режим Разработчика и локальный SOCKS5 на стороне VPN-клиента.",
                "Regular mode uses network module activation, as in early versions of AntiDPI. It requires "
                + "Wireless or USB debugging, Developer options and a local SOCKS5 proxy in the VPN client."),
                13, ScreenUi.MUTED, false), 14);

        ui.add(page, modeButton(rootTitle(), Section.ROOT), 6);
        TextView rootRequirement = ui.center(ui.t(
                "Требуется предварительно настроенный Root на устройстве, без которого Root режим работать не будет",
                "Set up root access on your device before using Root mode."),
                13, ScreenUi.MUTED, false);
        rootRequirement.setTypeface(Typeface.DEFAULT_BOLD);
        ui.add(page, rootRequirement, 6);
        ui.add(page, ui.center(ui.t(
                "Root режим работает аналогично версиям на ПК, обрабатывая трафик в фоне. "
                + "Не требует режима разработчика и Wi-Fi/USB-отладки. Не требует специальных настроек "
                + "и SOCKS5 на стороне VPN-клиента. Совместим с абсолютно любым VPN-клиентом.",
                "Root mode processes traffic in the background, like the desktop versions. It does not require "
                + "Developer options, Wireless or USB debugging, special VPN client settings or SOCKS5. It works with any VPN client."),
                13, ScreenUi.MUTED, false), 8);
    }

    private void connectionOrder(LinearLayout page) {
        LinearLayout order = ui.column();
        order.setGravity(Gravity.CENTER_HORIZONTAL);
        order.setPadding(ui.dp(12), ui.dp(12), ui.dp(12), ui.dp(18));
        order.setBackground(ui.shape(ScreenUi.GUIDE_PANEL, 14, ScreenUi.BORDER));
        LinearLayout.LayoutParams placement = new LinearLayout.LayoutParams(
                ui.dp(Math.min(350, ui.contentWidthDp())), LinearLayout.LayoutParams.WRAP_CONTENT);
        placement.gravity = Gravity.CENTER_HORIZONTAL;
        placement.bottomMargin = ui.dp(24);
        page.addView(order, placement);
        ui.add(order, ui.center(ui.t("Порядок подключения", "Connection order"),
                17, ScreenUi.INK, true), 18);
        connectionStep(order, ui.t("Активация Обычного/Root режима", "Activate Regular or Root mode"));
        connectionArrow(order);
        connectionStep(order, ui.t("Запуск стратегии (круглая кнопка)", "Start the strategy (round button)"));
        connectionArrow(order);
        connectionStep(order, ui.t("Запуск VPN-клиента", "Start the VPN client"));
    }

    private void connectionStep(LinearLayout order, String label) {
        TextView step = ui.text(label, 16, ScreenUi.MUTED);
        step.setTypeface(Typeface.DEFAULT_BOLD);
        step.setGravity(Gravity.CENTER);
        step.setPadding(ui.dp(8), ui.dp(2), ui.dp(8), ui.dp(2));
        step.setBackground(ui.shape(ScreenUi.GUIDE_STEP, 6, 0));
        order.addView(step, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
    }

    private void connectionArrow(LinearLayout order) {
        TextView arrow = ui.center("▼", 14, ScreenUi.MUTED, false);
        arrow.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        ui.add(order, arrow, 0);
    }

    private Button modeButton(String label, Section target) {
        Button button = ui.button(label, view -> {
            if (openingSection) return;
            openingSection = true;
            ui.styleGuideModeButton((Button) view, true);
            // Let the selected color render before the destination replaces this view.
            view.postDelayed(() -> {
                openingSection = false;
                if (section == Section.MODES && !isFinishing() && !isDestroyed()) openSection(target);
            }, MODE_PRESS_FEEDBACK_MS);
        });
        button.setTypeface(Typeface.DEFAULT_BOLD);
        ui.styleGuideModeButton(button, false);
        return button;
    }

    private void regularGuide(LinearLayout page) {
        port=ProxyService.running?ProxyService.activePort:savedPort();
        guideText(page,"setup");
        for(int i=0;i<buttons.length;i+=2){
            LinearLayout clients=ui.row();
            for(int column=0;column<2;column++){
                Client client=Client.values()[i+column];
                Button button=ui.button(client.label,v->show(client));
                buttons[i+column]=button;
                ui.weight(clients,button,1,column==0?8:0);
            }
            ui.add(page,clients,8);
        }
        guide=ui.card(page);
        show(selected);
    }

    private void rootGuide(LinearLayout page) {
        ui.add(page, ui.center(rootTitle(), 18, ScreenUi.ACCENT, true), 4);
        ui.add(page, ui.center(ui.t("Работает аналогично версиям на ПК",
                "Works like the desktop versions"), 14, ScreenUi.ACCENT, false), 14);
        String html = asset("guides/" + ui.t("ru", "en") + "/root.html");
        if (html == null) {
            ui.note(page, "Не удалось открыть инструкцию.");
            return;
        }
        Matcher steps = ROOT_STEP.matcher(html);
        int previousEnd = 0;
        while (steps.find()) {
            guideBlocks(page, html.substring(previousEnd, steps.start()));
            guideBlocks(ui.card(page), steps.group(1));
            previousEnd = steps.end();
        }
        guideBlocks(page, html.substring(previousEnd));
    }

    @Override public void onBackPressed() {
        if (section == Section.MODES) {
            super.onBackPressed();
        } else {
            openSection(Section.MODES);
        }
    }

    private int savedPort(){
        try{return AdbBootstrap.port(ScreenUi.preferences(this).getString("port","1080"),false);}
        catch(IOException e){return 1080;}
    }

    private void show(Client client){
        selected=client;
        for(int i=0;i<buttons.length;i++){
            boolean current=i==selected.ordinal();
            ui.styleButton(buttons[i],false,current);
            buttons[i].setSelected(current);
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                buttons[i].setStateDescription(current?ui.en("Открыта инструкция"):null);
            }
        }
        guide.removeAllViews();
        ui.add(guide,ui.heading(client.label,22),10);

        switch(client){
            case KARING:
                heading("Локальный профиль SOCKS5");
                code("Karing · SOCKS5",karingConfig());
                break;
            case EXCLAVE:
            case V2RAY_NG:
                heading("Локальный профиль SOCKS5");
                socksFields();
                break;
            case FLCLASH:
                heading("Готовый YAML для прямого доступа");
                String yaml=flClashYaml();
                code("FlClash · SOCKS5",yaml);
                ui.add(guide,ui.button("Сохранить YAML для FlClash",v->saveYaml(yaml)),8);
                break;
            default:
                break;
        }

        guideText(guide,client.asset);
        if(client==Client.FLCLASH){
            String script=asset("guides/flclash.js");
            if(script!=null)code("FlClash · Igareck AntiDPI",script.replace("port: 1080","port: "+port));
            else ui.note(guide,"Не удалось открыть инструкцию.");
            guideText(guide,"flclash-after");
        }
        ui.link(guide,ui.t("Скачать ","Download ")+client.label,client.releases);
    }

    private String asset(String path){
        try(InputStream in=getAssets().open(path)){
            return new String(Catalogue.bytes(in),StandardCharsets.UTF_8);
        }catch(IOException e){
            AppLog.error("Read instruction asset "+path,e);
            return null;
        }
    }
    private void guideText(LinearLayout card,String name){
        String html=asset("guides/"+ui.t("ru","en")+"/"+name+".html");
        if(html==null){
            ui.note(card,"Не удалось открыть инструкцию.");
            return;
        }
        html = html.replace("@PORT@", Integer.toString(port));
        if (Client.KARING.asset.equals(name)) {
            karingGuide(card, html);
        } else {
            guideBlocks(card, html);
        }
    }

    private void karingGuide(LinearLayout card, String html) {
        Matcher options = KARING_OPTION.matcher(html);
        int previousEnd = 0;
        int labelTopPadding = 24;
        while (options.find()) {
            guideBlocks(card, html.substring(previousEnd, options.start()));

            TextView label = ui.heading(options.group(1), 14);
            label.setPaintFlags(label.getPaintFlags() | Paint.UNDERLINE_TEXT_FLAG);
            label.setIncludeFontPadding(false);
            label.setPadding(ui.dp(8), ui.dp(labelTopPadding), 0, 0);
            ui.add(card, label, 10);

            LinearLayout panel = ui.column();
            panel.setBackground(ui.shape(ScreenUi.GUIDE_PANEL, 12, ScreenUi.BORDER));
            panel.setPadding(ui.dp(16), ui.dp(8), ui.dp(16), ui.dp(24));
            guideBlocks(panel, options.group(2));
            ui.add(card, panel, 38);

            previousEnd = options.end();
            labelTopPadding = 10;
        }
        guideBlocks(card, html.substring(previousEnd));
    }

    private void guideBlocks(LinearLayout card, String html) {
        Matcher blocks = GUIDE_BLOCK.matcher(html);
        while (blocks.find()) {
            boolean title = blocks.group(1).equals("h3");
            String content = blocks.group(3).replaceAll("<br>\\s*", "<br>");
            if (title) {
                TextView heading = ui.heading(content, 17);
                heading.setPadding(0, ui.dp(13), 0, 0);
                ui.add(card, heading, 7);
            } else {
                Spanned text = Html.fromHtml(content, Html.FROM_HTML_MODE_COMPACT, this::guideIcon, null);
                boolean note = blocks.group(2) != null;
                TextView paragraph = ui.text(text, note ? 13 : 14, note ? ScreenUi.MUTED : ScreenUi.INK);
                paragraph.setIncludeFontPadding(false);
                if (text.getSpans(0, text.length(), URLSpan.class).length > 0) {
                    paragraph.setLinkTextColor(ui.color(ScreenUi.ACCENT));
                    paragraph.setMovementMethod(LinkMovementMethod.getInstance());
                }
                ui.add(card, paragraph, 8);
            }
        }
    }

    private Drawable guideIcon(String name) {
        int icon;
        if ("pencil".equals(name)) icon = R.drawable.ic_guide_pencil;
        else if ("file-plus".equals(name)) icon = R.drawable.ic_guide_file_plus;
        else return null;
        Drawable drawable = getDrawable(icon);
        int size = ui.dp(16);
        drawable.setBounds(0, 0, size, size);
        return drawable;
    }

    private void heading(String text){ui.add(guide,ui.heading(text,17),6);}
    private void code(String label,String value){code(label,value,null);}
    private void code(String label,String value,String note){
        TextView config=ui.text(value,13,ScreenUi.INK);
        config.setTypeface(Typeface.MONOSPACE);
        config.setTextIsSelectable(true);
        config.setHorizontallyScrolling(true);
        config.setContentDescription(label);
        int padding=ui.dp(11);
        config.setPadding(padding,padding,padding,padding);
        HorizontalScrollView scroll=new HorizontalScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackground(ui.shape(ScreenUi.GUIDE_CODE,11,ScreenUi.BORDER));
        scroll.addView(config,new android.widget.FrameLayout.LayoutParams(-2,-2));
        ui.add(guide,scroll,6);
        if(note!=null)ui.note(guide,note);
        ui.add(guide,ui.button("Копировать в буфер обмена",v->{
            ui.copy(label,value);
            if(android.os.Build.VERSION.SDK_INT<33)ui.toast("Скопировано.");
        }),12);
    }

    private String karingConfig(){
        return "{\n  \"outbounds\": [\n    {\n      \"type\": \"socks\",\n      \"tag\": \""+TAG+"\",\n"
            +"      \"server\": \"127.0.0.1\",\n      \"server_port\": "+port+",\n      \"version\": \"5\",\n      \"udp_over_tcp\": false\n    }\n  ]\n}";
    }
    private void socksFields(){
        String fields=ui.t("Имя       ","Name      ")+TAG+"\n"
            +ui.t("Тип       ","Type      ")+"SOCKS5\n"
            +ui.t("Адрес     ","Address   ")+"127.0.0.1\n"
            +ui.t("Порт      ","Port      ")+port;
        if (selected == Client.EXCLAVE)
            code("SOCKS5", fields, ui.t("Имя пользователя и пароль в Exclave оставьте пустыми.",
                "Leave the username and password blank in Exclave."));
        else {
            code("SOCKS5", fields);
            ui.note(guide,"Имя пользователя и пароль оставьте пустыми.");
        }
    }
    private String flClashYaml(){
        return "mode: rule\nallow-lan: false\nipv6: false\nproxies:\n"
            +"  - name: "+TAG+"\n    type: socks5\n    server: 127.0.0.1\n    port: "+port+"\n    udp: true\n"
            +"rules:\n  - MATCH,"+TAG+"\n";
    }
    private void saveYaml(String yaml){
        pendingYaml=yaml;
        try{startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType("text/plain").putExtra(Intent.EXTRA_TITLE,"Igareck_AntiDPI_Local.yaml"),SAVE_YAML);}
        catch(Exception e){pendingYaml=null;ui.toast("Не удалось открыть выбор файла.");}
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request!=SAVE_YAML)return;
        String yaml=pendingYaml;pendingYaml=null;
        if(result!=RESULT_OK||data==null||data.getData()==null||yaml==null)return;
        try(OutputStream out=getContentResolver().openOutputStream(data.getData(),"w")){
            if(out==null)throw new IOException("Файл недоступен");
            out.write(yaml.getBytes(StandardCharsets.UTF_8));
            ui.toast("Профиль FlClash сохранён.");
        }catch(IOException e){ui.toast("Не удалось сохранить профиль FlClash.");}
    }
    @Override protected void onSaveInstanceState(Bundle out){
        super.onSaveInstanceState(out);
        out.putInt("client",selected.ordinal());
        out.putString("yaml",pendingYaml);
        out.putInt("section", section.ordinal());
    }
}
