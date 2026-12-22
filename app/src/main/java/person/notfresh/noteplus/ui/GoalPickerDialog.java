package person.notfresh.noteplus.ui;

import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;

import person.notfresh.noteplus.R;
import person.notfresh.noteplus.manager.GoalManager;

/**
 * 目标选择弹窗 —— 两个入口共用一份:
 * ① 输入区的「◎ 选目标」按钮(给即将保存的新记录选目标)
 * ② 长按笔记的「关联目标」(给已有记录补挂目标)
 *
 * <p><b>为什么单独成文件</b>:弹窗只管"问用户选哪个目标",不管关联怎么落库
 * —— 落库由宿主的回调走 {@link GoalManager#linkNoteToGoal} 这一个写入点。
 */
public final class GoalPickerDialog {

    /** 选完之后回调宿主。 */
    public interface OnGoalPickedListener {
        /**
         * @param goalId 选中的目标 id(-1 = 解除关联)
         */
        void onGoalPicked(long goalId);
    }

    private GoalPickerDialog() {
    }

    /**
     * 显示目标选择弹窗。
     *
     * @param context      宿主
     * @param currentGoalId 当前已关联的目标 id(-1 = 无)
     * @param listener     选择回调
     */
    public static void show(Context context, long currentGoalId, OnGoalPickedListener listener) {
        try {
            showInternal(context, currentGoalId, listener);
        } catch (Throwable t) {
            // 弹窗这块出过崩溃 —— 现场复制到剪贴板,别让用户对着白屏。
            android.util.Log.e("GoalPickerDialog", "目标选择弹窗出错", t);
            copyToClipboard(context, t);
            Toast.makeText(context, "出错了,异常信息已复制到剪贴板", Toast.LENGTH_LONG).show();
        }
    }

    /**
     * 把异常栈复制到剪贴板。
     */
    private static void copyToClipboard(Context context, Throwable t) {
        try {
            ClipboardManager cm =
                    (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText("NotePlus异常",
                        person.notfresh.noteplus.util.CrashReporter.describe(context, t)));
            }
        } catch (Throwable ignored) {
            // 剪贴板都写不了就算了
        }
    }

    private static void showInternal(Context context, long currentGoalId, OnGoalPickedListener listener) {
        final GoalManager goalManager = GoalManager.getInstance(context);
        View dialogView = LayoutInflater.from(context).inflate(R.layout.dialog_goal_picker, null);
        ListView goalListView = dialogView.findViewById(R.id.goalPickerListView);
        TextView currentView = dialogView.findViewById(R.id.goalPickerCurrent);
        TextView emptyView = dialogView.findViewById(R.id.goalPickerEmpty);
        EditText newNameInput = dialogView.findViewById(R.id.goalPickerNewName);
        Button btnCreate = dialogView.findViewById(R.id.goalPickerCreate);

        AlertDialog dialog = new AlertDialog.Builder(context)
                .setView(dialogView)
                .create();

        // 当前关联
        if (currentGoalId > 0) {
            GoalManager.Goal current = goalManager.getGoal(currentGoalId);
            currentView.setText(current != null ? "◎ " + current.name : "未关联");
        } else {
            currentView.setText("未关联");
        }
        // 点当前目标 = 解除关联
        currentView.setOnClickListener(v -> {
            if (currentGoalId > 0 && listener != null) {
                listener.onGoalPicked(-1);
            }
            dialog.dismiss();
        });

        // 可选目标列表
        final List<GoalManager.Goal> goals = goalManager.getGoals();
        if (goals.isEmpty()) {
            emptyView.setVisibility(View.VISIBLE);
            goalListView.setVisibility(View.GONE);
        } else {
            emptyView.setVisibility(View.GONE);
            goalListView.setVisibility(View.VISIBLE);
            goalListView.setAdapter(new BaseAdapter() {
                @Override
                public int getCount() {
                    return goals.size();
                }

                @Override
                public GoalManager.Goal getItem(int position) {
                    return goals.get(position);
                }

                @Override
                public long getItemId(int position) {
                    return position;
                }

                @Override
                public View getView(int position, View convertView, ViewGroup parent) {
                    View v = convertView != null ? convertView
                            : LayoutInflater.from(context).inflate(R.layout.item_goal_picker, parent, false);
                    GoalManager.Goal goal = goals.get(position);
                    ((TextView) v.findViewById(R.id.goalPickerItemName)).setText(goal.name);
                    ((TextView) v.findViewById(R.id.goalPickerItemStatus)).setText(goal.isDone() ? "已达成" : "进行中");
                    v.setOnClickListener(view -> {
                        if (listener != null) {
                            listener.onGoalPicked(goal.id);
                        }
                        dialog.dismiss();
                    });
                    return v;
                }
            });
        }

        // 新建目标
        btnCreate.setOnClickListener(v -> {
            String name = newNameInput.getText().toString().trim();
            if (name.isEmpty()) {
                Toast.makeText(context, "目标名称不能为空", Toast.LENGTH_SHORT).show();
                return;
            }
            long id = goalManager.createGoal(name, "");
            if (id == -1) {
                Toast.makeText(context, "创建目标失败", Toast.LENGTH_SHORT).show();
                return;
            }
            if (listener != null) {
                listener.onGoalPicked(id);
            }
            dialog.dismiss();
        });

        dialog.show();
    }
}
