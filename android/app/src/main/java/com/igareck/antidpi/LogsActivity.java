/* Copyright (C) 2026 Igor Krauch. SPDX-License-Identifier: GPL-3.0-or-later */
package com.igareck.antidpi;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.InputType;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ReplacementSpan;
import android.view.View;
import android.widget.*;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;
import org.json.JSONObject;

public final class LogsActivity extends Activity {
    private static final int EXPORT=40;
    private static final int INSTALL_PERMISSION=43;
    private static final String TRAFFIC_TEST_TITLE="Проверка трафика Обычного режима (Сетевой Модуль)";
    private static final String CONSCRYPT_SOURCE="https://github.com/google/conscrypt/tree/2.5.3";
    private static final AtomicBoolean TESTING=new AtomicBoolean();
    private final ScreenUi ui=new ScreenUi(this);
    private final Handler handler=new Handler(Looper.getMainLooper());
    private Diagnostics.Cancellation cancellation;
    private Button check;
    private TextView traffic,udp;
    private Button checkUpdate, installUpdate;
    private TextView updateStatus;
    private TextView batteryStatus;
    private AppUpdates updates;
    private SharedPreferences prefs;
    private final Runnable refresh=new Runnable(){
        @Override public void run(){redraw();continueUpdate();handler.postDelayed(this,350);}
    };
    static boolean isTesting(){return TESTING.get();}

    @Override public void onCreate(Bundle saved){
        super.onCreate(saved);
        prefs=ScreenUi.preferences(this);
        updates=AppUpdates.of(this);
        render();
    }

    private void render(){
        LinearLayout page=ui.page(ui.t("Настройки\nЛоги и лицензии","Settings\nLogs and licenses"));
        LinearLayout logs=ui.card(page);
        ui.add(logs,ui.center("Логи",20,ScreenUi.INK,true),6);
        ui.add(logs,ui.center("Сохраните ZIP с журналами на устройстве для диагностики. В журнале могут быть адреса соединений.",13,ScreenUi.MUTED,false),8);
        ui.add(logs,ui.button("Экспорт логов",true,v->exportLogs()),8);
        CheckBox verbose=ui.check("Подробный журнал",prefs.getBoolean("verbose",false));
        verbose.setOnCheckedChangeListener((v,checked)->prefs.edit().putBoolean("verbose",checked).apply());
        ui.add(logs,verbose,2);
        ui.note(logs,"Изменение подробности вступит в силу при следующем «Запустить / применить».");
        check=ui.button(TRAFFIC_TEST_TITLE,v->testProxy());
        ui.add(logs,check,6);
        Button theme=ui.button(ui.t("Светлая/темная тема","Light/dark theme"),v->{
            ui.toggleTheme();
            render();
        });
        if (Build.VERSION.SDK_INT >= 30) {
            theme.setStateDescription(ui.isDark()?ui.t("Тёмная тема","Dark theme"):ui.t("Светлая тема","Light theme"));
        }
        ui.add(logs,theme,6);
        traffic=ui.text("",12,ScreenUi.MUTED);ui.add(logs,traffic,4);
        udp=ui.text("",12,ScreenUi.MUTED);ui.add(logs,udp,0);

        buildUpdates(page);
        buildBatteryOptimization(page);
        LinearLayout licenses=ui.card(page);
        ui.add(licenses,ui.center("Лицензии",20,ScreenUi.INK,true),8);
        TextView notices=ui.text(licenseNotice(),13,ScreenUi.INK);
        notices.setTextIsSelectable(true);
        LinearLayout.LayoutParams noticeParams=new LinearLayout.LayoutParams(ui.wide()?ui.dp(500):-1,-2);
        noticeParams.gravity=android.view.Gravity.CENTER_HORIZONTAL;
        noticeParams.bottomMargin=ui.dp(10);
        licenses.addView(notices,noticeParams);
        ui.add(licenses,ui.button("Полные тексты лицензий",v->licenseList()),0);
        ui.back(page);
        redraw();
    }

    private void buildUpdates(LinearLayout page) {
        LinearLayout block = ui.card(page);
        ui.add(block, ui.center(ui.t("Обновления", "Updates"), 20, ScreenUi.INK, true), 4);
        updateStatus = ui.center("", 13, ScreenUi.MUTED, false);
        updateStatus.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        ui.add(block, updateStatus, 10);
        checkUpdate = ui.button(ui.t("Проверить обновления", "Check for updates"), view -> {
            updates.check();
            redrawUpdates();
        });
        installUpdate = ui.button(ui.t("Обновить сейчас", "Update now"), view -> updateNow());
        ui.joinButtons(checkUpdate, installUpdate);
        LinearLayout actions = ui.row();
        ui.weight(actions, checkUpdate, 1, 0);
        ui.weight(actions, installUpdate, 1, 0);
        ui.add(block, actions, 0);
    }

    private void buildBatteryOptimization(LinearLayout page) {
        LinearLayout block = ui.card(page);
        ui.add(block, ui.center(ui.t("Оптимизация батареи", "Battery optimization"), 20, ScreenUi.INK, true), 4);
        batteryStatus = ui.center("", 13, ScreenUi.MUTED, false);
        batteryStatus.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        ui.add(block, batteryStatus, 6);

        CheckBox offer = ui.check(ui.t("Предлагать исключение из оптимизации батареи",
                "Offer battery optimization exemption"), BatteryOptimization.offerEnabled(this));
        offer.setOnCheckedChangeListener((view, checked) -> BatteryOptimization.setOfferEnabled(this, checked));
        ui.add(block, offer, 0);
        ui.note(block, ui.t(
                "При активации данной опции приложение Igareck AntiDPI исключается из режима энергосбережения Android, если оно, вдруг, работало. Android применяет исключение после подтверждения системного запроса.",
                "When this option is enabled, Android can exempt Igareck AntiDPI if battery optimization is active for it. Android applies the exemption after you confirm the system prompt."));
        Button request = ui.button(ui.t("Запросить исключение вручную", "Request exemption manually"), view -> {
            if (BatteryOptimization.isExempt(this)) {
                ui.toast(ui.t("Исключение уже выдано", "Exemption already granted"));
            } else if (!BatteryOptimization.request(this)) {
                ui.toast(ui.t("Не удалось открыть запрос Android", "Could not open the Android request"));
            }
        });
        ui.add(block, request, 0);
        redrawBatteryStatus();
    }

    private void redrawBatteryStatus() {
        boolean exempt = BatteryOptimization.isExempt(this);
        batteryStatus.setText(exempt ? ui.t("Исключение выдано", "Exemption granted")
                : ui.t("Исключение не выдано", "Exemption not granted"));
        batteryStatus.setTextColor(ui.color(exempt ? ScreenUi.RUNNING_STATUS : ScreenUi.MUTED));
    }

    private void updateNow() {
        AppUpdates.Stage stage = updates.status().stage;
        if (stage == AppUpdates.Stage.CURRENT || stage == AppUpdates.Stage.INSTALLED) {
            ui.toast(ui.t("Установлена актуальная версия, обновление не требуется", "The installed version is up to date"));
        } else if (stage == AppUpdates.Stage.AVAILABLE) {
            updates.download();
        } else if (stage == AppUpdates.Stage.DOWNLOADED) {
            installDownloaded();
        } else if (!updates.status().busy()) {
            ui.toast(ui.t("Сначала проверьте обновления перед их скачиванием", "Check for updates before downloading"));
        }
        redrawUpdates();
    }

    private void installDownloaded() {
        if (getPackageManager().canRequestPackageInstalls()) {
            updates.install();
        } else {
            try {
                Intent permission = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:" + getPackageName()));
                startActivityForResult(permission, INSTALL_PERMISSION);
            } catch (RuntimeException e) {
                ui.toast(ui.t("Разрешите установку обновлений для Igareck AntiDPI в настройках Android",
                        "Allow Igareck AntiDPI to install updates in Android settings"));
            }
        }
    }

    private String updateMessage(AppUpdates.Status current, long retryAt) {
        String version = current.version == null || current.version.startsWith("v") ? current.version : "v" + current.version;
        String latest = ui.t("Последняя версия на GitHub - ", "Latest version on GitHub - ") + version;
        switch (current.stage) {
            case CHECKING: return ui.t("Проверяются обновления", "Checking for updates");
            case CURRENT: return latest + "\n" + ui.t("Обновления не требуются", "No update needed");
            case AVAILABLE: return latest + "\n" + ui.t("Нажмите на «Обновить сейчас»", "Tap Update now");
            case DOWNLOADING: return ui.t("Идёт загрузка обновления ", "Downloading update ") + current.progress + "%";
            case DOWNLOADED: return ui.t("Обновление загружено", "Update downloaded");
            case INSTALLING: return ui.t("Идёт установка обновления", "Installing update");
            case INSTALLED: return ui.t("Обновление ", "Update ") + version + ui.t(" установлено", " installed");
            case ERROR:
                switch (current.failure) {
                    case RATE_LIMIT:
                        String limited = ui.t("GitHub временно ограничил запросы", "GitHub temporarily rate-limited update checks");
                        if (retryAt == 0) return limited;
                        String time = android.text.format.DateFormat.getTimeFormat(this).format(new java.util.Date(retryAt));
                        return limited + "\n" + ui.t("Повторите проверку после ", "Try again after ") + time;
                    case FORBIDDEN: return ui.t("GitHub отклонил проверку обновлений (HTTP 403)",
                            "GitHub rejected the update check (HTTP 403)");
                    case NO_APK: return ui.t("В последнем релизе нет универсального APK", "The latest release has no universal APK");
                    case NEWER_ANDROID: return latest + "\n" + ui.t("Для обновления нужна более новая версия Android", "This update requires a newer Android version");
                    case SIGNER: return ui.t("Подпись APK отличается от установленного приложения", "The APK signature differs from the installed app");
                    case DOWNLOAD: return ui.t("Не удалось скачать обновление", "Could not download the update");
                    case CANCELLED: return ui.t("Установка обновления отменена", "Update installation cancelled");
                    case INSTALL: return ui.t("Не удалось установить обновление", "Could not install the update");
                    default: return ui.t("Не удалось проверить обновления на GitHub", "Could not check for updates on GitHub");
                }
            default: return "";
        }
    }

    private void redrawUpdates() {
        AppUpdates.Status current = updates.status();
        long retryAt = updates.checkRetryAt();
        String text = updateMessage(current, retryAt);
        if (!text.contentEquals(updateStatus.getText())) updateStatus.setText(text);
        updateStatus.setVisibility(text.isEmpty() ? View.GONE : View.VISIBLE);
        boolean colored = current.stage == AppUpdates.Stage.AVAILABLE || current.stage == AppUpdates.Stage.DOWNLOADING
                || current.stage == AppUpdates.Stage.DOWNLOADED || current.stage == AppUpdates.Stage.INSTALLING
                || current.stage == AppUpdates.Stage.INSTALLED;
        updateStatus.setTextColor(ui.color(colored ? ScreenUi.RUNNING_STATUS
                : current.stage == AppUpdates.Stage.ERROR ? ScreenUi.ERROR : ScreenUi.MUTED));
        checkUpdate.setEnabled(!current.busy() && retryAt == 0);
        installUpdate.setEnabled(!current.busy());
    }

    private void continueUpdate() {
        Intent confirmation = updates.takeConfirmation();
        if (confirmation != null) {
            try { startActivity(confirmation); }
            catch (RuntimeException e) { updates.fail("Open Android installer", AppUpdates.Failure.INSTALL, e); }
        } else if (updates.takeInstallAfterDownload()) {
            installDownloaded();
        }
    }

    private String asset(String filename){
        try(InputStream in=getAssets().open(filename)){return new String(Catalogue.bytes(in),StandardCharsets.UTF_8);}
        catch(IOException error){AppLog.error("Read license",error);return ui.en("Не удалось открыть текст лицензии.");}
    }
    private CharSequence licenseNotice(){
        String body=asset("THIRD_PARTY_NOTICES.md").replace(". Source "+CONSCRYPT_SOURCE,
            ".\n  Source "+CONSCRYPT_SOURCE);
        int link=body.indexOf(CONSCRYPT_SOURCE);
        if(link<0)return body;
        int end=link+CONSCRYPT_SOURCE.length();
        int start=body.lastIndexOf('/',end-1)+1;
        SpannableString notice=new SpannableString(body);
        // Keep the version together at narrow widths and leave the URL copyable as plain text.
        notice.setSpan(new ReplacementSpan(){
            @Override public int getSize(Paint paint,CharSequence text,int from,int to,Paint.FontMetricsInt fm){
                return (int)Math.ceil(paint.measureText(text,from,to));
            }
            @Override public void draw(Canvas canvas,CharSequence text,int from,int to,float x,int top,int y,int bottom,Paint paint){
                canvas.drawText(text,from,to,x,y,paint);
            }
        },start,end,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return notice;
    }
    private void licenseList(){
        try{
            String[] names=getAssets().list("licenses");
            if(names==null||names.length==0){ui.toast("Тексты лицензий не найдены.");return;}
            Arrays.sort(names);
            new AlertDialog.Builder(this).setTitle(ui.en("Полные тексты лицензий")).setItems(names,(dialog,index)->
                new AlertDialog.Builder(this).setTitle(names[index]).setMessage(asset("licenses/"+names[index]))
                    .setPositiveButton(ui.en("Закрыть"),null).show()).setNegativeButton(ui.en("Закрыть"),null).show();
        }catch(IOException e){ui.toast("Не удалось открыть список лицензий.");}
    }

    private void exportLogs(){
        AppLog.line("USER","Diagnostic export requested");
        String name="Igareck_Android_logs_"+new SimpleDateFormat("yyyyMMdd_HHmmss",Locale.US).format(new Date())+".zip";
        Intent intent=new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType("application/zip").putExtra(Intent.EXTRA_TITLE,name);
        try{startActivityForResult(intent,EXPORT);}
        catch(Exception e){AppLog.error("Open export picker",e);ui.toast("Не удалось открыть выбор файла.");}
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if (request == BatteryOptimization.REQUEST) {
            BatteryOptimization.logResult(this);
            redrawBatteryStatus();
            return;
        }
        if (request == INSTALL_PERMISSION) {
            if (getPackageManager().canRequestPackageInstalls()) updates.install();
            return;
        }
        if(request!=EXPORT||result!=RESULT_OK||data==null||data.getData()==null)return;
        Uri uri=data.getData();
        new Thread(()->{
            try{
                try(OutputStream out=getContentResolver().openOutputStream(uri,"w")){
                    if(out==null)throw new IOException("Файл недоступен");
                    AppLog.exportTo(out);
                }
                AppLog.line("EXPORT","Diagnostic ZIP written successfully");
                runOnUiThread(()->ui.toast("ZIP с журналами сохранён."));
            }catch(Exception e){AppLog.error("Export",e);runOnUiThread(()->ui.toast("Не удалось сохранить ZIP."));}
        },"log-export").start();
    }

    private void testProxy(){
        if(TcpStrategyScan.busy())return;
        if(TESTING.get()){if(cancellation!=null)cancellation.cancel();return;}
        if(ModeSelection.rootSelected(this)){
            ui.toast("Данная проверка предназначена только для Обычного Режима. В режиме Root работать не будет");
            return;
        }
        LinearLayout dialog=ui.column();
        dialog.setPadding(ui.dp(20),ui.dp(8),ui.dp(20),ui.dp(8));
        ui.note(dialog,"Проверка скачивает до 1 МиБ по HTTPS. Результат относится к TCP.");
        ScreenUi.Dropdown route=ui.new Dropdown(ui.t("Маршрут проверки", "Test route"),
                ui.en("Напрямую"),ui.en("Через AntiDPI"),ui.en("Через SOCKS5 клиента VPN/Tor"),ui.en("Сравнить три пути"));
        route.setSelection(Math.max(0,Math.min(3,prefs.getInt("test_route",1))));
        ui.add(dialog,route,8);
        LinearLayout proxySettings=ui.column();
        ui.note(proxySettings,"Клиент VPN/Tor");
        Diagnostics.Client[] clients=Diagnostics.Client.values();
        String[] names=new String[clients.length];
        for(int i=0;i<clients.length;i++)names[i]=clients[i].label.isEmpty()?ui.en("Другой клиент"):clients[i].label;
        ScreenUi.Dropdown clientSelect=ui.new Dropdown(ui.en("Клиент VPN/Tor"),names);
        int lastClient=Math.max(0,Math.min(clients.length-1,prefs.getInt("diagnostic_client",0)));
        clientSelect.setSelection(lastClient);
        ui.add(proxySettings,clientSelect,8);
        ui.note(proxySettings,"Локальный порт SOCKS5 или Mixed в настройках клиента");
        EditText vpnPort=ui.field("",InputType.TYPE_CLASS_NUMBER);
        setClientPort(vpnPort,clients[lastClient]);
        ui.add(proxySettings,vpnPort,6);
        TextView proxyHint=ui.text("",13,ScreenUi.MUTED);
        ui.add(proxySettings,proxyHint,0);
        ui.add(dialog,proxySettings,8);
        proxyHint.setText(ui.en(clientPortHint(clients[lastClient])));
        clientSelect.setOnSelectionChanged(index->{
            setClientPort(vpnPort,clients[index]);
            proxyHint.setText(ui.en(clientPortHint(clients[index])));
        });
        proxySettings.setVisibility(usesClientProxy(route.getSelectedItemPosition())?View.VISIBLE:View.GONE);
        route.setOnSelectionChanged(index->proxySettings.setVisibility(usesClientProxy(index)?View.VISIBLE:View.GONE));
        ui.note(dialog,"HTTPS-адрес файла");
        EditText url=ui.field("",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_URI);
        url.setText(prefs.getString("test_url",Diagnostics.DEFAULT_URL));ui.add(dialog,url,8);
        ui.note(dialog,"Имя узла для замера (необязательно)");
        EditText node=ui.field("",InputType.TYPE_CLASS_TEXT);
        node.setText(prefs.getString("node_label",""));ui.add(dialog,node,8);
        CheckBox fallback=ui.check("При неудаче проверить второй HTTPS-адрес",prefs.getBoolean("diagnostic_fallback",true));
        ui.add(dialog,fallback,0);
        ScrollView scroll=new ScrollView(this);scroll.addView(dialog);
        new AlertDialog.Builder(this).setTitle(ui.en("Проверка передачи данных")).setView(scroll)
            .setNegativeButton(ui.en("Отмена"),null).setPositiveButton(ui.en("Начать"),(d,w)->{
                try{
                    int selected=route.getSelectedItemPosition();
                    boolean usesProxy=usesClientProxy(selected);
                    int vp=usesProxy?AdbBootstrap.port(vpnPort.getText().toString(),false):0;
                    Diagnostics.Client client=clients[clientSelect.getSelectedItemPosition()];
                    if((selected==1||selected==3)&&!ProxyService.running)throw new IllegalArgumentException("Сначала запустите стратегию в Обычном режиме.");
                    if(usesProxy&&ProxyService.running&&vp==ProxyService.activePort)throw new IllegalArgumentException("Укажите отдельный порт VPN-клиента.");
                    String address=url.getText().toString().trim(),nodeLabel=node.getText().toString().trim();
                    if(nodeLabel.length()>96||nodeLabel.contains("://")||nodeLabel.contains("@"))
                        throw new IllegalArgumentException("Укажите только короткое имя узла.");
                    boolean retry=fallback.isChecked();
                    SharedPreferences.Editor editor=prefs.edit().putInt("test_route",selected).putString("test_url",address)
                        .putString("node_label",nodeLabel).putBoolean("diagnostic_fallback",retry);
                    if(usesProxy)editor.putInt("diagnostic_client",client.ordinal()).putInt(client.portKey(),vp);
                    editor.apply();
                    if(TcpStrategyScan.busy()||!TESTING.compareAndSet(false,true))return;
                    Diagnostics.Cancellation cancel=new Diagnostics.Cancellation();
                    cancellation=cancel;
                    int antiDpiPort=ProxyService.activePort;
                    new Thread(()->{
                        try{Diagnostics.run(selected,antiDpiPort,vp,address,cancel,nodeLabel,retry,client);}
                        finally{TESTING.set(false);if(!isDestroyed())runOnUiThread(this::redraw);}
                    },"traffic-test").start();
                    redraw();
                }catch(Exception e){ui.toast(e.getMessage());}
            }).show();
    }
    private static boolean usesClientProxy(int route){return route==2||route==3;}
    private void setClientPort(EditText field,Diagnostics.Client client){
        int initial=client==Diagnostics.Client.KARING?prefs.getInt("vpn_port",client.suggestedPort):client.suggestedPort;
        int port=prefs.getInt(client.portKey(),initial);
        field.setText(port>=1024&&port<=65535?Integer.toString(port):"");
    }
    private static String clientPortHint(Diagnostics.Client client){
        if(client==Diagnostics.Client.EXCLAVE)return "В Exclave включите вход SOCKS5. Используйте его локальный порт, обычно 2080.";
        if(client==Diagnostics.Client.ORBOT||client==Diagnostics.Client.INVIZIBLE)
            return "Запустите Tor в выбранном клиенте и укажите порт его локального SOCKS5.";
        return "Укажите фактический порт клиента. Для проверки достаточно локального входа на 127.0.0.1.";
    }
    private void redraw(){
        redrawUpdates();
        check.setEnabled(!TcpStrategyScan.busy()&&(!TESTING.get()||cancellation!=null));
        check.setText(ui.en(TESTING.get()?"Отменить проверку":TRAFFIC_TEST_TITLE));
        String result=Diagnostics.displaySummary();
        traffic.setText(ui.en(result));traffic.setVisibility(result.isEmpty()?View.GONE:View.VISIBLE);
        String metrics="";
        if(ProxyService.running&&ProxyService.activeUdp)try{
            JSONObject data=new JSONObject(PacketBridge.snapshot()).optJSONObject("metrics");
            if(data!=null)metrics="UDP · принято "+data.optLong("udp_local_rx")+" · отправлено "+data.optLong("udp_tx")
                +" · ответы "+data.optLong("udp_rx")+" · вызовы Discord/STUN "+data.optLong("voice_lua_calls");
        }catch(Exception ignored){}
        udp.setText(ui.en(metrics));udp.setVisibility(metrics.isEmpty()?View.GONE:View.VISIBLE);
    }
    @Override protected void onResume(){
        super.onResume();
        redrawBatteryStatus();
        handler.post(refresh);
    }
    @Override protected void onPause(){handler.removeCallbacks(refresh);super.onPause();}
    @Override protected void onDestroy(){if(cancellation!=null)cancellation.cancel();super.onDestroy();}
}
