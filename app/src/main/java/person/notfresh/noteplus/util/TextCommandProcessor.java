package person.notfresh.noteplus.util;

/**
 * 内容即命令处理器。
 *
 * 当前支持的命令：
 *  - "换行符" / "换行" → \n
 *
 * 反斜杠 \ 用于转义：在它之后的下一个字符原样写入结果，
 * 不参与任何命令匹配。多个连续的 \ 两两抵消。
 */
public final class TextCommandProcessor {

    private TextCommandProcessor() {
        // 工具类，禁止实例化
    }

    public static String processNewlines(String input) {
        if (input == null) {
            return null;
        }
        if (input.isEmpty()) {
            return "";
        }

        StringBuilder out = new StringBuilder(input.length());
        int i = 0;
        int len = input.length();
        boolean escape = false;

        while (i < len) {
            char c = input.charAt(i);

            if (escape) {
                // 转义模式：当前字符原样写入，转义标志消耗
                out.append(c);
                escape = false;
                i++;
                continue;
            }

            if (c == '\\') {
                // 进入转义模式：本反斜杠仍然写入结果，下一字符会被原样保留
                out.append(c);
                escape = true;
                i++;
                continue;
            }

            // 命令匹配（按长度优先："换行符" 三字先于 "换行" 两字）
            if (c == '换'
                    && i + 2 < len
                    && input.charAt(i + 1) == '行'
                    && input.charAt(i + 2) == '符') {
                out.append('\n');
                i += 3;
                continue;
            }

            if (c == '换'
                    && i + 1 < len
                    && input.charAt(i + 1) == '行') {
                out.append('\n');
                i += 2;
                continue;
            }

            out.append(c);
            i++;
        }

        String result = out.toString();
        android.util.Log.i("TextCommandProcessor", "output=[" + result + "]");
        return result;
    }
}