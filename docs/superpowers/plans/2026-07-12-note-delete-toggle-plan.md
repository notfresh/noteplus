# 笔记删除功能开关 — 实现计划

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 新增全局设置 `delete_enabled`，控制长按笔记菜单中「删除」选项是否可见，默认关闭。

**Architecture:** 在 `NoteListManager.showNoteOptionsDialog()` 中根据 `delete_enabled` 设置动态构建菜单数组，过滤掉"删除"选项。

**Tech Stack:** Android / Java / SQLite (NoteDbHelper)

---

## 文件变更

| 文件 | 变更 |
|------|------|
| `NoteDbHelper.java` | 新增 `KEY_DELETE_ENABLED` 常量 `"delete_enabled"`，默认值 `"false"` |
| `NoteListManager.java:2221` | 修改菜单数组构建逻辑，根据设置动态包含/排除"删除"选项 |

---

## Task 1: 在 NoteDbHelper 添加常量

**Files:**
- Modify: `app/src/main/java/person/notfresh/noteplus/db/NoteDbHelper.java`

- [ ] **Step 1: 添加常量**

找到 `NoteDbHelper.java` 中其他 KEY_* 常量定义的位置（约 line 100 附近），添加：

```java
public static final String KEY_DELETE_ENABLED = "delete_enabled";
```

---

## Task 2: 修改 NoteListManager 菜单构建逻辑

**Files:**
- Modify: `app/src/main/java/person/notfresh/noteplus/manager/NoteListManager.java:2219-2252`

- [ ] **Step 1: 获取设置并动态构建菜单**

将 line 2221:
```java
String[] options = {"复制到剪切板", "编辑", "追加内容", isPinned ? "取消置顶" : "置顶", "转为评论", "移动到...", "归档", "删除"};
```

替换为：
```java
NoteDbHelper dbHelper = callback.getDbHelper();
boolean deleteEnabled = dbHelper != null
    && "true".equals(dbHelper.getSetting(NoteDbHelper.KEY_DELETE_ENABLED, "false"));

List<String> optionList = new ArrayList<>();
optionList.add("复制到剪切板");
optionList.add("编辑");
optionList.add("追加内容");
optionList.add(isPinned ? "取消置顶" : "置顶");
optionList.add("转为评论");
optionList.add("移动到...");
optionList.add("归档");
if (deleteEnabled) {
    optionList.add("删除");
}
String[] options = optionList.toArray(new String[0]);
```

- [ ] **Step 2: 调整 switch case 逻辑**

由于"删除"不再是固定 index 7，需要改为字符串判断或基于动态 index。修改 switch 部分：

```java
builder.setItems(options, (dialog, which) -> {
    String selected = options[which];
    switch (selected) {
        case "复制到剪切板":
            copyToClipboard(noteId);
            break;
        case "编辑":
            showEditNoteDialog(noteId);
            break;
        case "追加内容":
            showAddCommentDialog(noteId, null);
            break;
        case "置顶":
        case "取消置顶":
            togglePinNote(noteId);
            break;
        case "转为评论":
            showMergeToDialog(noteId);
            break;
        case "移动到...":
            if (callback != null) {
                callback.onRequestMoveToProject(noteId);
            }
            break;
        case "归档":
            showArchiveConfirmDialog(noteId);
            break;
        case "删除":
            showDeleteConfirmDialog(noteId);
            break;
    }
});
```

- [ ] **Step 3: 添加 ArrayList import**

在文件顶部 import 区域添加（如尚未存在）：
```java
import java.util.ArrayList;
```

---

## Task 3: 验证

- [ ] **Step 1: 确认编译通过**

编译项目，确认无语法错误。

---

## 自检清单

- [ ] `KEY_DELETE_ENABLED` 常量已添加
- [ ] 菜单动态构建逻辑正确，`delete_enabled=false` 时不显示"删除"
- [ ] switch case 使用字符串比较而非硬编码 index
- [ ] 归档选项始终显示，不受开关影响
