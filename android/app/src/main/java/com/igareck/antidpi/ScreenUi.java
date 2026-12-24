/* Copyright (C) 2026 Igor Krauch. SPDX-License-Identifier: GPL-3.0-or-later */
package com.igareck.antidpi;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.StateListDrawable;
import android.net.Uri;
import android.os.Build;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.AbsListView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.CheckedTextView;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListPopupWindow;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.io.IOException;
import java.util.function.IntConsumer;

/** Shared palette, spacing and native controls for the app screens. */
final class ScreenUi {
    static final int INK=0xff28213d, MUTED=0xff58506c, ACCENT=0xff49427f;
    static final int GREEN=0xff236d54, MINT=0xff4ec69c, AMBER=0xff7e4c1d, ERROR=0xffa63949;
    static final int RUNNING_STATUS=0xff4bc4a1;
    static final int HANDWRITING=0xff635a91;
    static final int DARK_WINDOW=0xff100d1a;
    static final int BORDER=0xffddd3ec, GUIDE_PANEL=0xffede9f8, GUIDE_STEP=0xffd7d7f0;
    static final int GUIDE_CODE=0xfff1edf9, TERMINAL=0xffeeedf3;
    private static final int PRIMARY=0xff726d9e, SECONDARY=0xffeeebfb, SELECTED=0xffc9caeb;
    private static final int FIELD=0xfff4f0fc;
    private static final int MENU=0xffeef1f6, MENU_BORDER=0xffd5d8e0, MENU_DIVIDER=0xffd3d6df, MENU_SELECTED=0xffe4e1f2;
    private static final int SURFACE=0xfffdfaff;
    private static final int DARK_NAVIGATION=0xff1b1224;
    private static final int LANDSCAPE_PAGE_WIDTH_DP=760, PAGE_SIDE_PADDING_DP=16;
    private static final String DARK_THEME="dark_theme";
    private final Activity activity;
    private boolean dark;

    ScreenUi(Activity activity){this.activity=activity;}
    int dp(int number){return Math.round(number*activity.getResources().getDisplayMetrics().density);}
    static SharedPreferences preferences(Activity activity){
        return UiLanguage.preferences(activity);
    }

    static boolean prefersDark(Context context){
        return UiLanguage.preferences(context).getBoolean(DARK_THEME,false);
    }
    boolean isDark(){return dark;}
    void toggleTheme(){
        preferences(activity).edit().putBoolean(DARK_THEME,!dark).apply();
    }
    boolean applyTheme(){
        boolean requested=prefersDark(activity);
        if(dark==requested)return false;
        dark=requested;
        activity.setTheme(dark?R.style.AppThemeDark:R.style.AppTheme);
        Window window=activity.getWindow();
        int background=dark?DARK_WINDOW:0xfffff2f5;
        window.setBackgroundDrawable(new ColorDrawable(background));
        window.setStatusBarColor(background);
        window.setNavigationBarColor(dark?DARK_NAVIGATION:0xffe8edff);
        // The theme supplies the initial bar appearance before the decor is created.
        View decor = window.peekDecorView();
        if (decor != null) {
            if (Build.VERSION.SDK_INT >= 30) {
                WindowInsetsController controller = window.getInsetsController();
                if (controller != null) {
                    int lightBars = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                            | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                    controller.setSystemBarsAppearance(dark ? 0 : lightBars, lightBars);
                }
            } else {
                int lightBars = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
                decor.setSystemUiVisibility((decor.getSystemUiVisibility() & ~lightBars) | (dark ? 0 : lightBars));
            }
        }
        return true;
    }
    static GradientDrawable darkBackground(){
        return new GradientDrawable(GradientDrawable.Orientation.TL_BR,
            new int[]{DARK_WINDOW,0xff171022,DARK_NAVIGATION});
    }
    int color(int light){
        if(!dark)return light;
        switch(light){
            case INK: return 0xffdad0e0;
            case MUTED: return 0xffb4a6c0;
            case ACCENT: return 0xffc7b9d0;
            case GREEN: return 0xff81cca9;
            case RUNNING_STATUS: return 0xffa870b3;
            case MINT: return 0xff9ddbbd;
            case AMBER: return 0xffe3b182;
            case ERROR: return 0xffef9da9;
            case HANDWRITING: return 0xffb58ac3;
            case PRIMARY: return 0xff674575;
            case SELECTED: return 0xff3e2c4c;
            case SECONDARY:
            case GUIDE_PANEL: return 0xff1a1324;
            case FIELD:
            case GUIDE_CODE:
            case TERMINAL: return 0xff16101f;
            case SURFACE: return 0xff0b0911;
            case GUIDE_STEP:
            case BORDER: return 0xff3d2c4e;
            case MENU: return 0xff201829;
            case MENU_BORDER: return 0xff4c385e;
            case MENU_DIVIDER: return 0xff342442;
            case MENU_SELECTED: return 0xff3e2c4c;
            default: return light;
        }
    }

    String en(String text){return UiLanguage.text(activity,text);}
    String t(String russian,String english){return UiLanguage.choose(activity,russian,english);}
    private boolean landscape(){return activity.getResources().getConfiguration().orientation==Configuration.ORIENTATION_LANDSCAPE;}
    int contentWidthDp(){
        int width=activity.getResources().getConfiguration().screenWidthDp;
        if(landscape())width=Math.min(width,LANDSCAPE_PAGE_WIDTH_DP);
        return Math.max(0,width-2*PAGE_SIDE_PADDING_DP);
    }
    boolean roomy(){return contentWidthDp()>=490&&activity.getResources().getConfiguration().fontScale<=1.3f;}
    boolean wide(){return contentWidthDp()>=595&&activity.getResources().getConfiguration().fontScale<=1.3f;}

    LinearLayout page(String title){
        return page(title, true);
    }

    LinearLayout listPage(String title){
        return page(title, false);
    }

    private LinearLayout page(String title, boolean scrollable){
        applyTheme();
        FrameLayout frame=new FrameLayout(activity);
        View root=frame;
        if(scrollable){
            ScrollView scroll=new ScrollView(activity);
            scroll.setFillViewport(true);
            scroll.setClipToPadding(false);
            scroll.addView(frame,new ScrollView.LayoutParams(-1,-2));
            root=scroll;
        }
        root.setBackground(dark?darkBackground():new GradientDrawable(GradientDrawable.Orientation.TL_BR,
            new int[]{0xfffff2f5,0xffeeecfd,0xffe8edff}));
        fitInsets(root);
        LinearLayout body=new LinearLayout(activity){
            @Override protected void onMeasure(int widthSpec,int heightSpec){
                int width=MeasureSpec.getSize(widthSpec);
                if(landscape())width=Math.min(width,dp(LANDSCAPE_PAGE_WIDTH_DP));
                super.onMeasure(MeasureSpec.makeMeasureSpec(width,MeasureSpec.EXACTLY),heightSpec);
            }
        };
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(PAGE_SIDE_PADDING_DP),dp(16),dp(PAGE_SIDE_PADDING_DP),dp(24));
        body.setFocusableInTouchMode(true);
        frame.addView(body,new FrameLayout.LayoutParams(-1,scrollable?-2:-1,Gravity.TOP|Gravity.CENTER_HORIZONTAL));
        activity.setContentView(root);
        root.requestApplyInsets();
        if(title!=null){
            activity.setTitle(en(title));
            add(body,center(title,25,ACCENT,true),14);
        }
        return body;
    }

    static void fitInsets(View view) {
        view.setOnApplyWindowInsetsListener((target, insets) -> {
            if (Build.VERSION.SDK_INT >= 30) {
                Insets safe = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                target.setPadding(safe.left, safe.top, safe.right,
                        Math.max(safe.bottom, insets.getInsets(WindowInsets.Type.ime()).bottom));
            } else {
                target.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                        insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            }
            return insets;
        });
    }

    LinearLayout column(){
        LinearLayout view=new LinearLayout(activity);
        view.setOrientation(LinearLayout.VERTICAL);
        return view;
    }
    LinearLayout row(){
        LinearLayout view=new LinearLayout(activity);
        view.setGravity(Gravity.CENTER_VERTICAL);
        return view;
    }
    LinearLayout card(LinearLayout page){
        LinearLayout view=column();
        view.setPadding(dp(14),dp(12),dp(14),dp(12));
        view.setBackground(shape(SURFACE,20,BORDER));
        add(page,view,12);
        return view;
    }
    void add(LinearLayout parent,View child,int bottom){
        LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(-1,-2);
        params.bottomMargin=dp(bottom);
        parent.addView(child,params);
    }
    void weight(LinearLayout row,View child,float weight,int nextGap){
        LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(0,-2,weight);
        params.setMarginEnd(dp(nextGap));
        row.addView(child,params);
    }
    TextView text(CharSequence value,int size,int lightColor){
        TextView view=new TextView(activity);
        view.setText(value instanceof String?en((String)value):value);
        view.setTextSize(size);
        view.setTextColor(color(lightColor));
        view.setLineSpacing(dp(1),1.08f);
        return view;
    }
    TextView heading(String value,int size){
        TextView view=text(value,size,INK);
        view.setTypeface(Typeface.DEFAULT_BOLD);
        if (Build.VERSION.SDK_INT >= 28) view.setAccessibilityHeading(true);
        return view;
    }
    TextView center(String value,int size,int lightColor,boolean bold){
        TextView view=bold?heading(value,size):text(value,size,lightColor);
        view.setTextColor(color(lightColor));
        view.setGravity(Gravity.CENTER);
        return view;
    }
    void paragraph(LinearLayout parent,CharSequence value){add(parent,text(value,14,INK),10);}
    void note(LinearLayout parent,CharSequence value){add(parent,text(value,13,MUTED),8);}
    Button button(String value,View.OnClickListener action){return button(value,false,action);}
    Button button(String value,boolean primary,View.OnClickListener action){
        Button view=new Button(activity);
        view.setText(en(value));
        view.setAllCaps(false);
        view.setTextSize(13);
        view.setLetterSpacing(0);
        view.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        view.setMinHeight(dp(48));
        view.setMinimumHeight(dp(48));
        view.setMinimumWidth(0);
        view.setMinWidth(0);
        view.setPadding(dp(9),dp(8),dp(9),dp(8));
        view.setStateListAnimator(null);
        styleButton(view,primary,false);
        view.setOnClickListener(action);
        return view;
    }
    void styleButton(Button button,boolean primary,boolean selected){
        styleButton(button,primary,selected,true,true);
    }
    void styleGuideModeButton(Button button, boolean pressed) {
        styleButton(button, pressed, false, true, true, dark ? SURFACE : SELECTED);
    }
    void styleModuleAction(Button button,boolean emphasize){
        int fill=dark?0xff6a6292:0xff7c528e;
        int outline=dark?0xffa29ac8:0xffdc92fd;
        GradientDrawable normal=shape(fill,13,0);
        GradientDrawable focused=shape(fill,13,0);
        if(emphasize)normal.setStroke(dp(3),outline);
        focused.setStroke(dp(emphasize?3:2),dark&&emphasize?outline:color(HANDWRITING));
        StateListDrawable states=new StateListDrawable();
        states.addState(new int[]{-android.R.attr.state_enabled},shape(dark?SECONDARY:0xffeeebf3,13,BORDER));
        states.addState(new int[]{android.R.attr.state_focused},focused);
        states.addState(new int[]{},normal);
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(0x36ffffff),states,null));
    }
    void joinButtons(Button left,Button right){
        styleButton(left,false,false,true,false);
        styleButton(right,false,false,false,true);
    }
    private void styleButton(Button button,boolean primary,boolean selected,boolean left,boolean right){
        styleButton(button,primary,selected,left,right,SECONDARY);
    }
    private void styleButton(Button button,boolean primary,boolean selected,boolean left,boolean right,int normalFill){
        button.setTextColor(new ColorStateList(new int[][]{new int[]{-android.R.attr.state_enabled},new int[]{}},
            new int[]{dark?0xff92859e:0xff837891,primary?0xffffffff:color(ACCENT)}));
        StateListDrawable state=new StateListDrawable();
        state.addState(new int[]{-android.R.attr.state_enabled},buttonShape(dark?SECONDARY:0xffeeebf3,BORDER,left,right));
        int fill=primary?PRIMARY:selected?SELECTED:normalFill;
        state.addState(new int[]{android.R.attr.state_focused},buttonShape(fill,ACCENT,left,right));
        state.addState(new int[]{},buttonShape(fill,primary?0:BORDER,left,right));
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(primary?0x36ffffff:dark?0x33c7b9d0:0x2649427f),state,null));
    }
    private GradientDrawable buttonShape(int fill,int outline,boolean left,boolean right){
        GradientDrawable background=shape(fill,13,outline);
        float l=left?dp(13):0,r=right?dp(13):0;
        background.setCornerRadii(new float[]{l,l,r,r,r,r,l,l});
        return background;
    }
    void addSocksPort(LinearLayout row) {
        SharedPreferences preferences = preferences(activity);
        TextView label = text(t("Порт", "Port"), 14, INK);
        LinearLayout.LayoutParams labelSize = new LinearLayout.LayoutParams(-2, -2);
        labelSize.setMarginEnd(dp(10));
        row.addView(label, labelSize);

        EditText field = field("1080", InputType.TYPE_CLASS_NUMBER);
        field.setId(0x1562);
        field.setGravity(Gravity.CENTER);
        field.setContentDescription(t("Порт SOCKS5", "SOCKS5 port"));
        field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(5)});
        field.setText(preferences.getString("port", "1080"));
        field.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence value, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence value, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable value) {
                try {
                    int port = AdbBootstrap.port(value.toString(), false);
                    preferences.edit().putString("port", Integer.toString(port)).apply();
                    field.setError(null);
                } catch (IOException e) {
                    field.setError(t("Введите порт от 1024 до 65535", "Enter a port from 1024 to 65535"));
                }
            }
        });
        row.addView(field, new LinearLayout.LayoutParams(dp(96), LinearLayout.LayoutParams.WRAP_CONTENT));
    }

    EditText field(String hint,int inputType){
        EditText field=new EditText(activity);
        field.setSingleLine(true);
        field.setInputType(inputType);
        field.setTextSize(15);
        field.setTextColor(color(INK));
        field.setHintTextColor(color(MUTED));
        field.setHint(en(hint));
        field.setMinHeight(dp(48));
        field.setPadding(dp(11),dp(8),dp(11),dp(8));
        field.setBackground(shape(FIELD,11,BORDER));
        return field;
    }
    final class Dropdown extends Button {
        private final String label;
        private final String[] labels;
        private final ListPopupWindow popup;
        private int selection;
        private IntConsumer selectionChanged;

        Dropdown(String label, String... labels) {
            super(ScreenUi.this.activity);
            this.label = label;
            this.labels = labels;
            setAllCaps(false);
            setTextSize(14);
            setTypeface(Typeface.DEFAULT);
            setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            setSingleLine(true);
            setEllipsize(TextUtils.TruncateAt.END);
            setStateListAnimator(null);
            setTextColor(new ColorStateList(new int[][] { { -android.R.attr.state_enabled }, {} },
                    new int[] { color(MUTED), color(INK) }));
            styleDropdown(this);

            popup = new ListPopupWindow(activity);
            popup.setAnchorView(this);
            popup.setModal(true);
            popup.setVerticalOffset(dp(1));
            popup.setInputMethodMode(ListPopupWindow.INPUT_METHOD_NOT_NEEDED);
            popup.setBackgroundDrawable(shape(MENU, 24, MENU_BORDER));
            popup.setListSelector(new ColorDrawable(color(MENU_SELECTED)));
            popup.setAdapter(new ArrayAdapter<String>(activity, android.R.layout.simple_spinner_dropdown_item, labels) {
                @Override public View getView(int position, View convertView, ViewGroup parent) {
                    CheckedTextView row = (CheckedTextView) super.getView(position, convertView, parent);
                    row.setCheckMarkDrawable((Drawable) null);
                    row.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
                    row.setPaddingRelative(dp(11), 0, dp(11), 0);
                    row.setTextSize(14);
                    row.setTextColor(color(INK));
                    row.setSingleLine(true);
                    row.setEllipsize(TextUtils.TruncateAt.END);
                    int height = Math.max(dp(50), Math.round(3.56f * row.getTextSize()));
                    row.setLayoutParams(new AbsListView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, height));
                    row.setBackgroundColor(position == selection ? color(MENU_SELECTED) : Color.TRANSPARENT);
                    return row;
                }
            });
            popup.setOnItemClickListener((list, row, position, id) -> {
                int previous = selection;
                setSelection(position);
                popup.dismiss();
                if (selectionChanged != null && selection != previous) selectionChanged.accept(selection);
            });
            popup.setOnDismissListener(() -> setActivated(false));
            setOnClickListener(view -> showMenu());
            setSelection(0);
        }

        private void showMenu() {
            setActivated(true);
            popup.setWidth(getWidth());
            popup.show();
            ListView list = popup.getListView();
            list.setBackground(shape(MENU, 24, MENU_BORDER));
            list.setClipToOutline(true);
            int inset = dp(1);
            list.setPadding(inset, inset, inset, inset);
            list.setDivider(new ColorDrawable(color(MENU_DIVIDER)));
            list.setDividerHeight(inset);
            list.setChoiceMode(ListView.CHOICE_MODE_SINGLE);
            popup.show();
            popup.setSelection(selection);
        }

        void setSelection(int position) {
            selection = position >= 0 && position < labels.length ? position : 0;
            setText(labels[selection]);
            setContentDescription(label + ", " + labels[selection]);
        }

        int getSelectedItemPosition() { return selection; }
        void setOnSelectionChanged(IntConsumer listener) { selectionChanged = listener; }
        void dismiss() { if (popup.isShowing()) popup.dismiss(); }

        @Override protected void onDetachedFromWindow() {
            dismiss();
            super.onDetachedFromWindow();
        }

        @Override public CharSequence getAccessibilityClassName() {
            return android.widget.Spinner.class.getName();
        }
    }

    private void styleDropdown(Button button) {
        StateListDrawable field = new StateListDrawable();
        field.addState(new int[] { android.R.attr.state_focused }, shape(FIELD, 9, ACCENT));
        field.addState(new int[] { android.R.attr.state_activated }, shape(FIELD, 9, ACCENT));
        field.addState(new int[0], shape(FIELD, 9, BORDER));
        Drawable arrow = activity.getDrawable(R.drawable.dropdown_arrow).mutate();
        arrow.setTintList(new ColorStateList(
                new int[][] { { -android.R.attr.state_enabled }, {} },
                new int[] { color(MUTED), color(ACCENT) }));
        LayerDrawable background = new LayerDrawable(new Drawable[] { field, arrow });
        background.setLayerGravity(1, Gravity.END | Gravity.CENTER_VERTICAL);
        background.setLayerInsetEnd(1, dp(11));
        button.setBackground(background);
        button.setPaddingRelative(dp(11), 0, dp(30), 0);
        button.setMinHeight(dp(48));
        button.setMinimumHeight(dp(48));
    }
    CheckBox check(String label,boolean checked){
        CheckBox check=new CheckBox(activity);
        check.setText(en(label));
        check.setTextSize(14);
        check.setTextColor(new ColorStateList(new int[][]{new int[]{-android.R.attr.state_enabled},new int[]{}},new int[]{color(MUTED),color(INK)}));
        check.setButtonTintList(new ColorStateList(new int[][]{
            new int[]{-android.R.attr.state_enabled},new int[]{android.R.attr.state_checked},new int[]{}},
            new int[]{dark?0xff665a71:0xffaaa1b5,dark?0xffa897b3:PRIMARY,color(MUTED)}));
        check.setChecked(checked);
        check.setMinHeight(dp(48));
        return check;
    }
    GradientDrawable shape(int lightColor,int radius,int border){
        GradientDrawable shape=new GradientDrawable();
        shape.setColor(color(lightColor));
        shape.setCornerRadius(dp(radius));
        if(border!=0)shape.setStroke(dp(1),color(border));
        return shape;
    }
    void back(LinearLayout page){back(page,"Вернуться в главное меню");}
    void back(LinearLayout page,String label){
        Button button=button(label,view->activity.finish());
        styleButton(button,false,true);
        add(page,button,0);
    }
    void openUrl(String url){
        try{activity.startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(url)));}
        catch(android.content.ActivityNotFoundException e){toast("Откройте ссылку в браузере");}
    }
    void link(LinearLayout page,String label,String url){
        add(page,button(label,view->openUrl(url)),8);
    }
    void copy(String label,String text){
        ClipboardManager clipboard=activity.getSystemService(ClipboardManager.class);
        if(clipboard!=null)clipboard.setPrimaryClip(ClipData.newPlainText(label,text));
    }
    void toast(String message){
        Toast.makeText(activity,en(message==null?"Не удалось выполнить действие":message),Toast.LENGTH_LONG).show();
    }
}
