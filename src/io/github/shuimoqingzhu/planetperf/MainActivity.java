package io.github.shuimoqingzhu.planetperf;

import android.animation.ValueAnimator;
import android.app.Dialog;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.Button;
import android.widget.GridLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;
import android.view.animation.DecelerateInterpolator;

import java.util.Locale;

public class MainActivity extends android.app.Activity {
    private static final String LAUNCHER_ALIAS =
            "io.github.shuimoqingzhu.planetperf.Launcher";

    private TextView tvFps;
    private TextView tvState;
    private TextView tvDetail;
    private TextView tvMeasure;
    private TextView tvResHint;
    private TextView tvScreen;
    private LinearLayout[] fpsChips;
    private TextView[] fpsNumbers;
    private TextView[] fpsUnits;
    private LinearLayout resBody;
    private MaterialSwitch resSwitch;
    private MaterialSwitch iconSwitch;
    private SeekBar resSeek;
    private TextView resPercent;
    private TextView resTarget;
    private ValueAnimator resAnimator;
    private int resScale = 100;
    private int resPresetW;
    private int resPresetH;
    private String resPresetName;
    private TextView[] resPresetChips;
    private TextView[] themeChips;

    private static boolean licenseShown;

    private int selectedFps = 120;
    private boolean busy;
    private boolean pendingMeasure;
    private boolean readingMeasure;
    private boolean syncing;
    private boolean syncedTarget;
    private boolean resLoaded;

    private final Handler main = new Handler(Looper.getMainLooper());

    @Override
    protected void attachBaseContext(Context base) {
        int mode = Prefs.theme(base);
        if (mode == 0) {
            super.attachBaseContext(base);
            return;
        }
        Configuration config = new Configuration(base.getResources().getConfiguration());
        config.uiMode = (config.uiMode & ~Configuration.UI_MODE_NIGHT_MASK)
                | (mode == 2 ? Configuration.UI_MODE_NIGHT_YES : Configuration.UI_MODE_NIGHT_NO);
        super.attachBaseContext(base.createConfigurationContext(config));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Ui.init(this);
        applyWindow();
        selectedFps = Prefs.fps(this);
        setContentView(buildContent());
        updateFpsChips();
        updateScreenInfo();
        tvMeasure.setText(lastMeasureLine());
        syncIconSwitch();
        pendingMeasure = savedInstanceState != null && savedInstanceState.getBoolean("pendingMeasure");
        if (!Prefs.licenseSuppressed(this) && !licenseShown) {
            licenseShown = true;
            showLicense();
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putBoolean("pendingMeasure", pendingMeasure);
    }

    private boolean alive() {
        return !isFinishing() && !isDestroyed();
    }

    @Override
    protected void onDestroy() {
        if (resAnimator != null) resAnimator.cancel();
        super.onDestroy();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (tvMeasure != null) tvMeasure.setText(lastMeasureLine());
        if (pendingMeasure) readPendingMeasurement();
        if (!busy) refreshStatus();
    }

    @Override
    public void onConfigurationChanged(android.content.res.Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        recreate();
    }

    private void applyWindow() {
        Window w = getWindow();
        w.setStatusBarColor(Ui.SURFACE);
        w.setNavigationBarColor(Ui.SURFACE);
        if (Build.VERSION.SDK_INT >= 23) {
            int flags = w.getDecorView().getSystemUiVisibility();
            flags = Ui.isDark()
                    ? (flags & ~(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
                    | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR))
                    : (flags | View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
                    | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
            w.getDecorView().setSystemUiVisibility(flags);
        }
    }

    private View buildContent() {
        LinearLayout root = Ui.column(this);
        root.setBackgroundColor(Ui.SURFACE);

        LinearLayout header = Ui.column(this);
        int hp = Ui.dp(this, 22);
        header.setPadding(hp, Ui.statusBarHeight(this) + Ui.dp(this, 14), hp, Ui.dp(this, 8));
        TextView overline = Ui.text(this, "PLANET PERF / RUNTIME PATCH", 11,
                Ui.PRIMARY, true);
        overline.setLetterSpacing(0.12f);
        header.addView(overline);
        TextView title = Ui.text(this, "星布谷地帧率工坊", 30, Ui.ON_SURFACE, true);
        title.setPadding(0, Ui.dp(this, 4), 0, 0);
        header.addView(title);
        TextView sub = Ui.text(this, "直接修改运行时内存，不改配置文件，Root 守护", 13,
                Ui.ON_SURFACE_VARIANT, false);
        sub.setPadding(0, Ui.dp(this, 3), 0, 0);
        header.addView(sub);

        ScrollView scroll = new ScrollView(this);
        scroll.setClipToPadding(false);
        LinearLayout content = Ui.column(this);
        content.addView(header);

        LinearLayout body = Ui.column(this);
        body.setPadding(Ui.dp(this, 16), Ui.dp(this, 6), Ui.dp(this, 16), Ui.dp(this, 48));
        body.addView(buildHero());
        Ui.add(body, buildFpsCard(), 14, this);
        Ui.add(body, buildActionsCard(), 14, this);
        Ui.add(body, buildResolutionCard(), 14, this);
        Ui.add(body, buildAppearanceCard(), 14, this);
        Ui.add(body, buildSettingsCard(), 14, this);
        Ui.add(body, buildHowCard(), 14, this);
        Ui.add(body, buildRiskCard(), 14, this);
        content.addView(body);

        scroll.addView(content);
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        return root;
    }

    private View buildHero() {
        LinearLayout card = Ui.column(this);
        card.setBackground(Ui.fill(this, Ui.PRIMARY_CONTAINER, 28));
        int p = Ui.dp(this, 24);
        card.setPadding(p, Ui.dp(this, 20), p, Ui.dp(this, 20));

        LinearLayout top = Ui.row(this);
        LinearLayout left = Ui.column(this);
        TextView label = Ui.text(this, "实时帧率", 13, Ui.ON_PRIMARY_CONTAINER, false);
        left.addView(label);
        LinearLayout numberRow = Ui.row(this);
        tvFps = Ui.text(this, "—", 52, Ui.ON_PRIMARY_CONTAINER, true);
        tvFps.setLetterSpacing(-0.03f);
        numberRow.addView(tvFps);
        TextView unit = Ui.text(this, " FPS", 14, Ui.ON_PRIMARY_CONTAINER, true);
        unit.setPadding(0, Ui.dp(this, 10), 0, 0);
        numberRow.addView(unit);
        left.addView(numberRow);
        top.addView(left, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        tvState = Ui.pill(this, "检测中", 0x33FFFFFF, Ui.ON_PRIMARY_CONTAINER);
        top.addView(tvState);
        card.addView(top);

        tvDetail = Ui.text(this, "正在检测游戏进程…", 13, Ui.ON_PRIMARY_CONTAINER, false);
        tvDetail.setAlpha(0.82f);
        tvDetail.setPadding(0, Ui.dp(this, 8), 0, 0);
        card.addView(tvDetail);
        return card;
    }

    private View buildFpsCard() {
        LinearLayout card = Ui.card(this);
        card.addView(Ui.text(this, "帧率", 20, Ui.ON_SURFACE, true));
        TextView sub = Ui.text(this, "选择后点下方「应用」；30 为游戏默认，不启动守护。",
                13, Ui.ON_SURFACE_VARIANT, false);
        sub.setPadding(0, Ui.dp(this, 4), 0, 0);
        card.addView(sub);

        GridLayout grid = new GridLayout(this);
        grid.setColumnCount(4);
        grid.setRowCount(2);
        grid.setPadding(0, Ui.dp(this, 12), 0, 0);
        fpsChips = new LinearLayout[PatchEngine.FPS.length];
        fpsNumbers = new TextView[PatchEngine.FPS.length];
        fpsUnits = new TextView[PatchEngine.FPS.length];
        for (int i = 0; i < PatchEngine.FPS.length; i++) addFpsChip(grid, i);
        card.addView(grid);

        tvScreen = Ui.text(this, "", 13, Ui.ON_SURFACE_VARIANT, false);
        tvScreen.setPadding(0, Ui.dp(this, 10), 0, 0);
        card.addView(tvScreen);
        return card;
    }

    private void addFpsChip(GridLayout grid, int index) {
        final int fps = PatchEngine.FPS[index];
        LinearLayout chip = Ui.column(this);
        chip.setGravity(Gravity.CENTER);
        chip.setClickable(true);
        chip.setFocusable(true);
        chip.setPadding(Ui.dp(this, 2), Ui.dp(this, 12),
                Ui.dp(this, 2), Ui.dp(this, 12));
        TextView n = Ui.text(this, String.valueOf(fps), 24, Ui.ON_SURFACE, true);
        n.setGravity(Gravity.CENTER);
        TextView u = Ui.text(this, "FPS", 11, Ui.ON_SURFACE_VARIANT, false);
        u.setGravity(Gravity.CENTER);
        u.setLetterSpacing(0.1f);
        chip.addView(n);
        chip.addView(u);
        chip.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                selectedFps = fps;
                Prefs.setFps(MainActivity.this, fps);
                updateFpsChips();
            }
        });
        GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
        lp.width = 0;
        lp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
        lp.columnSpec = GridLayout.spec(index % 4, 1f);
        lp.rowSpec = GridLayout.spec(index / 4);
        int gap = Ui.dp(this, 4);
        lp.setMargins(gap, gap, gap, gap);
        grid.addView(chip, lp);
        fpsChips[index] = chip;
        fpsNumbers[index] = n;
        fpsUnits[index] = u;
    }

    private View buildResolutionCard() {
        LinearLayout card = Ui.card(this);
        LinearLayout head = Ui.row(this);
        head.addView(Ui.text(this, "渲染分辨率", 20, Ui.ON_SURFACE, true),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        resSwitch = new MaterialSwitch(this);
        head.addView(resSwitch);
        card.addView(head);
        TextView desc = Ui.text(this,
                "进阶：直接改 Unity 渲染目标。关闭时使用游戏默认分辨率；开启后重启游戏生效。",
                13, Ui.ON_SURFACE_VARIANT, false);
        desc.setPadding(0, Ui.dp(this, 4), 0, 0);
        card.addView(desc);

        resBody = Ui.column(this);
        LinearLayout percentRow = Ui.row(this);
        percentRow.setPadding(0, Ui.dp(this, 12), 0, 0);
        resPercent = Ui.text(this, "100%", 34, Ui.ON_SURFACE, true);
        percentRow.addView(resPercent, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        resTarget = Ui.text(this, "", 13, Ui.ON_SURFACE_VARIANT, false);
        resTarget.setGravity(Gravity.END);
        percentRow.addView(resTarget);
        resBody.addView(percentRow);

        resSeek = new SeekBar(this);
        resSeek.setMax(175);
        resSeek.setProgress(75);
        resSeek.setProgressTintList(ColorStateList.valueOf(Ui.PRIMARY));
        resSeek.setThumbTintList(ColorStateList.valueOf(Ui.PRIMARY));
        resSeek.setProgressBackgroundTintList(ColorStateList.valueOf(Ui.OUTLINE_VARIANT));
        resSeek.setPadding(0, Ui.dp(this, 14), 0, Ui.dp(this, 6));
        resBody.addView(resSeek);

        LinearLayout scaleLabels = Ui.row(this);
        scaleLabels.addView(Ui.text(this, "25%", 11, Ui.ON_SURFACE_VARIANT, false),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView maxLabel = Ui.text(this, "200%", 11, Ui.ON_SURFACE_VARIANT, false);
        maxLabel.setGravity(Gravity.END);
        scaleLabels.addView(maxLabel);
        resBody.addView(scaleLabels);

        LinearLayout presets = Ui.row(this);
        presets.setPadding(0, Ui.dp(this, 10), 0, 0);
        resPresetChips = new TextView[4];
        addResolutionPreset(presets, 0, "1080P", 1920, 1080);
        addResolutionPreset(presets, 1, "1.5K", 2712, 1220);
        addResolutionPreset(presets, 2, "2K", 2560, 1440);
        addResolutionPreset(presets, 3, "4K", 3840, 2160);
        resBody.addView(presets);

        tvResHint = Ui.text(this, "", 12, Ui.ON_SURFACE_VARIANT, false);
        tvResHint.setPadding(0, Ui.dp(this, 10), 0, 0);
        resBody.addView(tvResHint);

        resSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                resScale = progress + 25;
                if (fromUser) {
                    resPresetW = 0;
                    resPresetH = 0;
                    resPresetName = null;
                }
                updateResolutionPreview();
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) { }
            @Override public void onStopTrackingTouch(SeekBar seekBar) { }
        });
        updateResolutionPreview();

        Button save = Ui.filled(this, "保存分辨率");
        save.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 54)));
        save.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { confirmSaveResolution(); }
        });
        Ui.add(resBody, save, 12, this);
        card.addView(resBody, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        resSwitch.setOnCheckedChangeListener(new MaterialSwitch.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(MaterialSwitch view, boolean checked) {
                if (syncing) return;
                if (checked) {
                    setResBodyVisible(true, true);
                    tvResHint.setText("记得点「保存分辨率」，重启游戏生效。");
                    return;
                }
                confirmDisableResolution();
            }
        });
        setResBodyVisible(false, false);
        return card;
    }

    private View buildActionsCard() {
        LinearLayout card = Ui.card(this);
        Button apply = Ui.filled(this, "应用帧率并启动守护");

        apply.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 54)));
        apply.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { confirmApply(); }
        });
        card.addView(apply);

        Button stop = Ui.outlined(this, "停止守护并恢复 30 帧");
        stop.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 52)));
        stop.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { confirmStop(); }
        });
        Ui.add(card, stop, 10, this);

        Button measure = Ui.outlined(this, "检测实际帧率");

        measure.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 52)));
        measure.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { confirmMeasure(); }
        });
        Ui.add(card, measure, 10, this);

        tvMeasure = Ui.text(this, "", 13, Ui.ON_SURFACE_VARIANT, false);
        tvMeasure.setPadding(Ui.dp(this, 2), Ui.dp(this, 10), Ui.dp(this, 2), 0);
        card.addView(tvMeasure);
        return card;
    }

    private View buildAppearanceCard() {
        LinearLayout card = Ui.card(this);
        card.addView(Ui.text(this, "外观", 20, Ui.ON_SURFACE, true));
        TextView sub = Ui.text(this, "选择浅色、深色，或跟随系统。",
                13, Ui.ON_SURFACE_VARIANT, false);
        sub.setPadding(0, Ui.dp(this, 4), 0, Ui.dp(this, 12));
        card.addView(sub);

        String[] labels = {"跟随系统", "浅色", "深色"};
        themeChips = new TextView[3];
        LinearLayout row = Ui.row(this);
        for (int i = 0; i < labels.length; i++) {
            final int mode = i;
            TextView chip = Ui.text(this, labels[i], 13, Ui.ON_SURFACE_VARIANT, true);
            chip.setGravity(Gravity.CENTER);
            chip.setPadding(0, Ui.dp(this, 11), 0, Ui.dp(this, 11));
            chip.setClickable(true);
            chip.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    if (Prefs.theme(MainActivity.this) == mode) return;
                    Prefs.setTheme(MainActivity.this, mode);
                    recreate();
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lp.rightMargin = Ui.dp(this, i == labels.length - 1 ? 0 : 6);
            row.addView(chip, lp);
            themeChips[i] = chip;
        }
        card.addView(row);
        updateThemeChips();
        return card;
    }

    private void updateThemeChips() {
        if (themeChips == null) return;
        int mode = Prefs.theme(this);
        for (int i = 0; i < themeChips.length; i++) {
            boolean on = i == mode;
            themeChips[i].setTextColor(on ? Ui.ON_PRIMARY_CONTAINER : Ui.ON_SURFACE_VARIANT);
            themeChips[i].setBackground(Ui.ripple(this, on
                    ? Ui.fill(this, Ui.PRIMARY_CONTAINER, 14)
                    : Ui.stroke(this, Ui.OUTLINE_VARIANT, 14, 1)));
        }
    }

    private View buildSettingsCard() {
        LinearLayout card = Ui.card(this);
        LinearLayout row = Ui.row(this);
        LinearLayout left = Ui.column(this);
        TextView title = Ui.text(this, "隐藏桌面图标", 20, Ui.ON_SURFACE, true);
        left.addView(title);
        TextView sub = Ui.text(this,
                "隐藏后从模块管理器 / LSPosed 或 adb 打开；没有管理器请勿隐藏。",
                13, Ui.ON_SURFACE_VARIANT, false);
        sub.setPadding(0, Ui.dp(this, 4), 0, 0);
        left.addView(sub);
        row.addView(left, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        iconSwitch = new MaterialSwitch(this);
        row.addView(iconSwitch);
        card.addView(row);

        iconSwitch.setOnCheckedChangeListener(new MaterialSwitch.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(MaterialSwitch view, boolean checked) {
                if (syncing) return;
                if (checked) confirmHideIcon();
                else setHideIcon(false);
            }
        });
        return card;
    }

    private View buildHowCard() {
        LinearLayout card = Ui.card(this);
        card.addView(Ui.text(this, "工作方式", 20, Ui.ON_SURFACE, true));
        TextView t = Ui.text(this,
                "读取游戏进程里 libunity.so 的基址，直接修改帧率整数；守护进程每秒检查一次，"
                        + "游戏重启后会重新写入。不改 playerprefs，不用 chattr，也不会被游戏保存时覆盖。\n\n"
                        + "帧率提供 30 / 60 / 90 / 120 / 144 / 165 / 185。"
                        + "超过屏幕刷新率的目标可以写入，但实际显示可能受屏幕限制。",
                14, Ui.ON_SURFACE_VARIANT, false);
        t.setPadding(0, Ui.dp(this, 8), 0, 0);
        card.addView(t);
        return card;
    }

    private View buildRiskCard() {
        LinearLayout card = Ui.card(this);
        card.addView(Ui.text(this, "风险提示", 20, Ui.ON_SURFACE, true));
        TextView t = Ui.text(this,
                "修改游戏进程内存可能违反用户协议、触发反作弊，存在账号受限或封禁风险；"
                        + "部分机型有云控限制。仅供学习研究，风险自负。",
                14, Ui.ON_SURFACE_VARIANT, false);
        t.setPadding(0, Ui.dp(this, 8), 0, 0);
        card.addView(t);
        Button more = Ui.outlined(this, "查看完整风险告知");

        more.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 50)));
        more.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showRisk(); }
        });
        Ui.add(card, more, 14, this);
        return card;
    }

    private int[] baseResolution() {
        android.graphics.Point p = new android.graphics.Point();
        getWindowManager().getDefaultDisplay().getRealSize(p);
        int w = Math.max(p.x, p.y);
        int h = Math.min(p.x, p.y);
        if (w <= 0 || h <= 0) {
            android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
            w = Math.max(dm.widthPixels, dm.heightPixels);
            h = Math.min(dm.widthPixels, dm.heightPixels);
        }
        return new int[]{w, h};
    }

    private void addResolutionPreset(LinearLayout row, int index, final String name,
                                     final int w, final int h) {
        final TextView chip = Ui.text(this, name, 13, Ui.ON_SURFACE_VARIANT, true);
        chip.setGravity(Gravity.CENTER);
        chip.setPadding(0, Ui.dp(this, 10), 0, Ui.dp(this, 10));
        chip.setBackground(Ui.ripple(this, Ui.stroke(this, Ui.OUTLINE_VARIANT, 14, 1)));
        chip.setClickable(true);
        chip.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                resPresetW = w;
                resPresetH = h;
                resPresetName = name;
                syncSliderToPreset(w, h);
                updateResolutionPreview();
            }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.rightMargin = Ui.dp(this, index == 3 ? 0 : 6);
        row.addView(chip, lp);
        resPresetChips[index] = chip;
    }

    private void syncSliderToPreset(int w, int h) {
        int[] base = baseResolution();
        int p = Math.round(h * 100f / base[1]);
        p = Math.max(25, Math.min(200, p));
        resScale = p;
        if (resSeek != null) resSeek.setProgress(p - 25);
    }

    private void updateResolutionPreview() {
        int[] base = baseResolution();
        int w;
        int h;
        if (resPresetW > 0) {
            w = resPresetW;
            h = resPresetH;
            if (resPercent != null) resPercent.setText(resPresetName);
        } else {
            w = Math.round(base[0] * resScale / 100f);
            h = Math.round(base[1] * resScale / 100f);
            if (resPercent != null) resPercent.setText(resScale + "%");
        }
        if (resTarget != null) {
            resTarget.setText(w + " × " + h
                    + (resPresetW > 0 ? "，滑条 " + resScale + "%" : ""));
        }
        if (resPresetChips != null) {
            for (int i = 0; i < resPresetChips.length; i++) {
                TextView chip = resPresetChips[i];
                boolean on = resPresetName != null && resPresetName.contentEquals(chip.getText());
                chip.setTextColor(on ? Ui.ON_PRIMARY_CONTAINER : Ui.ON_SURFACE_VARIANT);
                chip.setBackground(Ui.ripple(this, on
                        ? Ui.fill(this, Ui.PRIMARY_CONTAINER, 14)
                        : Ui.stroke(this, Ui.OUTLINE_VARIANT, 14, 1)));
            }
        }
    }

    private void setResBodyVisible(final boolean visible, boolean animate) {
        if (resBody == null) return;
        if (resAnimator != null) resAnimator.cancel();
        final LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) resBody.getLayoutParams();
        if (!animate) {
            lp.height = visible ? ViewGroup.LayoutParams.WRAP_CONTENT : 0;
            resBody.setLayoutParams(lp);
            resBody.setVisibility(visible ? View.VISIBLE : View.GONE);
            resBody.setAlpha(1f);
            return;
        }
        if (visible) {
            resBody.setVisibility(View.VISIBLE);
            resBody.setAlpha(0f);
            int width = resBody.getWidth();
            if (width <= 0) {
                width = getResources().getDisplayMetrics().widthPixels - Ui.dp(this, 72);
            }
            resBody.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            final int target = resBody.getMeasuredHeight();
            lp.height = 0;
            resBody.setLayoutParams(lp);
            resAnimator = ValueAnimator.ofInt(0, target);
            resAnimator.setDuration(240);
            resAnimator.setInterpolator(new DecelerateInterpolator());
            resAnimator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                @Override public void onAnimationUpdate(ValueAnimator a) {
                    lp.height = (Integer) a.getAnimatedValue();
                    resBody.setLayoutParams(lp);
                    resBody.setAlpha(a.getAnimatedFraction());
                }
            });
            resAnimator.addListener(new android.animation.AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(android.animation.Animator animation) {
                    lp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
                    resBody.setLayoutParams(lp);
                    resBody.setAlpha(1f);
                }
            });
            resAnimator.start();
        } else {
            final int start = resBody.getHeight();
            resAnimator = ValueAnimator.ofInt(start, 0);
            resAnimator.setDuration(220);
            resAnimator.setInterpolator(new DecelerateInterpolator());
            resAnimator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                @Override public void onAnimationUpdate(ValueAnimator a) {
                    lp.height = (Integer) a.getAnimatedValue();
                    resBody.setLayoutParams(lp);
                    resBody.setAlpha(1f - a.getAnimatedFraction());
                }
            });
            resAnimator.addListener(new android.animation.AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(android.animation.Animator animation) {
                    resBody.setVisibility(View.GONE);
                    lp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
                    resBody.setLayoutParams(lp);
                    resBody.setAlpha(1f);
                }
            });
            resAnimator.start();
        }
    }

    private void updateFpsChips() {
        if (fpsChips != null) {
            for (int i = 0; i < fpsChips.length; i++) {
                boolean on = PatchEngine.FPS[i] == selectedFps;
                LinearLayout chip = fpsChips[i];
                chip.setBackground(Ui.ripple(this, on
                        ? Ui.fill(this, Ui.PRIMARY_CONTAINER, 20)
                        : Ui.stroke(this, Ui.OUTLINE_VARIANT, 20, 1)));
                fpsNumbers[i].setTextColor(on ? Ui.ON_PRIMARY_CONTAINER : Ui.ON_SURFACE);
                fpsUnits[i].setTextColor(on ? Ui.ON_PRIMARY_CONTAINER : Ui.ON_SURFACE_VARIANT);
                fpsNumbers[i].setTypeface(null, on ? Typeface.BOLD : Typeface.NORMAL);
            }
        }
        if (tvScreen != null) updateScreenInfo();
    }

    private void updateScreenInfo() {
        int max = PatchEngine.maxDisplayRate(this);
        StringBuilder sb = new StringBuilder();
        sb.append("本机屏幕：").append(PatchEngine.ratesString(this))
                .append("，当前 ").append(PatchEngine.currentRate(this)).append(" Hz");
        if (max > 0 && selectedFps > max) {
            sb.append("\n注意：目标 ").append(selectedFps)
                    .append(" 帧高于屏幕最高 ").append(max)
                    .append(" Hz，可能只能按 ").append(max)
                    .append(" Hz 显示，或出现帧 pacing 不均。");
            tvScreen.setTextColor(Ui.ERROR);
        } else {
            sb.append("\n目标在屏幕支持范围内。");
            tvScreen.setTextColor(Ui.ON_SURFACE_VARIANT);
        }
        tvScreen.setText(sb.toString());
    }

    private void refreshStatus() {
        if (busy) return;
        new Thread(new Runnable() {
            @Override public void run() {
                final PatchEngine.Status s = PatchEngine.status(MainActivity.this);
                main.post(new Runnable() {
                    @Override public void run() { if (alive()) renderStatus(s); }
                });
            }
        }, "planetperf-status").start();
    }

    private void renderStatus(PatchEngine.Status s) {
        if (!s.root) {
            tvFps.setText("--");
            tvState.setText("状态读取失败");
            tvDetail.setText(s.error.isEmpty() ? "请检查 Root 授权" : s.error);
            return;
        }
        if (s.game && s.fpsValue > 0) tvFps.setText(String.valueOf(s.fpsValue));
        else tvFps.setText("--");

        if (s.watchdog && s.game) {
            tvState.setText("守护中");
        } else if (s.watchdog) {
            tvState.setText("未启动");
        } else if (s.game) {
            tvState.setText("未守护");
        } else {
            tvState.setText("未启动");
        }

        String target = s.target > 0 ? (s.target + " FPS") : "关闭";
        if (s.game) {
            tvDetail.setText("PID " + s.pid + "，目标 " + target);
        } else {
            tvDetail.setText("游戏未运行，目标 " + target + "，启动后自动应用");
        }

        if ("unsupported".equals(s.compatibility)) {
            tvDetail.setText("无法确定 libunity.so 基址，已跳过写入。");
        } else if ("waiting".equals(s.compatibility)) {
            tvDetail.setText("等待游戏加载 libunity.so。");
        }

        if (!syncedTarget && s.target >= 60) {
            selectedFps = s.target;
            syncedTarget = true;
            Prefs.setFps(this, selectedFps);
            updateFpsChips();
        }

        if (!resLoaded) {
            resLoaded = true;
            syncing = true;
            if (s.resOn && s.resW > 0 && s.resH > 0) {
                if (s.resW == 1920 && s.resH == 1080) {
                    resPresetW = 1920; resPresetH = 1080; resPresetName = "1080P";
                    syncSliderToPreset(1920, 1080);
                } else if (s.resW == 2712 && s.resH == 1220) {
                    resPresetW = 2712; resPresetH = 1220; resPresetName = "1.5K";
                    syncSliderToPreset(2712, 1220);
                } else if (s.resW == 2560 && s.resH == 1440) {
                    resPresetW = 2560; resPresetH = 1440; resPresetName = "2K";
                    syncSliderToPreset(2560, 1440);
                } else if (s.resW == 3840 && s.resH == 2160) {
                    resPresetW = 3840; resPresetH = 2160; resPresetName = "4K";
                    syncSliderToPreset(3840, 2160);
                } else {
                    resPresetW = 0; resPresetH = 0; resPresetName = null;
                    int[] base = baseResolution();
                    int baseMin = Math.min(base[0], base[1]);
                    int p = Math.round(Math.min(s.resW, s.resH) * 100f / baseMin);
                    resScale = Math.max(25, Math.min(200, p));
                    resSeek.setProgress(resScale - 25);
                }
                updateResolutionPreview();
            }
            resSwitch.setChecked(s.resOn);
            setResBodyVisible(s.resOn, false);
            syncing = false;
            updateResHint(s);
        }
    }

    private void updateResHint(PatchEngine.Status s) {
        if (s.resOn && s.resW > 0 && s.resH > 0) {
            tvResHint.setText("当前：" + s.resW + " × " + s.resH + "（重启游戏生效）");
        } else {
            tvResHint.setText("当前：关闭（使用游戏默认分辨率）");
        }
    }

    private void confirmApply() {
        if (busy) return;
        if (selectedFps == 30) {
            confirmStop();
            return;
        }
        int max = PatchEngine.maxDisplayRate(this);
        if (max > 0 && selectedFps > max && !Prefs.unsupportedSuppressed(this)) {
            showUnsupportedWarning(max);
            return;
        }
        String msg = "目标：" + selectedFps + " FPS\n\n"
                + "会直接修改游戏进程内的帧率整数，游戏运行时立即生效。"
                + "守护进程会持续检查，游戏重启后自动重新写入。\n\n"
                + "不修改配置文件，也不加 chattr。";
        new MaterialDialog.Builder(this)
                .title("应用 " + selectedFps + " 帧")
                .message(msg)
                .negative("取消", null)
                .positive("确认", new Runnable() {
                    @Override public void run() { doApply(); }
                })
                .build().show();
    }

    private void showUnsupportedWarning(int max) {
        String msg = "目标：" + selectedFps + " FPS\n"
                + "本机屏幕最高：" + max + " Hz\n\n"
                + "屏幕刷新率低于目标帧率时，游戏即使按 " + selectedFps
                + " 帧渲染，屏幕也可能只能显示 " + max
                + " Hz，并出现帧 pacing 不均。\n\n"
                + "部分游戏版本只识别 30 / 60 / 90 / 120，"
                + "写入 144 / 165 / 185 后可能回落到 30 帧。\n\n"
                + "可以继续写入，但实际显示效果取决于屏幕、系统与游戏版本。";
        new MaterialDialog.Builder(this)
                .title("屏幕不支持该帧率")
                .message(msg)
                .left("不再提醒", new Runnable() {
                    @Override public void run() {
                        Prefs.setUnsupportedSuppressed(MainActivity.this, true);
                        doApply();
                    }
                })
                .negative("取消", null)
                .positive("确认", new Runnable() {
                    @Override public void run() { doApply(); }
                })
                .build().show();
    }

    private void doApply() {
        final int fps = selectedFps;
        final MaterialDialog progress = progress("正在应用", "写入游戏内存…");
        busy = true;
        new Thread(new Runnable() {
            @Override public void run() {
                final PatchEngine.Result r = PatchEngine.apply(MainActivity.this, fps);
                main.post(new Runnable() {
                    @Override public void run() {
                        busy = false;
                        progress.dismiss();
                        if (!alive()) return;
                        refreshStatus();
                        if (r.ok) {
                            showLaunchGameDialog("已应用", r.message + "\n\n"
                                    + "进入游戏世界后可以点「检测实际帧率」确认。");
                        } else {
                            new MaterialDialog.Builder(MainActivity.this)
                                    .title("未写入")
                                    .message(r.message)
                                    .positive("确认", null)
                                    .build().show();
                        }
                    }
                });
            }
        }, "planetperf-apply").start();
    }

    private void showLaunchGameDialog(String title, String message) {
        new MaterialDialog.Builder(this)
                .title(title)
                .message(message + "\n\n是否现在启动游戏？")
                .negative("稍后", null)
                .positive("启动游戏", new Runnable() {
                    @Override public void run() { launchGame(); }
                })
                .build().show();
    }

    private void confirmStop() {
        if (busy) return;
        new MaterialDialog.Builder(this)
                .title("停止并恢复 30 帧")
                .message("会停止守护进程，把游戏内存里的帧率写回 30 FPS，"
                        + "同时清除帧率和分辨率配置。重启游戏后将使用默认分辨率。")
                .negative("取消", null)
                .positive("确认", new Runnable() {
                    @Override public void run() { doStop(); }
                })
                .build().show();
    }

    private void doStop() {
        final MaterialDialog progress = progress("正在停止", "写回 30 帧并结束守护…");
        busy = true;
        new Thread(new Runnable() {
            @Override public void run() {
                final PatchEngine.Result r = PatchEngine.stopAndRestore(MainActivity.this);
                main.post(new Runnable() {
                    @Override public void run() {
                        busy = false;
                        progress.dismiss();
                        if (!alive()) return;
                        if (r.ok) {
                            selectedFps = 30;
                            Prefs.setFps(MainActivity.this, 30);
                            updateFpsChips();
                        }
                        resLoaded = false;
                        syncedTarget = false;
                        refreshStatus();
                        new MaterialDialog.Builder(MainActivity.this)
                                .title(r.ok ? "已恢复" : "恢复失败")
                                .message(r.message)
                                .positive("确认", null)
                                .build().show();
                    }
                });
            }
        }, "planetperf-stop").start();
    }

    private void confirmSaveResolution() {
        if (busy) return;
        int[] base = baseResolution();
        final int w;
        final int h;
        if (resPresetW > 0) {
            w = resPresetW;
            h = resPresetH;
        } else {
            w = Math.round(base[0] * resScale / 100f);
            h = Math.round(base[1] * resScale / 100f);
        }
        final boolean on = resSwitch.isChecked();
        String msg = "目标分辨率：" + w + " × " + h + "\n\n"
                + (on
                    ? "保存后需要完全退出游戏再重新启动，渲染分辨率才会生效。"
                    : "将关闭自定义分辨率，恢复游戏默认渲染。");
        new MaterialDialog.Builder(this)
                .title("保存渲染分辨率")
                .message(msg)
                .negative("取消", null)
                .positive("确认", new Runnable() {
                    @Override public void run() { doSaveResolution(w, h, on); }
                })
                .build().show();
    }

    private void confirmDisableResolution() {
        if (busy) {
            syncing = true;
            resSwitch.setChecked(true);
            syncing = false;
            return;
        }
        new MaterialDialog.Builder(this)
                .title("关闭渲染分辨率")
                .message("会关闭自定义渲染分辨率，并删除已保存的分辨率参数。\n\n"
                        + "确定关闭吗？")
                .negative("取消", new Runnable() {
                    @Override public void run() {
                        syncing = true;
                        resSwitch.setChecked(true);
                        syncing = false;
                    }
                })
                .positive("确认", new Runnable() {
                    @Override public void run() { doDisableResolution(); }
                })
                .build().show();
    }

    private void doDisableResolution() {
        final MaterialDialog progress = progress("正在关闭", "清除渲染分辨率参数…");
        busy = true;
        new Thread(new Runnable() {
            @Override public void run() {
                final PatchEngine.Result r = PatchEngine.clearResolution(MainActivity.this);
                main.post(new Runnable() {
                    @Override public void run() {
                        busy = false;
                        progress.dismiss();
                        if (!alive()) return;
                        if (r.ok) {
                            resLoaded = true;
                            resPresetW = 0;
                            resPresetH = 0;
                            resPresetName = null;
                            resScale = 100;
                            if (resSeek != null) resSeek.setProgress(75);
                            updateResolutionPreview();
                            setResBodyVisible(false, true);
                            refreshStatus();
                            showLaunchGameDialog("已关闭分辨率",
                                    "自定义渲染分辨率已关闭，保存的分辨率参数已删除。");
                        } else {
                            syncing = true;
                            resSwitch.setChecked(true);
                            syncing = false;
                            new MaterialDialog.Builder(MainActivity.this)
                                    .title("关闭失败")
                                    .message(r.message)
                                    .positive("确认", null)
                                    .build().show();
                        }
                    }
                });
            }
        }, "planetperf-res-off").start();
    }

    private void doSaveResolution(final int w, final int h, final boolean on) {
        final MaterialDialog progress = progress("正在保存", "写入渲染分辨率配置…");
        busy = true;
        new Thread(new Runnable() {
            @Override public void run() {
                final PatchEngine.Result r = PatchEngine.saveResolution(
                        MainActivity.this, w, h, on);
                main.post(new Runnable() {
                    @Override public void run() {
                        busy = false;
                        progress.dismiss();
                        if (!alive()) return;
                        if (r.ok) {
                            resLoaded = true;
                            showLaunchGameDialog("分辨率已保存",
                                    r.message + "\n\n需要完全退出游戏后重新启动才会生效。");
                        } else {
                            new MaterialDialog.Builder(MainActivity.this)
                                    .title("保存失败")
                                    .message(r.message)
                                    .positive("确认", null)
                                    .build().show();
                        }
                    }
                });
            }
        }, "planetperf-res").start();
    }

    private void confirmMeasure() {
        if (busy) return;
        if (pendingMeasure) {
            readPendingMeasurement();
            return;
        }
        new MaterialDialog.Builder(this)
                .title("检测实际帧率")
                .message("请先进入游戏世界，再回到本页点「开始检测」。\n\n"
                        + "工具会自动切回游戏，等约 5 秒后读取 6 秒 SurfaceFlinger 帧统计。"
                        + "结果会在回到本页时显示。")
                .negative("取消", null)
                .positive("确认", new Runnable() {
                    @Override public void run() { doMeasure(); }
                })
                .build().show();
    }

    private void doMeasure() {
        if (busy || pendingMeasure) return;
        busy = true;
        final MaterialDialog progress = progress("准备检测", "正在请求 Root 授权…");
        final Context app = getApplicationContext();
        new Thread(new Runnable() {
            @Override public void run() {
                final boolean started = PatchEngine.startMeasure(app);
                main.post(new Runnable() {
                    @Override public void run() {
                        busy = false;
                        progress.dismiss();
                        if (!alive()) return;
                        if (!started) {
                            toast("启动检测失败，请检查 Root 授权");
                            return;
                        }
                        pendingMeasure = true;
                        toast("检测已开始，正在切回游戏；约 12 秒后回到本页");
                        launchGame();
                    }
                });
            }
        }, "planetperf-start-measure").start();
    }

    private void readPendingMeasurement() {
        if (readingMeasure) return;
        readingMeasure = true;
        new Thread(new Runnable() {
            @Override public void run() {
                final PatchEngine.Measurement m = PatchEngine.readMeasurement(MainActivity.this);
                main.post(new Runnable() {
                    @Override public void run() {
                        if (!alive()) return;
                        readingMeasure = false;
                        if (!m.ok) {
                            if ("检测还没完成，请再等几秒后回到本页".equals(m.error)) {
                                toast(m.error);
                            } else {
                                pendingMeasure = false;
                                toast("检测失败：" + m.error);
                            }
                            return;
                        }
                        pendingMeasure = false;
                        String line = String.format(Locale.US,
                                "实测：%.1f FPS（%d 帧 / 6 秒），目标 %d 帧",
                                m.fps, m.frames, selectedFps);
                        String detail = line;
                        if (m.fps < selectedFps - 5) {
                            if (m.fps >= 45) {
                                detail += "\n\n实测已明显高于默认 30 帧，补丁大概率已生效；"
                                        + "刚切回游戏或加载阶段会拉低 6 秒平均值。";
                            } else {
                                detail += "\n\n实际帧率仍接近 30。可能原因：\n"
                                        + "守护进程未运行或被系统冻结；\n"
                                        + "统计窗口内游戏还在加载；\n"
                                        + "画面负载过高，GPU 跑不满目标；\n"
                                        + "部分机型有云控限制，只有白名单里的游戏才能跑高刷。";
                            }
                        } else {
                            detail += "\n\n实测已达到目标附近，补丁生效。";
                        }
                        Prefs.setLastMeasure(MainActivity.this, detail);
                        tvMeasure.setText(detail);
                        new MaterialDialog.Builder(MainActivity.this)
                                .title("实际帧率")
                                .message(detail)
                                .positive("确认", null)
                                .build().show();
                    }
                });
            }
        }, "planetperf-read-measure").start();
    }

    private void confirmHideIcon() {
        if (Prefs.hideHintSuppressed(this)) {
            setHideIcon(true);
            return;
        }
        String msg = "隐藏后桌面不再显示本应用图标。\n\n";
        if (managerInstalled()) {
            msg += "重新打开：模块管理器 / LSPosed → 模块 → 星布谷地帧率工坊 → 右下角打开按钮。";
        } else {
            msg += "当前没有检测到模块管理器。隐藏后只能通过 adb 打开，强烈建议不要隐藏。";
        }
        new MaterialDialog.Builder(this)
                .title("隐藏桌面图标")
                .message(msg)
                .left("不再提示", new Runnable() {
                    @Override public void run() {
                        Prefs.setHideHintSuppressed(MainActivity.this, true);
                        setHideIcon(true);
                    }
                })
                .negative("取消", new Runnable() {
                    @Override public void run() {
                        syncing = true;
                        iconSwitch.setChecked(false, true);
                        syncing = false;
                    }
                })
                .positive("确认", new Runnable() {
                    @Override public void run() { setHideIcon(true); }
                })
                .build().show();
    }

    private void setHideIcon(boolean hide) {
        try {
            getPackageManager().setComponentEnabledSetting(
                    new ComponentName(getPackageName(), LAUNCHER_ALIAS),
                    hide ? PackageManager.COMPONENT_ENABLED_STATE_DISABLED
                            : PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                    PackageManager.DONT_KILL_APP);
            Prefs.setHideIcon(this, hide);
            syncing = true;
            iconSwitch.setChecked(hide, true);
            syncing = false;
            toast(hide ? "已隐藏桌面图标" : "已恢复桌面图标");
        } catch (Throwable t) {
            toast("操作失败：" + t);
        }
    }

    private void syncIconSwitch() {
        boolean hidden = !aliasEnabled();
        Prefs.setHideIcon(this, hidden);
        syncing = true;
        iconSwitch.setChecked(hidden, false);
        syncing = false;
    }

    private boolean aliasEnabled() {
        try {
            int state = getPackageManager().getComponentEnabledSetting(
                    new ComponentName(getPackageName(), LAUNCHER_ALIAS));
            return state != PackageManager.COMPONENT_ENABLED_STATE_DISABLED;
        } catch (Throwable t) {
            return true;
        }
    }

    private void showLicense() {
        final MaterialDialog dialog = new MaterialDialog.Builder(this)
                .title("同意与许可")
                .message(riskText())
                .left("不再提示", new Runnable() {
                    @Override public void run() { Prefs.setLicenseSuppressed(MainActivity.this, true); }
                })
                .negative("取消", new Runnable() {
                    @Override public void run() { finishAffinity(); }
                })
                .positive("确认", null)
                .cancelable(false)
                .cancelOnTouchOutside(false)
                .build();
        dialog.show();
        dialog.setPositiveEnabled(false);
        dialog.setPositiveText("确认 (2s)");
        main.postDelayed(new Runnable() {
            @Override public void run() {
                if (dialog.isShowing()) dialog.setPositiveText("确认 (1s)");
            }
        }, 750);
        main.postDelayed(new Runnable() {
            @Override public void run() {
                if (dialog.isShowing()) {
                    dialog.setPositiveText("确认");
                    dialog.setPositiveEnabled(true);
                }
            }
        }, 1500);
    }

    private String riskText() {
        return "运行要求：本工具必须依赖 Root（KernelSU / Magisk / APatch）；"
                + "仅安装 LSPosed 无法完成内存写入。\n\n"
                + "1. 修改游戏进程内存可能违反用户协议，可能触发反作弊，存在账号受限或封禁风险。\n\n"
                + "2. 本工具只改运行时内存，不改游戏安装包、账号数据或配置文件。\n\n"
                + "3. 部分机型有云控限制，只有白名单里的游戏才能跑高刷。\n\n"
                + "4. 隐藏桌面图标后，请从模块管理器 / LSPosed 打开本应用。\n\n"
                + "仅供学习研究，风险自负。";
    }

    private void showRisk() {
        new MaterialDialog.Builder(this)
                .title("完整风险告知")
                .message(riskText())
                .left("不再提示", new Runnable() {
                    @Override public void run() { Prefs.setLicenseSuppressed(MainActivity.this, true); }
                })
                .positive("确认", null)
                .build().show();
    }

    private MaterialDialog progress(String title, String msg) {
        ProgressBar bar = new ProgressBar(this);
        bar.setIndeterminate(true);
        bar.setIndeterminateTintList(ColorStateList.valueOf(Ui.PRIMARY));
        LinearLayout box = Ui.column(this);
        box.addView(bar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(this, 36)));
        MaterialDialog d = new MaterialDialog.Builder(this)
                .title(title)
                .message(msg)
                .custom(box)
                .cancelable(false)
                .cancelOnTouchOutside(false)
                .build();
        d.show();
        return d;
    }

    private void launchGame() {
        try {
            String pkg = PatchEngine.gamePackage(this);
            Intent intent = getPackageManager().getLaunchIntentForPackage(pkg);
            if (intent == null) {
                for (String candidate : PatchEngine.PKGS) {
                    intent = getPackageManager().getLaunchIntentForPackage(candidate);
                    if (intent != null) {
                        pkg = candidate;
                        break;
                    }
                }
            }
            if (intent == null) {
                intent = new Intent();
                intent.setComponent(new ComponentName(pkg,
                        "com.mihoyo.combosdk.ComboSDKActivity"));
            }
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(intent);
        } catch (Throwable t) {
            toast("启动失败：" + t);
        }
    }

    private boolean managerInstalled() {
        String[] pkgs = {"org.lsposed.manager", "com.sukisu.nova", "com.sukisu.ultra"};
        for (String pkg : pkgs) {
            try {
                getPackageManager().getPackageInfo(pkg, 0);
                return true;
            } catch (Exception ignored) {}
        }
        return false;
    }

    private String lastMeasureLine() {
        String s = Prefs.lastMeasure(this);
        if (TextUtils.isEmpty(s) || s.contains("•") || s.contains("·") || s.contains("偏移")) {
            return "尚未检测实际帧率。";
        }
        return s;
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_LONG).show();
    }
}
