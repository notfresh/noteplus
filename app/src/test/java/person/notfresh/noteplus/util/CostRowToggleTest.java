package person.notfresh.noteplus.util;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * 花费输入行「临时展开 / 收起」的状态机单测。
 *
 * <p>测的是 {@link CostRowToggle} —— MainActivity 里真正用的那个类,
 * 不是复制一份逻辑(复制品测了也白测,实现改了它不会红)。
 */
public class CostRowToggleTest {

    // ---------- 初始状态 ----------

    @Test
    public void initialState_isCollapsed() {
        assertFalse(new CostRowToggle().isExpanded());
    }

    @Test
    public void initialLabel_isCostButton() {
        assertEquals("¥ 花费", new CostRowToggle().buttonLabel());
    }

    // ---------- 切换 ----------

    @Test
    public void toggle_fromCollapsed_becomesExpanded() {
        CostRowToggle t = new CostRowToggle();
        assertTrue(t.toggle());
        assertTrue(t.isExpanded());
    }

    @Test
    public void toggle_fromExpanded_becomesCollapsed() {
        CostRowToggle t = new CostRowToggle();
        t.toggle();
        assertFalse(t.toggle());
        assertFalse(t.isExpanded());
    }

    @Test
    public void toggle_twice_returnsToStart() {
        CostRowToggle t = new CostRowToggle();
        t.toggle();
        t.toggle();
        assertFalse(t.isExpanded());
    }

    @Test
    public void label_followsExpandedState() {
        CostRowToggle t = new CostRowToggle();
        assertEquals("¥ 花费", t.buttonLabel());
        t.toggle();
        assertEquals("收起花费", t.buttonLabel());
        t.toggle();
        assertEquals("¥ 花费", t.buttonLabel());
    }

    // ---------- 保存后收起 ----------

    @Test
    public void save_collapsesRow() {
        CostRowToggle t = new CostRowToggle();
        t.toggle();
        t.collapse();
        assertFalse(t.isExpanded());
        assertEquals("¥ 花费", t.buttonLabel());
    }

    @Test
    public void save_whenAlreadyCollapsed_staysCollapsed() {
        CostRowToggle t = new CostRowToggle();
        t.collapse();
        assertFalse(t.isExpanded());
    }

    // ---------- 花费必填被拦住 ----------

    @Test
    public void requiredCost_expandsRow() {
        // 项目设了「花费必填」→ 提示之前先把行拉出来,否则用户看不见要填哪
        CostRowToggle t = new CostRowToggle();
        t.expand();
        assertTrue(t.isExpanded());
        assertEquals("收起花费", t.buttonLabel());
    }

    @Test
    public void requiredCost_whenAlreadyExpanded_staysExpanded() {
        CostRowToggle t = new CostRowToggle();
        t.toggle();
        t.expand();
        assertTrue(t.isExpanded());
    }

    // ---------- 常量与文案一致 ----------

    @Test
    public void labels_matchConstants() {
        assertEquals(CostRowToggle.LABEL_COLLAPSED, new CostRowToggle().buttonLabel());
        CostRowToggle t = new CostRowToggle();
        t.toggle();
        assertEquals(CostRowToggle.LABEL_EXPANDED, t.buttonLabel());
    }
}
