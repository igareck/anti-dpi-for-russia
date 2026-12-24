/* Copyright (C) 2026 Igor Krauch. SPDX-License-Identifier: GPL-3.0-or-later */
package com.igareck.antidpi;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.*;
import android.graphics.Typeface;
import android.provider.Settings;
import android.text.Html;
import android.text.InputFilter;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.text.InputType;
import android.view.View;
import android.widget.*;
import java.io.IOException;

/** Guided one-app wireless ADB activation with notification and manual fallbacks. */
public final class ActivationActivity extends ModeActivationActivity {
    private static final String RESET_PORTS = "reset_activation_ports";
    private static final String RESTART = "restart_network_module";
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ScreenUi ui=new ScreenUi(this);
    private static final long USB_REFRESH_MS=2100;
    private TextView status,discovered,description,debuggingStatus,cancelHint,automation;
    private TextView reactivationHint,wifiGuidance,usbDebuggingStatus,usbWarning;
    private volatile boolean readingUsb;
    private long lastUsbRefresh=-USB_REFRESH_MS;
    private EditText pairPort,connectPort,code;
    private Button pair,activate,search,cancel,release;
    private CheckBox autoDebug,restore;
    private UsbModeOptions usbMode;
    private final Runnable refresh=new Runnable(){
        @Override public void run(){draw();main.postDelayed(this,700);}
    };

    @Override public void onCreate(Bundle saved){
        super.onCreate(saved);
        if (Build.VERSION.SDK_INT < 30) {
            startActivity(new Intent(this, UsbActivationActivity.class));
            finish();
            return;
        }
        EmbeddedAdb.init(this);
        LinearLayout page=ui.page(ui.t("Обычный режим", "Regular mode"));
        ui.add(page, ui.center("Активация сетевого модуля", 18, ScreenUi.ACCENT, true), 14);
        LinearLayout state=ui.card(page);
        status=ui.center("",19,ScreenUi.AMBER,true);
        if (Build.VERSION.SDK_INT >= 28) status.setAccessibilityHeading(false);
        ui.add(state,status,6);
        reactivationHint=ui.center(ui.t("Ожидайте 15 секунд. Повторная попытка автоматической активации",
            "Wait 15 seconds. Retrying activation automatically"),12,ScreenUi.MUTED,false);
        ui.add(state,reactivationHint,6);
        description=ui.text("",14,ScreenUi.INK);ui.add(state,description,6);
        debuggingStatus=debuggingLine(state,6);
        wifiGuidance=ui.text("",13,ScreenUi.MUTED);ui.add(state,wifiGuidance,6);
        usbDebuggingStatus=debuggingLine(state,0);
        ui.add(state,ui.text(ui.t("Текущий статус USB-отладки станет доступен после активации Сетевого Модуля",
            "The current USB debugging status will be available after the network module is activated"),
            12,ScreenUi.MUTED),0);
        LinearLayout portRow = ui.row();
        portRow.setPadding(0, ui.dp(8), 0, 0);
        ui.addSocksPort(portRow);
        ui.add(state, portRow, 0);
        usbWarning=ui.text("Внимание! Нажмите на кнопку ниже «Открыть параметры разработчика» и включите USB-отладку, даже если USB не используете. Если USB-отладка выключена, то при смене сети (с Wi-Fi на мобильную) возможен отвал активации!",12,ScreenUi.ERROR);
        usbWarning.setTextColor(debuggingOffColor());
        usbWarning.setTypeface(Typeface.DEFAULT_BOLD);
        ui.add(state,usbWarning,0);
        TextView usbGuide=ui.text("Если модуль отключается при переходе на мобильную сеть, включите отдельный переключатель «Отладка по USB», пока Wi-Fi подключён. Затем активируйте сетевой модуль по Wi-Fi и запустите стратегию.",13,ScreenUi.MUTED);
        usbGuide.setPadding(0,ui.dp(22),0,0);
        ui.add(state,usbGuide,12);
        ui.add(state,ui.button("Открыть параметры разработчика",v->openDeveloperOptions()),0);
        buildPairing(page);
        buildManual(page,saved);
        buildStopActions(page);
        ui.add(page,ui.button("Активация через USB (если нет Wi-Fi, при наличии ПК)",true,
            v->startActivity(new Intent(this,UsbActivationActivity.class))),16);
        buildOptions(page);
        if(getIntent().getBooleanExtra("from_scan",false))ui.back(page,"Вернуться к проверкам");
        else ui.back(page);
        draw();
    }

    private void buildPairing(LinearLayout page){
        LinearLayout steps=ui.card(page);
        ui.add(steps,ui.center("Выполняйте по порядку",18,ScreenUi.INK,true),8);
        ui.paragraph(steps,"1. Включите режим разработчика на Android 11 или новее. Для этого найдите «Номер сборки» в сведениях об устройстве и нажмите на него семь раз.");
        ui.paragraph(steps,"2. Включите Wi-Fi и подключитесь к точке доступа. В доверенной домашней сети отметьте «Всегда разрешать отладку в этой сети», когда Android покажет запрос.");
        ui.paragraph(steps,Html.fromHtml(ui.en("3. Откройте параметры разработчика. Найдите «Беспроводная отладка» или «Отладка по Wi-Fi», а также «отладка по USB», <b>включите обе отладки</b>, даже если USB не планируете использовать.<br>Если не включить отладку по USB, то при смене сети возможен отвал активации сетевого модуля."),Html.FROM_HTML_MODE_COMPACT));
        ui.add(steps,ui.button("Параметры разработчика → Включить отладку по Wi-Fi + USB",v->openDeveloperOptions()),9);
        ui.paragraph(steps,"4. Вернитесь сюда и разрешите уведомления для ввода кода. Если уведомление не всплывает, включите всплывающий показ в настройках канала или откройте шторку.");
        ui.add(steps,ui.button("Разрешить уведомления для ввода кода",v->allowNotifications()),6);
        ui.add(steps,ui.button("Настройки всплывающего уведомления",v->notificationSettings()),9);
        ui.add(steps,ui.text("5. Нажмите «Начать сопряжение»",14,ScreenUi.INK),0);
        TextView localWifi=ui.text("Для сопряжения достаточно подключения к локальной Wi-Fi-сети.",13,ScreenUi.MUTED);
        localWifi.setPadding(ui.dp(16),0,0,0);
        ui.add(steps,localWifi,6);
        search=ui.button("Начать сопряжение",true,v->beginActivation(AdbActivationService.SEARCH));
        ui.add(steps,search,12);
        ui.paragraph(steps,"Затем откройте отладку по Wi-Fi, нажав на кнопку ниже, и там выберите «Сопряжение с помощью кода».");
        ui.add(steps,settingsButton(),9);
        ui.paragraph(steps,"Оставьте системное окно с кодом открытым. В уведомлении Igareck введите шесть цифр и нажмите «Отправить». Вернитесь на этот экран и дождитесь статуса «Сетевой модуль активен».");
        discovered=ui.text("",12,ScreenUi.MUTED);ui.add(steps,discovered,0);
    }
    private Button settingsButton(){
        return ui.button("Параметры разработчика → Отладка по Wi-Fi",v->openSettings());
    }

    private void buildManual(LinearLayout page,Bundle saved){
        LinearLayout manual=ui.card(page);
        ui.add(manual,ui.center("Ручной ввод",18,ScreenUi.INK,true),6);
        ui.paragraph(manual,"Если шаг 5 не сработал, откройте параметры разработчика вручную через «Настройки Android». Перейдите в раздел «Беспроводная отладка» («Отладка по Wi-Fi») и нажмите «Сопряжение с помощью кода». Введите шестизначный код и порт из этого окна в поля ниже. Оставьте окно Android открытым, например в режиме разделённого экрана.");
        pairPort=ui.field("Порт сопряжения · автоматически",InputType.TYPE_CLASS_NUMBER);
        if(saved!=null)pairPort.setText(saved.getString("pair_port",""));
        ui.add(manual,pairPort,8);
        code=ui.field("Код сопряжения · 6 цифр",InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        code.setSaveEnabled(false);
        code.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        code.setFilters(new InputFilter[]{new InputFilter.LengthFilter(6)});
        ui.add(manual,code,8);
        Object retainedPairCode = getLastNonConfigurationInstance();
        if (retainedPairCode instanceof String) code.setText((String) retainedPairCode);
        pair=ui.button("Сопрячь и активировать",true,v->beginActivation(AdbActivationService.PAIR));
        ui.add(manual,pair,10);
        ui.note(manual,"Порт подключения находится на основном экране «Отладка по Wi-Fi» в строке «IP-адрес и порт». В каждое поле порта введите только число после двоеточия.");
        connectPort=ui.field("Порт подключения · автоматически",InputType.TYPE_CLASS_NUMBER);
        int configured=EmbeddedAdb.configuredConnectPort();
        String previous=configured==0?"":Integer.toString(configured);
        connectPort.setText(saved==null?previous:saved.getString("connect_port",previous));
        ui.add(manual,connectPort,8);
        activate=ui.button(ui.t("Активировать сетевой модуль\nвручную","Activate the network module\nmanually"),
            true,v->beginActivation(AdbActivationService.ACTIVATE));
        activate.setMinHeight(ui.dp(82));
        activate.setMinimumHeight(ui.dp(82));
        ui.styleModuleAction(activate,true);
        ui.add(manual,activate,26);
        ui.add(manual,ui.button("Очистить ручные порты и повторить",v->beginActivation(RESET_PORTS)),0);
    }

    private void buildStopActions(LinearLayout page){
        LinearLayout actions=ui.card(page);
        ui.add(actions,ui.center(ui.t("Остановка / Отмена","Stop / Cancel"),18,ScreenUi.INK,true),8);
        release=ui.button("Остановить сетевой модуль",true,v->ProxyService.requestModuleStop(this,false));
        ui.styleModuleAction(release,false);
        ui.add(actions,release,12);
        ui.note(actions,ui.t(
            "«Остановить сетевой модуль» завершает стратегию и отключает модуль. Автовосстановление приостанавливается до следующего ручного запуска модуля или стратегии.",
            "Stop network module stops the strategy and turns off the module. Automatic restoration pauses until you manually start the module or a strategy."));
        cancel=ui.button("Отменить поиск / активацию",v->{
            if(ProxyService.isRestartingModule()){
                startService(new Intent(this,ProxyService.class).setAction(ProxyService.STOP));
            }else send(AdbActivationService.CANCEL,null,0);
        });
        ui.add(actions,cancel,7);
        cancelHint=ui.text("",13,ScreenUi.MUTED);ui.add(actions,cancelHint,0);
    }

    private void buildOptions(LinearLayout page){
        LinearLayout options=ui.card(page);
        restore=ui.check("Автоматически восстанавливать активацию сетевого модуля",AutoActivation.restoreEnabled(this));
        ui.add(options,restore,2);
        ui.note(options,"После первой настройки сетевой модуль восстанавливается при открытии приложения, после перезагрузки и при появлении Wi-Fi. Стратегии запускаются кнопкой «Запустить / применить». После перезагрузки сначала разблокируйте устройство.");
        autoDebug=ui.check("Автоматически включать отладку для активации сетевого модуля",AutoActivation.automatic(this));
        ui.add(options,autoDebug,2);
        automation=ui.text("",13,ScreenUi.MUTED);ui.add(options,automation,7);
        ui.note(options,"Для запуска остановленного сетевого модуля требуется подключение к Wi-Fi или USB-отладка через компьютер. Если модуль уже активен, интернет может работать через мобильную сеть.");
        restore.setOnCheckedChangeListener((v,checked)->{
            AutoActivation.setRestoreEnabled(this,checked);
            ServiceRestoration.optionsChanged(this);
            if(checked)ServiceRestoration.visible(this);
        });
        autoDebug.setOnCheckedChangeListener((v,checked)->{saveOptions();ServiceRestoration.optionsChanged(this);});
        usbMode=new UsbModeOptions(ui,this,options,()->beginActivation(RESTART));
    }

    private void beginActivation(String action) {
        if (!deferForBatteryOffer(action)) completeActivation(action);
    }

    @Override void completeActivation(String action) {
        try {
            switch (action) {
                case AdbActivationService.SEARCH:
                    savePorts();
                    allowNotificationsIfNeeded();
                    send(action,null,0);
                    break;
                case AdbActivationService.PAIR:
                    pairManually();
                    break;
                case AdbActivationService.ACTIVATE:
                    savePorts();
                    saveOptions();
                    send(action,null,0);
                    break;
                case AdbActivationService.ACTIVATE_FROM_NOTIFICATION:
                    send(AdbActivationService.ACTIVATE,null,0);
                    break;
                case RESET_PORTS:
                    pairPort.setText("");
                    connectPort.setText("");
                    EmbeddedAdb.configure(0,0);
                    send(EmbeddedAdb.paired()?AdbActivationService.ACTIVATE:AdbActivationService.SEARCH,null,0);
                    break;
                case RESTART:
                    restartModule();
                    break;
            }
        } catch (Exception error) {
            ui.toast(error.getMessage());
        }
    }

    private void restartModule(){
        if(!EmbeddedAdb.canActivate()||!EmbeddedAdb.networkReady(this)){
            startActivity(new Intent(this,UsbActivationActivity.class).putExtra(UsbActivationActivity.RESTART_ON_OPEN,true));
            return;
        }
        try{
            savePorts();
            saveOptions();
            ProxyService.requestRestart(this,false);
        }catch(Exception error){ui.toast(error.getMessage());}
    }

    private void pairManually(){
        try{
            savePorts();
            String value=AdbBootstrap.pairingCode(code.getText().toString());
            int port=AdbBootstrap.port(pairPort.getText().toString(),true);
            code.setText("");
            send(AdbActivationService.PAIR,value,port);
        }catch(Exception e){ui.toast(e.getMessage());}
    }
    private void saveOptions(){AutoActivation.configure(this,autoDebug.isChecked());}
    private void savePorts()throws Exception{
        EmbeddedAdb.configure(AdbBootstrap.port(pairPort.getText().toString(),true),AdbBootstrap.port(connectPort.getText().toString(),true));
    }
    private void send(String action,String code,int port){
        Intent intent=new Intent(this,AdbActivationService.class).setAction(action).putExtra("pair_port",port);
        if(code!=null)intent.putExtra(AdbActivationService.CODE,code);
        startForegroundService(intent);
    }
    private void allowNotificationsIfNeeded(){
        if(Build.VERSION.SDK_INT>=33&&checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},33);
    }
    private void allowNotifications(){
        if(Build.VERSION.SDK_INT>=33&&checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)
            allowNotificationsIfNeeded();
        else ui.toast("Разрешение на уведомления уже доступно.");
    }
    private void notificationSettings(){
        AdbActivationService.ensureChannel(this);
        try{startActivity(new Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE,getPackageName()).putExtra(Settings.EXTRA_CHANNEL_ID,AdbActivationService.CHANNEL));}
        catch(Exception e){ui.toast("Откройте настройки уведомлений Igareck в Android.");}
    }
    private void openDeveloperOptions(){
        try{startActivity(new Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS));}
        catch(Exception unavailable){ui.toast("Откройте параметры разработчика в настройках Android.");}
    }
    private void openSettings(){
        try{startActivity(new Intent("android.settings.WIRELESS_DEBUGGING_SETTINGS"));}
        catch(Exception unavailable){openDeveloperOptions();}
    }

    private TextView debuggingLine(LinearLayout card,int margin){
        TextView line=ui.text("",16,ScreenUi.INK);
        line.setTypeface(Typeface.DEFAULT_BOLD);
        ui.add(card,line,margin);
        return line;
    }

    private int debuggingOffColor(){return ui.isDark()?ui.color(ScreenUi.ERROR):0xffc42c34;}

    private void drawDebuggingLine(TextView line,String label,int enabled){
        String value;
        int color;
        if(enabled==1){value=ui.t("ВКЛЮЧЕНА","ON");color=ui.color(ScreenUi.GREEN);}
        else if(enabled==0){value=ui.t("ВЫКЛЮЧЕНА","OFF");color=debuggingOffColor();}
        else{value=ui.t("СТАТУС НЕДОСТУПЕН","STATUS UNAVAILABLE");color=ui.color(ScreenUi.AMBER);}
        String text=label+value;
        if(TextUtils.equals(text,line.getText()))return;
        SpannableString styled=new SpannableString(text);
        styled.setSpan(new ForegroundColorSpan(color),label.length(),text.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        line.setText(styled);
    }

    private void refreshUsbStatus(){
        long now=SystemClock.elapsedRealtime();
        if(readingUsb||now-lastUsbRefresh<USB_REFRESH_MS)return;
        lastUsbRefresh=now;
        readingUsb=true;
        Thread refresh=new Thread(()->{
            try{PacketBridge.refresh();}
            catch(Exception ignored){}
            finally{readingUsb=false;}
        },"activation-usb-status");
        refresh.setDaemon(true);
        refresh.start();
    }

    private void draw(){
        boolean ready=PacketBridge.hasActiveWorker(),releasing=ProxyService.isReleasingModule();
        boolean restarting=ProxyService.isRestartingModule(),adbBusy=EmbeddedAdb.busy();
        boolean busy=adbBusy||releasing;
        usbMode.draw(busy);
        String activationStatus=EmbeddedAdb.status();
        String displayStatus=ui.en(activationStatus);
        if(releasing&&(!restarting||!adbBusy)){
            displayStatus=restarting?ui.t("Сетевой модуль перезапускается","Restarting network module")
                :ui.t("Сетевой модуль останавливается","Stopping network module");
        }
        status.setText(displayStatus);
        status.setTextColor(ui.color(ready&&!releasing?ScreenUi.GREEN:ScreenUi.AMBER));
        reactivationHint.setVisibility("Требуется повторная активация".equals(activationStatus)?View.VISIBLE:View.GONE);
        description.setVisibility(ready?View.GONE:View.VISIBLE);
        if(!ready)description.setText(ui.en(EmbeddedAdb.detail()));
        int wireless=EmbeddedAdb.wirelessEnabled();
        drawDebuggingLine(debuggingStatus,ui.t("Отладка по Wi-Fi: ","Wi-Fi debugging: "),wireless);
        boolean showWifiGuidance=!ready&&wireless!=0;
        wifiGuidance.setVisibility(showWifiGuidance?View.VISIBLE:View.GONE);
        if(showWifiGuidance)wifiGuidance.setText(ui.en(WirelessDebugging.guidance(false,wireless)));
        int usb=PacketBridge.usbDebuggingSetting();
        drawDebuggingLine(usbDebuggingStatus,ui.t("Отладка по USB: ","USB debugging: "),usb);
        usbWarning.setVisibility(usb==0?View.VISIBLE:View.GONE);
        if(ready&&!busy&&!ProxyService.running)refreshUsbStatus();
        discovered.setText(ui.t("Автопоиск · сопряжение ","Discovery · pairing ")+foundPort(EmbeddedAdb.pairPort())+ui.t(" · подключение "," · connection ")+foundPort(EmbeddedAdb.connectPort()));
        automation.setText(ui.en(ServiceRestoration.describe(this)+"\n"+(AutoActivation.permission(this)
            ?"Автовключение отладки доступно. Разрешение сохраняется после перезагрузки."
            :"Разрешение автовключения будет подготовлено сетевым модулем после первого успешного запуска.")));
        boolean searching=restarting||!releasing&&(busy||EmbeddedAdb.searching());
        cancel.setEnabled(searching);
        cancelHint.setText(ui.en(searching?"Отмена прервёт выполняющийся поиск или запуск.":"Для остановки стратегий используйте «Стоп» на главном экране."));
        release.setEnabled(!busy&&(ready||UsbModeChange.hasBackup(this)));
        pair.setEnabled(!busy);
        activate.setEnabled(!busy&&(EmbeddedAdb.paired()||ready));
        search.setEnabled(!busy);
        search.setText(ui.en(EmbeddedAdb.paired()?"Повторить сопряжение (если Android его удалил)":"Начать сопряжение"));
        setResult(ready?RESULT_OK:RESULT_CANCELED);
    }
    private String foundPort(int port){return port==0?ui.t("ожидание","waiting"):Integer.toString(port);}
    @Override public Object onRetainNonConfigurationInstance() {
        // Keep an in-progress code for rotation, without writing it to the instance-state bundle.
        return batteryOfferPendingFor(AdbActivationService.PAIR) ? code.getText().toString() : null;
    }
    @Override protected void onSaveInstanceState(Bundle out){
        super.onSaveInstanceState(out);
        if (pairPort == null) return;
        out.putString("pair_port",pairPort.getText().toString());
        out.putString("connect_port",connectPort.getText().toString());
    }
    @Override protected void onResume(){
        super.onResume();
        if (isFinishing()) return;
        PacketBridge.reattachSaved();
        ServiceRestoration.visible(this);
        draw();
        main.postDelayed(refresh,700);
    }
    @Override protected void onPostResume(){
        super.onPostResume();
        if (!isFinishing() && AdbActivationService.ACTIVATE_FROM_NOTIFICATION.equals(getIntent().getAction())) {
            getIntent().setAction(null);
            beginActivation(AdbActivationService.ACTIVATE_FROM_NOTIFICATION);
        }
    }
    @Override protected void onPause(){main.removeCallbacks(refresh);super.onPause();}
}
