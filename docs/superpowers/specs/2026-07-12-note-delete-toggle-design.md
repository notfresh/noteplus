# 笔记删除功能开关 — 设计方案

## 背景

用户需要一种保护机制，防止误操作删除笔记。现有的物理删除功能保持不变，只需通过全局开关控制删除菜单项是否显示。

## 需求

- 全局设置 `delete_enabled`，控制长按笔记菜单中「删除」选项是否可见
- 默认值为 `"false"`（关闭），即删除功能默认隐藏
- 用户可手动开启删除功能

## 实现方案

### 1. 设置项

在 `NoteDbHelper` 的 settings 表中新增配置：

| Key | 默认值 | 说明 |
|-----|-------|------|
| `delete_enabled` | `"false"` | 删除功能开关 |

读取方式复用现有 `getSetting()` 方法。

### 2. 菜单项控制

在 `NoteListManager` 的长按菜单构建逻辑中：

```java
// 伪代码
if (dbHelper.getSetting("delete_enabled", "false").equals("true")) {
    // 添加"删除"菜单项
}
```

### 3. 归档按钮和已归档列表

- 归档按钮始终显示（不受此开关影响）
- 已归档列表始终可访问（不受此开关影响）

## 文件变更

| 文件 | 变更 |
|------|------|
| `NoteDbHelper.java` | 新增 `KEY_DELETE_ENABLED` 常量 |
| `NoteListManager.java` | 修改长按菜单，条件显示删除选项 |
| `MainActivity.java` | 无需变更 |

## 设置入口

无专属设置页面，用户如需开启删除功能，可通过数据库工具直接修改 `delete_enabled` 值。

后续如需 UI 设置入口，可扩展已归档对话框或 Toolbar 菜单。
