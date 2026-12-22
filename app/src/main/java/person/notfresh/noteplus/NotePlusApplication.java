package person.notfresh.noteplus;

import android.app.Application;

import person.notfresh.noteplus.util.CrashReporter;

/**
 * 应用入口。
 *
 * <p>目前只做一件事:装上崩溃捕获(把异常栈复制到剪贴板 + 落盘),
 * 这样手机上的崩溃用户能直接把现场交出来,不用连电脑看 logcat。
 */
public class NotePlusApplication extends Application {

    @Override
    public void onCreate() {
        super.onCreate();
        CrashReporter.install(this);
    }
}
