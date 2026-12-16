/* Copyright (C) 2026 Igor Krauch. SPDX-License-Identifier: GPL-3.0-or-later */
package com.igareck.antidpi;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.View;
import android.view.Gravity;
import android.widget.*;
import java.util.EnumMap;

public final class WebsiteActivity extends Activity {
    private final ScreenUi ui=new ScreenUi(this);
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final EnumMap<WebTarget,ScanRow> rows=new EnumMap<>(WebTarget.class);
    private SharedPreferences prefs;
    private Button reset;
    private final Runnable refresh=new Runnable(){
        @Override public void run(){redraw();handler.postDelayed(this,500);}
    };

    @Override public void onCreate(Bundle saved){
        super.onCreate(saved);
        prefs=ScreenUi.preferences(this);
        LinearLayout page=ui.page("Проверка TCP-стратегий");
        ui.add(page,ui.center("Прямой доступ к сайтам без VPN. На время проверки отключите VPN-клиент.",13,ScreenUi.MUTED,false),10);
        for(WebTarget target:WebTarget.values()){
            ScanRow row=new ScanRow(target,ui.card(page),saved);
            rows.put(target,row);
        }
        reset=ui.button("Сбросить статистику",v->resetResults());
        ui.add(page,reset,12);
        LinearLayout info=ui.card(page);
        ui.paragraph(info,"Результаты выше относятся только к прямому доступу к сайту!\n"
            +"Проверка доступа на сайт не гарантирует полную работоспособность всех его компонентов при загрузке напрямую.\n"
            +"Работоспособность отличается от оператора к оператору.");
        ui.paragraph(info,"Первоочередная цель Igareck AntiDPI - это восстановление работы конфигураций VPN и мостов Tor.\n"
            +"Поэтому проверка сайтов никак не связана с успешностью подключения к конфигам!\n"
            +"Работа подписок VPN / мостов Tor и прямой доступ к сайтам - это 2 разные вещи!");
        ui.note(info,"VPN / Tor и рабочие стратегии для них проверяются отдельно.\n"
            +"Начинайте со стратегий Golden, они в самом начале списка.\n"
            +"В VPN-клиенте сравните число доступных серверов, а в Tor проверьте подключение и скорость выбранного моста.");
        LinearLayout troubleshooting = ui.card(page);
        ui.paragraph(troubleshooting, ui.t(
                "Если сайты показывают успешные проверки, но, при включении успешных стратегий, сайты все равно не загружаются "
                        + "в браузере напрямую, либо VPN-конфигурации вообще не пингуются в клиентах (либо пингуются, но не идет трафик), "
                        + "то проблема 99% лежит на стороне пользователя.\n"
                        + "Проверяйте поочередно:",
                "If the website checks succeed but the sites still won’t load directly in your browser after enabling a successful strategy, "
                        + "or the VPN configurations fail the client’s ping test (or pass the test but carry no traffic), "
                        + "the issue is on the user’s side in 99% of cases.\n"
                        + "Check the following in order:"));
        ui.add(troubleshooting, ui.text(ui.t(
                "1. В Root режиме:\n"
                        + "а) Не настроен DoH (DNS-over-HTTPS) в Сетевом Адаптере устройства;\n"
                        + "В Android это находится в разделе \"Подключения\";\n"
                        + "Иногда это называется \"Персональный DNS-сервер\", иногда \"Частный DNS-сервер\";\n"
                        + "б) При использовании VPN-подписок необходимо проверять \"Удаленный DNS\" (DoH/DNS-over-HTTPS) в VPN-клиенте;\n"
                        + "в) Не нажата круглая кнопка запуска стратегий \"Запустить/Применить\" в Главном Меню.\n\n"
                        + "2. В Обычном Режиме (Сетевой модуль):\n"
                        + "а) Не настроен DoH (DNS-over-HTTPS) в Сетевом Адаптере устройства;\n"
                        + "В Android это находится в разделе \"Подключения\";\n"
                        + "Иногда это называется \"Персональный DNS-сервер\", иногда \"Частный DNS-сервер\";\n"
                        + "б) Не настроен \"Удаленный DNS\" (DoH/DNS-over-HTTPS) в VPN-клиенте;\n"
                        + "б) Не настроена правильно (либо не настроена вообще) локальная SOCKS5-конфигурация в VPN-клиенте;\n"
                        + "в) Не настроено правильно (либо не настроено вообще) исключение приложения Igareck AntiDPI из обработки VPN-клиентом;\n"
                        + "г) Не нажата круглая кнопка запуска стратегий \"Запустить/Применить\" в Главном Меню.\n\n"
                        + "3. При переходе из \"Обычного режима\" в \"Root режим\", при использовании VPN-подписки, "
                        + "забыли отключить локальный \"Входной прокси\" в настройках VPN-подписки, "
                        + "либо забыли отключить локальный \"Цепочный прокси\" в настройках VPN-клиента.\n\n"
                        + "4. При переходе из \"Root режима\" в \"Обычный режим\" забыли включить обратно локальный \"Входной прокси\" "
                        + "в настройках VPN-подписки, либо забыли включить локальный \"Цепочный прокси\" в настройках VPN-клиента.",
                "1. In Root mode:\n"
                        + "a) DoH (DNS-over-HTTPS) is not configured on the device’s network adapter.\n"
                        + "On Android, look in Connections.\n"
                        + "This setting may be called \"Personal DNS server\" or \"Private DNS\".\n"
                        + "b) If you use VPN subscriptions, check \"Remote DNS\" (DoH/DNS-over-HTTPS) in your VPN client.\n"
                        + "c) The round \"Start / Apply\" button on the main screen has not been pressed.\n\n"
                        + "2. In Regular mode (Network module):\n"
                        + "a) DoH (DNS-over-HTTPS) is not configured on the device’s network adapter.\n"
                        + "On Android, look in Connections.\n"
                        + "This setting may be called \"Personal DNS server\" or \"Private DNS\".\n"
                        + "b) \"Remote DNS\" (DoH/DNS-over-HTTPS) is not configured in your VPN client.\n"
                        + "c) The local SOCKS5 configuration in your VPN client is incorrect or missing.\n"
                        + "d) The rule excluding Igareck AntiDPI from routing through your VPN client is incorrect or missing.\n"
                        + "e) The round \"Start / Apply\" button on the main screen has not been pressed.\n\n"
                        + "3. When switching from Regular mode to Root mode with a VPN subscription, turn off the local \"Inbound proxy\" "
                        + "in the VPN subscription settings or the local \"Chain proxy\" in your VPN client settings.\n\n"
                        + "4. When switching from Root mode to Regular mode, turn the local \"Inbound proxy\" back on "
                        + "in the VPN subscription settings or the local \"Chain proxy\" in your VPN client settings."),
                14, ScreenUi.INK), 0);
        ui.back(page);
        redraw();
    }

    private void resetResults(){
        if(TcpStrategyScan.busy())return;
        SharedPreferences.Editor edit=prefs.edit();
        for(WebTarget target:WebTarget.values()){
            rows.get(target).notice="";
            edit.putLong(target.key+"_hidden_result",TcpStrategyScan.forTarget(target).reportUpdatedAt());
        }
        edit.apply();
        redraw();
    }

    private final class ScanRow {
        final Button action;
        final EditText range,parallel;
        final TextView status,results;
        String notice;
        ScanRow(WebTarget target,LinearLayout card,Bundle saved){
            TextView site=ui.center(target.label+".com",21,ScreenUi.ACCENT,true);
            range=ui.field("1–484",InputType.TYPE_CLASS_TEXT);
            String previousRange=prefs.getString(target.key+"_range","1-484");
            range.setText(saved==null?previousRange:saved.getString(target.key+"_range",previousRange));
            range.setContentDescription(ui.en("Диапазон TCP-стратегий для ")+target.label);
            parallel=ui.field("3",InputType.TYPE_CLASS_NUMBER);
            String previousParallel=Integer.toString(prefs.getInt(target.key+"_parallel",3));
            parallel.setText(saved==null?previousParallel:saved.getString(target.key+"_parallel",previousParallel));
            parallel.setContentDescription(ui.en("Число параллельных проверок для ")+target.label);
            action=ui.button("Проверить",true,v->runScan(target));
            action.setContentDescription(ui.en("Проверить доступ к ")+target.domain);
            LinearLayout row=ui.row();
            row.setGravity(Gravity.BOTTOM);
            LinearLayout inputs=ui.row();
            inputs.setGravity(Gravity.BOTTOM);
            ui.weight(inputs,input("Стратегии",range),1,8);
            ui.weight(inputs,input("Параллели",parallel),1,0);
            if(ui.roomy()){
                LinearLayout actionColumn=ui.column();
                ui.add(actionColumn,site,8);
                ui.add(actionColumn,action,0);
                ui.weight(row,actionColumn,1,8);
                ui.weight(row,inputs,1.25f,0);
                ui.add(card,row,4);
            }else{
                ui.add(card,site,6);
                ui.add(card,inputs,8);
                ui.add(card,action,4);
            }
            status=ui.text("",13,ScreenUi.MUTED);
            ui.add(card,status,4);
            results=ui.text("",13,ScreenUi.GREEN);
            results.setTextIsSelectable(true);
            ui.add(card,results,3);
            notice=saved==null?"":saved.getString(target.key+"_notice","");
        }
        private LinearLayout input(String label,EditText edit){
            LinearLayout setup=ui.column();
            ui.add(setup,ui.text(label,12,ScreenUi.MUTED),2);
            ui.add(setup,edit,0);
            return setup;
        }
    }

    private void runScan(WebTarget target){
        TcpStrategyScan scan=TcpStrategyScan.forTarget(target);
        if(scan.isRunning()){
            if(scan.isRootRunning())RootPacketService.cancelWebsiteScan(this,target);
            else startService(new Intent(this,ProxyService.class).setAction(ProxyService.SCAN_STOP).putExtra("target",target.key));
            return;
        }
        if(TcpStrategyScan.busy()||LogsActivity.isTesting()||transitioning())return;
        ScanRow row=rows.get(target);
        row.notice="";
        boolean root=ModeSelection.rootSelected(this);
        if(root&&!ModeSelection.rootActivated()){
            row.notice=ui.t(
                "Активируйте Root режим и повторите проверку.",
                "Activate Root mode and try checking the website again.");
        }else if(!root&&!PacketBridge.hasActiveWorker()){
            row.notice=ui.t(
                "Для запуска либо активируй \"Root режим\", либо активируй \"Обычный режим\" через Wi-Fi-отладку "
                +"(или через USB-отладку вместе с ПК). После этого повторите проверку на доступ к сайту",
                "To start, activate Root mode or activate regular mode using Wireless debugging "
                +"(or USB debugging with a PC). Then try checking the website again.");
        }
        if(!row.notice.isEmpty()){
            redraw();
            return;
        }
        try{
            String range=row.range.getText().toString().trim();
            int[] strategies=TcpIds.range(range);
            int parallel;
            try{parallel=Integer.parseInt(row.parallel.getText().toString().trim());}
            catch(NumberFormatException e){throw new IllegalArgumentException("Укажите число параллельных проверок от 1 до 5.");}
            if(parallel<1||parallel>TcpStrategyScan.MAX_PARALLEL)
                throw new IllegalArgumentException("Укажите число параллельных проверок от 1 до 5.");
            prefs.edit().putString(target.key+"_range",range).putInt(target.key+"_parallel",parallel).apply();
            if(root){
                if(!RootPacketService.requestWebsiteScan(this,target,strategies,parallel)){
                    row.notice=ui.t("Root режим пока недоступен для проверки.", "Root mode is not ready for a check.");
                    redraw();
                    return;
                }
                row.action.setEnabled(false);
                return;
            }
            boolean resumeProxy=ProxyService.hasRunRequest();
            startForegroundService(new Intent(this,ProxyService.class).setAction(ProxyService.SCAN_START)
                .putExtra("target",target.key).putExtra("range",range).putExtra("parallel",parallel));
            row.action.setEnabled(false);
            if(resumeProxy)ui.toast("Прокси возобновит работу после проверки.");
        }catch(Exception e){AppLog.error(target.label+" requested",e);ui.toast(e.getMessage());}
    }

    private boolean transitioning(){
        if(ModeSelection.rootSelected(this))return !RootPacketService.canApply();
        return "Запускается".equals(ProxyService.state)||"Останавливается".equals(ProxyService.state);
    }
    private void redraw(){
        boolean busy=TcpStrategyScan.busy(),canStart=!busy&&!transitioning()&&!LogsActivity.isTesting();
        boolean english=UiLanguage.english(this);
        reset.setEnabled(!busy);
        for(WebTarget target:WebTarget.values()){
            ScanRow row=rows.get(target);
            if(row==null)continue;
            TcpStrategyScan scan=TcpStrategyScan.forTarget(target);
            boolean running=scan.isRunning();
            row.action.setText(ui.en(running?"Остановить":"Проверить"));
            row.action.setContentDescription(ui.en(running?"Остановить проверку ":"Проверить доступ к ")+target.domain);
            row.action.setEnabled(running||canStart);
            row.range.setEnabled(!busy);row.parallel.setEnabled(!busy);
            boolean hidden=!running&&prefs.getLong(target.key+"_hidden_result",-1)==scan.reportUpdatedAt();
            boolean showNotice=!running&&!row.notice.isEmpty();
            String status=showNotice||hidden?"":ui.en(scan.displayProgress(english));
            row.status.setText(status);
            row.status.setVisibility(status.isEmpty()?View.GONE:View.VISIBLE);
            String result=showNotice?row.notice:hidden?"":scan.display();
            row.results.setText(ui.en(result));
            row.results.setVisibility(result.isEmpty()?View.GONE:View.VISIBLE);
            row.results.setTextColor(ui.color(showNotice||scan.results.isEmpty()?ScreenUi.ERROR:ScreenUi.GREEN));
        }
    }

    @Override protected void onSaveInstanceState(Bundle out){
        super.onSaveInstanceState(out);
        rows.forEach((target,row)->{
            out.putString(target.key+"_range",row.range.getText().toString());
            out.putString(target.key+"_parallel",row.parallel.getText().toString());
            out.putString(target.key+"_notice",row.notice);
        });
    }
    @Override protected void onResume(){super.onResume();handler.post(refresh);}
    @Override protected void onPause(){handler.removeCallbacks(refresh);super.onPause();}
}
