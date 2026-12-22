package person.notfresh.noteplus.util;

import android.content.Context;
import android.content.SharedPreferences;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;

import person.notfresh.noteplus.R;

/**
 * 输入区位置(顶部 / 底部)的单一决策处。
 *
 * <p><b>为什么需要它</b>:输入区原本写死在 activity_main.xml 的顶部位置。
 * 要支持"下沉到底部",就得把整块输入区在布局里挪位置 —— 那是布局结构问题,
 * 但"位置怎么选、存在哪"是配置问题。两者混在一起会出现第二处决策源:
 * 设置项存一份值、布局再写死一份默认,改一处忘另一处。
 *
 * <p><b>做法</b>:activity_main.xml 里把输入区包成一个 {@code inputAreaContainer},
 * 放在根 LinearLayout 内。位置切换 = 把这个容器在根布局里"搬家"
 * (removeView + addView),内部顺序另行调整。
 *
 * <p><b>沉底时的内部顺序</b>:输入行贴着屏幕底部(键盘上方),细节字段
 * (标签 / 花费 / 时间区间)排在它上面 —— 跟聊天类 app 一致,
 * 输入时手边只有输入框,列表也能腾出更多空间。
 *
 * <p><b>为什么沉底后列表还在上面</b>:两个 ListView 都是
 * {@code layout_height=0dp + layout_weight=1},LinearLayout 先按 wrap_content
 * 给非加权子 View(输入区)量高度,剩余空间才分给加权的 ListView ——
 * 所以输入区在列表之后依然可见,列表自动缩短,不需要额外改布局参数。
 *
 * <p><b>存储</b>:SharedPreferences("input_area_prefs"),全局生效(不分项目)。
 *
 * <p><b>不改的</b>:不碰任何业务逻辑,不改数据库,不改版本 schema。
 */
public final class InputAreaPositioner {

    /** 输入区位置:顶部(原始位置)。 */
    public static final String POSITION_TOP = "top";
    /** 输入区位置:下沉到界面底部。 */
    public static final String POSITION_BOTTOM = "bottom";

    private static final String PREF_NAME = "input_area_prefs";
    private static final String KEY_POSITION = "input_area_position";

    /** 下拉选项的展示文案(顺序 = Spinner 索引)。 */
    public static final String[] POSITION_LABELS = {"顶部", "底部"};
    private static final String[] POSITION_VALUES = {POSITION_TOP, POSITION_BOTTOM};

    /** 输入区内部的子 View id(顺序 = {@link #orderFor} 的索引语义)。 */
    static final int[] CHILD_IDS = {
            R.id.inputContainer,
            R.id.timeRangeContainer,
            R.id.costContainer,
            R.id.tagContainer,
    };

    private InputAreaPositioner() {
    }

    /** 读当前位置;没存过 → 顶部(保持原样,不改变老用户体感)。 */
    public static String readPosition(Context context) {
        SharedPreferences prefs = context.getApplicationContext()
                .getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
        return prefs.getString(KEY_POSITION, POSITION_TOP);
    }

    /** 保存位置。 */
    public static void savePosition(Context context, String position) {
        context.getApplicationContext()
                .getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_POSITION, position)
                .apply();
    }

    /** 位置值 → 下拉索引;未知值一律当索引 0(顶部)。 */
    public static int indexOf(String position) {
        for (int i = 0; i < POSITION_VALUES.length; i++) {
            if (POSITION_VALUES[i].equals(position)) {
                return i;
            }
        }
        return 0;
    }

    /** 下拉索引 → 位置值。 */
    public static String positionAt(int index) {
        if (index < 0 || index >= POSITION_VALUES.length) {
            return POSITION_TOP;
        }
        return POSITION_VALUES[index];
    }

    /**
     * 把输入区放到指定位置。
     *
     * @param rootContainer 根 LinearLayout(activity_main.xml 的 rootContainer)
     * @param inputArea     输入区容器(inputAreaContainer)
     * @param listAnchor    笔记列表(momentsListView);顶部位置时输入区插在它之前
     */
    public static void apply(ViewGroup rootContainer, View inputArea, View listAnchor, String position) {
        apply(rootContainer, inputArea, listAnchor, position, null);
    }

    /**
     * 把输入区放到指定位置。
     *
     * <p><b>bottomAnchor</b>:底部位置时的落点父容器。传 null 时退回到 rootContainer 末尾
     * (旧行为)。有底部 Tab 栏时必须传"记录区容器"(recordPanel)——
     * 否则输入区会跑到 Tab 栏下面,被 Tab 栏盖住。
     *
     * @param rootContainer 根 LinearLayout(activity_main.xml 的 rootContainer)
     * @param inputArea     输入区容器(inputAreaContainer)
     * @param listAnchor    笔记列表(momentsListView);顶部位置时输入区插在它之前
     * @param position      位置值
     * @param bottomAnchor  底部位置的落点父容器(null = 用 rootContainer)
     */
    public static void apply(ViewGroup rootContainer, View inputArea, View listAnchor,
                             String position, ViewGroup bottomAnchor) {
        if (rootContainer == null || inputArea == null || listAnchor == null) {
            return;
        }
        boolean wantBottom = POSITION_BOTTOM.equals(position);

        // 顶部位置:输入区在"记录区"里,插到列表之前 —— 恢复原始结构
        if (!wantBottom) {
            ViewGroup topParent = (inputArea.getParent() instanceof ViewGroup)
                    ? (ViewGroup) inputArea.getParent() : rootContainer;
            if (inputArea.getParent() != null) {
                topParent.removeView(inputArea);
            }
            int index = topParent.indexOfChild(listAnchor);
            topParent.addView(inputArea, index < 0 ? 0 : index);
            if (inputArea instanceof LinearLayout) {
                reorderInside((LinearLayout) inputArea, false);
            }
            return;
        }

        // 沉底:落到 bottomAnchor 的末尾(有 Tab 栏时 = 记录区末尾 = 贴着 Tab 上沿)
        ViewGroup target = bottomAnchor != null ? bottomAnchor : rootContainer;
        if (inputArea.getParent() != null) {
            ((ViewGroup) inputArea.getParent()).removeView(inputArea);
        }
        target.addView(inputArea, target.getChildCount());

        if (inputArea instanceof LinearLayout) {
            reorderInside((LinearLayout) inputArea, true);
        }
    }

    /**
     * 输入区内部的子 View 顺序(纯函数,可单测)。
     *
     * <p>索引对应 {@link #CHILD_IDS} 的顺序:0=输入行 1=时间区间 2=花费 3=标签。
     *
     * @param bottomFirst true = 细节字段在上、输入行贴底(沉底时的形态)
     */
    static int[] orderFor(boolean bottomFirst) {
        return bottomFirst
                ? new int[]{3, 2, 1, 0}    // 标签 / 花费 / 时间区间 / 输入行
                : new int[]{0, 1, 2, 3};   // 输入行 / 时间区间 / 花费 / 标签
    }

    /**
     * 输入区内部顺序。
     *
     * @param bottomFirst true = 细节字段在上、输入行贴底(沉底时的形态)
     */
    private static void reorderInside(LinearLayout inputArea, boolean bottomFirst) {
        View inputRow = inputArea.findViewById(R.id.inputContainer);
        View timeRange = inputArea.findViewById(R.id.timeRangeContainer);
        View cost = inputArea.findViewById(R.id.costContainer);
        View tag = inputArea.findViewById(R.id.tagContainer);
        if (inputRow == null || timeRange == null || cost == null || tag == null) {
            // 布局变了 → 保持原顺序,不改比改错安全
            return;
        }

        View[] views = {inputRow, timeRange, cost, tag};
        for (View v : views) {
            inputArea.removeView(v);
        }
        for (int idx : orderFor(bottomFirst)) {
            inputArea.addView(views[idx]);
        }
    }
}
