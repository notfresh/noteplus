package person.notfresh.noteplus.ui;

import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.method.LinkMovementMethod;
import android.text.style.StyleSpan;
import android.text.style.URLSpan;
import android.util.Log;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;

import person.notfresh.noteplus.R;

/**
 * 「关于」弹窗:app 名 + 版本号 + GitHub 主页(下划线可点击)+ 更新日志。
 *
 * 设计参考读享(reading-share)的「关于」弹窗:
 *   - 版本号走 PackageManager 读,不写死常量 —— 写死会跟 build.gradle.kts 漂移
 *     (noteplus 之前就写成 "版本: 1.1" 硬编码,而仓库已有 179 次提交)
 *   - 更新日志是构建期生成的 assets/changelog.txt(来源 = git 提交历史),
 *     日志长 → 套 ScrollView 可滚动
 *   - asset 读取失败不崩,降级成占位文案
 */
public final class AboutDialog {

    private static final String TAG = "AboutDialog";
    private static final String PROJECT_URL = "https://github.com/notfresh/noteplus";
    private static final String CHANGELOG_ASSET = "changelog.txt";

    private AboutDialog() {
    }

    /** 弹出「关于」弹窗。 */
    public static void show(Context context) {
        String appName = context.getString(R.string.app_name);
        String version = readVersionName(context);

        String line1 = appName;
        String line2 = "版本 " + version;
        String full = line1 + "\n" + line2 + "\n\n" + PROJECT_URL;

        SpannableString ss = new SpannableString(full);
        // app 名加粗 —— 一眼看到名字
        ss.setSpan(new StyleSpan(Typeface.BOLD), 0, line1.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        // 最后一行(url)下划线 + 可点击
        int linkStart = line1.length() + 1 + line2.length() + 2;   // 跳过 "\n\n"
        ss.setSpan(new URLSpan(PROJECT_URL), linkStart, full.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);

        // 更新日志:分隔线 + 提交历史
        StringBuilder about = new StringBuilder(full)
                .append("\n\n────────────────────\n\n");
        String changelog = readChangelog(context);
        about.append(changelog.isEmpty() ? "(更新日志不可用)" : changelog);

        TextView tv = new TextView(context);
        tv.setText(new SpannableString(about.toString()));
        tv.setTextIsSelectable(true);
        tv.setPadding(dp(context, 16), dp(context, 12), dp(context, 16), dp(context, 12));
        tv.setLinksClickable(true);
        tv.setMovementMethod(LinkMovementMethod.getInstance());

        // 日志很长 → 套 ScrollView 可滚动;头部 URLSpan 的点击靠 MovementMethod 仍有效
        ScrollView scroll = new ScrollView(context);
        scroll.addView(tv);

        new AlertDialog.Builder(context)
                .setTitle("关于")
                .setView(scroll)
                .setPositiveButton("关闭", null)
                .show();
    }

    /** dp → px 换算(弹窗内边距用 dp,不用裸 px)。 */
    private static int dp(Context context, int dp) {
        return Math.round(dp * context.getResources().getDisplayMetrics().density);
    }

    /** 读真实 versionName;取不到时返回 "?",不崩。 */
    private static String readVersionName(Context context) {
        try {
            return context.getPackageManager()
                    .getPackageInfo(context.getPackageName(), 0).versionName;
        } catch (PackageManager.NameNotFoundException e) {
            return "?";
        }
    }

    /** 读构建期生成的 assets/changelog.txt;失败返回空串(调用方降级成占位文案)。 */
    private static String readChangelog(Context context) {
        try (java.io.InputStream in = context.getAssets().open(CHANGELOG_ASSET);
             java.util.Scanner sc = new java.util.Scanner(in, "UTF-8").useDelimiter("\\A")) {
            return sc.hasNext() ? sc.next() : "";
        } catch (Exception e) {
            Log.w(TAG, CHANGELOG_ASSET + " 读取失败", e);
            return "";
        }
    }
}
