package io.github.shuimoqingzhu.planetperf;

import android.content.Context;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/** Runtime libunity memory patch engine, based on the working planet_120fps v2.3 logic. */
final class PatchEngine {
    static final String PKG = "com.miHoYo.Planet";
    static final String PKG_BILI = "com.miHoYo.Planet.bilibili";
    static final String PKG_BILI_ALT = "com.miHoYo.Planet.bili";
    static final String PKG_GLOBAL = "com.HoYoverse.Planet";
    static final String PKG_GLOBAL_GG = "gg.com.HoYoverse.Planet";
    static final String[] PKGS = {PKG, PKG_BILI, PKG_BILI_ALT, PKG_GLOBAL, PKG_GLOBAL_GG};
    static final String BASE = "/data/adb/PlanetPerf";
    private static String lastGamePkg;
    static final int[] FPS = {30, 60, 90, 120, 144, 165, 185};
    private static final String WATCHDOG = "sh " + BASE + "/watchdog.sh ";

    private PatchEngine() {}

    static final class Status {
        boolean root;
        boolean game;
        boolean watchdog;
        String compatibility = "";
        int pid;
        int fpsValue = -1;
        int target = -1;
        int resW;
        int resH;
        boolean resOn;
        String gamePkg = "";
        String raw = "";
        String error = "";
        List<Integer> displayRates = new ArrayList<>();
    }

    static final class Result {
        boolean ok;
        String message = "";
    }

    static synchronized Status status(Context c) {
        Status s = new Status();
        s.displayRates = displayRates(c);

        RootShell.Result deploy = deploy(c);
        if (!deploy.ok()) {
            s.error = detail(deploy);
            return s;
        }
        RootShell.Result r = RootShell.run(c, "status",
                "BASE=" + BASE + "\nsh \"$BASE/watchdog.sh\" --status\n", 20);
        s.raw = deploy.output + "\n" + r.output;
        if (r.timedOut) {
            s.error = "Root 授权超时";
            return s;
        }
        s.root = r.output.contains("ROOT=0");
        s.watchdog = r.output.contains("WATCHDOG=1");
        s.game = r.output.contains("GAME=1");
        s.gamePkg = between(r.output, "GAME_PKG=", "\n").trim();
        if (s.game && !s.gamePkg.isEmpty()) lastGamePkg = s.gamePkg;
        s.target = parseInt(between(r.output, "TARGET=", "\n"), -1);
        s.pid = parseInt(between(r.output, "PID=", "\n"), 0);
        s.fpsValue = parseInt(between(r.output, "FPS_VALUE=", "\n"), -1);
        s.resW = parseInt(between(r.output, "RES_W=", "\n"), 0);
        s.resH = parseInt(between(r.output, "RES_H=", "\n"), 0);
        s.resOn = "on".equals(between(r.output, "RES_ON=", "\n").trim());
        s.compatibility = between(r.output, "COMPAT=", "\n").trim();
        if (!r.error.isEmpty()) s.error = r.error;
        else if (!s.root) s.error = "Root 未授权";
        return s;
    }

    static String gamePackage(Context c) {
        if (lastGamePkg != null && installed(c, lastGamePkg)) return lastGamePkg;
        for (String p : PKGS) {
            if (installed(c, p)) return p;
        }
        return PKG;
    }

    private static boolean hasActiveConfig(Context c) {
        String script =
                "BASE=" + BASE + "\n" +
                "T=$(cat \"$BASE/fps.conf\" 2>/dev/null)\n" +
                "case \"$T\" in 60|90|120|144|165|185) echo ACTIVE=1; exit 0 ;; esac\n" +
                "if [ -f \"$BASE/res.conf\" ]; then\n" +
                "  { read -r RW; read -r RH; read -r RE; } < \"$BASE/res.conf\" 2>/dev/null\n" +
                "  [ \"$RE\" = on ] && { echo ACTIVE=1; exit 0; }\n" +
                "fi\n" +
                "echo ACTIVE=0\n";
        RootShell.Result r = RootShell.run(c, "check-active", script, 15);
        return r.ok() && r.output.contains("ACTIVE=1");
    }

    private static boolean matchesGameLayer(String layer) {
        if (layer == null) return false;
        for (String p : PKGS) {
            if (layer.contains("SurfaceView[" + p)) return true;
        }
        return false;
    }

    private static boolean installed(Context c, String pkg) {
        try {
            c.getPackageManager().getPackageInfo(pkg, 0);
            return true;
        } catch (Exception ignored) {
            return false;
        }
    }

    static synchronized void resumeConfiguredWatchdog(Context c) {
        if (hasActiveConfig(c) && deploy(c).ok()) startWatchdog(c);
    }

    private static String detail(RootShell.Result result) {
        String message = firstLine(result.error.isEmpty() ? result.output : result.error);
        return message.isEmpty() ? "Root 命令未确认成功（" + result.code + "）" : message;
    }

    private static Result failure(String operation, RootShell.Result command) {
        Result result = new Result();
        result.message = operation + "：" + detail(command);
        return result;
    }

    static synchronized Result apply(Context c, int fps) {
        if (fps == 30) return stopAndRestore(c);
        boolean supported = false;
        for (int v : FPS) if (v == fps) supported = true;
        if (!supported) {
            Result r = new Result();
            r.message = "不支持的帧率";
            return r;
        }
        RootShell.Result installed = deploy(c);
        if (!installed.ok()) return failure("部署失败", installed);
        RootShell.Result config = RootShell.run(c, "write-conf",
                "cd " + BASE + " && echo " + fps + " > fps.conf.tmp && mv fps.conf.tmp fps.conf", 15);
        if (!config.ok()) return failure("保存帧率失败", config);
        RootShell.Result start = startWatchdog(c);
        if (!start.ok()) return failure("帧率已保存，守护启动失败", start);
        return setFrameRate(c, fps, false);
    }

    private static Result setFrameRate(Context c, int fps, boolean restoring) {
        RootShell.Result once = RootShell.run(c, "set-fps", WATCHDOG + "--once " + fps, 20);
        String prefix = restoring ? "守护已停止，自动配置已清除。" : "";
        if (!once.ok()) return failure(prefix + "设置帧率失败", once);
        Result r = new Result();
        String patch = between(once.output, "PATCH=", "\n").trim();
        switch (patch) {
            case "ok":
            case "already":
                r.ok = true;
                r.message = prefix + "已确认游戏帧率设置为 " + fps + " FPS";
                break;
            case "waiting":
                r.ok = true;
                r.message = restoring ? prefix + "游戏未运行，下次启动将使用默认设置。"
                        : "已保存。游戏加载后将应用所选帧率。";
                break;
            case "loading":
                r.ok = !restoring;
                r.message = prefix + (restoring ? "暂时无法读取游戏，未确认恢复 30 帧。"
                        : "已保存。守护将等待游戏加载。");
                break;
            case "unsupported":
                r.message = prefix + "无法确定 libunity.so 基址，已跳过写入。";
                break;
            default:
                r.message = prefix + "未能确认帧率写入结果。";
        }
        return r;
    }

    static synchronized Result stopAndRestore(Context c) {
        RootShell.Result clear = RootShell.run(c, "clear-config",
                "rm -f " + BASE + "/fps.conf " + BASE + "/res.conf "
                        + BASE + "/res.applied_pid", 15);
        if (!clear.ok()) return failure("清除自动配置失败", clear);
        RootShell.Result installed = deploy(c);
        if (!installed.ok()) return failure("自动配置已清除，守护未确认停止", installed);
        RootShell.Result stop = RootShell.run(c, "stop-watchdog", WATCHDOG + "--stop", 15);
        if (!stop.ok() || !stop.output.trim().equals("WATCHDOG=stopped")) {
            return failure("自动配置已清除，守护未确认停止", stop);
        }
        return setFrameRate(c, 30, true);
    }

    static synchronized Result saveResolution(Context c, int w, int h, boolean on) {
        if (!on) return clearResolution(c);
        Result r = new Result();
        if (w < 1 || h < 1 || w > 65535 || h > 65535) {
            r.message = "分辨率必须是 1–65535";
            return r;
        }
        RootShell.Result installed = deploy(c);
        if (!installed.ok()) return failure("部署失败", installed);
        RootShell.Result config = RootShell.run(c, "save-resolution",
                "cd " + BASE + " && printf '%s\\n' " + w + " " + h
                        + " on > res.conf.tmp && mv res.conf.tmp res.conf", 20);
        if (!config.ok()) return failure("保存分辨率失败", config);
        RootShell.Result start = startWatchdog(c);
        if (!start.ok()) return failure("分辨率已保存，守护启动失败", start);
        r.ok = true;
        r.message = "分辨率已保存，守护会在游戏启动后检查渲染指令。";
        return r;
    }

    static synchronized Result clearResolution(Context c) {
        RootShell.Result clear = RootShell.run(c, "clear-resolution",
                "rm -f " + BASE + "/res.conf " + BASE + "/res.applied_pid", 20);
        if (!clear.ok()) return failure("关闭失败", clear);
        Result r = new Result();
        r.ok = true;
        r.message = "已关闭自定义分辨率，保存的参数已删除";
        return r;
    }

    private static RootShell.Result deploy(Context c) {
        File cache = new File(c.getCacheDir(), "watchdog.sh");
        try (InputStream in = c.getAssets().open("watchdog.sh");
             FileOutputStream out = new FileOutputStream(cache)) {
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
        } catch (Exception e) {
            return new RootShell.Result(-1, "", false, "释放守护脚本失败: " + e);
        }
        String script = "set -e\nmkdir -p " + BASE + "\ncd " + BASE + "\n"
                + "src='" + cache.getAbsolutePath() + "'\n"
                + "if cmp -s \"$src\" watchdog.sh; then exit 0; fi\n"
                + "if [ -f watchdog.sh ]; then sh \"$src\" --check-upgrade; fi\n"
                + "cp \"$src\" watchdog.sh.tmp && chmod 755 watchdog.sh.tmp && mv watchdog.sh.tmp watchdog.sh";
        return RootShell.run(c, "deploy", script, 20);
    }

    private static RootShell.Result startWatchdog(Context c) {
        RootShell.Result r = RootShell.run(c, "start-watchdog", WATCHDOG + "--start", 15);
        String reply = r.output.trim();
        if (r.ok() && !reply.equals("WATCHDOG=started") && !reply.equals("WATCHDOG=already")) {
            return new RootShell.Result(-1, reply, false, "守护进程未确认启动");
        }
        return r;
    }

    static final class Measurement {
        boolean ok;
        double fps;
        int frames;
        String error = "";
    }

    static synchronized boolean startMeasure(Context c) {
        String script =
                "set -e\nmkdir -p " + BASE + "\ncd " + BASE + "\n" +
                "now=$(date +%s)\n" +
                "[ ! -f measure.done ] || read -r state since < measure.done\n" +
                "if [ \"$state\" = PENDING ] && [ \"$since\" -le \"$now\" ] && " +
                "[ \"$((now - since))\" -lt 45 ]; then echo STARTED=1; exit 0; fi\n" +
                "echo PENDING \"$now\" > measure.done.tmp && mv measure.done.tmp measure.done\n" +
                "trap '' HUP\n" +
                "( sleep 5\n" +
                "  stats() { dumpsys -t 5 SurfaceFlinger --timestats \"$@\"; }\n" +
                "  result=ERROR_ENABLE\n" +
                "  if stats -clear -enable > measure.control 2>&1 && " +
                "! grep -Eiq 'denied|denial|unknown|not found|timed out' measure.control; then\n" +
                "    result=ERROR_DUMP\n" +
                "    if sleep 6 && stats -dump > measure.txt && " +
                "grep -Eq '^[[:space:]]*totalFrames = [0-9]+' measure.txt; then result=DONE; fi\n" +
                "    stats -disable || result=ERROR_DISABLE\n" +
                "  fi\n" +
                "  echo \"$result\" > measure.done.tmp && mv measure.done.tmp measure.done\n" +
                ") </dev/null >/dev/null 2>&1 &\n" +
                "echo STARTED=1\n";
        RootShell.Result r = RootShell.run(c, "start-measure", script, 15);
        return r.ok() && r.output.contains("STARTED=1");
    }

    static Measurement readMeasurement(Context c) {
        String script =
                "cd " + BASE + " && read -r state since < measure.done || exit 1\n" +
                "case \"$state\" in\n" +
                "  DONE) cat measure.txt ;;\n" +
                "  PENDING) if [ \"$(( $(date +%s) - since ))\" -lt 45 ]; then echo NOT_READY; " +
                "else echo 帧统计采集超时，请重新检测; exit 1; fi ;;\n" +
                "  ERROR_ENABLE) echo 无法启用帧统计; exit 1 ;;\n" +
                "  ERROR_DISABLE) echo 无法关闭帧统计; exit 1 ;;\n" +
                "  *) echo 无法导出帧统计; exit 1 ;;\nesac\n";
        RootShell.Result r = RootShell.run(c, "read-measure", script, 15);
        Measurement m = new Measurement();
        if (r.timedOut) {
            m.error = "读取检测结果超时";
            return m;
        }
        if (!r.ok()) {
            m.error = detail(r);
            return m;
        }
        if (r.output.trim().equals("NOT_READY")) {
            m.error = "检测还没完成，请再等几秒后回到本页";
            return m;
        }
        String[] lines = r.output.split("\n");
        String currentLayer = null;
        int totalFrames = 0;
        double average = 0;
        int bestFrames = 0;
        double bestFps = 0;
        for (String line : lines) {
            String s = line.trim();
            if (s.startsWith("layerName = ")) {
                currentLayer = s.substring("layerName = ".length());
                totalFrames = 0;
                average = 0;
            } else if (s.startsWith("totalFrames = ") && currentLayer != null) {
                try { totalFrames = Integer.parseInt(s.substring("totalFrames = ".length()).trim()); }
                catch (Exception ignored) {}
            } else if (s.startsWith("averageFPS = ") && currentLayer != null) {
                try { average = Double.parseDouble(s.substring("averageFPS = ".length()).trim()); }
                catch (Exception ignored) {}
                if (matchesGameLayer(currentLayer) && totalFrames > bestFrames) {
                    bestFrames = totalFrames;
                    bestFps = average;
                }
            }
        }
        if (bestFrames <= 0 || bestFps <= 0) {
            m.error = "未读到游戏画面帧统计，请先进入游戏世界";
            return m;
        }
        m.ok = true;
        m.frames = bestFrames;
        m.fps = bestFps;
        return m;
    }

    static List<Integer> displayRates(Context c) {
        java.util.TreeSet<Integer> set = new java.util.TreeSet<>();
        try {
            android.hardware.display.DisplayManager dm =
                    (android.hardware.display.DisplayManager) c.getSystemService(Context.DISPLAY_SERVICE);
            android.view.Display d = dm == null ? null : dm.getDisplay(android.view.Display.DEFAULT_DISPLAY);
            if (d != null) {
                for (android.view.Display.Mode mode : d.getSupportedModes()) {
                    set.add((int) Math.round(mode.getRefreshRate()));
                }
                set.add((int) Math.round(d.getRefreshRate()));
            }
        } catch (Throwable ignored) {}
        return new ArrayList<>(set);
    }

    static int currentRate(Context c) {
        try {
            android.hardware.display.DisplayManager dm =
                    (android.hardware.display.DisplayManager) c.getSystemService(Context.DISPLAY_SERVICE);
            android.view.Display d = dm == null ? null : dm.getDisplay(android.view.Display.DEFAULT_DISPLAY);
            if (d != null) return (int) Math.round(d.getRefreshRate());
        } catch (Throwable ignored) {}
        return 0;
    }

    static int maxDisplayRate(Context c) {
        int max = 0;
        for (int r : displayRates(c)) max = Math.max(max, r);
        return max;
    }

    static String ratesString(Context c) {
        List<Integer> rates = displayRates(c);
        if (rates.isEmpty()) return "读取失败";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < rates.size(); i++) {
            if (i > 0) sb.append(" / ");
            sb.append(rates.get(i));
        }
        return sb.append(" Hz").toString();
    }

    private static int parseInt(String s, int def) {
        try { return Integer.parseInt(s.trim()); } catch (Exception e) { return def; }
    }

    private static String between(String s, String start, String end) {
        if (s == null) return "";
        int a = s.indexOf(start);
        if (a < 0) return "";
        a += start.length();
        int b = s.indexOf(end, a);
        if (b < 0) b = s.length();
        return s.substring(a, b);
    }

    private static String firstLine(String s) {
        if (s == null) return "";
        s = s.trim();
        int i = s.indexOf('\n');
        return (i < 0 ? s : s.substring(0, i)).trim();
    }
}
