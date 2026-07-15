# Timeline 长按统计功能设计

## 概述

在 Timeline 工具栏按钮上长按，弹出对话框显示最近 24 小时内的统计数据：笔记数、追加数、字数、以及按新增关联时间筛选的标签列表。

## 功能详情

### 1. 全局设置

在 `dialog_global_settings.xml` 中添加统计范围选项：

| 配置项 | 类型 | 说明 |
|--------|------|------|
| `KEY_STATISTICS_SCOPE` | Spinner | `project`（当前项目）或 `all`（全部项目） |

默认值：`project`

### 2. 交互方式

- **触发方式**：`action_timeline` 按钮设置 `setOnLongClickListener`
- **显示内容**：AlertDialog 展示统计数据

### 3. 统计弹窗内容

```
┌─────────────────────────────┐
│ 最近24小时统计               │
├─────────────────────────────┤
│ 笔记数：12 条                │
│ 追加数：28 条               │
│ 字数：3,456 字              │
├─────────────────────────────┤
│ 标签（按新增关联时间）：      │
│ • 工作                     │
│ • 重要                     │
│ • #meeting                 │
├─────────────────────────────┤
│              [关闭]         │
└─────────────────────────────┘
```

### 4. 数据计算逻辑

| 统计项 | 筛选方式 | 数据来源 |
|--------|----------|----------|
| 笔记数 | 最近24小时内创建的笔记 | `notes.timestamp` |
| 追加数 | 最近24小时内的评论 | `note_comments.timestamp` |
| 字数 | 最近24小时内笔记的content总字符数 | `notes.content` 长度求和 |
| 标签 | 最近24小时内新增的标签关联，按关联时间去重获取标签名 | `note_tags` JOIN `tags` |

### 5. 数据库查询

在 `NoteDbHelper` 中添加以下方法：

```java
// 获取最近24小时内的笔记数
public int getNotesCountInLast24Hours(String project, boolean isAllProjects)

// 获取最近24小时内的评论数
public int getCommentsCountInLast24Hours(String project, boolean isAllProjects)

// 获取最近24小时内的笔记总字数
public int getTotalContentLengthInLast24Hours(String project, boolean isAllProjects)

// 获取最近24小时内新增的标签列表（去重）
public List<Tag> getTagsAddedInLast24Hours(String project, boolean isAllProjects)
```

### 6. 核心代码位置

| 文件 | 修改内容 |
|------|----------|
| `res/layout/dialog_global_settings.xml` | 添加统计范围Spinner |
| `db/NoteDbHelper.java` | 添加统计查询方法 |
| `MainActivity.java` | 实现长按监听，显示统计弹窗 |
| `GlobalSettingsManager.java`（如有） | 存储统计范围配置 |

## 实现步骤

1. 在 `NoteDbHelper` 添加统计查询方法
2. 在 `dialog_global_settings.xml` 添加Spinner
3. 在 `MainActivity` 中读取/保存统计范围配置
4. 在 `MainActivity` 中为 `action_timeline` 添加长按监听
5. 实现统计弹窗的 UI 和逻辑
