package person.notfresh.noteplus.util;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.os.Build;
import android.util.Log;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;

/**
 * 崩溃现场捕获 —— 把异常栈复制到剪贴板,并落一份到文件。
 *
 * <p><b>为什么需要</b>:手机上的崩溃,开发者看不到 logcat,只能靠用户把栈贴回来。
 * 崩溃那一刻剪贴板是唯一能拿到现场的通道 —— 用户点一下就能把完整栈交出来,
 * 不用装 adb、不用连电脑。
 *
 * <p><b>写到哪里</b>:两处,互为备份:
 * <ul>
 *   <li>剪贴板 —— 用户马上能用(这是主要通道)</li>
 *   <li>{@code filesDir/crash_log.txt} —— 剪贴板被别的 app 覆盖时还有底</li>
 * </ul>
 *
 * <p><b>为什么用全局 UncaughtExceptionHandler</b>:崩溃可能发生在任意线程
 * (UI 线程 / 后台线程),单点 try-catch 只能盖住一处。全局 handler 一次覆盖全部。
 *
 * <p><b>为什么要链回默认 handler</b>:捕获不等于吞掉 —— 记录完现场,进程照常死亡,
 * 系统才能弹出"应用无响应"的提示。吞掉异常会让 app 带着半损坏的状态继续跑,
 * 那比崩掉更难查。
 */
public final class CrashReporter implements Thread.UncaughtExceptionHandler {

    private static final String TAG = "CrashReporter";
    /** 剪贴板标签 —— 让用户一眼认出这是崩溃信息。 */
    private static final String CLIP_LABEL = "NotePlus崩溃信息";
    /** 落盘文件名。 */
    private static final String LOG_FILE_NAME = "crash_log.txt";

    private final Context appContext;
    /** 系统默认的 handler —— 记录完现场后交回给它,进程照常死亡。 */
    private final Thread.UncaughtExceptionHandler defaultHandler;

    private CrashReporter(Context appContext, Thread.UncaughtExceptionHandler defaultHandler) {
        this.appContext = appContext;
        this.defaultHandler = defaultHandler;
    }

    /**
     * 安装全局崩溃捕获。应该在 Application.onCreate 里调一次。
     */
    public static void install(Context context) {
        Thread.UncaughtExceptionHandler current = Thread.getDefaultUncaughtExceptionHandler();
        // 避免重复安装(装了两次会导致栈被记录两遍)
        if (current instanceof CrashReporter) {
            return;
        }
        Thread.setDefaultUncaughtExceptionHandler(
                new CrashReporter(context.getApplicationContext(), current));
    }

    @Override
    public void uncaughtException(Thread thread, Throwable throwable) {
        try {
            String report = buildReport(thread, throwable);
            Log.e(TAG, report);
            copyToClipboard(report);
            writeToFile(report);
        } catch (Throwable ignored) {
            // 崩溃处理本身不能再崩 —— 任何异常都吞掉,保证现场一定记录下来
            Log.e(TAG, "记录崩溃现场时又出异常了", ignored);
        } finally {
            // 交回默认 handler:进程照常死亡,系统弹出崩溃提示
            if (defaultHandler != null) {
                defaultHandler.uncaughtException(thread, throwable);
            }
        }
    }

    /**
     * 读上一次崩溃的现场(没有就返回 null)。
     *
     * <p>给「全局设置 → 复制崩溃日志」用:崩溃后 app 已经死了,剪贴板里的内容
     * 可能已经被别的 app 覆盖 —— 这时从文件里再捞一份出来。
     */
    public static String readLastCrashReport(Context context) {
        try {
            File file = new File(context.getApplicationContext().getFilesDir(), LOG_FILE_NAME);
            if (!file.exists() || file.length() == 0) {
                return null;
            }
            byte[] bytes = new byte[(int) file.length()];
            try (FileInputStream fis = new FileInputStream(file)) {
                int read = fis.read(bytes);
                if (read <= 0) {
                    return null;
                }
                return new String(bytes, 0, read, StandardCharsets.UTF_8);
            }
        } catch (Throwable t) {
            Log.e(TAG, "读崩溃日志失败", t);
            return null;
        }
    }

    /**
     * 把崩溃现场复制到剪贴板(手动触发版:全局设置里的按钮)。
     *
     * @return true = 有崩溃日志并已复制
     */
    public static boolean copyLastCrashReportToClipboard(Context context) {
        String report = readLastCrashReport(context);
        if (report == null) {
            return false;
        }
        try {
            ClipboardManager cm = (ClipboardManager)
                    context.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText(CLIP_LABEL, report));
                return true;
            }
        } catch (Throwable t) {
            Log.e(TAG, "写剪贴板失败", t);
        }
        return false;
    }

    /**
     * 把一个异常拼成可读的报告文本(公开版,给手动触发复制用)。
     *
     * @param context  上下文(拿版本号用)
     * @param throwable 异常
     * @return 报告文本
     */
    public static String describe(Context context, Throwable throwable) {
        StringWriter sw = new StringWriter();
        PrintWriter pw = new PrintWriter(sw);
        pw.println("===== NotePlus 异常现场 =====");
        pw.println("版本: " + appVersion(context));
        if (throwable != null) {
            throwable.printStackTrace(pw);
        } else {
            pw.println("(无异常对象)");
        }
        pw.flush();
        return sw.toString();
    }

    private static String appVersion(Context context) {
        try {
            return context.getPackageManager()
                    .getPackageInfo(context.getPackageName(), 0).versionName;
        } catch (Throwable t) {
            return "unknown";
        }
    }

    /**
     * 拼一份完整的现场报告:异常链 + 线程 + 环境 + 版本。
     */
    private String buildReport(Thread thread, Throwable throwable) {
        StringWriter sw = new StringWriter();
        PrintWriter pw = new PrintWriter(sw);
        pw.println("===== NotePlus 崩溃现场 =====");
        pw.println("时间: " + DisplayUtil.formatTimestamp(System.currentTimeMillis()));
        pw.println("版本: " + versionName());
        pw.println("设备: " + Build.MANUFACTURER + " " + Build.MODEL
                + " / Android " + Build.VERSION.RELEASE + "(API " + Build.VERSION.SDK_INT + ")");
        pw.println("线程: " + (thread == null ? "unknown" : thread.getName()));
        pw.println("---- 异常 ----");
        if (throwable != null) {
            // printStackTrace 会带上 cause 链和 suppressed,比 getMessage 全
            throwable.printStackTrace(pw);
        } else {
            pw.println("(无异常对象)");
        }
        pw.println("---- 结束 ----");
        pw.flush();
        return sw.toString();
    }

    /**
     * 复制到剪贴板。
     *
     * <p>崩溃时进程还在前台(用户刚点的),剪贴板写入是被允许的。
     */
    private void copyToClipboard(String report) {
        try {
            ClipboardManager cm =
                    (ClipboardManager) appContext.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText(CLIP_LABEL, report));
            }
        } catch (Throwable t) {
            Log.e(TAG, "写剪贴板失败", t);
        }
    }

    /**
     * 落盘到 filesDir —— 剪贴板被覆盖时的备份。
     */
    private void writeToFile(String report) {
        try {
            File file = new File(appContext.getFilesDir(), LOG_FILE_NAME);
            try (FileOutputStream fos = new FileOutputStream(file, false)) {
                fos.write(report.getBytes(StandardCharsets.UTF_8));
            }
        } catch (Throwable t) {
            Log.e(TAG, "写崩溃日志文件失败", t);
        }
    }

    private String versionName() {
        try {
            return appContext.getPackageManager()
                    .getPackageInfo(appContext.getPackageName(), 0).versionName;
        } catch (Throwable t) {
            return "unknown";
        }
    }
}
