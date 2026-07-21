package person.notfresh.noteplus.search;

import android.content.Context;
import android.database.Cursor;
import android.util.Log;

import org.apache.lucene.analysis.Analyzer;
import org.apache.lucene.document.Document;
import org.apache.lucene.document.LongPoint;
import org.apache.lucene.index.DirectoryReader;
import org.apache.lucene.index.IndexReader;
import org.apache.lucene.index.Term;
import org.apache.lucene.search.BooleanClause;
import org.apache.lucene.search.BooleanQuery;
import org.apache.lucene.search.IndexSearcher;
import org.apache.lucene.search.ScoreDoc;
import org.apache.lucene.search.TermQuery;
import org.apache.lucene.search.TopDocs;
import org.apache.lucene.store.Directory;
import org.wltea.analyzer.lucene.IKAnalyzer;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import person.notfresh.noteplus.db.NoteDbHelper;
import person.notfresh.noteplus.db.ProjectContextManager;

/**
 * 搜索服务
 * 负责分词和搜索查询
 */
public class SearchService {
    private static final String TAG = "SearchService";
    private static final String INDEX_DIR = "search_index";
    private static final String FIELD_ID = "id";
    private static final String FIELD_CONTENT = "content";
    private static final String FIELD_TIMESTAMP = "timestamp";
    private static final String FIELD_PROJECT_NAME = "projectName";
    private static final String FIELD_TAGS = "tags";
    private static final int MAX_SEARCH_RESULTS = 100;

    private final Context context;
    private final ProjectContextManager projectContextManager;
    private Analyzer searchAnalyzer;  // 搜索时用智能分词
    private Directory indexDirectory;
    private boolean indexInitialized = false;

    public SearchService(Context context, ProjectContextManager projectContextManager) {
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
            searchAnalyzer = new IKAnalyzer(true);
            indexInitialized = true;
        } catch (IOException e) {
            Log.e(TAG, "搜索服务初始化失败", e);
            indexInitialized = false;
        }
    }

    /**
     * 对搜索词进行分词
     * @param query 搜索词
     * @return 分词后的词列表
     */
    public List<String> tokenize(String query) {
        List<String> tokens = new ArrayList<>();
        if (query == null || query.trim().isEmpty()) {
            return tokens;
        }
        try {
            // IKAnalyzer 的 tokenStream 方法
            org.apache.lucene.analysis.TokenStream tokenStream = searchAnalyzer.tokenStream(FIELD_CONTENT, query);
            org.apache.lucene.analysis.tokenattributes.CharTermAttribute termAttr = tokenStream.addAttribute(org.apache.lucene.analysis.tokenattributes.CharTermAttribute.class);
            tokenStream.reset();
            while (tokenStream.incrementToken()) {
                String term = termAttr.toString();
                if (!term.isEmpty()) {
                    tokens.add(term);
                }
            }
            tokenStream.end();
            tokenStream.close();
        } catch (IOException e) {
            Log.e(TAG, "分词失败", e);
        }
        return tokens;
    }

    /**
     * 解析搜索词，提取字段前缀
     * @param query 原始搜索词
     * @return 解析结果，fields[0]=字段名(可为null)，fields[1]=搜索词
     */
    private String[] parseFieldPrefix(String query) {
        if (query == null || query.isEmpty()) {
            return new String[]{null, query};
        }
        java.util.regex.Pattern pattern = java.util.regex.Pattern.compile("^(\\w+):(.+)$");
        java.util.regex.Matcher matcher = pattern.matcher(query);
        if (matcher.matches()) {
            return new String[]{matcher.group(1), matcher.group(2)};
        }
        return new String[]{null, query};
    }

    /**
     * 搜索笔记
     * @param query 搜索词
     * @return 搜索结果列表
     */
    public List<SearchResult> search(String query) {
        List<SearchResult> results = new ArrayList<>();
        if (query == null || query.trim().isEmpty()) {
            return results;
        }

        if (!indexInitialized) {
            Log.e(TAG, "索引未初始化");
            return results;
        }

        // 解析字段前缀
        String[] parsed = parseFieldPrefix(query);
        String fieldName = parsed[0];
        String searchTerm = parsed[1].trim();

        if (searchTerm.isEmpty()) {
            return results;
        }

        IndexReader reader = null;
        Cursor noteCursor = null;
        try {
            BooleanQuery finalQuery;

            if (fieldName != null) {
                // 有字段前缀，精确字段搜索
                finalQuery = buildFieldQuery(fieldName, searchTerm);
            } else {
                // 无前缀，混合搜索
                finalQuery = buildMixedQuery(searchTerm);
            }

            if (finalQuery == null) {
                Log.d(TAG, "无法构建查询");
                return results;
            }

            // 执行搜索
            reader = DirectoryReader.open(indexDirectory);
            IndexSearcher searcher = new IndexSearcher(reader);
            TopDocs topDocs = searcher.search(finalQuery, MAX_SEARCH_RESULTS);

            Log.d(TAG, "找到 " + topDocs.totalHits + " 条匹配结果");

            // 获取分词结果用于高亮
            List<String> tokens = fieldName == null ? tokenize(searchTerm) : new ArrayList<>();
            boolean shouldHighlight = fieldName == null;

            // 处理结果
            for (ScoreDoc scoreDoc : topDocs.scoreDocs) {
                Document doc = searcher.doc(scoreDoc.doc);
                long noteId = doc.getField(FIELD_ID).numericValue().longValue();
                String content = doc.getField(FIELD_CONTENT).stringValue();
                long timestamp = doc.getField(FIELD_TIMESTAMP).numericValue().longValue();
                org.apache.lucene.index.IndexableField projectNameField = doc.getField(FIELD_PROJECT_NAME);
                String projectName = projectNameField != null ? projectNameField.stringValue() : "default";

                NoteDbHelper noteDbHelper = projectContextManager.getDbHelperForProject(projectName);
                if (noteDbHelper == null) {
                    Log.w(TAG, "无法获取项目 " + projectName + " 的数据库Helper，跳过该结果");
                    continue;
                }

                noteCursor = noteDbHelper.getWritableDatabase().query(
                        NoteDbHelper.TABLE_NOTES,
                        new String[]{NoteDbHelper.COLUMN_ID, NoteDbHelper.COLUMN_CONTENT,
                                NoteDbHelper.COLUMN_TIMESTAMP, NoteDbHelper.COLUMN_COST,
                                NoteDbHelper.COLUMN_IS_PINNED},
                        NoteDbHelper.COLUMN_ID + "=?",
                        new String[]{String.valueOf(noteId)},
                        null, null, null
                );

                person.notfresh.noteplus.core.model.Note note = null;
                if (noteCursor != null && noteCursor.moveToFirst()) {
                    note = new person.notfresh.noteplus.core.model.Note(
                            noteCursor.getLong(noteCursor.getColumnIndexOrThrow(NoteDbHelper.COLUMN_ID)),
                            noteCursor.getString(noteCursor.getColumnIndexOrThrow(NoteDbHelper.COLUMN_CONTENT)),
                            noteCursor.getLong(noteCursor.getColumnIndexOrThrow(NoteDbHelper.COLUMN_TIMESTAMP)),
                            noteCursor.getDouble(noteCursor.getColumnIndexOrThrow(NoteDbHelper.COLUMN_COST)),
                            noteCursor.getInt(noteCursor.getColumnIndexOrThrow(NoteDbHelper.COLUMN_IS_PINNED)) == 1
                    );
                    note.setProjectName(projectName);
                }

                if (noteCursor != null) {
                    noteCursor.close();
                    noteCursor = null;
                }

                if (note != null) {
                    String highlighted = shouldHighlight ? highlightContent(content, tokens) : content;
                    if (highlighted.length() > 200) {
                        highlighted = highlighted.substring(0, 200) + "...";
                    }
                    results.add(new SearchResult(note, highlighted, scoreDoc.score));
                }
            }

        } catch (IOException e) {
            Log.e(TAG, "搜索失败", e);
        } finally {
            if (reader != null) {
                try {
                    reader.close();
                } catch (IOException e) {
                    Log.e(TAG, "关闭 reader 失败", e);
                }
            }
            if (noteCursor != null) {
                noteCursor.close();
            }
        }

        return results;
    }

    /**
     * 构建精确字段搜索 query
     */
    private BooleanQuery buildFieldQuery(String fieldName, String searchTerm) {
        switch (fieldName) {
            case "tag":
                // tags 字段：使用 TermQuery 精确匹配
                return new BooleanQuery.Builder()
                        .add(new BooleanClause(
                                new TermQuery(new Term(FIELD_TAGS, searchTerm)),
                                BooleanClause.Occur.MUST
                        ))
                        .build();
            case "content":
                // content 字段：分词后搜索
                List<String> tokens = tokenize(searchTerm);
                BooleanQuery.Builder contentQuery = new BooleanQuery.Builder();
                for (String token : tokens) {
                    contentQuery.add(new BooleanClause(
                            new TermQuery(new Term(FIELD_CONTENT, token)),
                            BooleanClause.Occur.MUST
                    ));
                }
                return contentQuery.build();
            default:
                return null;
        }
    }

    /**
     * 构建混合搜索 query（无前缀时使用）
     * 同时搜索 content 和 tags，tags 设置更高权重
     */
    private BooleanQuery buildMixedQuery(String searchTerm) {
        List<String> tokens = tokenize(searchTerm);
        if (tokens.isEmpty()) {
            return null;
        }

        BooleanQuery.Builder boolQuery = new BooleanQuery.Builder();

        // content 子句（分词搜索）
        BooleanQuery.Builder contentQuery = new BooleanQuery.Builder();
        for (String token : tokens) {
            contentQuery.add(new BooleanClause(
                    new TermQuery(new Term(FIELD_CONTENT, token)),
                    BooleanClause.Occur.SHOULD
            ));
        }
        boolQuery.add(new BooleanClause(contentQuery.build(), BooleanClause.Occur.SHOULD));

        // tags 子句（精确匹配，权重更高）
        // 使用 BoostQuery 给 tags 子句更高的权重
        BooleanQuery.Builder tagsQuery = new BooleanQuery.Builder();
        for (String token : tokens) {
            tagsQuery.add(new BooleanClause(
                    new TermQuery(new Term(FIELD_TAGS, token)),
                    BooleanClause.Occur.SHOULD
            ));
        }
        org.apache.lucene.search.BoostQuery tagsBoostQuery =
            new org.apache.lucene.search.BoostQuery(tagsQuery.build(), 3.0f);
        boolQuery.add(new BooleanClause(tagsBoostQuery, BooleanClause.Occur.SHOULD));

        return boolQuery.build();
    }

    /**
     * 简单高亮处理：将匹配的词用 【】 包裹
     * @param content 原始内容
     * @param tokens 分词列表
     * @return 高亮后的内容
     */
    private String highlightContent(String content, List<String> tokens) {
        if (content == null || tokens.isEmpty()) {
            return content;
        }
        // 预处理：收集所有需要高亮的区间（去重）
        java.util.Set<String> tokenSet = new java.util.HashSet<>(tokens);
        List<int[]> highlights = new java.util.ArrayList<>();
        for (String token : tokenSet) {
            int index = 0;
            while ((index = content.indexOf(token, index)) != -1) {
                highlights.add(new int[]{index, index + token.length()});
                index += token.length();
            }
        }
        // 按起始位置排序
        highlights.sort((a, b) -> Integer.compare(a[0], b[0]));
        // 构建结果
        StringBuilder result = new StringBuilder();
        int lastEnd = 0;
        for (int[] range : highlights) {
            result.append(content, lastEnd, range[0]);
            result.append("【").append(content, range[0], range[1]).append("】");
            lastEnd = range[1];
        }
        result.append(content.substring(lastEnd));
        // 限制显示长度
        String finalResult = result.toString();
        if (finalResult.length() > 200) {
            int highlightIndex = finalResult.indexOf("【");
            if (highlightIndex > 100) {
                finalResult = "..." + finalResult.substring(highlightIndex - 50);
            } else {
                finalResult = finalResult.substring(0, 200) + "...";
            }
        }
        return finalResult;
    }

    /**
     * 关闭资源
     */
    public void close() {
        try {
            if (searchAnalyzer != null) {
                searchAnalyzer.close();
            }
            if (indexDirectory != null) {
                indexDirectory.close();
            }
        } catch (IOException e) {
            Log.e(TAG, "关闭搜索服务失败", e);
        }
    }
}