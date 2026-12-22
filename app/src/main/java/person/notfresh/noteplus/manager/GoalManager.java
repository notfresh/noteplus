package person.notfresh.noteplus.manager;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import java.util.ArrayList;
import java.util.List;

import person.notfresh.noteplus.db.NoteDbHelper;
import person.notfresh.noteplus.db.ProjectContextManager;

/**
 * 目标的读写与统计 —— 全局共享,凌驾于项目之上。
 *
 * <p><b>模型</b>:项目是地面(笔记的容器),目标是天空(跨项目聚合的锚点)。
 * 多个项目的笔记可以挂同一个目标;目标本身不知道项目存在。
 *
 * <p><b>存储</b>:目标表存在<b>全局库</b>(notes.db),不在各项目库里。
 * 原因:目标是跨项目的 —— 存进项目库就得遍历所有项目库再合并,慢且复杂。
 *
 * <p><b>关联键</b>:笔记 id 只在<b>单个项目库内</b>唯一(各库各自 autoincrement),
 * 所以关联行必须带 project_name,否则项目 A 的 5 号和项目 B 的 5 号会被当成同一条。
 *
 * <p><b>单一写入点</b>:笔记↔目标的关联只有 {@link #linkNoteToGoal} 一处写入。
 * 其它地方(输入区 chip / 长按菜单补挂 / 搬运笔记)都调它 —— 两处各写一遍必然漂移。
 */
public class GoalManager {

    private static volatile GoalManager instance;

    /** 目标状态:进行中。 */
    public static final String STATUS_ACTIVE = "active";
    /** 目标状态:已达成。 */
    public static final String STATUS_DONE = "done";

    private final NoteDbHelper globalDb;
    private final ProjectContextManager projectManager;

    private GoalManager(Context context) {
        this.globalDb = NoteDbHelper.getInstance(context);
        this.projectManager = ProjectContextManager.getInstance(context);
    }

    public static GoalManager getInstance(Context context) {
        if (instance == null) {
            synchronized (GoalManager.class) {
                if (instance == null) {
                    instance = new GoalManager(context.getApplicationContext());
                }
            }
        }
        return instance;
    }

    // ==================== 目标本体 ====================

    /**
     * 新建目标,返回 goal id(失败返回 -1)。
     */
    public long createGoal(String name, String description) {
        if (name == null || name.trim().isEmpty()) {
            return -1;
        }
        ContentValues values = new ContentValues();
        values.put(NoteDbHelper.COLUMN_GOAL_NAME, name.trim());
        values.put(NoteDbHelper.COLUMN_GOAL_DESCRIPTION, description == null ? "" : description.trim());
        values.put(NoteDbHelper.COLUMN_GOAL_STATUS, STATUS_ACTIVE);
        values.put(NoteDbHelper.COLUMN_GOAL_CREATED_AT, System.currentTimeMillis());
        return globalDb.getWritableDatabase().insert(NoteDbHelper.TABLE_GOALS, null, values);
    }

    /**
     * 改目标的名字/描述/状态。
     */
    public boolean updateGoal(long goalId, String name, String description, String status) {
        if (goalId <= 0) {
            return false;
        }
        ContentValues values = new ContentValues();
        if (name != null && !name.trim().isEmpty()) {
            values.put(NoteDbHelper.COLUMN_GOAL_NAME, name.trim());
        }
        if (description != null) {
            values.put(NoteDbHelper.COLUMN_GOAL_DESCRIPTION, description.trim());
        }
        if (status != null) {
            values.put(NoteDbHelper.COLUMN_GOAL_STATUS, status);
        }
        if (values.size() == 0) {
            return false;
        }
        int rows = globalDb.getWritableDatabase().update(NoteDbHelper.TABLE_GOALS, values,
                NoteDbHelper.COLUMN_GOAL_ID + " = ?", new String[]{String.valueOf(goalId)});
        return rows > 0;
    }

    /**
     * 删目标(连带删掉它的全部关联行)。
     */
    public boolean deleteGoal(long goalId) {
        if (goalId <= 0) {
            return false;
        }
        SQLiteDatabase db = globalDb.getWritableDatabase();
        db.beginTransaction();
        try {
            db.delete(NoteDbHelper.TABLE_NOTE_GOALS,
                    NoteDbHelper.COLUMN_LINK_GOAL_ID + " = ?", new String[]{String.valueOf(goalId)});
            int rows = db.delete(NoteDbHelper.TABLE_GOALS,
                    NoteDbHelper.COLUMN_GOAL_ID + " = ?", new String[]{String.valueOf(goalId)});
            db.setTransactionSuccessful();
            return rows > 0;
        } finally {
            db.endTransaction();
        }
    }

    /**
     * 目标列表(按创建时间倒序 —— 新的在上面)。
     */
    public List<Goal> getGoals() {
        List<Goal> goals = new ArrayList<>();
        Cursor cursor = globalDb.getReadableDatabase().query(
                NoteDbHelper.TABLE_GOALS,
                new String[]{NoteDbHelper.COLUMN_GOAL_ID, NoteDbHelper.COLUMN_GOAL_NAME,
                        NoteDbHelper.COLUMN_GOAL_DESCRIPTION, NoteDbHelper.COLUMN_GOAL_STATUS,
                        NoteDbHelper.COLUMN_GOAL_CREATED_AT},
                null, null, null, null,
                NoteDbHelper.COLUMN_GOAL_CREATED_AT + " DESC");
        if (cursor == null) {
            return goals;
        }
        while (cursor.moveToNext()) {
            goals.add(readGoal(cursor));
        }
        cursor.close();
        return goals;
    }

    /**
     * 取单个目标(不存在返回 null)。
     */
    public Goal getGoal(long goalId) {
        if (goalId <= 0) {
            return null;
        }
        Cursor cursor = globalDb.getReadableDatabase().query(
                NoteDbHelper.TABLE_GOALS,
                new String[]{NoteDbHelper.COLUMN_GOAL_ID, NoteDbHelper.COLUMN_GOAL_NAME,
                        NoteDbHelper.COLUMN_GOAL_DESCRIPTION, NoteDbHelper.COLUMN_GOAL_STATUS,
                        NoteDbHelper.COLUMN_GOAL_CREATED_AT},
                NoteDbHelper.COLUMN_GOAL_ID + " = ?", new String[]{String.valueOf(goalId)},
                null, null, null);
        if (cursor == null || !cursor.moveToFirst()) {
            if (cursor != null) {
                cursor.close();
            }
            return null;
        }
        Goal goal = readGoal(cursor);
        cursor.close();
        return goal;
    }

    private Goal readGoal(Cursor cursor) {
        Goal goal = new Goal();
        goal.id = cursor.getLong(cursor.getColumnIndexOrThrow(NoteDbHelper.COLUMN_GOAL_ID));
        goal.name = cursor.getString(cursor.getColumnIndexOrThrow(NoteDbHelper.COLUMN_GOAL_NAME));
        goal.description = cursor.getString(cursor.getColumnIndexOrThrow(NoteDbHelper.COLUMN_GOAL_DESCRIPTION));
        goal.status = cursor.getString(cursor.getColumnIndexOrThrow(NoteDbHelper.COLUMN_GOAL_STATUS));
        goal.createdAt = cursor.getLong(cursor.getColumnIndexOrThrow(NoteDbHelper.COLUMN_GOAL_CREATED_AT));
        return goal;
    }

    // ==================== 笔记↔目标关联 ====================

    /**
     * 把一条笔记挂到目标上 —— <b>关联的唯一写入点</b>。
     *
     * <p>一条笔记只挂一个目标:已有其它目标的关联会被替换掉
     * (否则统计会重复计数,时间/花费被多个目标分摊)。
     *
     * @param noteId       笔记 id(在 projectName 对应的项目库内)
     * @param projectName  笔记所在项目
     * @param goalId       目标 id
     * @return true = 写入成功
     */
    public boolean linkNoteToGoal(long noteId, String projectName, long goalId) {
        if (noteId <= 0 || projectName == null || projectName.isEmpty() || goalId <= 0) {
            return false;
        }
        SQLiteDatabase db = globalDb.getWritableDatabase();
        db.beginTransaction();
        try {
            // 先清掉这条笔记在所有项目下的旧关联(一条笔记只挂一个目标)
            db.delete(NoteDbHelper.TABLE_NOTE_GOALS,
                    NoteDbHelper.COLUMN_LINK_NOTE_ID + " = ? AND " + NoteDbHelper.COLUMN_LINK_PROJECT_NAME + " = ?",
                    new String[]{String.valueOf(noteId), projectName});

            ContentValues values = new ContentValues();
            values.put(NoteDbHelper.COLUMN_LINK_NOTE_ID, noteId);
            values.put(NoteDbHelper.COLUMN_LINK_PROJECT_NAME, projectName);
            values.put(NoteDbHelper.COLUMN_LINK_GOAL_ID, goalId);
            values.put(NoteDbHelper.COLUMN_LINK_CREATED_AT, System.currentTimeMillis());
            long id = db.insert(NoteDbHelper.TABLE_NOTE_GOALS, null, values);
            db.setTransactionSuccessful();
            return id != -1;
        } finally {
            db.endTransaction();
        }
    }

    /**
     * 解除笔记与目标的关联(goalId 传 0 或负数 = 解除该笔记的全部目标关联)。
     */
    public boolean unlinkNoteFromGoal(long noteId, String projectName, long goalId) {
        if (noteId <= 0 || projectName == null || projectName.isEmpty()) {
            return false;
        }
        SQLiteDatabase db = globalDb.getWritableDatabase();
        String where;
        String[] args;
        if (goalId > 0) {
            where = NoteDbHelper.COLUMN_LINK_NOTE_ID + " = ? AND "
                    + NoteDbHelper.COLUMN_LINK_PROJECT_NAME + " = ? AND "
                    + NoteDbHelper.COLUMN_LINK_GOAL_ID + " = ?";
            args = new String[]{String.valueOf(noteId), projectName, String.valueOf(goalId)};
        } else {
            where = NoteDbHelper.COLUMN_LINK_NOTE_ID + " = ? AND "
                    + NoteDbHelper.COLUMN_LINK_PROJECT_NAME + " = ?";
            args = new String[]{String.valueOf(noteId), projectName};
        }
        int rows = db.delete(NoteDbHelper.TABLE_NOTE_GOALS, where, args);
        return rows > 0;
    }

    /**
     * 笔记挂的目标 id(没挂返回 -1)。
     */
    public long getGoalIdForNote(long noteId, String projectName) {
        if (noteId <= 0 || projectName == null || projectName.isEmpty()) {
            return -1;
        }
        // 注意:第 8 个参数是 limit,框架会自动拼成 "LIMIT <limit>" ——
        // 这里传 "LIMIT 1" 会拼成 "LIMIT LIMIT 1" 直接语法报错(1.7 闪退就是这个)。
        Cursor cursor = globalDb.getReadableDatabase().query(
                NoteDbHelper.TABLE_NOTE_GOALS,
                new String[]{NoteDbHelper.COLUMN_LINK_GOAL_ID},
                NoteDbHelper.COLUMN_LINK_NOTE_ID + " = ? AND " + NoteDbHelper.COLUMN_LINK_PROJECT_NAME + " = ?",
                new String[]{String.valueOf(noteId), projectName},
                null, null, null, "1");
        if (cursor == null || !cursor.moveToFirst()) {
            if (cursor != null) {
                cursor.close();
            }
            return -1;
        }
        long goalId = cursor.getLong(0);
        cursor.close();
        return goalId;
    }

    /**
     * 目标下的关联笔记(跨项目聚合)。
     */
    public List<GoalNoteRef> getNotesForGoal(long goalId) {
        List<GoalNoteRef> refs = new ArrayList<>();
        if (goalId <= 0) {
            return refs;
        }
        Cursor cursor = globalDb.getReadableDatabase().query(
                NoteDbHelper.TABLE_NOTE_GOALS,
                new String[]{NoteDbHelper.COLUMN_LINK_NOTE_ID, NoteDbHelper.COLUMN_LINK_PROJECT_NAME},
                NoteDbHelper.COLUMN_LINK_GOAL_ID + " = ?", new String[]{String.valueOf(goalId)},
                null, null, NoteDbHelper.COLUMN_LINK_CREATED_AT + " DESC");
        if (cursor == null) {
            return refs;
        }
        while (cursor.moveToNext()) {
            GoalNoteRef ref = new GoalNoteRef();
            ref.noteId = cursor.getLong(cursor.getColumnIndexOrThrow(NoteDbHelper.COLUMN_LINK_NOTE_ID));
            ref.projectName = cursor.getString(cursor.getColumnIndexOrThrow(NoteDbHelper.COLUMN_LINK_PROJECT_NAME));
            refs.add(ref);
        }
        cursor.close();
        return refs;
    }

    /**
     * 笔记被删除时清掉它的目标关联(避免留下指向空笔记的关联行)。
     */
    public void cleanupNoteLinks(long noteId, String projectName) {
        if (noteId <= 0 || projectName == null || projectName.isEmpty()) {
            return;
        }
        globalDb.getWritableDatabase().delete(NoteDbHelper.TABLE_NOTE_GOALS,
                NoteDbHelper.COLUMN_LINK_NOTE_ID + " = ? AND " + NoteDbHelper.COLUMN_LINK_PROJECT_NAME + " = ?",
                new String[]{String.valueOf(noteId), projectName});
    }

    /**
     * 目标关联行搬到另一个项目(笔记被「移动到」别的项目时用)。
     *
     * <p>搬完旧项目的关联行要删掉 —— 否则同一条笔记在新旧项目里各挂一次,统计翻倍。
     *
     * @return 目标 id(没挂过目标返回 -1)
     */
    public long moveNoteLink(long noteId, String fromProject, String toProject) {
        if (noteId <= 0 || fromProject == null || toProject == null
                || fromProject.isEmpty() || toProject.isEmpty()) {
            return -1;
        }
        SQLiteDatabase db = globalDb.getWritableDatabase();
        db.beginTransaction();
        try {
            long goalId = getGoalIdForNote(noteId, fromProject);
            if (goalId > 0) {
                ContentValues values = new ContentValues();
                values.put(NoteDbHelper.COLUMN_LINK_NOTE_ID, noteId);
                values.put(NoteDbHelper.COLUMN_LINK_PROJECT_NAME, toProject);
                values.put(NoteDbHelper.COLUMN_LINK_GOAL_ID, goalId);
                values.put(NoteDbHelper.COLUMN_LINK_CREATED_AT, System.currentTimeMillis());
                db.insert(NoteDbHelper.TABLE_NOTE_GOALS, null, values);
                db.delete(NoteDbHelper.TABLE_NOTE_GOALS,
                        NoteDbHelper.COLUMN_LINK_NOTE_ID + " = ? AND "
                                + NoteDbHelper.COLUMN_LINK_PROJECT_NAME + " = ?",
                        new String[]{String.valueOf(noteId), fromProject});
            }
            db.setTransactionSuccessful();
            return goalId;
        } finally {
            db.endTransaction();
        }
    }

    /**
     * 复制笔记时把目标关联也复制一份(笔记被「复制到」别的项目时用)。
     *
     * @return 目标 id(源笔记没挂目标返回 -1)
     */
    public long copyNoteLink(long noteId, String fromProject, String toProject) {
        if (noteId <= 0 || fromProject == null || toProject == null
                || fromProject.isEmpty() || toProject.isEmpty()) {
            return -1;
        }
        long goalId = getGoalIdForNote(noteId, fromProject);
        if (goalId <= 0) {
            return -1;
        }
        SQLiteDatabase db = globalDb.getWritableDatabase();
        ContentValues values = new ContentValues();
        values.put(NoteDbHelper.COLUMN_LINK_NOTE_ID, noteId);
        values.put(NoteDbHelper.COLUMN_LINK_PROJECT_NAME, toProject);
        values.put(NoteDbHelper.COLUMN_LINK_GOAL_ID, goalId);
        values.put(NoteDbHelper.COLUMN_LINK_CREATED_AT, System.currentTimeMillis());
        // 源关联不动(复制),只是给新笔记加一条
        db.insert(NoteDbHelper.TABLE_NOTE_GOALS, null, values);
        return goalId;
    }

    /**
     * 目标关联行随笔记一起搬到新 id(笔记在同项目内被复制/重建时用)。
     */
    public boolean relinkNoteToNewId(long oldNoteId, String projectName, long newNoteId) {
        long goalId = getGoalIdForNote(oldNoteId, projectName);
        if (goalId <= 0) {
            return false;
        }
        return linkNoteToGoal(newNoteId, projectName, goalId);
    }

    // ==================== 统计 ====================

    /**
     * 算目标的统计数据(关联条数 / 累计时长 / 累计花费 / 涉及项目数)。
     *
     * <p>时长来自笔记的时间区间求和;没填时间区间的笔记不计时长(但仍计条数)。
     * 花费来自笔记的 cost 字段求和。
     */
    public GoalStats computeStats(long goalId) {
        GoalStats stats = new GoalStats();
        List<GoalNoteRef> refs = getNotesForGoal(goalId);
        stats.noteCount = refs.size();
        java.util.Set<String> projects = new java.util.HashSet<>();

        for (GoalNoteRef ref : refs) {
            projects.add(ref.projectName);
            NoteDbHelper helper = projectManager.getDbHelperForProject(ref.projectName);
            if (helper == null) {
                continue;
            }
            stats.totalCost += readNoteCost(helper, ref.noteId);
            long duration = readNoteDuration(helper, ref.noteId);
            if (duration > 0) {
                stats.totalDurationMillis += duration;
                stats.timedNoteCount++;
            }
        }
        stats.projectCount = projects.size();
        return stats;
    }

    private double readNoteCost(NoteDbHelper helper, long noteId) {
        Cursor cursor = helper.getReadableDatabase().query(
                NoteDbHelper.TABLE_NOTES,
                new String[]{NoteDbHelper.COLUMN_COST},
                NoteDbHelper.COLUMN_ID + " = ?", new String[]{String.valueOf(noteId)},
                null, null, null);
        if (cursor == null || !cursor.moveToFirst()) {
            if (cursor != null) {
                cursor.close();
            }
            return 0;
        }
        double cost = cursor.getDouble(0);
        cursor.close();
        return cost;
    }

    /**
     * 笔记的时间区间时长(ms)。没区间返回 0。
     */
    private long readNoteDuration(NoteDbHelper helper, long noteId) {
        Cursor cursor = helper.getReadableDatabase().query(
                NoteDbHelper.TABLE_TIME_RANGES,
                new String[]{NoteDbHelper.COLUMN_START_TIME, NoteDbHelper.COLUMN_END_TIME},
                NoteDbHelper.COLUMN_NOTE_ID + " = ?", new String[]{String.valueOf(noteId)},
                null, null, null);
        if (cursor == null || !cursor.moveToFirst()) {
            if (cursor != null) {
                cursor.close();
            }
            return 0;
        }
        long start = cursor.getLong(0);
        long end = cursor.getLong(1);
        cursor.close();
        long duration = end - start;
        return duration > 0 ? duration : 0;
    }

    // ==================== 数据模型 ====================

    /** 一个目标。 */
    public static class Goal {
        public long id;
        public String name;
        public String description;
        public String status;
        public long createdAt;

        public boolean isDone() {
            return STATUS_DONE.equals(status);
        }
    }

    /** 目标下的一条笔记引用(笔记本体在项目库里,这里只存定位信息)。 */
    public static class GoalNoteRef {
        public long noteId;
        public String projectName;
    }

    /** 目标的统计数据。 */
    public static class GoalStats {
        /** 关联笔记总数。 */
        public int noteCount;
        /** 累计时长(ms)。 */
        public long totalDurationMillis;
        /** 累计花费。 */
        public double totalCost;
        /** 涉及的项目数。 */
        public int projectCount;
        /** 填了时间区间的笔记数。 */
        public int timedNoteCount;

        /**
         * 累计时长的展示文案。没有笔记填过时间区间 → 显示 "—"(不是 "0h",
         * 因为"没记"和"记了但是 0"是两回事)。
         */
        public String durationText() {
            if (timedNoteCount == 0) {
                return "—";
            }
            double hours = totalDurationMillis / 3600000.0;
            if (hours >= 100) {
                return String.format(java.util.Locale.getDefault(), "%.0fh", hours);
            }
            return String.format(java.util.Locale.getDefault(), "%.1fh", hours);
        }

        /** 累计花费的展示文案。 */
        public String costText() {
            if (totalCost == 0) {
                return "¥0";
            }
            return "¥" + String.format(java.util.Locale.getDefault(), "%.0f", totalCost);
        }
    }
}
