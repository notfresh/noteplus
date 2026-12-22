package person.notfresh.noteplus.manager;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * 回归测试:SQLite query 的 limit 参数不能带 "LIMIT" 关键字。
 *
 * <p><b>踩过的坑</b>(1.7 版闪退):Android 的
 * {@code SQLiteDatabase.query(table, cols, sel, args, groupBy, having, orderBy, limit)}
 * 第 8 个参数是 <b>limit 值</b>,框架自己拼 "LIMIT " 前缀。
 * 传 "LIMIT 1" 会被拼成 "LIMIT LIMIT 1" → SQLiteException 语法错误,
 * 长按笔记「关联目标」一点就崩。
 *
 * <p>这个测试用真实的 SQL 拼装规则复现框架行为 —— Android framework 跑不了
 * 单元测试,但拼串规则是固定的,照着框架实现验一遍就够。
 */
public class LimitParameterTest {

    /**
     * 复刻 Android framework 的拼装逻辑:
     * {@code SQLiteQueryBuilder.buildQueryString()} —— 有 limit 就拼 " LIMIT " + limit。
     */
    private static String buildQuery(String table, String[] columns,
                                     String selection, String[] selectionArgs,
                                     String groupBy, String having,
                                     String orderBy, String limit) {
        StringBuilder sb = new StringBuilder();
        sb.append("SELECT ").append(String.join(", ", columns));
        sb.append(" FROM ").append(table);
        if (selection != null) {
            sb.append(" WHERE ").append(selection);
        }
        if (groupBy != null) {
            sb.append(" GROUP BY ").append(groupBy);
        }
        if (having != null) {
            sb.append(" HAVING ").append(having);
        }
        if (orderBy != null) {
            sb.append(" ORDER BY ").append(orderBy);
        }
        if (limit != null) {
            // framework 就是这么拼的 —— 关键字自己加
            sb.append(" LIMIT ").append(limit);
        }
        return sb.toString();
    }

    /**
     * limit 传 "1" → SQL 里只出现一个 LIMIT。
     */
    @Test
    public void limitValue_one_noDuplicateKeyword() {
        String sql = buildQuery("note_goals",
                new String[]{"goal_id"},
                "note_id = ? AND project_name = ?",
                new String[]{"5", "default"},
                null, null, null, "1");
        assertEquals(1, countOccurrences(sql, "LIMIT"));
        assertEquals("SELECT goal_id FROM note_goals WHERE note_id = ? AND project_name = ? LIMIT 1",
                sql);
    }

    /**
     * limit 传 "LIMIT 1"(1.7 版的错)→ 拼出 "LIMIT LIMIT 1",语法错误。
     *
     * <p>这个用例的作用是"钉死"错误形态:它证明 "LIMIT 1" 这种写法一定会拼坏 SQL。
     * 谁再写回 "LIMIT 1",review 时就能对着这条用例一眼看出来。
     */
    @Test
    public void limitValue_withKeyword_producesBrokenSql() {
        String sql = buildQuery("note_goals",
                new String[]{"goal_id"},
                "note_id = ? AND project_name = ?",
                new String[]{"5", "default"},
                null, null, null, "LIMIT 1");
        assertEquals(2, countOccurrences(sql, "LIMIT"));
        assertTrue("带 LIMIT 关键字的 limit 参数会拼出 LIMIT LIMIT 1(语法错误)",
                sql.contains("LIMIT LIMIT 1"));
    }

    /**
     * 多行 limit(框架也支持 "5, 10" 这种 offset,count 形式)→ 仍然只有一个 LIMIT。
     */
    @Test
    public void limitValue_withOffset_singleKeyword() {
        String sql = buildQuery("note_goals",
                new String[]{"goal_id"},
                null, null, null, null, null, "5, 10");
        assertEquals(1, countOccurrences(sql, "LIMIT"));
    }

    private static int countOccurrences(String haystack, String needle) {
        int count = 0;
        int idx = 0;
        while ((idx = haystack.indexOf(needle, idx)) >= 0) {
            count++;
            idx += needle.length();
        }
        return count;
    }
}
