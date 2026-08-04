# 合并评论到笔记功能实现计划

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 在笔记菜单中添加"合并评论"功能，将笔记的所有评论内容追加到笔记正文末尾并删除评论

**Architecture:** 在 NoteDbHelper 添加数据库合并方法，在 NoteListManager 添加菜单项和 UI 逻辑

**Tech Stack:** Android Java, SQLite

---

## 文件结构

- **修改**: `app/src/main/java/person/notfresh/noteplus/db/NoteDbHelper.java` - 添加 `mergeCommentsToNote` 方法
- **修改**: `app/src/main/java/person/notfresh/noteplus/manager/NoteListManager.java` - 添加菜单项和处理逻辑

---

## 实现任务

### Task 1: 在 NoteDbHelper 添加 mergeCommentsToNote 方法

**Files:**
- Modify: `app/src/main/java/person/notfresh/noteplus/db/NoteDbHelper.java`

- [ ] **Step 1: 添加 mergeCommentsToNote 方法**

在 NoteDbHelper.java 文件末尾（`}` 之前）添加以下方法：

```java
/**
 * 将笔记的所有评论合并到笔记正文中
 * 评论内容按时间顺序追加到笔记末尾，带时间戳和编号
 * 合并完成后删除所有评论
 *
 * @param noteId 笔记ID
 * @return true 表示合并成功，false 表示失败或没有评论
 */
public boolean mergeCommentsToNote(long noteId) {
    if (noteId <= 0) {
        return false;
    }

    // 检查是否有评论
    int commentCount = getCommentCount(noteId);
    if (commentCount <= 0) {
        return false;
    }

    SQLiteDatabase db = this.getWritableDatabase();
    
    db.beginTransaction();
    try {
        // 1. 获取笔记内容
        Note note = getNoteById(noteId);
        if (note == null) {
            return false;
        }
        
        String originalContent = note.getContent();
        if (originalContent == null) {
            originalContent = "";
        }

        // 2. 获取所有评论（按时间戳升序）
        Cursor commentsCursor = getCommentsForNote(noteId);
        if (commentsCursor == null) {
            return false;
        }

        StringBuilder mergedContent = new StringBuilder(originalContent);
        
        // 3. 遍历评论，追加到笔记内容
        while (commentsCursor.moveToNext()) {
            long commentId = commentsCursor.getLong(commentsCursor.getColumnIndexOrThrow("id"));
            Long parentCommentId = commentsCursor.isNull(commentsCursor.getColumnIndexOrThrow("parentCommentId")) 
                ? null 
                : commentsCursor.getLong(commentsCursor.getColumnIndexOrThrow("parentCommentId"));
            String content = commentsCursor.getString(commentsCursor.getColumnIndexOrThrow("content"));
            long timestamp = commentsCursor.getLong(commentsCursor.getColumnIndexOrThrow("timestamp"));
            
            // 获取评论编号
            int commentNumber = getCommentNumber(commentId);
            
            // 格式化时间戳
            String timestampStr = person.notfresh.noteplus.util.DisplayUtil.formatCommentTimestamp(timestamp);
            
            // 构造显示文本
            String displayText;
            if (parentCommentId == null) {
                // 直接回复笔记
                displayText = timestampStr + " @" + commentNumber + " " + content;
            } else {
                // 回复评论
                int parentNumber = getCommentNumber(parentCommentId);
                if (parentNumber > 0) {
                    displayText = timestampStr + " @" + commentNumber + " 追加@" + parentNumber + " " + content;
                } else {
                    displayText = timestampStr + " @" + commentNumber + " " + content;
                }
            }
            
            // 追加到笔记内容（两个换行分隔）
            mergedContent.append("\n\n").append(displayText);
        }
        commentsCursor.close();

        // 4. 更新笔记内容
        ContentValues values = new ContentValues();
        values.put("content", mergedContent.toString());
        db.update("notes", values, "id = ?", new String[]{String.valueOf(noteId)});

        // 5. 删除所有评论
        db.delete("comments", "noteId = ?", new String[]{String.valueOf(noteId)});

        db.setTransactionSuccessful();
        return true;
        
    } catch (Exception e) {
        e.printStackTrace();
        return false;
    } finally {
        db.endTransaction();
    }
}
```

- [ ] **Step 2: 验证代码语法**

确保导入以下包：
```java
import person.notfresh.noteplus.core.model.Note;
import person.notfresh.noteplus.util.DisplayUtil;
```

- [ ] **Step 3: Commit**

```bash
git add app/src/main/java/person/notfresh/noteplus/db/NoteDbHelper.java
git commit -m "feat: 添加 mergeCommentsToNote 方法用于合并评论到笔记

Co-Authored-By: Claude <noreply@anthropic.com>"
```

---

### Task 2: 在 NoteListManager 添加菜单项和合并逻辑

**Files:**
- Modify: `app/src/main/java/person/notfresh/noteplus/manager/NoteListManager.java:2264-2318`

- [ ] **Step 1: 修改菜单构建逻辑，添加"合并评论"选项**

在 NoteListManager.java 的 `showNoteOptionsMenu` 方法中，修改菜单构建部分：

找到这行：
```java
optionList.add("追加内容");
```

在其后添加：
```java
// 只有有评论时才显示"合并评论"选项
int commentCount = dbHelper.getCommentCount(noteId);
if (commentCount > 0) {
    optionList.add("合并评论");
}
```

- [ ] **Step 2: 添加菜单点击处理逻辑**

在 switch 语句中添加新的 case：
```java
case "合并评论":
    showMergeCommentsConfirmDialog(noteId);
    break;
```

- [ ] **Step 3: 添加 showMergeCommentsConfirmDialog 方法**

在 NoteListManager.java 文件中添加以下方法（放在其他 show*Dialog 方法附近）：

```java
/**
 * 显示合并评论确认对话框
 * @param noteId 笔记ID
 */
private void showMergeCommentsConfirmDialog(long noteId) {
    if (callback == null) {
        return;
    }

    Context context = callback.getContext();
    if (context == null) {
        return;
    }

    AlertDialog.Builder builder = new AlertDialog.Builder(context);
    builder.setTitle("确认合并");
    builder.setMessage("确定要将所有追加内容合并到笔记正文吗？合并后追加内容将被删除。");

    builder.setPositiveButton("确认合并", (dialog, which) -> {
        performMergeComments(noteId);
    });

    builder.setNegativeButton("取消", null);
    builder.show();
}
```

- [ ] **Step 4: 添加 performMergeComments 方法**

在 NoteListManager.java 文件中添加以下方法：

```java
/**
 * 执行合并评论到笔记的操作
 * @param noteId 笔记ID
 */
private void performMergeComments(long noteId) {
    if (callback == null) {
        return;
    }

    NoteDbHelper dbHelper = callback.getDbHelper();
    Context context = callback.getContext();
    if (dbHelper == null || context == null) {
        return;
    }

    try {
        boolean success = dbHelper.mergeCommentsToNote(noteId);
        if (success) {
            Toast.makeText(context, "合并成功", Toast.LENGTH_SHORT).show();
            // 刷新笔记显示
            refreshNoteView(noteId);
        } else {
            Toast.makeText(context, "合并失败", Toast.LENGTH_SHORT).show();
        }
    } catch (Exception e) {
        Toast.makeText(context, "合并失败: " + e.getMessage(), Toast.LENGTH_SHORT).show();
    }
}
```

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/person/notfresh/noteplus/manager/NoteListManager.java
git commit -m "feat: 添加合并评论到笔记功能到菜单

- 在笔记菜单中添加"合并评论"选项（有评论时显示）
- 添加确认对话框和合并处理逻辑

Co-Authored-By: Claude <noreply@anthropic.com>"
```

---

## 测试验证

完成实现后，测试以下场景：

1. **无评论的笔记**：菜单中不显示"合并评论"选项
2. **有评论的笔记**：菜单中显示"合并评论"选项
3. **合并操作**：点击后评论内容正确追加到笔记末尾，带时间戳和编号
4. **合并后**：评论被删除，笔记内容更新
