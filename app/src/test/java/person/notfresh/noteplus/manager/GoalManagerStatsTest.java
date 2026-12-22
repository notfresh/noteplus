package person.notfresh.noteplus.manager;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

/**
 * 目标统计口径的单元测试。
 *
 * <p>这些是纯逻辑(不碰 Android),所以能直接在 JVM 里跑。
 * 真持久化(建表 / 关联写入 / 跨项目聚合)需要真机或 emulator,不在这里验。
 */
public class GoalManagerStatsTest {

    @Test
    public void durationText_noTimedNote_showsDash() {
        // "没记过"和"记了但是 0"是两回事 → 前者显示 "—",不能显示 "0.0h"
        GoalManager.GoalStats stats = new GoalManager.GoalStats();
        stats.timedNoteCount = 0;
        stats.totalDurationMillis = 0;
        assertEquals("—", stats.durationText());
    }

    @Test
    public void durationText_hasTimedNote_showsHours() {
        GoalManager.GoalStats stats = new GoalManager.GoalStats();
        stats.timedNoteCount = 3;
        stats.totalDurationMillis = (long) (46.5 * 3600000);
        assertEquals("46.5h", stats.durationText());
    }

    @Test
    public void durationText_over100Hours_dropsDecimal() {
        // 大数字不要 "123.4h" 这种读不出来的精度
        GoalManager.GoalStats stats = new GoalManager.GoalStats();
        stats.timedNoteCount = 1;
        stats.totalDurationMillis = (long) (123.4 * 3600000);
        assertEquals("123h", stats.durationText());
    }

    @Test
    public void durationText_zeroDurationButTimed_showsZero() {
        // 填了时间区间但时长是 0 → 这是"记了 0 小时",不是"没记"
        GoalManager.GoalStats stats = new GoalManager.GoalStats();
        stats.timedNoteCount = 1;
        stats.totalDurationMillis = 0;
        assertEquals("0.0h", stats.durationText());
    }

    @Test
    public void costText_zero_showsYuanZero() {
        GoalManager.GoalStats stats = new GoalManager.GoalStats();
        stats.totalCost = 0;
        assertEquals("¥0", stats.costText());
    }

    @Test
    public void costText_roundsToWholeYuan() {
        GoalManager.GoalStats stats = new GoalManager.GoalStats();
        stats.totalCost = 1280.4;
        assertEquals("¥1280", stats.costText());
    }

    @Test
    public void goal_isDone_onlyForDoneStatus() {
        GoalManager.Goal goal = new GoalManager.Goal();
        goal.status = GoalManager.STATUS_DONE;
        assertEquals(true, goal.isDone());

        goal.status = GoalManager.STATUS_ACTIVE;
        assertEquals(false, goal.isDone());
    }
}
