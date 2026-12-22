package person.notfresh.noteplus.manager;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.util.Log;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import person.notfresh.noteplus.core.model.AudioAttachment;
import person.notfresh.noteplus.db.NoteDbHelper;

/**
 * 跨项目搬运笔记的引擎 —— 「移动」和「复制」共用同一份实现。
 *
 * <p><b>为什么抽出来</b>:移动和复制的差别只有两点:
 * ① 源笔记要不要删(移动删 / 复制留)
 * ② 附件文件要不要复制(复制要 —— 否则源笔记删掉后副本的图片也没了)
 * 其余(插笔记 / 拷时间区间 / 拷标签 / 拷评论 / 拷图片音频路径)完全一样。
 * 两份实现必然漂移 —— 比如以后给笔记加了新字段,只改一处就静默丢数据。
 *
 * <p><b>为什么附件要物理复制</b>:图片/音频存在应用私有目录
 * ({@code files/note_images} / {@code files/note_audio}),数据库里只存路径。
 * {@link NoteDbHelper#deleteNote(long)} 删除笔记时会连物理文件一起删。
 * 若副本只存同一份路径引用,源笔记一删,副本的图片就变空图 —— 静默坏数据。
 *
 * <p><b>不碰的</b>:不改任何 schema、不加新表、不引入新依赖。
 */
public final class NoteTransfer {

    private static final String TAG = "NoteTransfer";

    /** 附件目录名(与 MainActivity 录制/保存图片时一致)。 */
    private static final String IMAGE_DIR = "note_images";
    private static final String AUDIO_DIR = "note_audio";

    /** 单个笔记的搬运结果。 */
    public static class Result {
        /** 成功的笔记数。 */
        public int successCount;
        /** 失败的笔记数。 */
        public int failedCount;
        /** 目标项目中新建的笔记 id(索引用)。 */
        public final List<Long> newNoteIds = new ArrayList<>();

        public int total() {
            return successCount + failedCount;
        }
    }

    private NoteTransfer() {
    }

    /**
     * 把笔记从源项目搬到目标项目。
     *
     * @param context       用来做附件文件复制
     * @param sourceHelper  源项目数据库
     * @param targetHelper  目标项目数据库
     * @param noteIds       要搬运的笔记 id
     * @param deleteSource  true = 移动(删源笔记);false = 复制(保留源笔记)
     * @param copyFiles     true = 物理复制附件文件(复制必须 true;
     *                     移动时附件留在原处,只需搬路径,传 false 省一次 IO)
     */
    public static Result transfer(Context context,
                                  NoteDbHelper sourceHelper,
                                  NoteDbHelper targetHelper,
                                  List<Long> noteIds,
                                  boolean deleteSource,
                                  boolean copyFiles) {
        return transfer(context, sourceHelper, targetHelper, noteIds, deleteSource, copyFiles, null, null);
    }

    /**
     * 把笔记从源项目搬到目标项目(带目标关联迁移)。
     *
     * @param fromProject 源项目名(用于搬目标关联;null = 不搬目标关联)
     * @param toProject   目标项目名
     */
    public static Result transfer(Context context,
                                  NoteDbHelper sourceHelper,
                                  NoteDbHelper targetHelper,
                                  List<Long> noteIds,
                                  boolean deleteSource,
                                  boolean copyFiles,
                                  String fromProject,
                                  String toProject) {
        Result result = new Result();
        if (sourceHelper == null || targetHelper == null || noteIds == null) {
            return result;
        }

        SQLiteDatabase sourceDb = sourceHelper.getReadableDatabase();
        SQLiteDatabase targetDb = targetHelper.getWritableDatabase();

        // 源和目标是同一个库 → 复制没有意义(插进去又删掉,等于没动)
        boolean sameDb = sourceHelper == targetHelper;

        targetDb.beginTransaction();
        if (!sameDb) {
            sourceDb.beginTransaction();
        }
        try {
            for (Long noteId : noteIds) {
                try {
                    long newNoteId = copyNote(sourceDb, targetDb, sourceHelper, targetHelper,
                            context, noteId, copyFiles);
                    if (newNoteId != -1) {
                        result.successCount++;
                        result.newNoteIds.add(newNoteId);
                        // 目标关联跟着笔记走:复制 → 源关联保留、副本也挂;移动 → 关联改挂到新项目
                        transferGoalLink(context, noteId, newNoteId, fromProject, toProject, deleteSource);
                        if (deleteSource) {
                            // 移动:删源笔记的关联数据(附件文件已在上面处理过)
                            deleteSourceNote(sourceDb, sourceHelper, noteId);
                        }
                    } else {
                        result.failedCount++;
                    }
                } catch (Exception e) {
                    result.failedCount++;
                    Log.e(TAG, "搬运笔记 " + noteId + " 失败", e);
                }
            }
            targetDb.setTransactionSuccessful();
            if (!sameDb) {
                sourceDb.setTransactionSuccessful();
            }
        } catch (Exception e) {
            Log.e(TAG, "搬运事务失败", e);
        } finally {
            targetDb.endTransaction();
            if (!sameDb) {
                sourceDb.endTransaction();
            }
        }
        return result;
    }

    /**
     * 目标关联跟着笔记走。
     *
     * <p>移动:把关联行改挂到目标项目(源项目那边的行删掉,否则同一条笔记在两个项目里
     * 各挂一次,统计翻倍)。
     * <p>复制:源关联保留不动,给副本在目标项目里也挂一条。
     *
     * <p>目标关联存在全局库,不在项目库里 —— 所以走 GoalManager 而不是直接写库。
     */
    private static void transferGoalLink(Context context, long sourceNoteId, long targetNoteId,
                                         String fromProject, String toProject,
                                         boolean isMove) {
        if (context == null || fromProject == null || toProject == null
                || fromProject.isEmpty() || toProject.isEmpty()) {
            return;
        }
        try {
            GoalManager goalManager = GoalManager.getInstance(context);
            if (isMove) {
                goalManager.moveNoteLink(sourceNoteId, fromProject, toProject);
            } else {
                goalManager.copyNoteLink(sourceNoteId, fromProject, toProject);
            }
        } catch (Exception e) {
            Log.e(TAG, "迁移目标关联失败", e);
        }
    }

    /**
     * 把单条笔记的内容复制到目标库,返回新笔记 id(失败返回 -1)。
     *
     * <p>复制的内容:笔记本体 / 时间区间 / 标签关联 / 评论(含嵌套父子关系)/
     * 图片路径 / 音频路径。
     */
    private static long copyNote(SQLiteDatabase sourceDb,
                                 SQLiteDatabase targetDb,
                                 NoteDbHelper sourceHelper,
                                 NoteDbHelper targetHelper,
                                 Context context,
                                 long noteId,
                                 boolean copyFiles) {
        // 1. 读源笔记本体
        Cursor noteCursor = sourceDb.query(
                NoteDbHelper.TABLE_NOTES,
                new String[]{NoteDbHelper.COLUMN_CONTENT, NoteDbHelper.COLUMN_TIMESTAMP,
                        NoteDbHelper.COLUMN_COST, NoteDbHelper.COLUMN_IS_PINNED,
                        NoteDbHelper.COLUMN_IS_ARCHIVED, NoteDbHelper.COLUMN_ARCHIVED_AT},
                NoteDbHelper.COLUMN_ID + " = ?",
                new String[]{String.valueOf(noteId)},
                null, null, null);

        if (noteCursor == null || !noteCursor.moveToFirst()) {
            if (noteCursor != null) {
                noteCursor.close();
            }
            return -1;
        }
        String content = noteCursor.getString(noteCursor.getColumnIndexOrThrow(NoteDbHelper.COLUMN_CONTENT));
        long timestamp = noteCursor.getLong(noteCursor.getColumnIndexOrThrow(NoteDbHelper.COLUMN_TIMESTAMP));
        double cost = noteCursor.getDouble(noteCursor.getColumnIndexOrThrow(NoteDbHelper.COLUMN_COST));
        int isPinned = noteCursor.getInt(noteCursor.getColumnIndexOrThrow(NoteDbHelper.COLUMN_IS_PINNED));
        int isArchived = noteCursor.getInt(noteCursor.getColumnIndexOrThrow(NoteDbHelper.COLUMN_IS_ARCHIVED));
        long archivedAt = noteCursor.getLong(noteCursor.getColumnIndexOrThrow(NoteDbHelper.COLUMN_ARCHIVED_AT));
        noteCursor.close();

        // 2. 插入目标笔记
        ContentValues values = new ContentValues();
        values.put(NoteDbHelper.COLUMN_CONTENT, content);
        values.put(NoteDbHelper.COLUMN_TIMESTAMP, timestamp);
        values.put(NoteDbHelper.COLUMN_COST, cost);
        values.put(NoteDbHelper.COLUMN_IS_PINNED, isPinned);
        values.put(NoteDbHelper.COLUMN_IS_ARCHIVED, isArchived);
        values.put(NoteDbHelper.COLUMN_ARCHIVED_AT, archivedAt);
        long newNoteId = targetDb.insert(NoteDbHelper.TABLE_NOTES, null, values);
        if (newNoteId == -1) {
            return -1;
        }

        // 3. 时间区间
        Cursor timeRangeCursor = sourceHelper.getTimeRangesForNote(noteId);
        if (timeRangeCursor != null && timeRangeCursor.moveToFirst()) {
            long startTime = timeRangeCursor.getLong(timeRangeCursor.getColumnIndexOrThrow(NoteDbHelper.COLUMN_START_TIME));
            long endTime = timeRangeCursor.getLong(timeRangeCursor.getColumnIndexOrThrow(NoteDbHelper.COLUMN_END_TIME));
            targetHelper.saveTimeRange(newNoteId, startTime, endTime);
        }
        if (timeRangeCursor != null) {
            timeRangeCursor.close();
        }

        // 4. 标签关联(目标项目没有的标签就建一个)
        Cursor tagsCursor = sourceHelper.getTagsForNote(noteId);
        if (tagsCursor != null) {
            while (tagsCursor.moveToNext()) {
                String tagName = tagsCursor.getString(tagsCursor.getColumnIndexOrThrow(NoteDbHelper.COLUMN_TAG_NAME));
                String tagColor = tagsCursor.getString(tagsCursor.getColumnIndexOrThrow(NoteDbHelper.COLUMN_TAG_COLOR));
                long tagId = targetHelper.getTagIdByName(tagName);
                if (tagId == -1) {
                    tagId = targetHelper.addTag(tagName, tagColor);
                }
                if (tagId != -1) {
                    targetHelper.linkNoteToTag(newNoteId, tagId);
                }
            }
            tagsCursor.close();
        }

        // 5. 评论(有嵌套父子关系 → 需要维护 id 映射)
        copyComments(sourceDb, targetDb, noteId, newNoteId);

        // 6. 图片路径(copyFiles=true 时物理复制文件)
        List<String> imagePaths = sourceHelper.getNoteImagePaths(noteId);
        if (imagePaths != null) {
            for (String imagePath : imagePaths) {
                String newPath = copyFiles
                        ? copyAttachmentFile(context, imagePath, IMAGE_DIR)
                        : imagePath;
                if (newPath != null) {
                    targetHelper.insertNoteImage(newNoteId, newPath);
                }
            }
        }

        // 7. 音频路径(同上)
        List<AudioAttachment> audioItems = sourceHelper.getNoteAudioItems(noteId);
        if (audioItems != null) {
            for (AudioAttachment item : audioItems) {
                if (item == null || item.getPath() == null) {
                    continue;
                }
                String newPath = copyFiles
                        ? copyAttachmentFile(context, item.getPath(), AUDIO_DIR)
                        : item.getPath();
                if (newPath != null) {
                    targetHelper.insertNoteAudio(newNoteId, newPath, item.getDurationMs());
                }
            }
        }

        return newNoteId;
    }

    /**
     * 复制评论(含嵌套父子关系)。
     *
     * <p>按时间正序遍历 → 父评论一定先于子评论被复制,
     * 用 id 映射把父评论 id 换成新库里的 id。
     */
    private static void copyComments(SQLiteDatabase sourceDb,
                                    SQLiteDatabase targetDb,
                                    long sourceNoteId,
                                    long targetNoteId) {
        Map<Long, Long> commentIdMap = new HashMap<>();
        Cursor commentsCursor = sourceDb.query(
                NoteDbHelper.TABLE_NOTE_COMMENTS,
                new String[]{
                        NoteDbHelper.COLUMN_COMMENT_ID,
                        NoteDbHelper.COLUMN_PARENT_COMMENT_ID,
                        NoteDbHelper.COLUMN_COMMENT_CONTENT,
                        NoteDbHelper.COLUMN_COMMENT_TIMESTAMP,
                        NoteDbHelper.COLUMN_COMMENT_COST},
                NoteDbHelper.COLUMN_COMMENT_NOTE_ID + " = ?",
                new String[]{String.valueOf(sourceNoteId)},
                null, null,
                NoteDbHelper.COLUMN_COMMENT_TIMESTAMP + " ASC");

        if (commentsCursor == null) {
            return;
        }
        while (commentsCursor.moveToNext()) {
            long oldCommentId = commentsCursor.getLong(
                    commentsCursor.getColumnIndexOrThrow(NoteDbHelper.COLUMN_COMMENT_ID));
            int parentIdIndex = commentsCursor.getColumnIndexOrThrow(NoteDbHelper.COLUMN_PARENT_COMMENT_ID);
            String commentContent = commentsCursor.getString(
                    commentsCursor.getColumnIndexOrThrow(NoteDbHelper.COLUMN_COMMENT_CONTENT));
            long commentTimestamp = commentsCursor.getLong(
                    commentsCursor.getColumnIndexOrThrow(NoteDbHelper.COLUMN_COMMENT_TIMESTAMP));
            double commentCost = commentsCursor.getDouble(
                    commentsCursor.getColumnIndexOrThrow(NoteDbHelper.COLUMN_COMMENT_COST));

            Long newParentCommentId = null;
            if (!commentsCursor.isNull(parentIdIndex)) {
                long oldParentCommentId = commentsCursor.getLong(parentIdIndex);
                newParentCommentId = commentIdMap.get(oldParentCommentId);
                if (newParentCommentId == null) {
                    // 父评论没复制成功(数据异常)→ 跳过这条,否则会挂到不存在的父节点
                    continue;
                }
            }

            ContentValues commentValues = new ContentValues();
            commentValues.put(NoteDbHelper.COLUMN_COMMENT_NOTE_ID, targetNoteId);
            if (newParentCommentId != null) {
                commentValues.put(NoteDbHelper.COLUMN_PARENT_COMMENT_ID, newParentCommentId);
            }
            commentValues.put(NoteDbHelper.COLUMN_COMMENT_CONTENT, commentContent);
            commentValues.put(NoteDbHelper.COLUMN_COMMENT_TIMESTAMP, commentTimestamp);
            commentValues.put(NoteDbHelper.COLUMN_COMMENT_COST, commentCost);

            long newCommentId = targetDb.insert(NoteDbHelper.TABLE_NOTE_COMMENTS, null, commentValues);
            if (newCommentId != -1) {
                commentIdMap.put(oldCommentId, newCommentId);
            }
        }
        commentsCursor.close();
    }

    /**
     * 删掉源笔记的关联数据(笔记本体 + 标签关联 + 时间区间 + 评论 + 图片/音频记录)。
     *
     * <p>注意:这里不删物理文件 —— 移动时附件留在原处(路径不变),
     * 复制时源笔记根本不删。
     */
    private static void deleteSourceNote(SQLiteDatabase sourceDb, NoteDbHelper sourceHelper, long noteId) {
        sourceDb.delete(NoteDbHelper.TABLE_NOTE_TAGS,
                NoteDbHelper.COLUMN_RECORD_ID + " = ?", new String[]{String.valueOf(noteId)});
        sourceDb.delete(NoteDbHelper.TABLE_TIME_RANGES,
                NoteDbHelper.COLUMN_NOTE_ID + " = ?", new String[]{String.valueOf(noteId)});
        sourceDb.delete(NoteDbHelper.TABLE_NOTE_COMMENTS,
                NoteDbHelper.COLUMN_COMMENT_NOTE_ID + " = ?", new String[]{String.valueOf(noteId)});
        sourceDb.delete(NoteDbHelper.TABLE_NOTE_IMAGES,
                NoteDbHelper.COLUMN_IMAGE_NOTE_ID + " = ?", new String[]{String.valueOf(noteId)});
        sourceDb.delete(NoteDbHelper.TABLE_NOTE_AUDIO,
                NoteDbHelper.COLUMN_AUDIO_NOTE_ID + " = ?", new String[]{String.valueOf(noteId)});
        sourceDb.delete(NoteDbHelper.TABLE_NOTES,
                NoteDbHelper.COLUMN_ID + " = ?", new String[]{String.valueOf(noteId)});
    }

    /**
     * 物理复制一个附件文件到目标目录,返回新文件路径(失败返回 null)。
     *
     * <p>文件名用「原名 + 复制后缀 + 时间戳」,避免和原文件重名互相覆盖。
     */
    static String copyAttachmentFile(Context context, String srcPath, String targetDirName) {
        if (context == null) {
            return null;
        }
        return copyAttachmentFileTo(new File(context.getFilesDir(), targetDirName), srcPath);
    }

    /**
     * 物理复制一个附件文件到目标目录,返回新文件路径(失败返回 null)。
     *
     * <p>纯 File 版本,不依赖 Android Context —— 这样能直接跑单测。
     * 文件名用「原名 + 复制后缀 + 时间戳」,避免和原文件重名互相覆盖。
     *
     * @param targetDir 目标目录(不存在会自动创建)
     * @param srcPath   源文件绝对路径
     */
    static String copyAttachmentFileTo(File targetDir, String srcPath) {
        if (targetDir == null || srcPath == null) {
            return null;
        }
        File src = new File(srcPath);
        if (!src.exists() || !src.isFile()) {
            return null;
        }
        try {
            if (!targetDir.exists() && !targetDir.mkdirs()) {
                return null;
            }
            String srcName = src.getName();
            int dot = srcName.lastIndexOf('.');
            String base = dot > 0 ? srcName.substring(0, dot) : srcName;
            String ext = dot > 0 ? srcName.substring(dot) : "";
            File dst = new File(targetDir, base + "_copy_" + System.currentTimeMillis() + ext);

            try (InputStream in = new FileInputStream(src);
                 OutputStream out = new FileOutputStream(dst)) {
                byte[] buffer = new byte[8192];
                int read;
                while ((read = in.read(buffer)) != -1) {
                    out.write(buffer, 0, read);
                }
            }
            return dst.getAbsolutePath();
        } catch (IOException e) {
            Log.e(TAG, "复制附件文件失败: " + srcPath, e);
            return null;
        }
    }
}
