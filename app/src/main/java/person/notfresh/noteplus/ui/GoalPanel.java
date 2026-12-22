package person.notfresh.noteplus.ui;

import android.app.AlertDialog;
import android.content.Context;
import android.database.Cursor;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

import person.notfresh.noteplus.R;
import person.notfresh.noteplus.core.model.Note;
import person.notfresh.noteplus.db.NoteDbHelper;
import person.notfresh.noteplus.db.ProjectContextManager;
import person.notfresh.noteplus.manager.GoalManager;
import person.notfresh.noteplus.util.DisplayUtil;

/**
 * 目标 Tab 的界面:目标列表 ↔ 目标详情,两层在同一区域切换(不嵌套弹窗)。
 *
 * <p><b>为什么不用 Fragment</b>:这个 app 现有的二级页面(Timeline / 笔记详情 / 项目设置)
 * 全是弹窗 + 自绘 View,Fragment 只在图片预览里用过一次。引入 Fragment + 生命周期 +
 * 状态保存,给这个需求是过度工程 —— 手工切两个 View 的 visibility 就够。
 *
 * <p><b>目标在天空</b>:目标本身不知道项目存在;目标详情里的每条记录标注它来自哪个项目,
 * 聚合是跨项目的。
 */
public class GoalPanel {

    /** 目标被点中时的回调(主界面用它跳回记录页定位笔记)。 */
    public interface OnNoteClickListener {
        void onGoalNoteClicked(long noteId, String projectName);
    }

    private final Context context;
    private final GoalManager goalManager;
    private final ProjectContextManager projectManager;
    private final FrameLayout panel;
    private final OnNoteClickListener noteClickListener;

    private View listView;
    private View detailView;
    private GoalAdapter goalAdapter;
    private GoalNoteAdapter noteAdapter;

    /** 当前正在看详情的目标 id(-1 = 在列表页)。 */
    private long currentGoalId = -1;

    public GoalPanel(Context context, FrameLayout panel, OnNoteClickListener noteClickListener) {
        this.context = context;
        this.panel = panel;
        this.noteClickListener = noteClickListener;
        this.goalManager = GoalManager.getInstance(context);
        this.projectManager = ProjectContextManager.getInstance(context);
    }

    /**
     * 构建界面(只调一次)。
     */
    public void build() {
        panel.removeAllViews();

        // ---- 目标列表 ----
        listView = LayoutInflater.from(context).inflate(R.layout.panel_goal_list, panel, false);
        panel.addView(listView);

        goalAdapter = new GoalAdapter();
        ListView goalListView = listView.findViewById(R.id.goalListView);
        // 空态:先设空视图再设 adapter,否则空列表的第一帧不显示提示
        goalListView.setEmptyView(listView.findViewById(R.id.goalEmptyView));
        goalListView.setAdapter(goalAdapter);
        goalListView.setOnItemClickListener((parent, v, position, id) -> {
            GoalManager.Goal goal = goalAdapter.getItem(position);
            if (goal != null) {
                showGoalDetail(goal.id);
            }
        });

        com.google.android.material.floatingactionbutton.FloatingActionButton btnAdd =
                listView.findViewById(R.id.btnAddGoal);
        btnAdd.setOnClickListener(v -> showGoalEditor(null));

        // ---- 目标详情 ----
        detailView = LayoutInflater.from(context).inflate(R.layout.panel_goal_detail, panel, false);
        panel.addView(detailView);
        // 详情默认隐藏(两个 View 叠在同一个 FrameLayout 里,不藏的话详情会盖住列表)
        detailView.setVisibility(View.GONE);

        noteAdapter = new GoalNoteAdapter();
        ListView noteList = detailView.findViewById(R.id.goalNoteListView);
        // 空态:没有关联记录时显示提示(先设空视图再设 adapter)
        noteList.setEmptyView(detailView.findViewById(R.id.goalNotesEmptyView));
        noteList.setAdapter(noteAdapter);
        noteList.setOnItemClickListener((parent, v, position, id) -> {
            GoalManager.GoalNoteRef ref = noteAdapter.getItem(position);
            if (ref != null && noteClickListener != null) {
                noteClickListener.onGoalNoteClicked(ref.noteId, ref.projectName);
            }
        });

        // 返回按钮 → 回目标列表(详情是唯一一处需要「上一层」的地方)
        View btnBack = detailView.findViewById(R.id.btnGoalDetailBack);
        btnBack.setOnClickListener(v -> showList());

        // 编辑 → 打开目标编辑弹窗
        TextView btnEdit = detailView.findViewById(R.id.btnGoalDetailEdit);
        btnEdit.setOnClickListener(v -> {
            GoalManager.Goal goal = goalManager.getGoal(currentGoalId);
            if (goal != null) {
                showGoalEditor(goal);
            }
        });
    }

    /**
     * 刷新数据(切到目标 Tab 时调)。
     */
    public void refresh() {
        if (goalAdapter == null) {
            return;
        }
        goalAdapter.refresh();
        if (currentGoalId > 0) {
            refreshDetail();
        }
    }

    /**
     * 显示目标列表(从详情返回)。
     */
    public void showList() {
        currentGoalId = -1;
        if (listView != null) {
            listView.setVisibility(View.VISIBLE);
        }
        if (detailView != null) {
            detailView.setVisibility(View.GONE);
        }
        refresh();
    }

    /**
     * 当前是否停在目标详情页。
     *
     * <p>宿主(MainActivity)用它决定系统返回键的行为:在详情页 → 返回列表,
     * 在列表页 → 退出应用。
     */
    public boolean isShowingDetail() {
        return currentGoalId > 0;
    }

    /**
     * 当前正在看的目标 id(-1 = 在列表页)。
     */
    public long getCurrentGoalId() {
        return currentGoalId;
    }

    /**
     * 显示某个目标的详情。
     */
    public void showGoalDetail(long goalId) {
        currentGoalId = goalId;
        if (listView != null) {
            listView.setVisibility(View.GONE);
        }
        if (detailView != null) {
            detailView.setVisibility(View.VISIBLE);
        }
        refreshDetail();
    }

    /**
     * 刷新目标详情。
     */
    private void refreshDetail() {
        if (detailView == null) {
            return;
        }
        GoalManager.Goal goal = goalManager.getGoal(currentGoalId);
        if (goal == null) {
            // 目标被删了 → 回列表
            showList();
            return;
        }

        TextView nameView = detailView.findViewById(R.id.goalDetailName);
        TextView descView = detailView.findViewById(R.id.goalDetailDesc);
        nameView.setText(goal.name);
        if (goal.description != null && !goal.description.isEmpty()) {
            descView.setText(goal.description);
            descView.setVisibility(View.VISIBLE);
        } else {
            descView.setVisibility(View.GONE);
        }

        GoalManager.GoalStats stats = goalManager.computeStats(currentGoalId);
        ((TextView) detailView.findViewById(R.id.goalStatNoteCount)).setText(String.valueOf(stats.noteCount));
        ((TextView) detailView.findViewById(R.id.goalStatDuration)).setText(stats.durationText());
        ((TextView) detailView.findViewById(R.id.goalStatCost)).setText(stats.costText());
        ((TextView) detailView.findViewById(R.id.goalStatProjectCount)).setText(String.valueOf(stats.projectCount));

        noteAdapter.setGoal(currentGoalId);
        TextView label = detailView.findViewById(R.id.goalNotesLabel);
        if (stats.projectCount > 1) {
            label.setText("关联记录 " + stats.noteCount + " 条 · 跨 " + stats.projectCount + " 个项目");
        } else {
            label.setText("关联记录 " + stats.noteCount + " 条");
        }
        noteAdapter.notifyDataSetChanged();
    }

    /**
     * 新建 / 编辑目标弹窗(goal 传 null = 新建)。
     */
    public void showGoalEditor(GoalManager.Goal goal) {
        View dialogView = LayoutInflater.from(context).inflate(R.layout.dialog_goal_edit, null);
        EditText nameInput = dialogView.findViewById(R.id.editGoalName);
        EditText descInput = dialogView.findViewById(R.id.editGoalDesc);
        Button btnSave = dialogView.findViewById(R.id.btnSaveGoal);
        Button btnCancel = dialogView.findViewById(R.id.btnCancelGoal);
        View btnDelete = dialogView.findViewById(R.id.btnDeleteGoal);

        if (goal != null) {
            nameInput.setText(goal.name);
            descInput.setText(goal.description);
            btnDelete.setVisibility(View.VISIBLE);
        }

        AlertDialog dialog = new AlertDialog.Builder(context)
                .setView(dialogView)
                .create();

        btnSave.setOnClickListener(v -> {
            String name = nameInput.getText().toString().trim();
            if (name.isEmpty()) {
                Toast.makeText(context, "目标名称不能为空", Toast.LENGTH_SHORT).show();
                return;
            }
            String desc = descInput.getText().toString().trim();
            if (goal == null) {
                long id = goalManager.createGoal(name, desc);
                if (id == -1) {
                    Toast.makeText(context, "创建目标失败", Toast.LENGTH_SHORT).show();
                    return;
                }
                Toast.makeText(context, "目标已创建", Toast.LENGTH_SHORT).show();
            } else {
                goalManager.updateGoal(goal.id, name, desc, goal.status);
                Toast.makeText(context, "目标已更新", Toast.LENGTH_SHORT).show();
            }
            dialog.dismiss();
            refresh();
            if (currentGoalId > 0) {
                refreshDetail();
            }
        });

        btnCancel.setOnClickListener(v -> dialog.dismiss());

        if (btnDelete != null) {
            btnDelete.setOnClickListener(v -> {
                new AlertDialog.Builder(context)
                        .setTitle("删除目标")
                        .setMessage("删除「" + goal.name + "」?\n它下面的记录关联也会一起清除,记录本身不受影响。")
                        .setPositiveButton("删除", (d, which) -> {
                            goalManager.deleteGoal(goal.id);
                            Toast.makeText(context, "目标已删除", Toast.LENGTH_SHORT).show();
                            dialog.dismiss();
                            showList();
                        })
                        .setNegativeButton("取消", null)
                        .show();
            });
        }

        dialog.show();
    }

    // ==================== 适配器 ====================

    /**
     * 目标列表适配器。
     */
    private class GoalAdapter extends BaseAdapter {
        private final List<GoalManager.Goal> goals = new ArrayList<>();

        void refresh() {
            goals.clear();
            goals.addAll(goalManager.getGoals());
            notifyDataSetChanged();
        }

        @Override
        public int getCount() {
            return goals.size();
        }

        @Override
        public GoalManager.Goal getItem(int position) {
            return position < goals.size() ? goals.get(position) : null;
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            View view = convertView != null ? convertView
                    : LayoutInflater.from(context).inflate(R.layout.item_goal, parent, false);

            GoalManager.Goal goal = getItem(position);
            if (goal == null) {
                return view;
            }

            ((TextView) view.findViewById(R.id.goalCardName)).setText(goal.name);

            TextView statusView = view.findViewById(R.id.goalCardStatus);
            statusView.setText(goal.isDone() ? "已达成" : "进行中");

            TextView descView = view.findViewById(R.id.goalCardDesc);
            if (goal.description != null && !goal.description.isEmpty()) {
                descView.setText(goal.description);
                descView.setVisibility(View.VISIBLE);
            } else {
                descView.setVisibility(View.GONE);
            }

            GoalManager.GoalStats stats = goalManager.computeStats(goal.id);
            ((TextView) view.findViewById(R.id.goalCardNoteCount)).setText(String.valueOf(stats.noteCount));
            ((TextView) view.findViewById(R.id.goalCardDuration)).setText(stats.durationText());
            ((TextView) view.findViewById(R.id.goalCardCost)).setText(stats.costText());

            return view;
        }
    }

    /**
     * 目标下的记录列表适配器(跨项目聚合)。
     */
    private class GoalNoteAdapter extends BaseAdapter {
        private final List<GoalManager.GoalNoteRef> refs = new ArrayList<>();
        private final List<String> contents = new ArrayList<>();
        private final List<String> metas = new ArrayList<>();
        private long goalId = -1;

        void setGoal(long id) {
            this.goalId = id;
            refs.clear();
            contents.clear();
            metas.clear();
            for (GoalManager.GoalNoteRef ref : goalManager.getNotesForGoal(id)) {
                NoteDbHelper helper = projectManager.getDbHelperForProject(ref.projectName);
                if (helper == null) {
                    continue;
                }
                Note note = readNote(helper, ref.noteId);
                if (note == null) {
                    continue;
                }
                refs.add(ref);
                contents.add(note.getContent());
                metas.add(buildMeta(helper, note));
            }
        }

        private Note readNote(NoteDbHelper helper, long noteId) {
            Cursor cursor = helper.getReadableDatabase().query(
                    NoteDbHelper.TABLE_NOTES,
                    new String[]{NoteDbHelper.COLUMN_ID, NoteDbHelper.COLUMN_CONTENT,
                            NoteDbHelper.COLUMN_TIMESTAMP, NoteDbHelper.COLUMN_COST},
                    NoteDbHelper.COLUMN_ID + " = ?", new String[]{String.valueOf(noteId)},
                    null, null, null);
            if (cursor == null || !cursor.moveToFirst()) {
                if (cursor != null) {
                    cursor.close();
                }
                return null;
            }
            Note note = new Note();
            note.setId(cursor.getLong(0));
            note.setContent(cursor.getString(1));
            note.setTimestamp(cursor.getLong(2));
            note.setCost(cursor.getDouble(3));
            cursor.close();
            return note;
        }

        /**
         * 元信息:时间 + 时长 + 花费。
         */
        private String buildMeta(NoteDbHelper helper, Note note) {
            StringBuilder sb = new StringBuilder(DisplayUtil.formatTimestamp(note.getTimestamp()));
            long duration = readDuration(helper, note.getId());
            if (duration > 0) {
                sb.append(" · ").append(String.format(java.util.Locale.getDefault(), "%.1fh",
                        duration / 3600000.0));
            }
            if (note.getCost() > 0) {
                sb.append(" · ¥").append(String.format(java.util.Locale.getDefault(), "%.0f", note.getCost()));
            }
            return sb.toString();
        }

        private long readDuration(NoteDbHelper helper, long noteId) {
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

        @Override
        public int getCount() {
            return refs.size();
        }

        @Override
        public GoalManager.GoalNoteRef getItem(int position) {
            return position < refs.size() ? refs.get(position) : null;
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            View view = convertView != null ? convertView
                    : LayoutInflater.from(context).inflate(R.layout.item_goal_note, parent, false);

            GoalManager.GoalNoteRef ref = getItem(position);
            if (ref == null) {
                return view;
            }
            ((TextView) view.findViewById(R.id.goalNoteProject)).setText(ref.projectName);
            ((TextView) view.findViewById(R.id.goalNoteContent)).setText(contents.get(position));
            ((TextView) view.findViewById(R.id.goalNoteMeta)).setText(metas.get(position));
            return view;
        }
    }
}
