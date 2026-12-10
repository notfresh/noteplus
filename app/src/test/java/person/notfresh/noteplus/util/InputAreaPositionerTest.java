package person.notfresh.noteplus.util;

import org.junit.Test;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

/**
 * 输入区位置(顶部 / 底部)的纯逻辑单测。
 *
 * <p>只测不依赖 Android 的部分:位置值 ↔ 索引映射、内部子 View 顺序。
 * 真正挪 View 的那步需要真机,靠编译 + 装机验证。
 */
public class InputAreaPositionerTest {

    // ---------- 位置值 ↔ 索引 ----------

    @Test
    public void indexOf_top_isZero() {
        assertEquals(0, InputAreaPositioner.indexOf(InputAreaPositioner.POSITION_TOP));
    }

    @Test
    public void indexOf_bottom_isOne() {
        assertEquals(1, InputAreaPositioner.indexOf(InputAreaPositioner.POSITION_BOTTOM));
    }

    @Test
    public void indexOf_unknown_fallsBackToTop() {
        assertEquals(0, InputAreaPositioner.indexOf("garbage"));
        assertEquals(0, InputAreaPositioner.indexOf(null));
        assertEquals(0, InputAreaPositioner.indexOf(""));
    }

    @Test
    public void positionAt_roundTripsWithIndexOf() {
        for (String pos : new String[]{
                InputAreaPositioner.POSITION_TOP, InputAreaPositioner.POSITION_BOTTOM}) {
            assertEquals(pos, InputAreaPositioner.positionAt(InputAreaPositioner.indexOf(pos)));
        }
    }

    @Test
    public void positionAt_outOfRange_fallsBackToTop() {
        assertEquals(InputAreaPositioner.POSITION_TOP, InputAreaPositioner.positionAt(-1));
        assertEquals(InputAreaPositioner.POSITION_TOP, InputAreaPositioner.positionAt(99));
    }

    @Test
    public void labels_matchValuesCount() {
        // Spinner 靠索引对齐标签和取值,数量必须一致
        assertEquals(InputAreaPositioner.POSITION_LABELS.length, 2);
        assertEquals("顶部", InputAreaPositioner.POSITION_LABELS[0]);
        assertEquals("底部", InputAreaPositioner.POSITION_LABELS[1]);
    }

    // ---------- 内部子 View 顺序 ----------

    @Test
    public void orderFor_top_keepsOriginalLayout() {
        // 顶部形态 = 原始结构:输入行 / 时间区间 / 花费 / 标签
        assertArrayEquals(new int[]{0, 1, 2, 3}, InputAreaPositioner.orderFor(false));
    }

    @Test
    public void orderFor_bottom_putsInputRowLast() {
        // 底部形态:细节字段在上、输入行贴底(索引 0 = 输入行,应排在最后)
        int[] order = InputAreaPositioner.orderFor(true);
        assertArrayEquals(new int[]{3, 2, 1, 0}, order);
        assertEquals(0, order[order.length - 1]);
    }

    @Test
    public void orderFor_bothPermutationsCoverAllChildrenExactlyOnce() {
        for (boolean bottom : new boolean[]{false, true}) {
            int[] order = InputAreaPositioner.orderFor(bottom);
            assertEquals(InputAreaPositioner.CHILD_IDS.length, order.length);
            boolean[] seen = new boolean[InputAreaPositioner.CHILD_IDS.length];
            for (int idx : order) {
                assertEquals(false, seen[idx]);
                seen[idx] = true;
            }
            for (boolean s : seen) {
                assertEquals(true, s);
            }
        }
    }

    @Test
    public void orderFor_bottom_isReverseOfTop() {
        int[] top = InputAreaPositioner.orderFor(false);
        int[] bottom = InputAreaPositioner.orderFor(true);
        for (int i = 0; i < top.length; i++) {
            assertEquals(top[i], bottom[bottom.length - 1 - i]);
        }
        assertNotEquals(top[0], bottom[0]);
    }
}
