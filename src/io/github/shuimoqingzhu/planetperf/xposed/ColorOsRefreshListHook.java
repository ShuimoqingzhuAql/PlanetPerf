package io.github.shuimoqingzhu.planetperf.xposed;

import android.os.Build;
import android.os.Bundle;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

final class ColorOsRefreshListHook {
    private static final String DISPLAY = "com.oplus.settings.feature.display.";
    private static final String EXCLUDED_APPS = "NotSupportOverrideList";
    private static final int ORDINARY_HIGH_MODE = 3;

    private ColorOsRefreshListHook() {}

    static void install(ClassLoader loader) {
        if (Build.VERSION.SDK_INT != 37) return;
        XC_MethodHook.Unhook rawHook = null;
        try {
            Class<?> preload = Class.forName(DISPLAY + "refreshhigh.ScreenRefreshRateAppPreLoad", false, loader);
            Class<?> utils = Class.forName(DISPLAY + "ScreenRefreshUtils", false, loader);
            Method buildList = preload.getDeclaredMethod("backCustomerAppList");
            Method readRates = utils.getDeclaredMethod("getRawAppOverrideRefreshRateListBundle");
            Field mode = preload.getDeclaredField("mCurrentMode");
            Field choiceHz = preload.getDeclaredField("mChoiceModeRate");
            if (buildList.getReturnType() != List.class || Modifier.isStatic(buildList.getModifiers())
                    || readRates.getReturnType() != Bundle.class || !Modifier.isStatic(readRates.getModifiers())
                    || mode.getType() != int.class || choiceHz.getType() != int.class) return;
            mode.setAccessible(true);
            choiceHz.setAccessible(true);

            // The raw getter also has callers outside the per-app list.
            ThreadLocal<Boolean> ordinaryList = new ThreadLocal<>();
            rawHook = XposedBridge.hookMethod(readRates, new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam param) {
                    if (ordinaryList.get() != Boolean.TRUE || param.getThrowable() != null) return;
                    Bundle original = (Bundle) param.getResult();
                    Bundle filtered = includeOfficialGame(original);
                    if (filtered != original) param.setResult(filtered);
                }
            });
            XposedBridge.hookMethod(buildList, new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam param) throws IllegalAccessException {
                    ordinaryList.set(mode.getInt(param.thisObject) == ORDINARY_HIGH_MODE
                            && choiceHz.getInt(param.thisObject) == 120);
                }

                @Override protected void afterHookedMethod(MethodHookParam param) {
                    ordinaryList.remove();
                }
            });
            XposedBridge.log("PlanetPerf: ColorOS Settings ordinary 120 Hz list hook active");
        } catch (Throwable t) {
            if (rawHook != null) rawHook.unhook();
            XposedBridge.log("PlanetPerf: ColorOS Settings list hook unavailable: " + t);
        }
    }

    static Bundle includeOfficialGame(Bundle original) {
        if (original == null) return null;
        ArrayList<String> excluded = original.getStringArrayList(EXCLUDED_APPS);
        if (excluded == null || !excluded.contains(PlanetHook.OFFICIAL_GAME)) return original;
        ArrayList<String> remaining = new ArrayList<>(excluded);
        remaining.removeAll(Collections.singleton(PlanetHook.OFFICIAL_GAME));
        Bundle result = new Bundle(original);
        result.putStringArrayList(EXCLUDED_APPS, remaining);
        return result;
    }
}
