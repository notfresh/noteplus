package person.notfresh.noteplus.search;

import android.content.Context;
import android.database.Cursor;
import android.util.Log;

import org.apache.lucene.analysis.Analyzer;
import org.apache.lucene.document.Document;
import org.apache.lucene.document.Field;
import org.apache.lucene.document.LongPoint;
import org.apache.lucene.document.StoredField;
import org.apache.lucene.document.TextField;
import org.apache.lucene.index.IndexWriter;
import org.apache.lucene.index.IndexWriterConfig;
import org.apache.lucene.index.Term;
import org.apache.lucene.store.AlreadyClosedException;
import org.apache.lucene.store.Directory;
import org.apache.lucene.store.SimpleFSLockFactory;
import org.wltea.analyzer.lucene.IKAnalyzer;

import java.io.Closeable;
import java.io.File;
import java.io.IOException;
import java.util.List;

import person.notfresh.noteplus.db.NoteDbHelper;
import person.notfresh.noteplus.db.ProjectContextManager;

/**
 * 笔记索引构建器
 * 负责构建和更新 Lucene 索引
 *
 * <p><b>线程安全注意事项：</b>IndexWriter 不是线程安全的。
 * 多个线程共享同一个 NoteIndexer 实例调用索引操作可能导致数据损坏或异常。
 * 每个线程应使用独立的 NoteIndexer 实例，或在外部进行同步控制。
 */
public class NoteIndexer implements Closeable {
    private static final String TAG = "NoteIndexer";
    public static final String INDEX_DIR = "search_index";
    private static final String FIELD_ID = "id";
    private static final String FIELD_CONTENT = "content";
    private static final String FIELD_TIMESTAMP = "timestamp";
    private static final String FIELD_PROJECT_NAME = "projectName";
    public static final String FIELD_TAGS = "tags";

    private final Context context;
    private final ProjectContextManager projectContextManager;
    private Analyzer analyzer;
    private Directory indexDirectory;
    private IndexWriter indexWriter;

    public NoteIndexer(Context context, ProjectContextManager projectContextManager) {
        this.context = context.getApplicationContext();
        this.projectContextManager = projectContextManager;
        initIndex();
    }

    private void initIndex() {
        try {
            File indexDir = new File(context.getFilesDir(), INDEX_DIR);
            if (!indexDir.exists()) {
                indexDir.mkdirs();
            }
            indexDirectory = new org.apache.lucene.store.NIOFSDirectory(indexDir.toPath());
            analyzer = new IKAnalyzer(true);
            IndexWriterConfig config = new IndexWriterConfig(analyzer);
            indexWriter = new IndexWriter(indexDirectory, config);
            Log.i(TAG, "索引初始化成功，索引目录: " + indexDir.getAbsolutePath());
        } catch (IOException e) {
            Log.e(TAG, "索引初始化失败", e);
        }
    }

    /**
     * 为指定笔记构建索引
     * @param noteId 笔记ID
     * @param content 笔记内容
     * @param timestamp 时间戳
     * @param projectName 项目名称
     * @return 是否成功
     */
    public boolean indexNote(long noteId, String content, long timestamp, String projectName) {
        if (indexWriter == null) {
            Log.e(TAG, "索引写入器未初始化");
            return false;
        }
        try {
            // 先删除旧文档（如果存在）
            indexWriter.deleteDocuments(new Term(FIELD_ID, String.valueOf(noteId)));

            // 创建新文档
            Document doc = new Document();
            doc.add(new LongPoint(FIELD_ID, noteId));
            doc.add(new StoredField(FIELD_ID, noteId));
            doc.add(new TextField(FIELD_CONTENT, content, Field.Store.YES));
            doc.add(new LongPoint(FIELD_TIMESTAMP, timestamp));
            doc.add(new StoredField(FIELD_TIMESTAMP, timestamp));
            doc.add(new StoredField(FIELD_PROJECT_NAME, projectName));

            // 获取笔记的标签并添加到索引
            StringBuilder tagsBuilder = new StringBuilder();
            Cursor tagsCursor = null;
            try {
                NoteDbHelper noteDbHelper = projectContextManager.getDbHelperForProject(projectName);
                if (noteDbHelper != null) {
                    tagsCursor = noteDbHelper.getTagsForNote(noteId);
                    if (tagsCursor != null) {
                        while (tagsCursor.moveToNext()) {
                            int nameIndex = tagsCursor.getColumnIndex(NoteDbHelper.COLUMN_TAG_NAME);
                            if (nameIndex >= 0) {
                                String tagName = tagsCursor.getString(nameIndex);
                                if (tagName != null && !tagName.isEmpty()) {
                                    if (tagsBuilder.length() > 0) {
                                        tagsBuilder.append(" ");
                                    }
                                    tagsBuilder.append(tagName);
                                }
                            }
                        }
                        tagsCursor.close();
                    }
                }
            } catch (Exception e) {
                Log.e(TAG, "获取笔记标签失败 noteId=" + noteId, e);
            } finally {
                if (tagsCursor != null && !tagsCursor.isClosed()) {
                    tagsCursor.close();
                }
            }
            String tagsString = tagsBuilder.toString();
            doc.add(new TextField(FIELD_TAGS, tagsString, Field.Store.YES));

            indexWriter.addDocument(doc);
            indexWriter.commit();

            // 标记为已索引（使用对应项目的dbHelper）
            NoteDbHelper noteDbHelper = projectContextManager.getDbHelperForProject(projectName);
            if (noteDbHelper != null) {
                noteDbHelper.markNoteIndexed(noteId);
            }
            Log.d(TAG, "笔记 " + noteId + " 索引构建成功");
            return true;
        } catch (AlreadyClosedException e) {
            Log.w(TAG, "索引写入器已关闭，跳过笔记 " + noteId);
            return false;
        } catch (IOException e) {
            Log.e(TAG, "笔记 " + noteId + " 索引构建失败", e);
            return false;
        }
    }

    /**
     * 从索引中删除指定笔记（仅从索引中删除，不处理数据库标记）
     * @param noteId 笔记ID
     * @return 是否成功
     */
    public boolean deleteNoteIndex(long noteId) {
        if (indexWriter == null) {
            Log.e(TAG, "索引写入器未初始化");
            return false;
        }
        try {
            indexWriter.deleteDocuments(new Term(FIELD_ID, String.valueOf(noteId)));
            indexWriter.commit();
            Log.d(TAG, "笔记 " + noteId + " 从索引中删除");
            return true;
        } catch (IOException e) {
            Log.e(TAG, "删除笔记 " + noteId + " 索引失败", e);
            return false;
        }
    }

    /**
     * 批量构建未索引笔记的索引（跨所有项目）
     * @param progressCallback 进度回调 (current, total)
     * @return 成功构建的数量
     */
    public int indexUnindexedNotes(java.util.function.BiConsumer<Integer, Integer> progressCallback) {
        List<String> projects = projectContextManager.getProjectList();
        int count = 0;
        int total = 0;

        // 先统计所有未索引笔记总数
        for (String projectName : projects) {
            NoteDbHelper dbHelper = projectContextManager.getDbHelperForProject(projectName);
            if (dbHelper != null) {
                total += dbHelper.getUnindexedNotes().getCount();
            }
        }
        Log.i(TAG, "发现 " + total + " 条未索引笔记（跨 " + projects.size() + " 个项目）");

        // 遍历所有项目索引
        for (String projectName : projects) {
            NoteDbHelper dbHelper = projectContextManager.getDbHelperForProject(projectName);
            if (dbHelper == null) {
                continue;
            }

            Cursor cursor = dbHelper.getUnindexedNotes();
            try {
                while (cursor.moveToNext()) {
                    long noteId = cursor.getLong(cursor.getColumnIndexOrThrow("_id"));
                    // 获取笔记完整信息
                    Cursor noteCursor = dbHelper.getWritableDatabase().query(
                            NoteDbHelper.TABLE_NOTES,
                            new String[]{NoteDbHelper.COLUMN_CONTENT, NoteDbHelper.COLUMN_TIMESTAMP},
                            NoteDbHelper.COLUMN_ID + "=?",
                            new String[]{String.valueOf(noteId)},
                            null, null, null
                    );
                    if (noteCursor != null && noteCursor.moveToFirst()) {
                        String content = noteCursor.getString(noteCursor.getColumnIndexOrThrow(NoteDbHelper.COLUMN_CONTENT));
                        long timestamp = noteCursor.getLong(noteCursor.getColumnIndexOrThrow(NoteDbHelper.COLUMN_TIMESTAMP));
                        if (indexNote(noteId, content, timestamp, projectName)) {
                            count++;
                        }
                        noteCursor.close();
                    }
                    if (progressCallback != null) {
                        progressCallback.accept(count, total);
                    }
                }
            } finally {
                cursor.close();
            }
        }
        Log.i(TAG, "批量索引构建完成，成功 " + count + " 条");
        return count;
    }

    /**
     * 关闭索引写入器并释放资源
     */
    @Override
    public void close() {
        try {
            if (indexWriter != null) {
                indexWriter.close();
            }
            if (analyzer != null) {
                analyzer.close();
            }
            if (indexDirectory != null) {
                indexDirectory.close();
            }
        } catch (IOException e) {
            Log.e(TAG, "关闭索引写入器失败", e);
        }
    }
}